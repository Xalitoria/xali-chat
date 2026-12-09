package mc.xalitoria.chat.paper.modal.ic

import io.papermc.paper.datacomponent.DataComponentTypes
import mc.xalitoria.chat.paper.data.config.MainConfig
import mc.xalitoria.chat.paper.external.NexoHook
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.inventory.ItemStack
import java.awt.Color

/**
 * Immutable snapshots of items, containers, books, inventories, and ender chests captured on the player's owning
 * region thread so Discord rendering and interactive callbacks never touch live Bukkit state off-thread.
 */
object ItemDetails {
    /** Full 1.21.4+ `minecraft:custom_model_data` component arrays. */
    data class CustomModelDataSnapshot(
        val floats: List<Double> = [],
        val flags: List<Boolean> = [],
        val strings: List<String> = [],
        val colors: List<Color> = [],
    ) {
        val isEmpty: Boolean get() = floats.isEmpty() && flags.isEmpty() && strings.isEmpty() && colors.isEmpty()
    }

    /** Immutable display and metadata snapshot of one [org.bukkit.inventory.ItemStack]. */
    data class ItemSnapshot(
        val materialKey: String,
        val itemModelKey: String,
        val customModelData: Double?,
        val amount: Int,
        val displayName: Component,
        val tooltipLines: List<Component>,
        val hideTooltip: Boolean,
        val accentColor: Color,
        val tintColor: Color?,
        val enchanted: Boolean,
        val damage: Int,
        val maxDamage: Int,
        val container: ContainerSnapshot? = null,
        val book: BookSnapshot? = null,
        val customModelDataFull: CustomModelDataSnapshot =
            if (customModelData != null) CustomModelDataSnapshot(floats = [customModelData]) else CustomModelDataSnapshot(),
        val dyedColor: Color? = tintColor,
        val potionColor: Color? = null,
        val fireworkColor: Color? = null,
        val trimMaterial: String? = null,
        val maxStackSize: Int = 64,
        val tooltipStyle: String? = null,
        val componentKeys: Set<String> = emptySet(),
        val nexoItemId: String? = null,
    )

    /** Immutable snapshot of a nested container (shulker box or bundle) stored inside an item. */
    data class ContainerSnapshot(
        val title: Component,
        val rows: Int,
        val slots: Map<Int, ItemSnapshot>,
    )

    /** Immutable snapshot of a written or writable book's title, author, and pages. */
    data class BookSnapshot(
        val title: String?,
        val author: String?,
        val pages: List<Component>,
    )

    /** Immutable snapshot of a player's storage, hotbar, armor, offhand, and XP level. */
    data class InventorySnapshot(
        val title: String,
        val playerName: String,
        val storage: Map<Int, ItemSnapshot>, // 0..26 (3 rows)
        val hotbar: Map<Int, ItemSnapshot>,  // 0..8
        val armor: Map<Int, ItemSnapshot>,   // 0=helmet, 1=chestplate, 2=leggings, 3=boots
        val offhand: ItemSnapshot?,
        val xpLevel: Int,
    ) {
        /** Flat slot map matching Minecraft's logical order for the Discord slot-picker dropdown. */
        fun allSlots(): LinkedHashMap<Int, ItemSnapshot> {
            val result = LinkedHashMap<Int, ItemSnapshot>()
            armor.toSortedMap().forEach { [i, item] -> result[i] = item }
            if (offhand != null) result[4] = offhand
            hotbar.toSortedMap().forEach { [i, item] -> result[9 + i] = item }
            storage.toSortedMap().forEach { [i, item] -> result[18 + i] = item }
            return result
        }
    }

    /** Snapshots captured from one chat message for DiscordSRV embed rendering. */
    data class InteractiveCapture(
        val playerName: String,
        val descriptions: Map<Interactives.Token, String>,
        val item: ItemSnapshot? = null,
        val inventory: InventorySnapshot? = null,
        val ender: ContainerSnapshot? = null,
        val ping: Int? = null,
        val replacements: Map<String, String> = descriptions.entries.associate { [token, desc] -> token.text to desc },
    ) {
        val hasVisuals: Boolean get() = item != null || inventory != null || ender != null

        /** Replaces every matched interactive placeholder in [text] with its plain-text stand-in in a single pass. */
        fun replacePlaceholders(text: String): String {
            if (replacements.isEmpty()) return text
            val pattern = MainConfig.InteractiveChat.buildCombinedPattern(replacements.keys)
            return pattern.toRegex().replace(text) { match -> replacements[match.value] ?: match.value }
        }
    }

