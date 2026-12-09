import mc.xalitoria.chat.paper.external.NexoHook
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.BookSnapshot
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.ContainerSnapshot
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.CustomModelDataSnapshot
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.InventorySnapshot
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.ItemSnapshot
import mc.xalitoria.chat.paper.modal.ic.ItemModelRenderer
import mc.xalitoria.chat.paper.modal.ic.MinecraftAssets
import mc.xalitoria.chat.paper.modal.ic.MinecraftFont
import mc.xalitoria.chat.paper.modal.ic.MinecraftImages
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.ShadowColor
import net.kyori.adventure.text.format.TextDecoration
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import kotlin.io.path.isRegularFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue

class InteractiveRenderTest {
    @Test
    fun syntheticPackResolvesModelsTranslationsAndRendersAllPngs() {
        val pack = Files.createTempFile("xalichat-test-pack", ".zip")
        try {
            writeSyntheticPack(pack)
            MinecraftAssets().use { assets ->
                assets.loadArchives([pack])
                assertTrue(assets.ready)

                // Translations with positional & sequential placeholders
                assertEquals("Diamond Sword", assets.translate("item.minecraft.diamond_sword"))
                assertEquals("Sharpness V", assets.translate("enchantment.minecraft.sharpness", ["V"]))
                assertEquals("Hello Steve!", assets.translate("greeting.test", ["Steve"]))

                // 2D layered item resolution + range_dispatch custom_model_data override
                val normalSword = assets.resolveItemModel("minecraft:diamond_sword")
                assertNotNull(normalSword)
                assertTrue(normalSword is MinecraftAssets.ResolvedModel.Flat)
                assertEquals(["minecraft:item/diamond_sword"], normalSword.layers)

                val customSword = assets.resolveItemModel("minecraft:diamond_sword", customModelData = 100.0)
                assertNotNull(customSword)
                assertTrue(customSword is MinecraftAssets.ResolvedModel.Flat)
                assertEquals(["minecraft:item/ruby_sword"], customSword.layers)

                // 3D cube block resolution (cube_bottom_top parent chain)
                val grass = assets.resolveItemModel("minecraft:grass_block")
                assertNotNull(grass)
                assertTrue(grass is MinecraftAssets.ResolvedModel.Cube)
                assertEquals("minecraft:block/grass_top", grass.top)
                assertEquals("minecraft:block/grass_side", grass.left)
                assertEquals("minecraft:block/grass_side", grass.right)

                val images = MinecraftImages(assets)
                val sword = ItemSnapshot(
                    materialKey = "minecraft:diamond_sword",
                    itemModelKey = "minecraft:diamond_sword",
                    customModelData = null,
                    amount = 1,
                    displayName = Component.text("Excalibur", NamedTextColor.AQUA).decorate(TextDecoration.ITALIC),
                    tooltipLines = [
                        Component.text("Excalibur", NamedTextColor.AQUA).decorate(TextDecoration.ITALIC),
                        Component.text("Sharpness V", NamedTextColor.GRAY),
                        Component.text("Unbreaking III", NamedTextColor.GRAY),
                        Component.text("Forged in fire", NamedTextColor.DARK_PURPLE),
                    ],
                    hideTooltip = false,
                    accentColor = Color(0x55FFFF),
                    tintColor = null,
                    enchanted = true,
                    damage = 400,
                    maxDamage = 1561,
                )
                val block = ItemSnapshot(
                    materialKey = "minecraft:grass_block",
                    itemModelKey = "minecraft:grass_block",
                    customModelData = null,
                    amount = 64,
                    displayName = Component.translatable("block.minecraft.grass_block"),
                    tooltipLines = [Component.translatable("block.minecraft.grass_block")],
                    hideTooltip = false,
                    accentColor = Color.WHITE,
                    tintColor = null,
                    enchanted = false,
                    damage = 0,
                    maxDamage = 0,
                )

                val iconPng = images.renderItemIcon(sword, size = 48)
                val iconImg = ImageIO.read(ByteArrayInputStream(iconPng))
                assertEquals(48, iconImg.width)
                assertEquals(48, iconImg.height)
                assertTrue(hasVisiblePixels(iconImg), "2D item icon should contain non-transparent pixels")

                val blockPng = images.renderItemIcon(block, size = 48)
                val blockImg = ImageIO.read(ByteArrayInputStream(blockPng))
                assertEquals(48, blockImg.width)
                assertEquals(48, blockImg.height)
                assertTrue(hasVisiblePixels(blockImg), "3D block cube should contain non-transparent pixels")

                val shulker = ContainerSnapshot(
                    title = Component.text("Purple Shulker Box"),
                    rows = 3,
                    slots = mapOf(0 to sword, 13 to block),
                )
                val tooltipImg = ImageIO.read(ByteArrayInputStream(images.renderTooltip(sword.tooltipLines, container = shulker)))
                assertTrue(tooltipImg.width > 100 && tooltipImg.height > 100)

                val inv = InventorySnapshot(
                    title = "Steve's Inventory",
                    playerName = "Steve",
                    storage = mapOf(0 to block, 26 to sword),
                    hotbar = mapOf(0 to sword, 8 to block),
                    armor = mapOf(0 to sword),
                    offhand = block,
                    xpLevel = 42,
                )
                val invImg = ImageIO.read(ByteArrayInputStream(images.renderPlayerInventoryGui(inv)))
                assertEquals(352, invImg.width)
                assertTrue(invImg.height > 200)

                val enderImg = ImageIO.read(ByteArrayInputStream(images.renderContainerGui(shulker)))
                assertEquals(352, enderImg.width)
                assertTrue(enderImg.height > 120)

                val book = BookSnapshot(
                    title = "Server Guide",
                    author = "Steve",
                    pages = [
                        Component.text("Welcome to the server! This page tests word wrapping across multiple lines in the rendered Minecraft book image."),
                        Component.text("Second page with ", NamedTextColor.DARK_BLUE)
                            .append(Component.text("styled text", NamedTextColor.DARK_RED, TextDecoration.BOLD)),
                    ],
                )
                val bookImg = ImageIO.read(ByteArrayInputStream(images.renderBookPage(book, 0)))
                assertTrue(bookImg.width >= 200 && bookImg.height >= 300)
            }
        } finally {
            Files.deleteIfExists(pack)
        }
    }

