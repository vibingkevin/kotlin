/*
 * Copyright (C) 2026 Eazytec. All rights reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.jetbrains.kotlin.native.defgen

import java.nio.file.Path
import kotlin.io.path.*

/**
 * .def file generator
 */
class DefFileGenerator(
    private val logger: Logger,
    private val rules: GeneratorRulesConfig,
    private val language: String = "C++",
    private val compilerOpts: String = "-std=c++17",
) {

    /**
     * Per-module .def overrides for API compatibility (headers, filters, deps, linker).
     * Key: normalized .def file name.
     */
    private data class ModuleDefOverride(
        val extraHeaders: List<String> = emptyList(),
        val headerFilter: String? = null,
        val excludeDepends: Set<String> = emptySet(),
        val extraLinkerOpts: List<String> = emptyList(),
    )

    private val moduleDefOverrides: Map<String, ModuleDefOverride> = mapOf(
        // Embed BaseDDK types in UsbDDK klib (API22-style) so DDK_Ashmem stays in UsbDDK package.
        "UsbDDK" to ModuleDefOverride(
            extraHeaders = listOf("ddk/ddk_types.h"),
            headerFilter = "usb/** ddk/ddk_types.h",
            excludeDepends = setOf("Ddk"),
            extraLinkerOpts = listOf("-lddk_base.z"),
        ),
    )

    /**
     * Apply configured library name mapping to each -lxxx in linkerOpts string
     */
    private fun applyLinkerOptsMapping(linkerOpts: String?): String? {
        if (linkerOpts.isNullOrBlank()) return linkerOpts
        val mapped = linkerOpts.trim().split(Regex("\\s+"))
            .map { token -> rules.libraryLinkerOptsMap[token] ?: token }
            .filter { it.isNotEmpty() }
        return mapped.joinToString(" ").ifEmpty { null }
    }

    private fun mergeLinkerOpts(base: String?, extra: List<String>): String? {
        val tokens = (base?.trim()?.split(Regex("\\s+")) ?: emptyList()).filter { it.isNotEmpty() }
        val extras = extra.map { it.trim() }.filter { it.isNotEmpty() && it !in tokens }
        val merged = tokens + extras
        return merged.joinToString(" ").ifEmpty { null }
    }
    
    /**
     * Generate .def files for all modules
     */
    fun generateDefFiles(modules: List<ModuleInfo>, outputDir: Path): List<DefConfig> {
        outputDir.toFile().mkdirs()
        
        val configs = modules.map { module ->
            createDefConfig(module)
        }
        
        configs.forEach { config ->
            writeDefFile(config, outputDir)
        }
        
        logger.success("Generated ${configs.size} .def files to: $outputDir")
        return configs
    }
    
    /**
     * Create .def config
     */
    private fun createDefConfig(module: ModuleInfo): DefConfig {
        // Build package name
        val packageName = buildPackageName(module)
        
        val defFileName = normalizeModuleName(module.moduleName)  // Same as xxx.def filename, for config key lookup
        val moduleOverride = moduleDefOverrides[defFileName]
        val headersOverride = rules.getModuleHeadersOverride(defFileName)
        val headerFilterOverride = rules.moduleHeaderFilterOverride[defFileName]
            ?: moduleOverride?.headerFilter
        
        val excludeSet = rules.getModuleHeaderExclude(module.moduleName)
        val effectiveHeaderFiles = if (excludeSet.isEmpty()) module.headerFiles
        else module.headerFiles.filter { it !in excludeSet }
        
        val headersForFilter = if (headersOverride.isNotEmpty()) headersOverride else effectiveHeaderFiles
        val headerFilter = headerFilterOverride ?: buildHeaderFilter(headersForFilter)
        
        val scannedDeps = module.dependencies.map { normalizeModuleName(it) }.toSet()
        val defaultDeps = rules.getModuleDefaultDependencies(defFileName)
        val sortedDeps = (scannedDeps + defaultDeps)
            .filter { normalizeModuleName(it) !in (moduleOverride?.excludeDepends ?: emptySet()) }
            .sorted()
        
        val rawLinkerOpts = rules.moduleLinkerOptsOverride[defFileName] ?: rules.moduleLinkerOptsOverride[module.moduleName] ?: module.getLinkerOpts()
        val linkerOpts = applyLinkerOptsMapping(
            mergeLinkerOpts(
                rawLinkerOpts,
                rules.getModuleLinkerOptsExtra(defFileName, module.moduleName) + (moduleOverride?.extraLinkerOpts ?: emptyList()),
            )
        )
        
        val extraHeaders = rules.getModuleHeadersExtra(defFileName) + (moduleOverride?.extraHeaders ?: emptyList())
        val headers = when {
            headersOverride.isNotEmpty() -> headersOverride
            extraHeaders.isEmpty() -> effectiveHeaderFiles.sorted()
            else -> (effectiveHeaderFiles.toList() + extraHeaders).distinct().sorted()
        }

        return DefConfig(
            moduleName = module.moduleName,
            packageName = packageName,
            headers = headers,
            headerFilter = headerFilter,
            depends = sortedDeps,
            linkerOpts = linkerOpts,
            language = language,
            compilerOpts = compilerOptsFor(defFileName),
            enableUndefinedApiProtection = true,
            isFromHarmonySDK = module.isFromHarmonySDK,
        )
    }
    
    /**
     * Build package name: prefer packageOverride, else platform.Kit.Module.
     * packageOverride key is .def filename without extension (normalized module name), e.g. Notification.def → "Notification".
     */
    private fun buildPackageName(module: ModuleInfo): String {
        val defFileName = normalizeModuleName(module.moduleName)  // Same as written xxx.def
        val pkg = rules.packageOverride[defFileName]
        if (pkg != null) return pkg
        val kitPart = module.kitName ?: "UnknownKit"
        return "platform.${kitPart}.${defFileName}"
    }
    
    private fun compilerOptsFor(defFileName: String): String {
        if (defFileName != "JSVM" || compilerOpts.contains("-DJSVM_EXPERIMENTAL")) return compilerOpts
        return "$compilerOpts -DJSVM_EXPERIMENTAL"
    }

    /**
     * Normalize module name: prefer moduleNameNormalize, else capitalize first letter
     */
    private fun normalizeModuleName(name: String): String {
        return rules.moduleNameNormalize[name] ?: name.replaceFirstChar { c -> c.uppercaseChar() }
    }

    /**
     * Build headerFilter: single file in dir uses that path; multiple files use dir/`**`; multiple dirs handled per dir then joined.
     */
    private fun buildHeaderFilter(headerFiles: List<String>): String {
        if (headerFiles.isEmpty()) return ""
        if (headerFiles.size == 1) return headerFiles.first()
        val byDir = headerFiles.groupBy { it.substringBeforeLast('/') }
        return byDir.keys.sorted().joinToString(" ") { dir ->
            val files = byDir[dir]!!.sorted()
            if (files.size == 1) files.single() else "$dir/" + "**"
        }
    }
    
    /**
     * Write .def file
     */
    private fun writeDefFile(config: DefConfig, outputDir: Path) {
        // Normalize file name: capitalize first letter
        val fileName = normalizeModuleName(config.moduleName)
        val defFile = outputDir.resolve("${fileName}.def")
        
        val needsStandardConfig = !rules.modulesWithoutStandardConfig.contains(config.moduleName)
        
        val content = buildString {
            // Add comment if HarmonySDK
            if (config.isFromHarmonySDK) {
                appendLine("#from harmonysdk")
            }
            
            // package
            appendLine("package = ${config.packageName}")
            
            // headers
            appendLine("headers = ${config.headers.joinToString(" ")}")
            
            // headerFilter
            appendLine("headerFilter = ${config.headerFilter}")
            
            // depends
            if (config.depends.isNotEmpty()) {
                appendLine("depends = ${config.depends.joinToString(" ")}")
            }
            
            // linkerOpts
            if (config.linkerOpts != null) {
                appendLine("linkerOpts = ${config.linkerOpts}")
            }

            rules.moduleStrictEnums[fileName]?.let { strictEnums ->
                appendLine("strictEnums = $strictEnums")
            }

            // Output the following three options only for non-special modules
            if (needsStandardConfig) {
                // language
                appendLine("language = ${config.language}")
                
                // compilerOpts
                appendLine("compilerOpts = ${config.compilerOpts}")
                
                // enableUndefinedApiProtection
                if (config.enableUndefinedApiProtection) {
                    appendLine("enableUndefinedApiProtection = true")
                }
            }
        }
        
        // Match checked-in platform .def files: no trailing newline after the last line.
        defFile.writeText(content.trimEnd('\n'))
        logger.info("Generated .def file: ${defFile.fileName}")
    }
}
