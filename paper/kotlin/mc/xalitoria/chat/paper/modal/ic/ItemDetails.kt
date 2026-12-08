package mc.xalitoria.chat.paper.modal.ic

import io.papermc.paper.datacomponent.DataComponentTypes
import mc.xalitoria.chat.paper.data.config.MainConfig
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
        val cmd = stack.getData(DataComponentTypes.CUSTOM_MODEL_DATA)?.floats()?.firstOrNull()?.toDouble()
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

        // Dye or potion tint color for item icon rendering.
        val tint = stack.getData(DataComponentTypes.DYED_COLOR)?.color()?.let { Color(it.red, it.green, it.blue) }
            ?: potion?.computeEffectiveColor()?.let { Color(it.red, it.green, it.blue) }

        val enchanted = (stack.getData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE) == true) ||
            enchants.isNotEmpty() || storedEnchants.isNotEmpty()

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
        )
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
