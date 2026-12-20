package mc.xalitoria.chat.paper.modal.ic

import com.destroystokyo.paper.event.player.PlayerRecipeBookClickEvent
import com.xalitoria.util.message.PLAIN
import com.xalitoria.util.strings.SafeFiller
import com.xalitoria.util.strings.escapeTagOpenings
import com.xalitoria.util.message.toComponent
import io.papermc.paper.datacomponent.DataComponentTypes
import mc.xalitoria.chat.paper.XaliChat
import mc.xalitoria.chat.paper.XaliChat.Companion.debug
import mc.xalitoria.chat.paper.data.config.MainConfig.InteractiveChat
import mc.xalitoria.chat.paper.data.config.MainConfig.InteractiveChat.MatchTarget
import mc.xalitoria.chat.paper.data.constants.Permissions
import mc.xalitoria.chat.paper.external.NexoHook
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.ContainerSnapshot
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.InteractiveCapture
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.InventorySnapshot
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.ItemSnapshot
import mc.xalitoria.chat.paper.util.withPlaceholders
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextReplacementConfig
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.translation.GlobalTranslator
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.NamespacedKey
import org.bukkit.block.Crafter
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockDispenseEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.block.CrafterCraftEvent
import org.bukkit.event.enchantment.EnchantItemEvent
import org.bukkit.event.enchantment.PrepareItemEnchantEvent
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.entity.ItemMergeEvent
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.inventory.BrewEvent
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.CraftItemEvent
import org.bukkit.event.inventory.FurnaceBurnEvent
import org.bukkit.event.inventory.FurnaceSmeltEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryCreativeEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.inventory.InventoryMoveItemEvent
import org.bukkit.event.inventory.InventoryPickupItemEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.event.inventory.PrepareAnvilEvent
import org.bukkit.event.inventory.PrepareGrindstoneEvent
import org.bukkit.event.inventory.PrepareItemCraftEvent
import org.bukkit.event.inventory.PrepareSmithingEvent
import org.bukkit.event.inventory.SmithItemEvent
import org.bukkit.event.player.PlayerArmorStandManipulateEvent
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerItemConsumeEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerSwapHandItemsEvent
import org.bukkit.event.player.PlayerTakeLecternBookEvent
import org.bukkit.inventory.BeaconInventory
import org.bukkit.inventory.CartographyInventory
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.LoomInventory
import org.bukkit.inventory.MerchantInventory
import org.bukkit.inventory.StonecutterInventory
import org.bukkit.persistence.PersistentDataType
import java.util.Collections
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern
import kotlin.uuid.Uuid

/**
 * Chat tokens (`[item]`, `[inv]`, `[ender]`, `[ping]`) that expand into hoverable or clickable components.
 * Inventory tokens store a snapshot that `/xview <id>` opens read-only; the newest [MAX_SNAPSHOTS] are kept.
 */
class Interactives(private val plugin: XaliChat) : Listener {
    /** Built-in interactive chat placeholder tokens and their required permissions. */
    enum class Token(val text: String, val permission: String) {
        ITEM("[item]", Permissions.INTERACTIVE_ITEM),
        INVENTORY("[inv]", Permissions.INTERACTIVE_INVENTORY),
        ENDER("[ender]", Permissions.INTERACTIVE_ENDER),
        PING("[ping]", Permissions.INTERACTIVE_PING),
    }

    private class Snapshot(
        val title: Component,
        val size: Int,
        val slots: Map<Int, ItemStack>,
        val owner: UUID,
        val allowedViewers: Set<UUID>?,
        val createdAt: Long = System.currentTimeMillis(),
    )

    /** Holds a snapshot inventory, so clicks in it are recognized and canceled. */
    private class SnapshotHolder(val viewerId: UUID) : InventoryHolder {
        lateinit var view: Inventory
        override fun getInventory(): Inventory = view
    }

    private val openViewers = ConcurrentHashMap<UUID, SnapshotHolder>()
    private val resyncPending = ConcurrentHashMap<UUID, Boolean>()

    private fun scheduleResync(player: Player, sweep: Boolean = true) {
        val id = player.uniqueId
        var scheduled = false
        resyncPending.compute(id) { _, existing ->
            if (existing == null) {
                scheduled = true
                sweep
            } else {
                existing || sweep
            }
        }
        if (!scheduled) return
        val task = runCatching {
            player.scheduler.runDelayed(plugin, {
                val shouldSweep = resyncPending.remove(id) ?: false
                if (!player.isOnline || !player.isConnected) return@runDelayed
                if (shouldSweep || player.gameMode == GameMode.CREATIVE) sweepSnapshotItems(player)
                player.updateInventory()
            }, { resyncPending.remove(id) }, 1)
        }.getOrNull()
        if (task == null) resyncPending.remove(id)
    }

