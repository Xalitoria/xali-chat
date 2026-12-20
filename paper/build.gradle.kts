import mc.xalitoria.gradle.repo.mavenCodeMC
import mc.xalitoria.gradle.repo.mavenCodeMCPublic
import mc.xalitoria.gradle.repo.mavenDiscordSrv
import mc.xalitoria.gradle.repo.mavenDmulloy2
import mc.xalitoria.gradle.repo.mavenEssentialsX
import mc.xalitoria.gradle.repo.mavenHelpChat
import mc.xalitoria.gradle.repo.mavenJitpack
import mc.xalitoria.gradle.repo.mavenNexo
import mc.xalitoria.gradle.repo.mavenPaperMC
import mc.xalitoria.gradle.sibling

plugins {
    kotlin("plugin.serialization")
    alias(libs.plugins.shadow)
}

repositories {
    mavenPaperMC()
    mavenCodeMC()
    mavenCodeMCPublic()
    mavenDiscordSrv()
    mavenDmulloy2()
    mavenEssentialsX()
    mavenHelpChat()
    mavenJitpack()
    mavenNexo()
}

dependencies {
    implementation(sibling("common"))
    // Other plugins use the API's classes from this jar, whether the plugin itself does.
    implementation(sibling("api"))

    // Libraries the server downloads when the plugin loads (see loader.json); nothing declared here is shaded.
    api(libs.xali.util.paper)
    api(libs.xali.util.database)
    api(libs.bundles.exposed)
    api(libs.xali.util.redis)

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
    testImplementation(libs.xali.util.paper)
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
