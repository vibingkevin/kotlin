#include "BuildIdUtils.h"

#include <iomanip>
#include <sstream>

std::string BuildIdUtils::buildIdToString(const std::vector<uint8_t>& buildId) {
    std::stringstream ss;
    ss << std::hex << std::setfill('0');
    for (uint8_t b : buildId) {
        ss << std::setw(2) << static_cast<int>(b);
    }
    return ss.str();
}

#if defined(KONAN_OHOS)

#include <cstring>
#include <fstream>
#include <mutex>
#include <limits>

#include <unistd.h>

#if USE_ELF_SYMBOLS
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#endif

namespace {

#if USE_ELF_SYMBOLS

struct Elf64_Ehdr {
    uint8_t e_ident[16];
    uint16_t e_type;
    uint16_t e_machine;
    uint32_t e_version;
    uint64_t e_entry;
    uint64_t e_phoff;
    uint64_t e_shoff;
    uint32_t e_flags;
    uint16_t e_ehsize;
    uint16_t e_phentsize;
    uint16_t e_phnum;
    uint16_t e_shentsize;
    uint16_t e_shnum;
    uint16_t e_shstrndx;
};

struct Elf64_Shdr {
    uint32_t sh_name;
    uint32_t sh_type;
    uint64_t sh_flags;
    uint64_t sh_addr;
    uint64_t sh_offset;
    uint64_t sh_size;
    uint32_t sh_link;
    uint32_t sh_info;
    uint64_t sh_addralign;
    uint64_t sh_entsize;
};

struct NoteHeader {
    uint32_t n_namesz;
    uint32_t n_descsz;
    uint32_t n_type;
};

bool inFile(uint64_t offset, uint64_t length, size_t fileSize) {
    return offset <= fileSize && length <= static_cast<uint64_t>(fileSize - static_cast<size_t>(offset));
}

bool tableInFile(uint64_t offset, uint16_t entrySize, uint64_t count, size_t fileSize) {
    if (entrySize == 0 || count > (std::numeric_limits<uint64_t>::max() / entrySize)) {
        return false;
    }
    return inFile(offset, static_cast<uint64_t>(entrySize) * count, fileSize);
}

#endif

} // namespace

std::string BuildIdUtils::getMapsFilePath(int target_pid) {
    int pid = (target_pid == 0) ? getpid() : target_pid;
    return "/proc/" + std::to_string(pid) + "/maps";
}

namespace {

// /proc/<pid>/maps columns: address perms offset dev inode [path]. Only the offset selects the PT_LOAD
// segment that was mapped, so it is the third space-separated field after the address range.
constexpr int kMapsFieldCount = 3;
constexpr int kMapsOffsetFieldIndex = 1;
constexpr int kParseBase = 16;

uintptr_t ParseAddressOrZero(const std::string& text) noexcept {
    try {
        return static_cast<uintptr_t>(std::stoull(text, nullptr, kParseBase));
    } catch (...) {
        return 0;
    }
}

uint64_t ParseFileOffsetField(const std::string& line, size_t afterAddress) {
    size_t begin = afterAddress + 1;
    uint64_t offset = 0;
    for (int field = 0; field < kMapsFieldCount && begin < line.size(); ++field) {
        const size_t end = line.find(' ', begin);
        if (end == std::string::npos) {
            break;
        }
        if (field == kMapsOffsetFieldIndex) {
            offset = ParseAddressOrZero(line.substr(begin, end - begin));
        }
        begin = end + 1;
    }
    return offset;
}

/** Parses one /proc/<pid>/maps line; false for lines that do not describe a mapped file. */
bool ParseMapsLine(const std::string& line, MapsEntry& out) {
    const size_t spacePos = line.find(' ');
    if (spacePos == std::string::npos) {
        return false;
    }
    const size_t dashPos = line.find('-');
    if (dashPos == std::string::npos || dashPos > spacePos) {
        return false;
    }
    const uintptr_t startAddr = ParseAddressOrZero(line.substr(0, dashPos));
    const uintptr_t endAddr = ParseAddressOrZero(line.substr(dashPos + 1, spacePos - dashPos - 1));
    if (endAddr <= startAddr) {
        return false;
    }
    const uint64_t fileOffset = ParseFileOffsetField(line, spacePos);
    const size_t lastSpacePos = line.find_last_of(" \t");
    if (lastSpacePos == std::string::npos) {
        return false;
    }
    const std::string soPath = line.substr(lastSpacePos + 1);
    if (soPath.empty() || soPath[0] != '/') {
        return false;
    }
    out = MapsEntry{startAddr, endAddr, fileOffset, soPath};
    return true;
}

} // namespace

