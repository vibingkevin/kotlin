import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import org.gradle.internal.jvm.Jvm
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

description = "KLIB ABI reader"

plugins {
    id("common-configuration")
    id("test-federation-convention")
    id("com.autonomousapps.dependency-analysis")
    kotlin("jvm")
    id("project-tests-convention")
    id("test-inputs-check-v2")
}

val jarBaseName = the<BasePluginExtension>().archivesName

val proguardLibraryJars by configurations.creating {
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
    }
}

val embedded by configurations
configurations.named("compileOnly") { extendsFrom(embedded) }
configurations.named("testImplementation") { extendsFrom(embedded) }

val relocatedJarContents by configurations.creating {
    extendsFrom(embedded)
}

dependencies {
    compileOnly(kotlinStdlib())
    compileOnly(project(":core:descriptors"))
    compileOnly(project(":core:compiler.common.native"))
    runtimeOnly(kotlinStdlib())
    embedded(project(":kotlin-util-klib-abi")) {
        isTransitive = true
        exclude("org.jetbrains.kotlin", "kotlin-stdlib")
        exclude("org.jetbrains.kotlinx", "kotlinx-metadata-klib")
    }
    embedded(project(":native:cinterop.deserialization")) {
        exclude("org.jetbrains.kotlin", "kotlin-stdlib")
        exclude("org.jetbrains.kotlinx", "kotlinx-metadata-klib")
    }
    embedded(project(":kotlinx-metadata-klib", configuration = "unshaded")) { isTransitive = false }
    embedded(project(":kotlin-metadata")) { isTransitive = false }
    embedded(libs.guava)
    embedded(libs.intellij.fastutil)
    testImplementation(platform(libs.junit.bom))
    testImplementation(project(":core:descriptors"))
    testImplementation(libs.junit.jupiter.api)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)

    // Compiler fragments reference IntelliJ supertypes even though ABI reading does not use PSI.
    // Supply their real hierarchy to ProGuard instead of suppressing missing program members.
    proguardLibraryJars(intellijCore())
    proguardLibraryJars(kotlinStdlib())
    proguardLibraryJars(commonDependency("org.jetbrains.kotlin:kotlin-reflect")) { isTransitive = false }
}

publish()

optInToUnsafeDuringIrConstructionAPI()

// The tool-side converter constructs the ABI model without exposing its implementation as public API.
tasks.named<KotlinCompile>("compileKotlin") {
    friendPaths.from(configurations.compileClasspath.map { configuration ->
        configuration.incoming.artifacts.artifacts.filter { artifact ->
            (artifact.id.componentIdentifier as? ProjectComponentIdentifier)?.projectPath == ":kotlin-util-klib-abi"
        }.map { it.file }
    })
}

projectTests {
    testTask(jUnitMode = JUnitMode.JUnit5) { useJUnitPlatform() }
}

val relocatedJar by task<ShadowJar> {
    from(mainSourceSet.output)
    configurations = listOf(embedded)
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    destinationDirectory.set(layout.buildDirectory.dir("libs"))
    archiveClassifier.set("before-proguard")

    // The thin KLIB metadata implementation must not share internals with metadata-jvm.
    relocate("kotlin.metadata", "org.jetbrains.kotlin.library.abi.impl.metadata") { skipStringConstants = true }
    relocate("kotlinx.metadata", "org.jetbrains.kotlin.library.abi.impl.kotlinx.metadata") { skipStringConstants = true }
    filesMatching("META-INF/services/**") { duplicatesStrategy = DuplicatesStrategy.INCLUDE }
    mergeServiceFiles()

    if (kotlinBuildProperties.relocation) {
        packagesToRelocate.forEach {
            relocate(it, "$kotlinEmbeddableRootPackage.$it")
        }
    }
}

val proguard by task<CacheableProguardTask> {
    dependsOn(relocatedJar)
    configuration("klib-abi-reader.pro")

    injars(mapOf("filter" to "!META-INF/versions/**"), relocatedJar.get().outputs.files)

    outjars(layout.buildDirectory.file(jarBaseName.map { "libs/$it-$version-after-proguard.jar" }))

    javaLauncher.set(project.getToolchainLauncherFor(JdkMajorVersion.JDK_1_8))

    libraryjars(mapOf("filter" to "!META-INF/versions/**"), proguardLibraryJars)
    libraryjars(
        files(
            javaLauncher.map {
                firstFromJavaHomeThatExists(
                    "jre/lib/rt.jar",
                    "../Classes/classes.jar",
                    jdkHome = it.metadata.installationPath.asFile
                )!!
            },
            javaLauncher.map {
                Jvm.forHome(it.metadata.installationPath.asFile).toolsJar!!
            }
        )
    )
}

val resultJar by task<Jar> {
    val pack = if (kotlinBuildProperties.proguard) proguard else relocatedJar
    dependsOn(pack)
    setupPublicJar(jarBaseName)
    from {
        zipTree(pack.map { it.singleOutputFile(layout) })
    }
}

setPublishableArtifact(resultJar)
sourcesJar()
javadocJar()
