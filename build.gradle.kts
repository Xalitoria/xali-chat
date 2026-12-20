import mc.xalitoria.gradle.Load
import mc.xalitoria.gradle.RelativeLoad

plugins {
    kotlin("jvm")
    id("mc.xalitoria.conventions")
    id("mc.xalitoria.minecraft")
    alias(libs.plugins.shadow) apply false
}

subprojects {
    // Named for the package of what the module holds, see the Packages section of the root README.
    group = when (name) {
        "api" -> "net.xalitoria.chat"
        "common" -> "com.xalitoria.chat"
        "paper" -> "mc.xalitoria.chat.paper"
        "velocity" -> "mc.xalitoria.chat.velocity"
        else -> error("No group for $path")
    }
    version = "1.9.1"
}

tasks.named("build") {
    dependsOn(subprojects.map { "${it.path}:build" })
}

paper {
    name = "XaliChat"
    main = "mc.xalitoria.chat.paper.XaliChat"
    prefix = "XaliChat"
    author = "Xalitoria"
    authors += "audizian"
    website = "https://github.com/Xalitoria/xali-chat"
    apiVersion = "26.1"
    load = Load.POSTWORLD
    foliaSupported = true
    relocateSources = true
    serverDependencies {
        // Not ordered: XaliStaff loads before this plugin and PremiumVanish (which XaliStaff loads after) soft-depends on
        // Essentials, so Essentials AFTER this plugin is a loop. Labels it owns are taken over when the server has
        // started (XCommand.claim), which does not depend on load order.
        register("Essentials") { required = false }
        register("CMI") { required = false }
        register("SignedVelocity")
        register("PlaceholderAPI")
        register("packetevents") { load = RelativeLoad.BEFORE; required = false }
        register("ProtocolLib") { load = RelativeLoad.BEFORE; required = false }
        register("Vault") { required = false }
        // Loaded first: it registers the tabs service while it enables, and chat asks for it when it sends.
        register("XaliStaff") { load = RelativeLoad.BEFORE; required = false }
        register("VaultUnlocked") { required = false }
        register("DiscordSRV-Ascension") { required = false }
        register("Nexo") { load = RelativeLoad.BEFORE; required = false }
        // Not ordered: Plan soft-depends on Essentials, which this plugin loads before, so BEFORE or AFTER would be a
        // loop. Declared only so its classes can be seen; it is hooked when it enables (see XaliChat.hookPlan).
        register("Plan") { required = false }
        register("SuperVanish") { required = false }
        register("PremiumVanish") { required = false }
    }
    server {
        // The dev build of ProtocolLib tracks new Minecraft versions, so it isn't pinned.
        plugin("ProtocolLib.jar", "https://github.com/dmulloy2/ProtocolLib/releases/download/dev-build/ProtocolLib.jar")
        plugin("PlaceholderAPI-2.12.3.jar", "https://cdn.modrinth.com/data/lKEzGugV/versions/pIvQcXW8/PlaceholderAPI-2.12.3.jar")
        plugin("VaultUnlocked-2.20.3.jar", "https://cdn.modrinth.com/data/ayRaM8J7/versions/qZgRzoYs/VaultUnlocked-2.20.3.jar")
        plugin("Plan-5.8-build-3638.jar", "https://github.com/plan-player-analytics/Plan/releases/download/5.8.3638/Plan-5.8-build-3638.jar")
        plugin("SignedVelocity-Paper-1.5.0.jar", "https://cdn.modrinth.com/data/7IbzD4Zm/versions/oEqZsNvv/SignedVelocity-Paper-1.5.0.jar")
    }
}

velocity {
    name = "XaliChat"
    id = "xalichat"
    main = "mc.xalitoria.chat.velocity.XaliChat"
    author = "Xalitoria"
    authors += "audizian"
    url = "https://github.com/Xalitoria/xali-chat"
    description = "Relays XaliChat's announcements, global broadcasts and global announcements between servers."
    relocateSources = true
    dependencies {
        register("premiumvanish") { required = false }
        // Loaded first, so its classes can be seen; the page is registered when Plan's web server enables.
        register("plan") { required = false }
        // Loaded first so StaffHistory is ready when ChatHistory registers.
        register("xalistaff") { required = false }
    }
}