    /** Captures a full [ItemSnapshot] from a live Paper [ItemStack] (must be called on the owning region thread). */
    fun captureItem(stack: ItemStack, includeNested: Boolean = true): ItemSnapshot {
        val materialKey = stack.type.key.asString()
        val itemModelKey = stack.getData(DataComponentTypes.ITEM_MODEL)?.asString() ?: materialKey
        val rawCmd = stack.getData(DataComponentTypes.CUSTOM_MODEL_DATA)
        val cmdFull = if (rawCmd != null) {
            CustomModelDataSnapshot(
                floats = rawCmd.floats().map { it.toDouble() },
                flags = rawCmd.flags().toList(),
                strings = rawCmd.strings().toList(),
                colors = rawCmd.colors().map { Color(it.red, it.green, it.blue) },
            )
        } else {
            CustomModelDataSnapshot()
        }
        val cmd = cmdFull.floats.firstOrNull()
        val rarity = stack.getData(DataComponentTypes.RARITY)
        val rarityColor = rarity?.color()?.let { Color(it.value()) } ?: Color.WHITE

        val customName = stack.getData(DataComponentTypes.CUSTOM_NAME)
        val baseName = customName ?: stack.effectiveName()
        val displayName = if (customName != null) {
            baseName.colorIfAbsent(rarity?.color() ?: NamedTextColor.WHITE)
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.TRUE)
        } else {
            baseName.colorIfAbsent(rarity?.color() ?: NamedTextColor.WHITE)
        }
        val accentColor = firstColorOf(displayName) ?: rarityColor

        val tooltipDisplay = stack.getData(DataComponentTypes.TOOLTIP_DISPLAY)
        val hideTooltip = tooltipDisplay?.hideTooltip() == true
        val hiddenComponents = tooltipDisplay?.hiddenComponents().orEmpty()
        val tooltipStyle = stack.getData(DataComponentTypes.TOOLTIP_STYLE)?.asString()

        val lines = mutableListOf<Component>()
        lines.add(displayName)

        // Enchantments & stored enchantments (enchanted books).
        val enchants = stack.getData(DataComponentTypes.ENCHANTMENTS)?.enchantments().orEmpty()
        val storedEnchants = stack.getData(DataComponentTypes.STORED_ENCHANTMENTS)?.enchantments().orEmpty()
        if (DataComponentTypes.ENCHANTMENTS !in hiddenComponents) {
            enchants.forEach { [ench, level] -> lines.add(ench.displayName(level)) }
        }
        if (DataComponentTypes.STORED_ENCHANTMENTS !in hiddenComponents) {
            storedEnchants.forEach { [ench, level] -> lines.add(ench.displayName(level)) }
        }

        // Armor trim.
        val trim = stack.getData(DataComponentTypes.TRIM)?.armorTrim()
        val trimMaterial = trim?.material?.key?.key
        if (trim != null && DataComponentTypes.TRIM !in hiddenComponents) {
            lines.add(Component.translatable("item.minecraft.smithing_template.upgrade", NamedTextColor.GRAY))
            lines.add(Component.text(" ").append(trim.pattern.description()))
            lines.add(Component.text(" ").append(trim.material.description()))
        }

        // Potion effects.
        val potion = stack.getData(DataComponentTypes.POTION_CONTENTS)
        if (potion != null && DataComponentTypes.POTION_CONTENTS !in hiddenComponents) {
            for (effect in potion.allEffects()) {
                val secs = effect.duration / 20
                val time = if (effect.duration < 0) "∞" else "%d:%02d".format(secs / 60, secs % 60)
                val amp = if (effect.amplifier > 0) " ${roman(effect.amplifier + 1)}" else ""
                val effectName = Component.translatable(effect.type.translationKey())
                val color = if (effect.type.effectCategory.name == "HARMFUL") NamedTextColor.RED else NamedTextColor.BLUE
                lines.add(effectName.append(Component.text("$amp ($time)")).color(color))
            }
        }

        // Written book author line.
        val written = stack.getData(DataComponentTypes.WRITTEN_BOOK_CONTENT)
        if (written != null && written.author().isNotBlank()) {
            lines.add(Component.translatable("book.byAuthor", NamedTextColor.GRAY, Component.text(written.author())))
        }

        // Lore lines.
        val lore = stack.getData(DataComponentTypes.LORE)?.lines().orEmpty()
        if (DataComponentTypes.LORE !in hiddenComponents) {
            for (line in lore) {
                lines.add(line.colorIfAbsent(NamedTextColor.DARK_PURPLE))
            }
        }

        // Unbreakable & durability.
        val unbreakable = stack.hasData(DataComponentTypes.UNBREAKABLE)
        if (unbreakable && DataComponentTypes.UNBREAKABLE !in hiddenComponents) {
            lines.add(Component.translatable("item.unbreakable", NamedTextColor.BLUE))
        }
        val maxDamage = stack.getData(DataComponentTypes.MAX_DAMAGE) ?: 0
        val damage = stack.getData(DataComponentTypes.DAMAGE) ?: 0
        if (!unbreakable && maxDamage > 0 && damage > 0) {
            val remaining = (maxDamage - damage).coerceAtLeast(0)
            lines.add(Component.text("Durability: $remaining / $maxDamage", NamedTextColor.GRAY))
        }