    private val snapshots = object : LinkedHashMap<String, Snapshot>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Snapshot>) = size > MAX_SNAPSHOTS
    }.let(Collections::synchronizedMap)

    /** Resolved interactive chat replacements for a single message, applied in a single pass. */
    class Expansion internal constructor(
        private val renderers: Map<MatchTarget, (matched: String) -> Component>,
        private val placeholders: Map<String, MatchTarget>,
        private val pattern: Pattern?,
    ) {
        val isEmpty: Boolean get() = renderers.isEmpty() || pattern == null
        val size: Int get() = renderers.size
        val matchedTargets: Set<MatchTarget> get() = renderers.keys

        /** Replaces every matched placeholder in [component] in one pass (longest literal first, never re-scanning replacements). */
        fun applyTo(component: Component): Component {
            val regex = pattern ?: return component
            return component.replaceText(TextReplacementConfig.builder()
                .match(regex)
                .replacement { match, _ ->
                    val literal = match.group()
                    val target = placeholders[literal] ?: return@replacement Component.text(literal)
                    val renderer = renderers[target] ?: return@replacement Component.text(literal)
                    renderer(literal)
                }
                .build())
        }

        companion object {
            val EMPTY = Expansion(emptyMap(), emptyMap(), null)

            internal fun from(
                matchedPlaceholders: Map<String, MatchTarget>,
                renderers: Map<MatchTarget, (matched: String) -> Component>,
            ): Expansion {
                if (renderers.isEmpty()) return EMPTY
                val active = matchedPlaceholders.filterValues { it in renderers }
                if (active.isEmpty()) return EMPTY
                return Expansion(renderers, active, InteractiveChat.buildCombinedPattern(active.keys))
            }
        }
    }

    /**
     * The tokens and custom replacements in [text] that [player] may use, ready for single-pass replacement.
     *
     * Pass [allowSnapshots] as `false` for messages delivered to another server (such as cross-server `/msg`), where
     * in-memory `/xview` inventory and ender-chest snapshots cannot be opened.
     */
    fun expand(
        player: Player,
        text: String,
        allowSnapshots: Boolean = true,
        allowedViewers: Set<UUID>? = null,
    ): Expansion {
        val cfg = plugin.config.data.interactiveChat
        val matched = findMatches(cfg, text)
        if (matched.isEmpty()) return Expansion.EMPTY
        val uniqueTargets = matched.values.toSet().filterTo(LinkedHashSet()) { target ->
            allowSnapshots || target !is MatchTarget.Builtin || (target.token != Token.INVENTORY && target.token != Token.ENDER)
        }
        if (uniqueTargets.isEmpty()) return Expansion.EMPTY
        val renderers = player.onOwnThread {
            val built = LinkedHashMap<MatchTarget, (String) -> Component>()
            for (target in uniqueTargets) when (target) {
                is MatchTarget.Builtin -> {
                    if (!player.hasPermission(target.token.permission)) continue
                    render(target.token, player, cfg, allowedViewers)?.let { built[target] = it }
                }
                is MatchTarget.Custom -> {
                    val entry = cfg.custom[target.key] ?: continue
                    if (!entry.isActive) continue
                    if (entry.permission.isNotBlank() && !player.hasPermission(entry.permission)) continue
                    val expanded = expandTemplateSafely(entry.replacement) { it.withPlaceholders(player) }
                    val playerName = player.name
                    built[target] = { literal -> renderReplacement(expanded, playerName, literal, expandNexo = false) }
                }
            }
            built
        }.orEmpty()
        val expansion = Expansion.from(matched, renderers)
        debug("Interactive tokens for {0}: {1}", player.name, expansion.matchedTargets)
        return expansion
    }

    /**
     * Plain-text stand-ins for the tokens [player] used in [text], for bridges that can't show hover or click
     * components. Independent of [expand], so it doesn't matter which listener sees the message first.
     */
    fun describe(player: Player, text: String): Map<Token, String> = capture(player, text).descriptions

    /**
     * Captures both plain-text stand-ins and full immutable snapshots (item, inventory, ender chest, ping) on the
     * player's owning region thread so DiscordSRV can render PNG embeds and handle interactive slot inspection off-thread.
     */
    fun capture(player: Player, text: String): InteractiveCapture {
        val cfg = plugin.config.data.interactiveChat
        val matched = findMatches(cfg, text)
        if (matched.isEmpty()) return InteractiveCapture(player.name, emptyMap(), replacements = emptyMap())
        val uniqueTargets = matched.values.toSet()
        return player.onOwnThread {
            val descriptions = LinkedHashMap<Token, String>()
            val literalResolvers = LinkedHashMap<MatchTarget, (String) -> String>()
            var itemSnap: ItemSnapshot? = null
            var invSnap: InventorySnapshot? = null
            var enderSnap: ContainerSnapshot? = null
            var pingVal: Int? = null
            val playerName = player.name

            for (target in uniqueTargets) when (target) {
                is MatchTarget.Builtin -> {
                    val token = target.token
                    if (!player.hasPermission(token.permission)) continue
                    when (token) {
                        Token.ITEM -> {
                            val held = player.inventory.itemInMainHand.takeUnless { it.isEmpty }
                            if (held != null) {
                                val clean = NexoHook.sanitizeDiscordText(PLAIN.serialize(GlobalTranslator.render(itemComponent(held), Locale.US)))
                                val desc = if (clean == "[]" || clean.isBlank()) "[${held.type.key.key}]" else clean
                                descriptions[token] = desc
                                literalResolvers[target] = { desc }
                                itemSnap = ItemDetails.captureItem(held)
                            }
                        }
                        Token.INVENTORY -> {
                            val expanded = cfg.inventory.replacement.takeIf { it.isNotBlank() }?.let {
                                expandTemplateSafely(it) { token -> token.withPlaceholders(player) }
                            }
                            descriptions[token] = expanded?.let { plainReplacement(it, playerName, token.text, expandNexo = false) } ?: "[Inventory]"
                            literalResolvers[target] = { literal ->
                                expanded?.let { plainReplacement(it, playerName, literal, expandNexo = false) } ?: "[Inventory]"
                            }
                            val contents = player.inventory.storageContents
                            val storage = LinkedHashMap<Int, ItemSnapshot>()
                            val hotbar = LinkedHashMap<Int, ItemSnapshot>()
                            contents.drop(HOTBAR).forEachIndexed { idx, stack ->
                                if (stack != null && !stack.isEmpty) storage[idx] = ItemDetails.captureItem(stack)
                            }
                            contents.take(HOTBAR).forEachIndexed { idx, stack ->
                                if (stack != null && !stack.isEmpty) hotbar[idx] = ItemDetails.captureItem(stack)
                            }
                            val armor = LinkedHashMap<Int, ItemSnapshot>()
                            player.inventory.armorContents.reversed().forEachIndexed { idx, stack ->
                                if (stack != null && !stack.isEmpty) armor[idx] = ItemDetails.captureItem(stack)
                            }
                            invSnap = InventorySnapshot(
                                title = msg.inventoryTitle(playerName),
                                playerName = playerName,
                                storage = storage,
                                hotbar = hotbar,
                                armor = armor,
                                offhand = player.inventory.itemInOffHand.takeUnless { it.isEmpty }?.let { ItemDetails.captureItem(it) },
                                xpLevel = player.level,
                            )
                        }
                        Token.ENDER -> {
                            val expanded = cfg.enderChest.replacement.takeIf { it.isNotBlank() }?.let {
                                expandTemplateSafely(it) { token -> token.withPlaceholders(player) }
                            }
                            descriptions[token] = expanded?.let { plainReplacement(it, playerName, token.text, expandNexo = false) } ?: "[Ender Chest]"
                            literalResolvers[target] = { literal ->
                                expanded?.let { plainReplacement(it, playerName, literal, expandNexo = false) } ?: "[Ender Chest]"
                            }
                            val slots = LinkedHashMap<Int, ItemSnapshot>()
                            player.enderChest.contents.forEachIndexed { idx, stack ->
                                if (stack != null && !stack.isEmpty) slots[idx] = ItemDetails.captureItem(stack)
                            }
                            enderSnap = ContainerSnapshot(
                                title = NexoHook.expandTags(msg.enderTitle(playerName)).toComponent(),
                                rows = ((player.enderChest.size + 8) / 9).coerceIn(1, 6),
                                slots = slots,
                            )
                        }
                        Token.PING -> {
                            pingVal = player.ping
                            val desc = "[${player.ping}ms]"
                            descriptions[token] = desc
                            literalResolvers[target] = { desc }
                        }
                    }
                }
                is MatchTarget.Custom -> {
                    val entry = cfg.custom[target.key] ?: continue
                    if (!entry.isActive) continue
                    if (entry.permission.isNotBlank() && !player.hasPermission(entry.permission)) continue
                    val expanded = expandTemplateSafely(entry.replacement) { it.withPlaceholders(player) }
                    literalResolvers[target] = { literal -> plainReplacement(expanded, playerName, literal, expandNexo = false) }
                }
            }
            val replacements = LinkedHashMap<String, String>()
            for ([literal, target] in matched) {
                val resolver = literalResolvers[target] ?: continue
                replacements[literal] = resolver(literal)
            }
            InteractiveCapture(playerName, descriptions, itemSnap, invSnap, enderSnap, pingVal, replacements)
        } ?: InteractiveCapture(player.name, emptyMap(), replacements = emptyMap())
    }

    fun Component.expandTokens(expansion: Expansion): Component = expansion.applyTo(this)

    /** Opens snapshot [id] for [viewer]; false when it has expired or [viewer] cannot open it. */
    fun view(viewer: Player, id: String): Boolean {
        if (!viewer.isOnline || viewer.isDead) return false
        val snapshot = snapshots[id] ?: run {
            debug("Snapshot {0} requested by {1} is gone", id, viewer.name)
            return false
        }
        val now = System.currentTimeMillis()
        if (!canAccessSnapshot(snapshot.allowedViewers, snapshot.createdAt, viewer.uniqueId, now)) {
            if (now - snapshot.createdAt > SNAPSHOT_TTL_MS) snapshots.remove(id, snapshot)
            debug("Snapshot {0} denied or expired for {1}", id, viewer.name)
            return false
        }
        val holder = SnapshotHolder(viewer.uniqueId)
        holder.view = Bukkit.createInventory(holder, snapshot.size, snapshot.title)
        snapshot.slots.forEach { [slot, item] -> holder.view.setItem(slot, markSnapshotItem(item)) }
        openViewers.put(viewer.uniqueId, holder)?.view?.clear()
        if (viewer.openInventory(holder.view) == null) {
            openViewers.remove(viewer.uniqueId, holder)
            holder.view.clear()
            return false
        }
        return true
    }

    /** Clears and closes every open snapshot window (called on plugin disable/reload so items can never be looted). */
    fun closeAll() {
        resyncPending.clear()
        for (id in openViewers.keys.toList()) {
            val holder = openViewers.remove(id) ?: continue
            try { holder.view.clear() } catch (_: Exception) {}
            val player = Bukkit.getPlayer(id) ?: continue
            val closeOwned = {
                if (player.isOnline && player.openInventory.topInventory.getHolder(false) === holder) player.closeInventory()
                sweepSnapshotItems(player)
            }
            if (plugin.isEnabled) {
                try { player.scheduler.run(plugin, { closeOwned().run {} }, null) }
                catch (_: Exception) { try { closeOwned().run {} } catch (_: Exception) {} }
            } else {
                try { closeOwned().run {} } catch (_: Exception) {}
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onClick(event: InventoryClickEvent) {
        val holder = event.view.topInventory.getHolder(false) as? SnapshotHolder
        if (holder == null) {
            if (hasMarkedInClick(event)) {
                event.isCancelled = true
                (event.whoClicked as? Player)?.let { scheduleResync(it, sweep = true) }
            }
            return
        }
        event.isCancelled = true
        val player = event.whoClicked as? Player ?: return
        if (!player.isOnline || !player.isConnected || player.isDead || player.uniqueId != holder.viewerId || openViewers[player.uniqueId] !== holder) {
            scheduleResync(player, sweep = true)
            player.scheduler.run(plugin, {
                if (player.isOnline && player.openInventory.topInventory.getHolder(false) === holder) player.closeInventory()
            }, null)
            return
        }
        if (needsResync(event.click, player.gameMode == GameMode.CREATIVE)) scheduleResync(player, sweep = true)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onCreative(event: InventoryCreativeEvent) {
        val inSnapshot = event.view.topInventory.getHolder(false) is SnapshotHolder
        val marked = isSnapshotItem(event.cursor) || isSnapshotItem(event.currentItem)
        if (!inSnapshot && !marked) return
        event.isCancelled = true
        if (isSnapshotItem(event.cursor)) event.cursor = ItemStack.empty()
        (event.whoClicked as? Player)?.let { scheduleResync(it, sweep = true) }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onDrag(event: InventoryDragEvent) {
        val inSnapshot = event.view.topInventory.getHolder(false) is SnapshotHolder
        val marked = isSnapshotItem(event.oldCursor) || isSnapshotItem(event.cursor)
        if (!inSnapshot && !marked) return
        event.isCancelled = true
        (event.whoClicked as? Player)?.let { scheduleResync(it, sweep = true) }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onRecipeBook(event: PlayerRecipeBookClickEvent) {
        if (openViewers.containsKey(event.player.uniqueId)) {
            event.isCancelled = true
            scheduleResync(event.player, sweep = true)
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onSwapHands(event: PlayerSwapHandItemsEvent) {
        val marked = isSnapshotItem(event.mainHandItem) || isSnapshotItem(event.offHandItem)
        if (!marked && !openViewers.containsKey(event.player.uniqueId)) return
        event.isCancelled = true
        scheduleResync(event.player, sweep = marked)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onPrepareCraft(event: PrepareItemCraftEvent) {
        if (event.inventory.matrix.any(::isSnapshotItem)) event.inventory.result = null
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onCraft(event: CraftItemEvent) {
        if (!event.inventory.matrix.any(::isSnapshotItem)) return
        event.isCancelled = true
        (event.whoClicked as? Player)?.let { scheduleResync(it, sweep = true) }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onClickMonitor(event: InventoryClickEvent) {
        if (event.isCancelled || event.view.topInventory.getHolder(false) !is SnapshotHolder) return
        val player = event.whoClicked as? Player ?: return
        plugin.logger.warning("Another plugin un-cancelled a ${event.click} click in a XaliChat /xview inventory for ${player.name}; resyncing inventory.")
        if (isSnapshotItem(player.itemOnCursor)) player.setItemOnCursor(null)
        sweepSnapshotItems(player)
        scheduleResync(player, sweep = true)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onDragMonitor(event: InventoryDragEvent) {
        if (event.isCancelled || event.view.topInventory.getHolder(false) !is SnapshotHolder) return
        val player = event.whoClicked as? Player ?: return
        plugin.logger.warning("Another plugin un-cancelled an inventory drag in a XaliChat /xview inventory for ${player.name}; resyncing inventory.")
        scheduleResync(player, sweep = true)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onWorkstationClick(event: InventoryClickEvent) {
        val top = event.view.topInventory
        val isResultWorkstation = top is MerchantInventory || top is StonecutterInventory || top is CartographyInventory || top is LoomInventory
        if (isResultWorkstation && event.slotType == InventoryType.SlotType.RESULT) {
            if (top.contents.any(::isSnapshotItem)) {
                event.isCancelled = true
                (event.whoClicked as? Player)?.let { scheduleResync(it, sweep = true) }
            }
            return
        }
        if (top is BeaconInventory && (top.contents.any(::isSnapshotItem) || hasMarkedInClick(event))) {
            event.isCancelled = true
            (event.whoClicked as? Player)?.let { scheduleResync(it, sweep = true) }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onCrafterCraft(event: CrafterCraftEvent) {
        val crafter = event.block.getState(false) as? Crafter
        if (isSnapshotItem(event.result) || crafter?.inventory?.contents?.any(::isSnapshotItem) == true) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onFurnaceSmelt(event: FurnaceSmeltEvent) {
        if (isSnapshotItem(event.source)) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onFurnaceBurn(event: FurnaceBurnEvent) {
        if (isSnapshotItem(event.fuel)) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBrew(event: BrewEvent) {
        if (event.contents.contents.any(::isSnapshotItem)) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onDispense(event: BlockDispenseEvent) {
        if (isSnapshotItem(event.item)) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onConsume(event: PlayerItemConsumeEvent) {
        if (!isSnapshotItem(event.item)) return
        event.isCancelled = true
        scheduleResync(event.player, sweep = true)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onTakeLecternBook(event: PlayerTakeLecternBookEvent) {
        if (!openViewers.containsKey(event.player.uniqueId) && !isSnapshotItem(event.book)) return
        event.isCancelled = true
        scheduleResync(event.player, sweep = true)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onPrepareAnvil(event: PrepareAnvilEvent) {
        if (event.inventory.contents.any(::isSnapshotItem)) event.result = null
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onPrepareGrindstone(event: PrepareGrindstoneEvent) {
        if (event.inventory.contents.any(::isSnapshotItem)) event.result = null
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onPrepareSmithing(event: PrepareSmithingEvent) {
        if (event.inventory.contents.any(::isSnapshotItem)) event.result = null
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onSmith(event: SmithItemEvent) {
        if (!event.inventory.contents.any(::isSnapshotItem)) return
        event.isCancelled = true
        (event.whoClicked as? Player)?.let { scheduleResync(it, sweep = true) }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onPrepareEnchant(event: PrepareItemEnchantEvent) {
        if (isSnapshotItem(event.item)) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onEnchant(event: EnchantItemEvent) {
        if (!isSnapshotItem(event.item)) return
        event.isCancelled = true
        scheduleResync(event.enchanter, sweep = true)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onBlockPlace(event: BlockPlaceEvent) {
        if (!isSnapshotItem(event.itemInHand)) return
        event.isCancelled = true
        scheduleResync(event.player, sweep = true)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onInteract(event: PlayerInteractEvent) {
        if (!isSnapshotItem(event.item)) return
        event.isCancelled = true
        scheduleResync(event.player, sweep = true)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onInteractEntity(event: PlayerInteractEntityEvent) {
        val held = if (event.hand == EquipmentSlot.OFF_HAND) event.player.inventory.itemInOffHand else event.player.inventory.itemInMainHand
        if (!isSnapshotItem(held)) return
        event.isCancelled = true
        scheduleResync(event.player, sweep = true)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onArmorStand(event: PlayerArmorStandManipulateEvent) {
        if (!isSnapshotItem(event.playerItem) && !isSnapshotItem(event.armorStandItem)) return
        event.isCancelled = true
        scheduleResync(event.player, sweep = true)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onDrop(event: PlayerDropItemEvent) {
        if (!isSnapshotItem(event.itemDrop.itemStack)) return
        event.itemDrop.remove()
        scheduleResync(event.player, sweep = true)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onPickup(event: EntityPickupItemEvent) {
        if (!isSnapshotItem(event.item.itemStack)) return
        event.isCancelled = true
        event.item.remove()
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onHopperPickup(event: InventoryPickupItemEvent) {
        if (!isSnapshotItem(event.item.itemStack)) return
        event.isCancelled = true
        event.item.remove()
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onItemMerge(event: ItemMergeEvent) {
        if (isSnapshotItem(event.entity.itemStack) || isSnapshotItem(event.target.itemStack)) {
            event.isCancelled = true
            if (isSnapshotItem(event.entity.itemStack)) event.entity.remove()
            if (isSnapshotItem(event.target.itemStack)) event.target.remove()
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onInventoryMove(event: InventoryMoveItemEvent) {
        if (isSnapshotItem(event.item)) event.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onDeath(event: PlayerDeathEvent) {
        event.drops.removeIf(::isSnapshotItem)
        val player = event.entity
        sweepSnapshotItems(player)
        openViewers.remove(player.uniqueId)?.let { holder ->
            holder.view.clear()
            if (player.openInventory.topInventory.getHolder(false) === holder) player.closeInventory()
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onClose(event: InventoryCloseEvent) {
        val holder = event.inventory.getHolder(false) as? SnapshotHolder ?: return
        val player = event.player as? Player ?: return
        openViewers.remove(player.uniqueId, holder)
        holder.view.clear()
        scheduleResync(player, sweep = true)
    }

    @EventHandler
    fun onJoin(event: PlayerJoinEvent) {
        sweepSnapshotItems(event.player)
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        val id = event.player.uniqueId
        resyncPending.remove(id)
        openViewers.remove(id)?.view?.clear()
        sweepSnapshotItems(event.player)
    }

    private fun render(
        token: Token,
        player: Player,
        config: InteractiveChat,
        allowedViewers: Set<UUID>? = null,
    ): ((String) -> Component)? = when (token) {
        Token.ITEM -> player.inventory.itemInMainHand.takeUnless { it.isEmpty }?.let(::itemComponent)?.let { comp -> { comp } }
        Token.INVENTORY -> snapshotRenderer(
            token, player, msg.inventoryTitle(player.name), size = INVENTORY_VIEW_SIZE,
            // Armor (helmet first) and offhand on row 0, then 3 storage rows (rows 1..3), then hotbar (row 4) on a 5-row chest.
            slots = buildMap {
                player.inventory.armorContents.reversed().forEachIndexed { slot, item -> put(slot, item) }
                put(OFFHAND_SLOT, player.inventory.itemInOffHand)
                val contents = player.inventory.storageContents
                contents.drop(HOTBAR).forEachIndexed { slot, item -> put(STORAGE_ROW + slot, item) }
                contents.take(HOTBAR).forEachIndexed { slot, item -> put(HOTBAR_ROW + slot, item) }
            },
            replacementTemplate = config.inventory.replacement, allowedViewers = allowedViewers,
        )
        Token.ENDER -> snapshotRenderer(
            token, player, msg.enderTitle(player.name), size = 27,
            slots = player.enderChest.contents.withIndex().associate { [slot, item] -> slot to item },
            replacementTemplate = config.enderChest.replacement, allowedViewers = allowedViewers,
        )
        Token.PING -> Component.text("[${player.ping}ms]", NamedTextColor.GREEN).let { comp -> { comp } }
    }

    private fun itemComponent(item: ItemStack): Component = Component.text("[")
        .append(item.effectiveName())
        .append(Component.text(if (item.amount > 1) " x${item.amount}" else ""))
        .append(Component.text("]"))
        .hoverEvent(item)

    private fun snapshotRenderer(
        token: Token,
        player: Player,
        title: String,
        size: Int,
        slots: Map<Int, ItemStack?>,
        replacementTemplate: String,
        allowedViewers: Set<UUID>? = null,
    ): (String) -> Component {
        val id = Uuid.random().toHexString().take(ID_LENGTH)
        snapshots[id] = Snapshot(
            NexoHook.expandTags(title).toComponent(),
            size,
            slots.mapNotNull { [slot, item] -> item?.takeUnless { it.isEmpty }?.let { slot to it.clone() } }.toMap(),
            owner = player.uniqueId,
            allowedViewers = allowedViewers,
        )
        debug("Stored snapshot {0} ({1}) for {2}, {3} of {4} snapshots kept", id, token, player.name, snapshots.size, MAX_SNAPSHOTS)
        val hover = NexoHook.expandTags(msg.hover(player.name)).toComponent()
        val click = ClickEvent.runCommand("/xview $id")
        val expandedTemplate = if (replacementTemplate.isNotBlank()) expandTemplateSafely(replacementTemplate) { it.withPlaceholders(player) } else ""
        val playerName = player.name
        return { matched -> renderSnapshotComponent(expandedTemplate, playerName, matched, hover, click, expandNexo = false) }
    }

    /** Runs [block] on the thread that owns [this] (the region thread on Folia), waiting briefly for the result. */
    private fun <T> Player.onOwnThread(block: () -> T): T? {
        if (plugin.server.isOwnedByCurrentRegion(this)) return block()
        val result = CompletableFuture<T?>()
        scheduler.run(plugin, { result.complete(block()) }, { result.complete(null) })
        return runCatching { result.get(TIMEOUT_SECONDS, TimeUnit.SECONDS) }
            .onFailure { debug("Timed out reading {0}'s state on their own thread: {1}", name, it) }
            .getOrNull()
    }

    private val msg get() = plugin.messageConfig.data.commands.interactive

    companion object {
        val SNAPSHOT_ITEM_MARK = NamespacedKey("xalichat", "snapshot_item")
        private val FILLER = SafeFiller(Locale.ROOT)

        /**
         * Finds every configured active placeholder occurring in [text], mapped to its [MatchTarget],
         * using a single longest-first scan so overlapping literals resolve deterministically.
         */
        internal fun findMatches(config: InteractiveChat, text: String): Map<String, MatchTarget> {
            val pattern = config.combinedPattern ?: return emptyMap()
            val matcher = pattern.matcher(text)
            if (!matcher.find()) return emptyMap()
            val matched = LinkedHashMap<String, MatchTarget>()
            do {
                val literal = matcher.group()
                val target = config.placeholderMap[literal] ?: continue
                matched[literal] = target
            } while (matcher.find())
            return matched
        }

        private val VAULT_TOKEN = Regex("""\{vault_(?:prefix|suffix|group)}""")
        private val PAPI_TOKEN = Regex("""%[^%\s]+%""")

        /**
         * Expands Nexo `<glyph:...>` / `<shift:...>` tags on the admin-authored [template] BEFORE expanding
         * `{vault_...}` / PlaceholderAPI `%...%` placeholders, and escapes every tag opening in substituted
         * placeholder values via [escapeTagOpenings] so PAPI/Vault output cannot inject click/Nexo tags while
         * preserving legacy color codes for Vault prefixes.
         */
        internal fun expandTemplateSafely(
            template: String,
            resolvePlaceholder: (String) -> String,
        ): String {
            if (template.isBlank()) return template
            val withNexo = NexoHook.expandTags(template)
            val escapedVault = VAULT_TOKEN.replace(withNexo) { match ->
                val raw = match.value
                val resolved = resolvePlaceholder(raw)
                if (resolved == raw) raw else resolved.escapeTagOpenings()
            }
            return PAPI_TOKEN.replace(escapedVault) { match ->
                val raw = match.value
                val resolved = resolvePlaceholder(raw)
                if (resolved == raw) raw else resolved.escapeTagOpenings()
            }
        }

        /**
         * Renders an admin-configured `replacement` template (after any PlaceholderAPI expansion) into a [Component],
         * optionally expanding Nexo `<glyph:...>` / `<shift:...>` tags on the admin template before substituting `{player}` and
         * `{placeholder}` via [SafeFiller] so player names or literals cannot inject tags.
         */
        internal fun renderReplacement(
            template: String,
            playerName: String,
            matchedPlaceholder: String,
            expandNexo: Boolean = true,
        ): Component =
            FILLER.fill(if (expandNexo) NexoHook.expandTags(template) else template, "player" to playerName, "placeholder" to matchedPlaceholder).toComponent()

        /** Plain-text rendering of [renderReplacement], used for Discord stand-ins (with PUA glyphs stripped). */
        internal fun plainReplacement(
            template: String,
            playerName: String,
            matchedPlaceholder: String,
            expandNexo: Boolean = true,
        ): String =
            NexoHook.sanitizeDiscordText(PLAIN.serialize(renderReplacement(template, playerName, matchedPlaceholder, expandNexo)))

        /**
         * Builds the clickable/hoverable snapshot component using [expandedTemplate] when non-blank, or falling back
         * to [matchedPlaceholder] styled in underlined aqua.
         */
        internal fun renderSnapshotComponent(
            expandedTemplate: String,
            playerName: String,
            matchedPlaceholder: String,
            hover: Component,
            click: ClickEvent<*>,
            expandNexo: Boolean = true,
        ): Component {
            val base = if (expandedTemplate.isNotBlank()) {
                renderReplacement(expandedTemplate, playerName, matchedPlaceholder, expandNexo)
            } else {
                Component.text(matchedPlaceholder, NamedTextColor.AQUA, TextDecoration.UNDERLINED)
            }
            return base.hoverEvent(hover).clickEvent(click)
        }

        internal val RESYNC_CLICKS: Set<ClickType> = setOf(
            ClickType.NUMBER_KEY,
            ClickType.SWAP_OFFHAND,
            ClickType.DROP,
            ClickType.CONTROL_DROP,
            ClickType.DOUBLE_CLICK,
            ClickType.CREATIVE,
            ClickType.MIDDLE,
            ClickType.UNKNOWN,
        )

        internal fun needsResync(click: ClickType, creative: Boolean): Boolean = creative || click in RESYNC_CLICKS

        /** Clones [stack] and stamps the snapshot-only PDC marker so any escaped copy is recognized and swept. */
        fun markSnapshotItem(stack: ItemStack): ItemStack {
            val copy = stack.clone()
            if (!copy.isEmpty) copy.editMeta { it.persistentDataContainer.set(SNAPSHOT_ITEM_MARK, PersistentDataType.BYTE, 1) }
            return copy
        }

        /** Whether [stack] (or any nested bundle/container item inside it) carries the snapshot marker. */
        fun isSnapshotItem(stack: ItemStack?): Boolean = containsSnapshotMark(stack, depth = 0)

        private fun containsSnapshotMark(stack: ItemStack?, depth: Int): Boolean {
            if (stack == null || stack.isEmpty || depth > 4) return false
            // Zero-copy PDC view on Paper: avoids cloning ItemMeta on every click/move/craft/pickup event.
            if (stack.persistentDataContainer.has(SNAPSHOT_ITEM_MARK, PersistentDataType.BYTE)) return true
            if (stack.getData(DataComponentTypes.BUNDLE_CONTENTS)?.contents()?.any { containsSnapshotMark(it, depth + 1) } == true) return true
            if (stack.getData(DataComponentTypes.CONTAINER)?.contents()?.any { containsSnapshotMark(it, depth + 1) } == true) return true
            return false
        }

        /** Whether any stack touched by [event] carries the snapshot marker. */
        fun hasMarkedInClick(event: InventoryClickEvent): Boolean {
            if (isSnapshotItem(event.currentItem) || isSnapshotItem(event.cursor)) return true
            val player = event.whoClicked as? Player ?: return false
            val hotbar = event.hotbarButton
            if (hotbar in 0..8 && isSnapshotItem(player.inventory.getItem(hotbar))) return true
            if (event.click == ClickType.SWAP_OFFHAND && isSnapshotItem(player.inventory.itemInOffHand)) return true
            return false
        }

        /** Removes any leaked snapshot items from [player]'s inventory, ender chest, and cursor. */
        fun sweepSnapshotItems(player: Player): Int {
            var removed = 0
            for (inventory in listOf(player.inventory, player.enderChest)) {
                for (slot in 0 until inventory.size) {
                    if (isSnapshotItem(inventory.getItem(slot))) {
                        inventory.setItem(slot, null)
                        removed++
                    }
                }
            }
            if (isSnapshotItem(player.itemOnCursor)) {
                player.setItemOnCursor(null)
                removed++
            }
            return removed
        }

        internal fun canAccessSnapshot(allowedViewers: Set<UUID>?, createdAt: Long, viewerId: UUID, now: Long): Boolean =
            (now - createdAt) in 0L..SNAPSHOT_TTL_MS && (allowedViewers == null || viewerId in allowedViewers)

        const val MAX_SNAPSHOTS = 200
        const val ID_LENGTH = 16
        const val SNAPSHOT_TTL_MS = 15 * 60 * 1000L
        const val TIMEOUT_SECONDS = 2L
        const val HOTBAR = 9
        const val OFFHAND_SLOT = 5
        const val STORAGE_ROW = 9
        const val HOTBAR_ROW = 36
        const val INVENTORY_VIEW_SIZE = 45
    }
}