    @Test
    fun rendersHeadlessWithoutFontconfigOrAssets() {
        val prevAvailable = MinecraftFont.awtFontsAvailable
        try {
            MinecraftFont.awtFontsAvailable = true
            var drawStringAttempts = 0
            val font = MinecraftFont(
                defaultGlyphs = emptyMap(),
                awtStringDrawer = { _, _, _, _ ->
                    drawStringAttempts++
                    throw RuntimeException("Fontconfig head is null, check your fonts or fonts configuration")
                },
            )

            // Printable ASCII and built-in Minecraft lore symbols must never touch AWT / fontconfig.
            val asciiImg = BufferedImage(400, 64, BufferedImage.TYPE_INT_ARGB)
            val ag = asciiImg.createGraphics()
            font.draw(ag, Component.text("Diamond Hoe * ⁎ ✦ ❖ • ∞ ★ →", NamedTextColor.AQUA), 4, 4, scale = 2)
            ag.dispose()
            assertEquals(0, drawStringAttempts, "ASCII and built-in symbols should render purely as bitmaps")
            assertTrue(hasVisiblePixels(asciiImg), "Built-in bitmap font should draw visible pixels")

            // Zero-width formatting characters must not advance or trigger AWT.
            assertEquals(0, font.measure(Component.text("\u200B\u200C\u200D\uFEFF\uFE0F"), scale = 2))
            assertEquals(0, drawStringAttempts)

            // Unmapped Unicode code points hit the AWT fallback once, latch the fontconfig failure, and draw tofu boxes.
            val unicodeImg = BufferedImage(200, 32, BufferedImage.TYPE_INT_ARGB)
            val ug = unicodeImg.createGraphics()
            font.draw(ug, Component.text("ʀᴜʙʏ 日本語", NamedTextColor.LIGHT_PURPLE), 4, 4, scale = 2)
            ug.dispose()
            assertEquals(1, drawStringAttempts, "Fontconfig failure should be latched on the first failed AWT draw")
            assertTrue(!MinecraftFont.awtFontsAvailable, "awtFontsAvailable should latch false after fontconfig failure")
            assertTrue(hasVisiblePixels(unicodeImg), "Missing-glyph tofu fallback should draw visible pixels")

            // Full tooltip rendering with empty assets and AWT disabled must succeed cleanly.
            MinecraftAssets().use { emptyAssets ->
                val images = MinecraftImages(emptyAssets)
                val tipPng = images.renderTooltip(
                    [
                        Component.text("Diamond Hoe", NamedTextColor.AQUA),
                        Component.text("Efficiency IV", NamedTextColor.GRAY),
                        Component.text("Replanter I", NamedTextColor.GREEN),
                        Component.text("⁎ Replants crops when you break them.", NamedTextColor.GRAY),
                        Component.text("ʀᴜʙʏ Special • ∞", NamedTextColor.YELLOW),
                    ]
                )
                val tipImg = ImageIO.read(ByteArrayInputStream(tipPng))
                assertTrue(tipImg.width > 100 && tipImg.height > 80)
                assertTrue(hasVisiblePixels(tipImg))
            }
        } finally {
            MinecraftFont.awtFontsAvailable = prevAvailable
        }
    }