std::vector<MapsEntry> BuildIdUtils::parseMapsFile(int target_pid) {
    std::vector<MapsEntry> mapsEntries;
    std::ifstream mapsFile(getMapsFilePath(target_pid));
    if (!mapsFile.is_open()) {
        return mapsEntries;
    }

    std::string line;
    while (std::getline(mapsFile, line)) {
        MapsEntry parsed{};
        if (!ParseMapsLine(line, parsed)) {
            continue;
        }
        mapsEntries.push_back(std::move(parsed));
    }
    return mapsEntries;
}

namespace {

struct LoadSegment {
    uint64_t fileOffset;
    uint64_t virtAddr;
};

// 64-bit ELF header fields used here; see e_ident / Elf64_Phdr in the ELF spec.
constexpr uint64_t kPageSize = 0x1000;
constexpr int kElfIdentSize = 16;
constexpr int kElfIdentClassIndex = 4;
constexpr int kElfIdentDataIndex = 5;
constexpr uint8_t kElfClass64 = 2;
constexpr uint8_t kElfDataLsb = 1;
constexpr uint64_t kEhdrPhoffOffset = 0x20;
constexpr uint64_t kEhdrPhentsizeOffset = 0x36;
constexpr uint64_t kPhdrTypeOffset = 0;
constexpr uint64_t kPhdrOffsetOffset = 8;
constexpr uint64_t kPhdrVaddrOffset = 16;
constexpr uint16_t kMinProgramHeaderSize = 56;
constexpr uint32_t kProgramHeaderKindLoad = 1;
constexpr uint32_t kPhentsizeMask = 0xFFFFu;
constexpr int kPhentsizeAndPhnumBits = 16;

uint64_t PageAlignDown(uint64_t value) { return value & ~(kPageSize - 1); }

template <typename T>
bool ReadAt(std::ifstream& file, uint64_t offset, T& value) {
    file.seekg(static_cast<std::streamoff>(offset), std::ios::beg);
    return static_cast<bool>(file.read(reinterpret_cast<char*>(&value), sizeof(value)));
}

bool ReadElfIdentification(std::ifstream& file) {
    unsigned char ident[kElfIdentSize];
    return static_cast<bool>(file.read(reinterpret_cast<char*>(ident), sizeof(ident))) &&
        ident[kElfIdentClassIndex] == kElfClass64 && ident[kElfIdentDataIndex] == kElfDataLsb;
}

bool ReadProgramHeaderTable(std::ifstream& file, uint64_t& phoff, uint16_t& phentsize, uint16_t& phnum) {
    if (!ReadAt(file, kEhdrPhoffOffset, phoff)) {
        return false;
    }
    uint32_t entrySizeAndCount = 0;
    if (!ReadAt(file, kEhdrPhentsizeOffset, entrySizeAndCount)) {
        return false;
    }
    // e_phentsize occupies the low half, e_phnum the high half (little endian).
    phentsize = static_cast<uint16_t>(entrySizeAndCount & kPhentsizeMask);
    phnum = static_cast<uint16_t>(entrySizeAndCount >> kPhentsizeAndPhnumBits);
    return phentsize >= kMinProgramHeaderSize && phnum > 0;
}

/** Reads one program header; [isLoad] reports whether it is a PT_LOAD (the only kind kept). */
bool ReadLoadSegment(std::ifstream& file, uint64_t base, LoadSegment& segment, bool& isLoad) {
    uint32_t type = 0;
    if (!ReadAt(file, base + kPhdrTypeOffset, type)) {
        return false;
    }
    isLoad = type == kProgramHeaderKindLoad;
    if (!isLoad) {
        return true;
    }
    uint64_t offset = 0;
    uint64_t vaddr = 0;
    if (!ReadAt(file, base + kPhdrOffsetOffset, offset) || !ReadAt(file, base + kPhdrVaddrOffset, vaddr)) {
        return false;
    }
    segment = LoadSegment{offset, vaddr};
    return true;
}

} // namespace