        // Dye, potion, and firework tint colors for item icon rendering.
        val dyedColor = stack.getData(DataComponentTypes.DYED_COLOR)?.color()?.let { Color(it.red, it.green, it.blue) }
        val potionColor = potion?.computeEffectiveColor()?.let { Color(it.red, it.green, it.blue) }
        val fireworkColor = averageFireworkColor(stack)
        val tint = dyedColor ?: potionColor ?: fireworkColor

        val enchanted = (stack.getData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE) == true) ||
            enchants.isNotEmpty() || storedEnchants.isNotEmpty()

        val maxStackSize = stack.getData(DataComponentTypes.MAX_STACK_SIZE) ?: stack.maxStackSize.coerceAtLeast(1)
        val componentKeys = runCatching { stack.dataTypes.mapTo(HashSet()) { it.key().asString() } }.getOrDefault(emptySet())
        val nexoId = NexoHook.itemId(stack)

        // Container contents (shulker boxes, chests, bundles) — one level deep to avoid recursion loops.
        val container = if (includeNested) captureContainer(stack, displayName) else null
        val book = captureBook(stack)

        return ItemSnapshot(
            materialKey = materialKey,
            itemModelKey = itemModelKey,
            customModelData = cmd,
            amount = stack.amount,
            displayName = displayName,
            tooltipLines = lines,
            hideTooltip = hideTooltip,
            accentColor = accentColor,
            tintColor = tint,
            enchanted = enchanted,
            damage = damage,
            maxDamage = maxDamage,
            container = container,
            book = book,
            customModelDataFull = cmdFull,
            dyedColor = dyedColor,
            potionColor = potionColor,
            fireworkColor = fireworkColor,
            trimMaterial = trimMaterial,
            maxStackSize = maxStackSize,
            tooltipStyle = tooltipStyle,
            componentKeys = componentKeys,
            nexoItemId = nexoId,
        )
    }

    private fun averageFireworkColor(stack: ItemStack): Color? {
        val colors = stack.getData(DataComponentTypes.FIREWORK_EXPLOSION)?.colors
            ?: stack.getData(DataComponentTypes.FIREWORKS)?.effects()?.firstOrNull()?.colors
            ?: return null
        if (colors.isEmpty()) return null
        val r = colors.sumOf { it.red } / colors.size
        val g = colors.sumOf { it.green } / colors.size
        val b = colors.sumOf { it.blue } / colors.size
        return Color(r, g, b)
    }

    private fun captureContainer(stack: ItemStack, title: Component): ContainerSnapshot? {
        val containerItems = stack.getData(DataComponentTypes.CONTAINER)?.contents()
        if (!containerItems.isNullOrEmpty()) {
            val slots = LinkedHashMap<Int, ItemSnapshot>()
            containerItems.forEachIndexed { index, item ->
                if (!item.isEmpty) slots[index] = captureItem(item, includeNested = false)
            }
            if (slots.isNotEmpty()) {
                val rows = ((containerItems.size + 8) / 9).coerceIn(1, 6)
                return ContainerSnapshot(title, rows, slots)
            }
        }
        val bundleItems = stack.getData(DataComponentTypes.BUNDLE_CONTENTS)?.contents()
        if (!bundleItems.isNullOrEmpty()) {
            val slots = LinkedHashMap<Int, ItemSnapshot>()
            bundleItems.forEachIndexed { index, item ->
                if (!item.isEmpty) slots[index] = captureItem(item, includeNested = false)
            }
            if (slots.isNotEmpty()) {
                val rows = ((slots.size + 8) / 9).coerceIn(1, 6)
                return ContainerSnapshot(title, rows, slots)
            }
        }
        return null
    }

    private fun captureBook(stack: ItemStack): BookSnapshot? {
        val written = stack.getData(DataComponentTypes.WRITTEN_BOOK_CONTENT)
        if (written != null) {
            val pages = written.pages().map { it.raw() }
            if (pages.isNotEmpty()) return BookSnapshot(written.title().raw(), written.author(), pages)
        }
        val writable = stack.getData(DataComponentTypes.WRITABLE_BOOK_CONTENT)
        if (writable != null) {
            val pages = writable.pages().map { Component.text(it.raw()) }
            if (pages.isNotEmpty()) return BookSnapshot(null, null, pages)
        }
        return null
    }

    private fun firstColorOf(component: Component): Color? {
        component.color()?.let { return Color(it.value()) }
        for (child in component.children()) {
            firstColorOf(child)?.let { return it }
        }
        return null
    }

    private fun roman(value: Int): String = when (value) {
        1 -> "I"
        2 -> "II"
        3 -> "III"
        4 -> "IV"
        5 -> "V"
        6 -> "VI"
        7 -> "VII"
        8 -> "VIII"
        9 -> "IX"
        10 -> "X"
        else -> value.toString()
    }
}
