package mc.xalitoria.chat.paper.external.plan

import com.djrapitops.plan.capability.CapabilityService
import com.djrapitops.plan.extension.ExtensionService
import com.xalitoria.chat.logs.LogPage
import com.xalitoria.util.message.fail
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug

/**
 * Registers [PlanExtension] and the [LogPage] with Plan when it is installed and `plan.enable` is on. Everything that names a Plan class
 * is in this package, and this object is only used after the plugin manager has said Plan is there, so a server
 * without Plan never loads them.
 */
object PlanHook {
    private var extension: PlanExtension? = null

    /** Hooks in if Plan is present and wanted; returns whether it did. Plan may enable later and reload, which registers again. */
    fun hook(plugin: XaliChat): Boolean {
        if (!plugin.config.data.plan.enable || plugin.server.pluginManager.getPlugin("Plan") == null) return false
        try {
            val capabilities = CapabilityService.getInstance()
            val extension = if (capabilities.hasCapability("DATA_EXTENSION_VALUES") && capabilities.hasCapability("DATA_EXTENSION_TABLES")) {
                PlanExtension(plugin).also { this.extension = it }
            } else {
                plugin.logger.warning("This version of Plan can't take extension values and tables; not adding the chat log to its pages.")
                null
            }
            val page = plugin.config.data.plan.page && LogPage.supported()
            if (plugin.config.data.plan.page && !page) plugin.logger.warning("This version of Plan can't take pages with web permissions; not adding the chat log page.")
            if (extension == null && !page) return false
            capabilities.registerEnableListener { enabled -> if (enabled) register(plugin, extension, page) }
            register(plugin, extension, page)
            return true
        } catch (e: NoClassDefFoundError) {
            debug("Plan's API is not available: {0}", e)
        } catch (e: Exception) {
            plugin.logger.fail("Could not hook into Plan.", e)
        }
        return false
    }

    /** Takes the extension out of Plan again; for disabling. */
    fun unhook() {
        val extension = extension ?: return
        this.extension = null
        try {
            ExtensionService.getInstance().unregister(extension)
        } catch (_: Throwable) {
            // Plan went first, or was never there: nothing left to take it out of.
        }
    }

    private fun register(plugin: XaliChat, extension: PlanExtension?, page: Boolean) {
        try {
            if (extension != null) {
                val caller = ExtensionService.getInstance().register(extension)
                if (caller.isPresent) plugin.logger.info("Added the chat and command log to Plan.")
                else debug("Plan has XaliChat's extension switched off in its own config")
            }
            if (page) {
                LogPage.register(
                    {
                        LogPage(
                            { plugin.isEnabled },
                            { plugin.config.data.logging.messages.enable },
                            plugin.logChanges,
                            { debug("The log page could not read the database: {0}", it) },
                            LogPage.Host(proxy = false, version = plugin.pluginMeta.version),
                        )
                    },
                    { plugin.logger.info(it) },
                    { message, error -> debug("$message: {0}", error) },
                )
            }
        } catch (e: IllegalStateException) {
            debug("Plan is not enabled yet; waiting for it: {0}", e)
        } catch (e: IllegalArgumentException) {
            plugin.logger.fail("Plan rejected XaliChat.", e)
        }
    }
}