// Reads the PT_LOAD program headers of an on-disk ELF image. Only the small header tables are read,
// never the whole .so.
bool ReadLoadSegments(const std::string& path, std::vector<LoadSegment>& out) {
    std::ifstream file(path, std::ios::binary);
    if (!file.is_open() || !ReadElfIdentification(file)) {
        return false;
    }
    uint64_t phoff = 0;
    uint16_t phentsize = 0;
    uint16_t phnum = 0;
    if (!ReadProgramHeaderTable(file, phoff, phentsize, phnum)) {
        return false;
    }
    out.clear();
    for (uint16_t index = 0; index < phnum; ++index) {
        LoadSegment segment{0, 0};
        bool isLoad = false;
        if (!ReadLoadSegment(file, phoff + static_cast<uint64_t>(index) * phentsize, segment, isLoad)) {
            return false;
        }
        if (isLoad) {
            out.push_back(segment);
        }
    }
    return !out.empty();
}

uint64_t BuildIdUtils::ModuleRelativeAddress(uintptr_t pc, const MapsEntry& entry) {
    // One mapped image dominates the walk (the frame's own .so), so a single-entry cache is enough and
    // keeps the per-frame cost to two comparisons after the first frame.
    static std::mutex cacheMutex;
    static std::string cachedPath;
    static std::vector<LoadSegment> cachedSegments;
    static bool cached = false;

    std::lock_guard<std::mutex> guard(cacheMutex);
    if (!cached || cachedPath != entry.soPath) {
        cachedSegments.clear();
        cached = ReadLoadSegments(entry.soPath, cachedSegments);
        cachedPath = entry.soPath;
    }
    if (!cached) {
        return static_cast<uint64_t>(pc - entry.startAddr);
    }
    for (const auto& segment : cachedSegments) {
        if (PageAlignDown(segment.fileOffset) != entry.fileOffset) {
            continue;
        }
        const uint64_t bias = static_cast<uint64_t>(entry.startAddr) - PageAlignDown(segment.virtAddr);
        return static_cast<uint64_t>(pc) - bias;
    }
    return static_cast<uint64_t>(pc - entry.startAddr);
}

std::string BuildIdUtils::findSoPathFromMaps(uintptr_t address, const std::vector<MapsEntry>& maps_entries) {
    for (const auto& entry : maps_entries) {
        if (address >= entry.startAddr && address < entry.endAddr) {
            return entry.soPath;
        }
    }
    return "";
}

