import mc.xalitoria.gradle.repo.mavenJitpack
import mc.xalitoria.gradle.repo.mavenPaperMC
import mc.xalitoria.gradle.sibling

plugins {
    kotlin("plugin.serialization")
    alias(libs.plugins.shadow)
}

repositories {
    mavenPaperMC()
    mavenJitpack()
}

// Declared with api, so the proxy downloads them when the plugin loads instead of the jar carrying them (:chat:common
// leaves kaml and kotlinx.serialization to whoever packages it).
dependencies {
    implementation(sibling("common"))
    api(libs.kaml)
    api(libs.xali.util.redis)
    api(libs.kotlinx.serialization)
    // For the log page, which reads the servers' logs from their database (see LogDatabase).
    api(libs.kotlinx.coroutines)
    api(libs.exposed.core)
    api(libs.exposed.jdbc)
    api(libs.bundles.database)
    compileOnly(libs.velocity.api)
    compileOnly(libs.plan) { isTransitive = false }
    compileOnly(libs.premiumvanish.api)
    // XaliStaff's history search asks the log for what was said before a staff member's client was there (see ChatHistory). Only touched when XaliStaff is loaded.
    compileOnly(libs.xali.staff.api)
    testImplementation(libs.xali.staff.api)
}

tasks {
    jar { enabled = false }
    test { useJUnitPlatform() }
    build {
        dependsOn(shadowJar)
    }
}
