import mc.xalitoria.gradle.sibling
import mc.xalitoria.gradle.repo.mavenNexo
plugins {
    kotlin("plugin.serialization")
    alias(libs.plugins.shadow)
}

repositories {
    mavenNexo()
}

dependencies {
    implementation(sibling("common"))
    // Other plugins use the API's classes from this jar, whether or not the plugin itself does.
    implementation(sibling("api"))

    // Libraries the server downloads when the plugin loads (see loader.json); nothing declared here is shaded.
    api(libs.xalicraft.util.paper)
    api(libs.xalicraft.database)
    api(libs.bundles.exposed)
    api(libs.xalicraft.redis)

    compileOnly(libs.paper.api)
    compileOnly(libs.cmi.api)
    compileOnly(libs.essentialsx) {
        exclude(group = "io.papermc.paper", module = "paper-api")
    }
    compileOnly(libs.discordsrv)
    compileOnly(libs.nexo)
    compileOnly(libs.placeholderapi)
    compileOnly(libs.plan)
    compileOnly(libs.packetevents)
    compileOnly(libs.protocollib)
    compileOnly(libs.vanish.api)
    compileOnly(libs.xali.staff.api)
    compileOnly(libs.vaultunlocked)
    testImplementation(libs.xalicraft.util.paper)
    testImplementation(libs.paper.api)
    testImplementation(libs.packetevents)
    testImplementation(libs.plan)
}

tasks {
    jar { enabled = false }
    shadowJar {
        minimize {
            exclude(project(sibling("api").path))
        }
    }
    build {
        dependsOn(shadowJar)
    }
}