std::string BuildIdUtils::getSoBuildId(const std::string& soPath, std::vector<uint8_t>& buildId) {
    buildId.clear();

#if !USE_ELF_SYMBOLS
    (void)soPath;
    return {};
#else
    int fd = open(soPath.c_str(), O_RDONLY);
    if (fd < 0) {
        return "";
    }

    struct stat fdStat {};
    if (fstat(fd, &fdStat) != 0 || fdStat.st_size <= 0) {
        close(fd);
        return "";
    }

    const size_t fileSize = static_cast<size_t>(fdStat.st_size);
    if (static_cast<off_t>(fileSize) != fdStat.st_size || fileSize < sizeof(Elf64_Ehdr)) {
        close(fd);
        return "";
    }

    void* mapped = mmap(nullptr, fileSize, PROT_READ, MAP_PRIVATE, fd, 0);
    close(fd);
    if (mapped == MAP_FAILED) {
        return "";
    }

    const auto* bytes = static_cast<const uint8_t*>(mapped);
    Elf64_Ehdr header {};
    std::memcpy(&header, bytes, sizeof(header));

    const bool validElf = header.e_ident[0] == 0x7f && header.e_ident[1] == 'E' &&
        header.e_ident[2] == 'L' && header.e_ident[3] == 'F' &&
        header.e_ident[4] == 2 && header.e_ident[5] == 1;
    if (!validElf) {
        munmap(mapped, fileSize);
        return "";
    }

    auto scanNotes = [&](uint64_t offset, uint64_t size) -> bool {
        if (!inFile(offset, size, fileSize)) {
            return false;
        }

        size_t cursor = static_cast<size_t>(offset);
        const size_t end = cursor + static_cast<size_t>(size);
        while (cursor <= end && end - cursor >= sizeof(NoteHeader)) {
            NoteHeader note {};
            std::memcpy(&note, bytes + cursor, sizeof(note));

            // OHOS arm64 has 64-bit size_t, so aligned uint32_t note lengths cannot overflow it.
            const size_t nameSize = (static_cast<size_t>(note.n_namesz) + 3) & ~size_t{3};
            const size_t descSize = (static_cast<size_t>(note.n_descsz) + 3) & ~size_t{3};

            const size_t payload = cursor + sizeof(NoteHeader);
            if (payload < cursor || nameSize > end - payload) {
                break;
            }
            const size_t descriptor = payload + nameSize;
            if (descriptor < payload || descSize > end - descriptor) {
                break;
            }

            if (note.n_type == 3 && note.n_namesz == 4 &&
                std::memcmp(bytes + payload, "GNU", 3) == 0) {
                buildId.assign(bytes + descriptor, bytes + descriptor + note.n_descsz);
                return !buildId.empty();
            }

            const size_t next = descriptor + descSize;
            if (next <= cursor) {
                break;
            }
            cursor = next;
        }
        return false;
    };

    bool found = false;
    if (header.e_shentsize >= sizeof(Elf64_Shdr) &&
        tableInFile(header.e_shoff, header.e_shentsize, header.e_shnum, fileSize)) {
        for (uint16_t index = 0; index < header.e_shnum && !found; ++index) {
            const uint64_t entryOffset = header.e_shoff + static_cast<uint64_t>(index) * header.e_shentsize;
            Elf64_Shdr sectionHeader {};
            std::memcpy(&sectionHeader, bytes + entryOffset, sizeof(sectionHeader));
            if (sectionHeader.sh_type == 7) { // SHT_NOTE
                found = scanNotes(sectionHeader.sh_offset, sectionHeader.sh_size);
            }
        }
    }

    munmap(mapped, fileSize);
    return found ? buildIdToString(buildId) : std::string();
#endif
}

#else

std::string BuildIdUtils::getMapsFilePath(int) {
    return {};
}

std::vector<MapsEntry> BuildIdUtils::parseMapsFile(int) {
    return {};
}

uint64_t BuildIdUtils::ModuleRelativeAddress(uintptr_t pc, const MapsEntry& entry) {
    return static_cast<uint64_t>(pc - entry.startAddr);
}

std::string BuildIdUtils::findSoPathFromMaps(uintptr_t, const std::vector<MapsEntry>&) {
    return {};
}

std::string BuildIdUtils::getSoBuildId(const std::string&, std::vector<uint8_t>& buildId) {
    buildId.clear();
    return {};
}

#endif
