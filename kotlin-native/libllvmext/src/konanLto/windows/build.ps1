# Copyright (C) 2026 Eazytec Co., Ltd. All rights reserved.
# SPDX-License-Identifier: Apache-2.0

param (
    [Parameter(Mandatory = $true)][string]$LlvmHome,
    [Parameter(Mandatory = $true)][string]$MingwHome,
    [Parameter(Mandatory = $true)][string]$OutputDir,
    [switch]$PlanOnly
)

$ErrorActionPreference = 'Stop'

function Invoke-Tool([string]$Tool, [string[]]$Arguments) {
    & $Tool @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "$Tool failed with exit code $LASTEXITCODE"
    }
}

$source = (Resolve-Path "$PSScriptRoot/..").Path
$extension = (Resolve-Path "$source/../main").Path
$srcRoot = (Resolve-Path "$source/..").Path
$clang = "$LlvmHome/bin/clang++.exe"
$llvmConfig = "$LlvmHome/bin/llvm-config.exe"
$objects = "$OutputDir/obj"
New-Item -ItemType Directory -Force $objects | Out-Null

$mingwTarget = "$MingwHome/x86_64-w64-mingw32"
$mingwGcc = "$MingwHome/lib/gcc/x86_64-w64-mingw32/9.2.0"
$targetFlags = @('--target=x86_64-w64-windows-gnu', "--sysroot=$MingwHome")
$compileFlags = $targetFlags + @(
    '-std=c++17', '-fno-exceptions', '-fno-rtti', '-funwind-tables', '-O2',
    '-DNDEBUG', '-DKONAN_CPF_OHOS=1', '-DKONAN_WINDOWS=1', '-DLLVM_KOTLIN_LINK_INTO_TOOLS=1', '-Wall', '-Werror',
    '-Wno-unused-command-line-argument', '-nostdinc++', '-isystem', "$LlvmHome/include/c++/v1",
    '-isystem', "$MingwHome/include", '-isystem', "$mingwTarget/include",
    "-I$LlvmHome/include", "-I$extension/include", "-I$extension/cpp", "-I$source/cpp"
)
$linkFlags = $targetFlags + @(
    '-fuse-ld=lld', '-nostdlib++', '-static', '-static-libgcc',
    "-L$LlvmHome/lib", "-L$mingwGcc", "-L$mingwTarget/lib", "-L$MingwHome/lib"
)
$runtimeLibraries = @(
    "$LlvmHome/lib/libc++.a", "$LlvmHome/lib/libc++abi.a", "$LlvmHome/lib/libunwind.a",
    "$LlvmHome/lib/clang/19/lib/windows/libclang_rt.builtins-x86_64.a",
    "$mingwGcc/libssp.a", "$mingwTarget/lib/libucrt.a", "$mingwTarget/lib/libvcruntime140_app.a",
    "$mingwTarget/lib/libwinpthread.a", '-lpsapi', '-lshell32', '-lole32', '-luuid', '-ladvapi32', '-lntdll'
)
# Keep the directory under libllvmext/src in the object path. A flat
# basename collides when main/cpp and main/cpp/Passes contain the same file
# name, and the later compilation silently overwrites the earlier object.
function Get-UniqueObject([System.IO.FileInfo]$File) {
    $root = $srcRoot.TrimEnd('\', '/')
    $full = $File.FullName
    if (-not $full.StartsWith($root, [System.StringComparison]::OrdinalIgnoreCase)) {
        throw "Source file is outside ${root}: $full"
    }
    $separator = $full.Substring($root.Length, 1)
    if ($separator -ne '\' -and $separator -ne '/') {
        throw "Source file is outside ${root}: $full"
    }
    $relative = [System.IO.Path]::ChangeExtension($full.Substring($root.Length + 1), '.o')
    $object = $objects
    foreach ($part in ($relative -split '[\\/]')) {
        $object = Join-Path $object $part
    }
    $directory = Split-Path -Parent $object
    if (-not (Test-Path -LiteralPath $directory)) {
        New-Item -ItemType Directory -Force -Path $directory | Out-Null
    }
    return $object
}

$extensionSources = @(Get-Item -LiteralPath "$extension/cpp/RemoveRedundantSafepoints.cpp")

if ($PlanOnly) {
    foreach ($file in $extensionSources) {
        Write-Output ("{0}`t{1}" -f $file.FullName, (Get-UniqueObject $file))
    }
    return
}

$llvmLibraries = (Invoke-Tool $llvmConfig @('--link-static', '--libs', 'all')) -split '\s+' | Where-Object { $_ }
$systemLibraries = [regex]::Matches(
    ((Invoke-Tool $llvmConfig @('--link-static', '--system-libs')) -join ' '), '"[^"]*"|\S+'
) | ForEach-Object { $_.Value.Trim('"') }

$extensionObjects = foreach ($file in $extensionSources) {
    $object = Get-UniqueObject $file
    Invoke-Tool $clang ($compileFlags + @('-c', $file.FullName, '-o', $object))
    $object
}
# Export a single entry point from the executable. Keep the LLVM pass and
# command-line option state in the same image as the ELF linker.
$pluginObject = "$objects/ThinLtoPass.o"
$driverObject = "$objects/KonanThinLld.o"
$importLibrary = "$objects/konan-thin-lld.dll.a"
Invoke-Tool $clang ($compileFlags + @('-DKOTLIN_THINLTO_LINKER=1', '-DKOTLIN_THINLTO_BACKEND_PLUGIN=1',
    '-c', "$extension/cpp/KotlinPlugin.cpp", '-o', $pluginObject))
Invoke-Tool $clang ($compileFlags + @('-c', "$PSScriptRoot/KonanThinLld.cpp", '-o', $driverObject))
Invoke-Tool $clang ($linkFlags + @('-o', "$OutputDir/konan-thin-lld.exe", $driverObject, $pluginObject,
    '-Xlinker', '--out-implib', '-Xlinker', $importLibrary, '-llldELF', '-llldCommon') +
    $extensionObjects + $llvmLibraries + $runtimeLibraries + $systemLibraries)
Invoke-Tool $clang ($compileFlags + $linkFlags + @('-shared', "$PSScriptRoot/PassPluginBridge.cpp",
    "$PSScriptRoot/PassPluginBridge.def", $importLibrary, '-o', "$OutputDir/KotlinThinLTO.dll") + $runtimeLibraries)
