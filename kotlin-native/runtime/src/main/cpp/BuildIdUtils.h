#ifndef BUILD_ID_UTILS_H
#define BUILD_ID_UTILS_H

#include <cstdint>
#include <string>
#include <vector>

struct MapsEntry {
    uintptr_t startAddr;
    uintptr_t endAddr;
    // File offset of this mapping (the fourth /proc/<pid>/maps column): it selects which PT_LOAD
    // segment was mapped, which is what turns a runtime pc into a module-relative address.
    uint64_t fileOffset = 0;
    std::string soPath;
};

// Small, OHOS-specific helpers used by the unhandled-exception publisher.
// Keep the public surface independent of pid_t so the source can still be
// parsed by the runtime build for non-OHOS targets.
class BuildIdUtils {
public:
    static std::vector<MapsEntry> parseMapsFile(int target_pid = 0);

    static std::string findSoPathFromMaps(uintptr_t address, const std::vector<MapsEntry>& maps_entries);

    static std::string getSoBuildId(const std::string& soPath, std::vector<uint8_t>& buildId);

    // Module-relative address of `pc` for the mapping `entry`: the loader maps a PT_LOAD at
    // (load bias + page-aligned p_vaddr), so subtracting the mapping start alone yields the offset
    // inside that segment, not the address the symbol file expects. Falls back to the in-segment
    // offset when the ELF headers cannot be read.
    static uint64_t ModuleRelativeAddress(uintptr_t pc, const MapsEntry& entry);

    static std::string buildIdToString(const std::vector<uint8_t>& buildId);

private:
    static std::string getMapsFilePath(int target_pid);
};

#endif