    @Test
    fun loadsFontProvidersAcrossOverlayAndVanillaPacks() {
        val vanilla = Files.createTempFile("xalichat-vanilla-fonts", ".zip")
        val overlay = Files.createTempFile("xalichat-overlay-fonts", ".zip")
        val prevAvailable = MinecraftFont.awtFontsAvailable
        try {
            MinecraftFont.awtFontsAvailable = false
            writeFontPack(
                vanilla,
                fonts = mapOf(
                    "assets/minecraft/font/default.json" to """
                        {
                          "providers": [
                            { "type": "reference", "id": "minecraft:include/space" },
                            { "type": "reference", "id": "minecraft:include/default", "filter": { "uniform": false } }
                          ]
                        }
                    """.trimIndent(),
                    "assets/minecraft/font/include/space.json" to """
                        { "providers": [ { "type": "space", "advances": { " ": 4, "\u200c": 0 } } ] }
                    """.trimIndent(),
                    "assets/minecraft/font/include/default.json" to """
                        {
                          "providers": [
                            { "type": "bitmap", "file": "minecraft:font/symbols.png", "ascent": 7, "chars": [ "A\u204e\ud83d\udd25" ] },
                            { "type": "bitmap", "file": "minecraft:font/tall.png", "height": 12, "ascent": 10, "chars": [ "\u00c0" ] }
                          ]
                        }
                    """.trimIndent(),
                ),
                sheets = mapOf(
                    "assets/minecraft/textures/font/symbols.png" to solidGridImage(24, 8, Color.WHITE),
                    "assets/minecraft/textures/font/tall.png" to solidGridImage(9, 12, Color.WHITE),
                ),
            )
            writeFontPack(
                overlay,
                fonts = mapOf(
                    // Overlay adds a custom glyph to minecraft:default without wiping out vanilla's providers.
                    "assets/minecraft/font/default.json" to """
                        {
                          "providers": [
                            { "type": "bitmap", "file": "minecraft:font/custom.png", "height": 8, "ascent": 7, "chars": [ "\ue001" ] }
                          ]
                        }
                    """.trimIndent(),
                    "assets/custom/font/icons.json" to """
                        {
                          "providers": [
                            { "type": "bitmap", "file": "custom:font/badge.png", "height": 8, "ascent": 7, "chars": [ "\ue002" ] }
                          ]
                        }
                    """.trimIndent(),
                ),
                sheets = mapOf(
                    "assets/minecraft/textures/font/custom.png" to solidGridImage(8, 8, Color(0x33CC66)),
                    "assets/custom/textures/font/badge.png" to solidGridImage(8, 8, Color(0xFFAA00)),
                ),
            )

            MinecraftAssets().use { assets ->
                assets.loadArchives([overlay, vanilla])
                val font = assets.font()

                // Overlay glyph (8px wide -> 9px advance), vanilla ASCII/symbol/emoji, and custom font key all resolve.
                assertEquals(9, font.measure(Component.text("\uE001"), scale = 1))
                assertEquals(9, font.measure(Component.text("A"), scale = 1))
                assertEquals(9, font.measure(Component.text("\u204E"), scale = 1))
                assertEquals(9, font.measure(Component.text("\uD83D\uDD25"), scale = 1), "Supplementary emoji should measure as one code point")
                assertEquals(10, font.measure(Component.text("\u00C0"), scale = 1))
                assertEquals(9, font.measure(Component.text("\uE002").font(Key.key("custom", "icons")), scale = 1))
                assertEquals(4, font.measure(Component.text(" "), scale = 1))
                assertEquals(0, font.measure(Component.text("\u200C"), scale = 1))

                // Verify colored overlay glyph retains its RGB tint when drawn in white.
                val out = BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB)
                val g = out.createGraphics()
                font.draw(g, Component.text("\uE001"), 4, 8, scale = 1, shadow = false, defaultColor = Color.WHITE)
                g.dispose()
                val sampled = Color(out.getRGB(5, 9), true)
                assertEquals(0x33, sampled.red)
                assertEquals(0xCC, sampled.green)
                assertEquals(0x66, sampled.blue)

                // Render a tooltip combining all of them without fontconfig.
                val images = MinecraftImages(assets)
                val tipImg = ImageIO.read(
                    ByteArrayInputStream(
                        images.renderTooltip(
                            [
                                Component.text("\uE001 A \u204E \u00C0 \uD83D\uDD25 ")
                                    .append(Component.text("\uE002").font(Key.key("custom", "icons"))),
                            ]
                        )
                    )
                )
                assertTrue(tipImg.width > 60 && tipImg.height > 20)
            }
        } finally {
            MinecraftFont.awtFontsAvailable = prevAvailable
            Files.deleteIfExists(vanilla)
            Files.deleteIfExists(overlay)
        }
    }

    @Test
    fun rendersNexo3dElementsCompositeSelectConditionTintsAndOverlays() {
        val prevAvailable = MinecraftFont.awtFontsAvailable
        try {
            MinecraftFont.awtFontsAvailable = false
            fun pngBytes(img: BufferedImage): ByteArray {
                val out = ByteArrayOutputStream()
                ImageIO.write(img, "png", out)
                return out.toByteArray()
            }

            // Simulate a live in-memory Nexo ResourcePack with pack.mcmeta version overlays, 3D Blockbench elements,
            // display_context/custom_model_data select + condition + composite + tints, legacy overrides, and custom tooltip_style.
            val entries = linkedMapOf(
                "pack.mcmeta" to """
                    {
                      "pack": { "pack_format": 34, "description": "Nexo Test" },
                      "overlays": {
                        "entries": [
                          { "directory": "overlay_1_21_4", "min_format": 46, "max_format": 99 }
                        ]
                      }
                    }
                """.trimIndent().toByteArray(Charsets.UTF_8),
                // Overlay 1.21.4+ item definition using select(display_context), select(custom_model_data strings), condition(flags), composite & tints
                "overlay_1_21_4/assets/nexo/items/ruby_blade.json" to """
                    {
                      "model": {
                        "type": "minecraft:select",
                        "property": "minecraft:display_context",
                        "cases": [
                          {
                            "when": ["gui"],
                            "model": {
                              "type": "minecraft:condition",
                              "property": "minecraft:custom_model_data",
                              "index": 0,
                              "on_true": {
                                "type": "minecraft:composite",
                                "models": [
                                  {
                                    "type": "minecraft:model",
                                    "model": "nexo:item/blade_3d",
                                    "tints": [ { "type": "minecraft:custom_model_data", "index": 0, "default": 16777215 } ]
                                  },
                                  {
                                    "type": "minecraft:model",
                                    "model": "nexo:item/gem_overlay",
                                    "tints": [ { "type": "minecraft:constant", "value": [0.2, 0.8, 1.0] } ]
                                  }
                                ]
                              },
                              "on_false": { "type": "minecraft:model", "model": "nexo:item/blade_2d" }
                            }
                          }
                        ],
                        "fallback": { "type": "minecraft:model", "model": "nexo:item/blade_handheld" }
                      }
                    }
                """.trimIndent().toByteArray(Charsets.UTF_8),
                "overlay_1_21_4/assets/nexo/items/variant_staff.json" to """
                    {
                      "model": {
                        "type": "minecraft:select",
                        "property": "minecraft:custom_model_data",
                        "index": 0,
                        "cases": [
                          { "when": "fire", "model": { "type": "minecraft:model", "model": "nexo:item/blade_3d" } }
                        ],
                        "fallback": { "type": "minecraft:model", "model": "nexo:item/blade_2d" }
                      }
                    }
                """.trimIndent().toByteArray(Charsets.UTF_8),
                // Blockbench-style 3D elements model with rotated cuboid and display.gui
                "assets/nexo/models/item/blade_3d.json" to """
                    {
                      "textures": { "0": { "sprite": "nexo:item/blade_tex" } },
                      "display": {
                        "gui": { "rotation": [30, 225, 0], "translation": [0, 0, 0], "scale": [0.625, 0.625, 0.625] }
                      },
                      "elements": [
                        {
                          "from": [2, 2, 2],
                          "to": [14, 14, 14],
                          "rotation": { "angle": 22.5, "axis": "y", "origin": [8, 8, 8], "rescale": true },
                          "faces": {
                            "up":    { "uv": [0, 0, 16, 16], "texture": "#0", "tintindex": 0 },
                            "north": { "uv": [0, 0, 16, 16], "texture": "#0", "tintindex": 0 },
                            "east":  { "uv": [0, 0, 16, 16], "texture": "#0", "tintindex": 0 },
                            "south": { "uv": [0, 0, 16, 16], "texture": "#0", "tintindex": 0 },
                            "west":  { "uv": [0, 0, 16, 16], "texture": "#0", "tintindex": 0 }
                          }
                        }
                      ]
                    }
                """.trimIndent().toByteArray(Charsets.UTF_8),
                "assets/nexo/models/item/gem_overlay.json" to """
                    { "parent": "minecraft:builtin/generated", "textures": { "layer0": "nexo:item/gem_tex" } }
                """.trimIndent().toByteArray(Charsets.UTF_8),
                "assets/nexo/models/item/blade_2d.json" to """
                    { "parent": "minecraft:builtin/generated", "textures": { "layer0": "nexo:item/blade_tex" } }
                """.trimIndent().toByteArray(Charsets.UTF_8),
                // Blockbench 3D model with gui_light="front" (must still shade faces using Minecraft ITEMS_FLAT lighting)
                "assets/nexo/models/item/furniture_front.json" to """
                    {
                      "gui_light": "front",
                      "textures": { "0": "nexo:item/blade_tex" },
                      "display": { "gui": { "rotation": [30, 225, 0], "scale": [0.625, 0.625, 0.625] } },
                      "elements": [
                        {
                          "from": [0, 0, 0], "to": [16, 16, 16],
                          "faces": {
                            "up": { "texture": "#0" },
                            "east": { "texture": "#0" },
                            "north": { "texture": "#0" }
                          }
                        }
                      ]
                    }
                """.trimIndent().toByteArray(Charsets.UTF_8),
                "assets/nexo/models/item/furniture_unshaded.json" to """
                    {
                      "gui_light": "side",
                      "textures": { "0": "nexo:item/blade_tex" },
                      "display": { "gui": { "rotation": [30, 225, 0], "scale": [0.625, 0.625, 0.625] } },
                      "elements": [
                        {
                          "from": [0, 0, 0], "to": [16, 16, 16],
                          "shade": false,
                          "faces": {
                            "up": { "texture": "#0" },
                            "east": { "texture": "#0" },
                            "north": { "texture": "#0" }
                          }
                        }
                      ]
                    }
                """.trimIndent().toByteArray(Charsets.UTF_8),
                // Legacy overrides inside models/item/paper.json
                "assets/minecraft/models/item/paper.json" to """
                    {
                      "parent": "minecraft:builtin/generated",
                      "textures": { "layer0": "nexo:item/gem_tex" },
                      "overrides": [
                        { "predicate": { "custom_model_data": 42 }, "model": "nexo:item/blade_3d" }
                      ]
                    }
                """.trimIndent().toByteArray(Charsets.UTF_8),
                "assets/nexo/textures/item/blade_tex.png" to pngBytes(solidGridImage(16, 16, Color.WHITE)),
                "assets/nexo/textures/item/gem_tex.png" to pngBytes(solidGridImage(16, 16, Color.WHITE)),
                // Custom tooltip_style sprites + nine_slice mcmeta
                "assets/nexo/textures/gui/sprites/tooltip/gold_background.png" to pngBytes(solidGridImage(16, 16, Color(40, 28, 8, 235))),
                "assets/nexo/textures/gui/sprites/tooltip/gold_frame.png" to pngBytes(solidGridImage(16, 16, Color(220, 175, 45, 255))),
                "assets/nexo/textures/gui/sprites/tooltip/gold_frame.png.mcmeta" to """
                    { "gui": { "scaling": { "type": "nine_slice", "width": 16, "height": 16, "border": 3 } } }
                """.trimIndent().toByteArray(Charsets.UTF_8),
            )

            MinecraftAssets().use { assets ->
                assets.loadSources(memoryOverlays = ["Nexo (live)" to entries], archivePaths = [], minecraftVersion = "26.3")
                assertTrue(assets.ready)

                // Verify select(display_context=gui) -> condition(flags[0]=true) -> composite([blade_3d, gem_overlay]) with tints
                val compositeItem = ItemSnapshot(
                    materialKey = "minecraft:diamond_sword",
                    itemModelKey = "nexo:ruby_blade",
                    customModelData = null,
                    amount = 1,
                    displayName = Component.text("Ruby Blade", NamedTextColor.RED),
                    tooltipLines = [Component.text("Ruby Blade", NamedTextColor.RED), Component.text("Custom 3D Nexo item", NamedTextColor.GRAY)],
                    hideTooltip = false,
                    accentColor = Color.RED,
                    tintColor = null,
                    enchanted = false,
                    damage = 0,
                    maxDamage = 0,
                    customModelDataFull = CustomModelDataSnapshot(flags = [true], colors = [Color(0xE0, 0x20, 0x30)]),
                    tooltipStyle = "nexo:gold",
                    nexoItemId = "ruby_blade",
                )
                val selected = assets.resolveItemModels(compositeItem)
                assertEquals(2, selected.size)
                assertEquals("nexo:item/blade_3d", selected[0].modelKey)
                assertEquals(Color(0xE0, 0x20, 0x30), selected[0].tints[0])
                assertEquals("nexo:item/gem_overlay", selected[1].modelKey)

                // Verify select(custom_model_data strings)
                val staffItem = compositeItem.copy(
                    itemModelKey = "nexo:variant_staff",
                    customModelDataFull = CustomModelDataSnapshot(strings = ["fire"]),
                )
                assertEquals(["nexo:item/blade_3d"], assets.resolveItemModels(staffItem).map { it.modelKey })

                // Verify legacy overrides inside models/item/paper.json
                val legacyItem = compositeItem.copy(
                    materialKey = "minecraft:paper",
                    itemModelKey = "minecraft:paper",
                    customModelData = 42.0,
                    customModelDataFull = CustomModelDataSnapshot(floats = [42.0]),
                )
                assertEquals(["nexo:item/blade_3d"], assets.resolveItemModels(legacyItem).map { it.modelKey })

                // Render 3D Blockbench elements + composite icon and custom tooltip_style tooltip
                val images = MinecraftImages(assets)
                val iconImg = ImageIO.read(ByteArrayInputStream(images.renderItemIcon(compositeItem, size = 48)))
                assertEquals(48, iconImg.width)
                assertEquals(48, iconImg.height)
                assertTrue(hasVisiblePixels(iconImg), "3D Blockbench composite Nexo item should render visible pixels")

                // 3D model with gui_light="front" must still apply Minecraft ITEMS_FLAT directional face shading
                val frontLitItem = compositeItem.copy(
                    itemModelKey = "nexo:furniture_front",
                    customModelDataFull = CustomModelDataSnapshot(),
                )
                val frontLitImg = ItemModelRenderer.render(assets, frontLitItem, size = 32)!!
                val topBrightness = (frontLitImg.getRGB(16, 7) ushr 16) and 0xFF
                val leftBrightness = (frontLitImg.getRGB(9, 20) ushr 16) and 0xFF
                val rightBrightness = (frontLitImg.getRGB(23, 20) ushr 16) and 0xFF
                assertTrue(topBrightness > leftBrightness && leftBrightness > rightBrightness,
                    "gui_light=front 3D model should shade top ($topBrightness) > left ($leftBrightness) > right ($rightBrightness)")
                assertTrue(rightBrightness in 145..170, "ITEMS_FLAT right face should be ~0.622*255=159, got $rightBrightness")

                // Element with shade=false stays full brightness on all faces
                val unshadedItem = compositeItem.copy(
                    itemModelKey = "nexo:furniture_unshaded",
                    customModelDataFull = CustomModelDataSnapshot(),
                )
                val unshadedImg = ItemModelRenderer.render(assets, unshadedItem, size = 32)!!
                val unshadedRight = (unshadedImg.getRGB(23, 20) ushr 16) and 0xFF
                assertEquals(255, unshadedRight, "shade=false element must stay unshaded (255)")

                // Flat 2D builtin/generated sprite stays full brightness (255) under ITEMS_FLAT
                val flatItem = compositeItem.copy(
                    itemModelKey = "nexo:variant_staff",
                    customModelDataFull = CustomModelDataSnapshot(strings = ["plain"]),
                )
                val flatImg = ItemModelRenderer.render(assets, flatItem, size = 32)!!
                assertEquals(255, (flatImg.getRGB(16, 16) ushr 16) and 0xFF, "Flat 2D sprite should remain full brightness")

                // Grayscale PNGs (like vanilla stone.png) must keep exact sRGB sample values without Java's linear->sRGB gamma boost
                val grayImg = BufferedImage(16, 16, BufferedImage.TYPE_BYTE_GRAY).apply {
                    for (y in 0 until 16) for (x in 0 until 16) raster.setSample(x, y, 0, 125)
                }
                val grayEntries = mapOf("assets/minecraft/textures/block/test_gray.png" to pngBytes(grayImg))
                MinecraftAssets().use { grayAssets ->
                    grayAssets.loadSources(memoryOverlays = ["gray" to grayEntries], archivePaths = [])
                    val decoded = grayAssets.image("assets/minecraft/textures/block/test_gray.png")!!
                    val sample = Color(decoded.getRGB(8, 8), true)
                    assertEquals(125, sample.red, "Grayscale PNG must preserve raw sRGB value 125 (not gamma-boosted ~186)")
                    assertEquals(125, sample.green)
                    assertEquals(125, sample.blue)
                    assertEquals(255, sample.alpha)
                }

                val tipImg = ImageIO.read(
                    ByteArrayInputStream(images.renderTooltip(compositeItem.tooltipLines, tooltipStyle = compositeItem.tooltipStyle))
                )
                assertTrue(tipImg.width > 80 && tipImg.height > 40)
                // Custom gold frame pixel at corner (0, 0) should reflect the custom tooltip_style sprite
                val corner = Color(tipImg.getRGB(0, 0), true)
                assertTrue(corner.red > 150 && corner.green > 100, "Custom tooltip_style frame should render on tooltip")
            }
        } finally {
            MinecraftFont.awtFontsAvailable = prevAvailable
        }
    }

    @Test
    fun rendersNexoGlyphsShadowColorNegativeShiftsTallBadgesAndSanitizesDiscord() {
        val prevAvailable = MinecraftFont.awtFontsAvailable
        try {
            MinecraftFont.awtFontsAvailable = false
            fun pngBytes(img: BufferedImage): ByteArray {
                val out = ByteArrayOutputStream()
                ImageIO.write(img, "png", out)
                return out.toByteArray()
            }

            val entries = linkedMapOf(
                "assets/minecraft/font/default.json" to """
                    {
                      "providers": [
                        { "type": "space", "advances": { " ": 4, "\uf801": -6 } },
                        { "type": "bitmap", "file": "nexo:font/badge.png", "height": 16, "ascent": 12, "chars": [ "\ue010" ] },
                        { "type": "bitmap", "file": "nexo:font/icon.png", "height": 8, "ascent": 7, "chars": [ "\ue011" ] }
                      ]
                    }
                """.trimIndent().toByteArray(Charsets.UTF_8),
                "assets/nexo/textures/font/badge.png" to pngBytes(solidGridImage(16, 16, Color(0x44, 0xCC, 0xFF))),
                "assets/nexo/textures/font/icon.png" to pngBytes(solidGridImage(8, 8, Color(0x22, 0xEE, 0x44))),
            )

            MinecraftAssets().use { assets ->
                assets.loadSources(memoryOverlays = ["Nexo (live)" to entries], archivePaths = [])
                val font = assets.font()

                // ShadowColor.none() must suppress the drop shadow on colored Nexo glyphs
                val noShadowImg = BufferedImage(24, 24, BufferedImage.TYPE_INT_ARGB)
                val g = noShadowImg.createGraphics()
                val glyphComp = Component.text("\uE011", NamedTextColor.WHITE).shadowColor(ShadowColor.none())
                font.draw(g, glyphComp, 4, 4, scale = 1, shadow = true)
                g.dispose()
                // Shadow would land at (4+8, 4+8) = (12, 12); with ShadowColor.none() that pixel must stay transparent
                assertEquals(0, (noShadowImg.getRGB(12, 12) ushr 24) and 0xFF, "ShadowColor.none() must not draw drop shadow")
                // Meanwhile the glyph interior at (6, 6) must retain its original green tint
                val interior = Color(noShadowImg.getRGB(6, 6), true)
                assertEquals(0x22, interior.red)
                assertEquals(0xEE, interior.green)
                assertEquals(0x44, interior.blue)

                // Negative shift after a glyph must preserve the full visual width (maxExtent)
                val shifted = Component.text("\uE011\uF801")
                assertEquals(9, font.measure(shifted, scale = 1), "Negative trailing shift must not shrink visual width below drawn glyph")

                // Tall Nexo glyph (height=16, ascent=12) expands vertical bounds and tooltip height
                val [topOver, bottomExt] = font.measureVerticalBounds(font.flatten(Component.text("\uE010")), scale = 2)
                assertEquals(10, topOver)
                assertEquals(22, bottomExt)

                val images = MinecraftImages(assets)
                val normalTip = ImageIO.read(ByteArrayInputStream(images.renderTooltip([Component.text("Plain")])))
                val tallTip = ImageIO.read(ByteArrayInputStream(images.renderTooltip([Component.text("\uE010 Badge")])))
                assertTrue(tallTip.height > normalTip.height, "Tooltip with tall Nexo glyph should expand vertically to avoid clipping")
            }

            // Discord plain-text sanitizer strips PUA glyph/shift chars cleanly
            assertEquals("Ruby Sword", NexoHook.sanitizeDiscordText("\uE010 \uF801 Ruby Sword \uE011"))
            assertEquals("", NexoHook.sanitizeDiscordText("\uE010\uF801"))

            // Decorated glyph round-trip preserves Nexo's custom font & ShadowColor.none() across plain-text chat formatting
            val nexoFont = Key.key("nexo", "emojis")
            val incoming = Component.text("hi ")
                .append(Component.text("\uE011", NamedTextColor.WHITE).font(nexoFont).shadowColor(ShadowColor.none()))
                .append(Component.text(" there"))
            val collected = NexoHook.collectDecoratedGlyphs(incoming)
            assertEquals(1, collected.size)
            val restored = NexoHook.restoreDecoratedGlyphs(Component.text("Jayde: hi \uE011 there"), collected)
            val glyphNodes = mutableListOf<TextComponent>()
            fun walk(c: Component) {
                if (c is TextComponent && c.content() == "\uE011") glyphNodes.add(c)
                c.children().forEach(::walk)
            }
            walk(restored)
            assertEquals(1, glyphNodes.size)
            assertEquals(nexoFont, glyphNodes[0].style().font())
            assertEquals(ShadowColor.none(), glyphNodes[0].style().shadowColor())
        } finally {
            MinecraftFont.awtFontsAvailable = prevAvailable
        }
    }

    @Test
    fun rendersWithRealClientJarWhenAvailable() {
        val path = System.getenv("XALI_CLIENT_JAR")
        assumeTrue("XALI_CLIENT_JAR is not set", path != null)
        val localJar = Path.of(path)
        assumeTrue("$localJar is not a file", localJar.isRegularFile())

        val prevAvailable = MinecraftFont.awtFontsAvailable
        try {
            // Prove real-jar rendering succeeds even on a headless server with broken fontconfig.
            MinecraftFont.awtFontsAvailable = false
            MinecraftAssets().use { assets ->
                assets.loadArchives([localJar])
                assertTrue(assets.ready)
                assertEquals("Diamond Sword", assets.translate("item.minecraft.diamond_sword"))

                val images = MinecraftImages(assets)
                val sword = ItemSnapshot(
                    materialKey = "minecraft:diamond_sword",
                    itemModelKey = "minecraft:diamond_sword",
                    customModelData = null,
                    amount = 1,
                    displayName = Component.translatable("item.minecraft.diamond_sword"),
                    tooltipLines = [
                        Component.translatable("item.minecraft.diamond_sword", NamedTextColor.AQUA),
                        Component.text("Sharpness V", NamedTextColor.GRAY),
                        Component.text("⁎ Replants crops • ∞ ★ À 🔥 ʀᴜʙʏ", NamedTextColor.GREEN),
                    ],
                    hideTooltip = false,
                    accentColor = Color(0x55FFFF),
                    tintColor = null,
                    enchanted = true,
                    damage = 0,
                    maxDamage = 1561,
                )
                val grass = ItemSnapshot(
                    materialKey = "minecraft:grass_block",
                    itemModelKey = "minecraft:grass_block",
                    customModelData = null,
                    amount = 32,
                    displayName = Component.translatable("block.minecraft.grass_block"),
                    tooltipLines = [Component.translatable("block.minecraft.grass_block")],
                    hideTooltip = false,
                    accentColor = Color.WHITE,
                    tintColor = null,
                    enchanted = false,
                    damage = 0,
                    maxDamage = 0,
                )

                val swordImg = ImageIO.read(ByteArrayInputStream(images.renderItemIcon(sword, 64)))
                assertEquals(64, swordImg.width)
                assertTrue(hasVisiblePixels(swordImg))

                val grassImg = ImageIO.read(ByteArrayInputStream(images.renderItemIcon(grass, 64)))
                assertEquals(64, grassImg.width)
                assertTrue(hasVisiblePixels(grassImg))

                // Real vanilla stone.png is an 8-bit grayscale PNG; verify it decodes around ~125 (not gamma-boosted ~186).
                val stoneTex = assets.image("assets/minecraft/textures/block/stone.png")!!
                var stoneSum = 0L
                for (y in 0 until stoneTex.height) for (x in 0 until stoneTex.width) {
                    stoneSum += (stoneTex.getRGB(x, y) ushr 16) and 0xFF
                }
                val stoneAvg = stoneSum.toDouble() / (stoneTex.width * stoneTex.height)
                assertTrue(stoneAvg in 115.0..135.0, "Vanilla stone.png avg sRGB should be ~125.5, got $stoneAvg")

                val tipImg = ImageIO.read(ByteArrayInputStream(images.renderTooltip(sword.tooltipLines)))
                assertTrue(tipImg.width > 80 && tipImg.height > 40)

                val enderImg = ImageIO.read(
                    ByteArrayInputStream(
                        images.renderContainerGui(
                            ContainerSnapshot(
                                title = Component.text("Ender Chest"),
                                rows = 3,
                                slots = mapOf(0 to sword, 1 to grass),
                            )
                        )
                    )
                )
                assertEquals(352, enderImg.width)
                assertTrue(enderImg.height > 120)
            }
        } finally {
            MinecraftFont.awtFontsAvailable = prevAvailable
        }
    }

    private fun solidGridImage(w: Int, h: Int, color: Color): BufferedImage {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.color = color
        g.fillRect(0, 0, w, h)
        g.dispose()
        return img
    }

    private fun writeFontPack(target: Path, fonts: Map<String, String>, sheets: Map<String, BufferedImage>) {
        ZipOutputStream(Files.newOutputStream(target)).use { zip ->
            for ([path, json] in fonts) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(json.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            for ([path, img] in sheets) {
                val out = ByteArrayOutputStream()
                ImageIO.write(img, "png", out)
                zip.putNextEntry(ZipEntry(path))
                zip.write(out.toByteArray())
                zip.closeEntry()
            }
        }
    }

    private fun hasVisiblePixels(img: BufferedImage): Boolean {
        for (y in 0 until img.height) {
            for (x in 0 until img.width) {
                if ((img.getRGB(x, y) ushr 24) > 0) return true
            }
        }
        return false
    }

    private fun writeSyntheticPack(target: Path) {
        ZipOutputStream(Files.newOutputStream(target)).use { zip ->
            fun putText(path: String, text: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }

            fun putPng(path: String, color: Color) {
                val img = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)
                val g = img.createGraphics()
                g.color = color
                g.fillRect(2, 2, 12, 12)
                g.dispose()
                val out = ByteArrayOutputStream()
                ImageIO.write(img, "png", out)
                zip.putNextEntry(ZipEntry(path))
                zip.write(out.toByteArray())
                zip.closeEntry()
            }

            putText(
                "assets/minecraft/lang/en_us.json",
                """
                {
                  "item.minecraft.diamond_sword": "Diamond Sword",
                  "block.minecraft.grass_block": "Grass Block",
                  "enchantment.minecraft.sharpness": "Sharpness %s",
                  "greeting.test": "Hello %1${'$'}s!"
                }
                """.trimIndent(),
            )

            putText(
                "assets/minecraft/items/diamond_sword.json",
                """
                {
                  "model": {
                    "type": "minecraft:range_dispatch",
                    "property": "minecraft:custom_model_data",
                    "fallback": { "type": "minecraft:model", "model": "minecraft:item/diamond_sword" },
                    "entries": [
                      { "threshold": 100, "model": { "type": "minecraft:model", "model": "minecraft:item/ruby_sword" } }
                    ]
                  }
                }
                """.trimIndent(),
            )
            putText(
                "assets/minecraft/models/item/diamond_sword.json",
                """{"parent":"minecraft:item/handheld","textures":{"layer0":"minecraft:item/diamond_sword"}}""",
            )
            putText(
                "assets/minecraft/models/item/ruby_sword.json",
                """{"parent":"minecraft:item/handheld","textures":{"layer0":"minecraft:item/ruby_sword"}}""",
            )
            putText(
                "assets/minecraft/models/item/grass_block.json",
                """{"parent":"minecraft:block/grass_block"}""",
            )
            putText(
                "assets/minecraft/models/block/grass_block.json",
                """{"parent":"minecraft:block/cube_bottom_top","textures":{"top":"minecraft:block/grass_top","side":"minecraft:block/grass_side","bottom":"minecraft:block/dirt"}}""",
            )

            putPng("assets/minecraft/textures/item/diamond_sword.png", Color(0x33EBCB))
            putPng("assets/minecraft/textures/item/ruby_sword.png", Color(0xE02040))
            putPng("assets/minecraft/textures/block/grass_top.png", Color(0x55AA33))
            putPng("assets/minecraft/textures/block/grass_side.png", Color(0x775533))
            putPng("assets/minecraft/textures/block/dirt.png", Color(0x664422))
        }
    }
}
