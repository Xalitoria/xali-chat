import mc.xalitoria.chat.paper.modal.ic.ItemDetails.BookSnapshot
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.ContainerSnapshot
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.InventorySnapshot
import mc.xalitoria.chat.paper.modal.ic.ItemDetails.ItemSnapshot
import mc.xalitoria.chat.paper.modal.ic.MinecraftAssets
import mc.xalitoria.chat.paper.modal.ic.MinecraftImages
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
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
    fun rendersWithRealClientJarWhenAvailable() {
        val path = System.getenv("XALI_CLIENT_JAR")
        assumeTrue("XALI_CLIENT_JAR is not set", path != null)
        val localJar = Path.of(path)
        assumeTrue("$localJar is not a file", localJar.isRegularFile())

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
