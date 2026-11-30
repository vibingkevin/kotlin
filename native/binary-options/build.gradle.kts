plugins {
    id("common-configuration")
    id("test-federation-convention")
    id("com.autonomousapps.dependency-analysis")
    kotlin("jvm")
    id("test-inputs-check-v2")
}

dependencies {
    compileOnly(kotlinStdlib())
    implementation(project(":compiler:config"))

    testImplementation(kotlinStdlib())
    testRuntimeOnly(intellijCore())
    testRuntimeOnly(libs.intellij.fastutil)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter.api)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
