package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.example.effects.XmlEffectControlSpec
import com.example.effects.XmlEffectExecutionStatus
import com.example.effects.XmlEffectParser
import com.example.effects.XmlEffectRepository
import com.example.effects.XmlEffectRuntimeEngine
import com.example.effects.XmlEffectSource
import com.example.model.AppliedXmlEffect
import com.example.model.LayerAccentMode
import com.example.model.TextLayer
import com.example.ui.StudioViewModel
import com.example.ui.screens.EditorScreen
import com.example.ui.theme.PixelForgeTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class XmlEffectLibraryTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val appContext: Application
        get() = ApplicationProvider.getApplicationContext()

    private fun createSolidPngBytes(color: Int, size: Int = 32): ByteArray {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    @Test
    fun builtInOutlineEffectsLoadFromRootXmlAndPngAssetsWithSimpleNames() {
        val repo = XmlEffectRepository(appContext)
        val outlineEffects = repo.effectsForTab("Outline")
        val builtIns = outlineEffects.filter { it.source == XmlEffectSource.BUILT_IN }

        assertEquals(listOf("Outline", "Background", "3D", "Shadow"), builtIns.map { it.name })
        builtIns.forEach { def ->
            assertFalse("Built-in name must not contain package separators: ${def.name}", def.name.contains("."))
            assertTrue("Missing XML path for ${def.name}", def.xmlPath.startsWith("asset://effects/"))
            val thumbPath = def.thumbnailPath
            assertNotNull("Missing PNG thumbnail path for ${def.name}", thumbPath)
            assertTrue(
                "Thumbnail path must be asset PNG for ${def.name}",
                thumbPath!!.startsWith("asset://thumbnails/") && thumbPath.endsWith(".png")
            )
            val assetThumb = thumbPath.removePrefix("asset://")
            appContext.assets.open(assetThumb).use { stream ->
                val header = ByteArray(4)
                assertEquals(4, stream.read(header))
                assertEquals(0x89.toByte(), header[0])
                assertEquals(0x50.toByte(), header[1])
                assertEquals(0x4E.toByte(), header[2])
                assertEquals(0x47.toByte(), header[3])
            }
            assertTrue("Built-in ${def.name} must define XML controls", def.controls.isNotEmpty())
        }
    }

    @Test
    fun renamingEffectNameInXmlUpdatesParsedDefinitionWithoutCodeChanges() {
        val xmlV1 = """
            <?xml version="1.0" encoding="utf-8"?>
            <effect name="Soft Glow" tab="Outline" category="Glow">
                <param id="strength" type="float" label="Strength" default="0.35" min="0.0" max="1.0" />
                <processing engine="native" operation="soft_glow" />
            </effect>
        """.trimIndent()

        val xmlV2 = xmlV1.replace("""name="Soft Glow"""", """name="Studio Bloom"""")

        val def1 = XmlEffectParser.parse(xmlV1, "softglow.xml", "/tmp/softglow.xml", XmlEffectSource.IMPORTED).getOrThrow()
        val def2 = XmlEffectParser.parse(xmlV2, "softglow.xml", "/tmp/softglow.xml", XmlEffectSource.IMPORTED).getOrThrow()

        assertEquals("Soft Glow", def1.name)
        assertEquals("Studio Bloom", def2.name)
        assertEquals(1, def2.controls.size)
        val slider = def2.controls.first() as XmlEffectControlSpec.SliderSpec
        assertEquals("strength", slider.id)
        assertEquals(0.35f, slider.defaultValue, 0.001f)
    }

    @Test
    fun batchImportPersistsAcrossRepositoryInstancesSupportsThumbReplaceAndDelete() = runBlocking {
        val cacheDir = File(appContext.cacheDir, "xml_import_test_${System.currentTimeMillis()}").apply { mkdirs() }
        val xmlA = File(cacheDir, "CustomGlow.xml")
        val pngA = File(cacheDir, "CustomGlow.png")
        val xmlB = File(cacheDir, "DuoTint.xml")
        val replacementPng = File(cacheDir, "ReplacementThumb.png")

        xmlA.writeText(
            """
            <effect name="Custom Glow" tab="Outline" category="Glow">
                <param id="strength" type="float" label="Strength" default="0.5" min="0.0" max="1.0" />
                <param id="tint" type="color" label="Tint" default="#FF00FFCC" />
                <processing engine="native" operation="softglow" />
            </effect>
            """.trimIndent()
        )
        FileOutputStream(pngA).use { it.write(createSolidPngBytes(Color.CYAN)) }
        xmlB.writeText(
            """
            <effect name="Duo Tint" tab="Outline" category="Color">
                <param id="color1" type="color" label="Color" default="#FFFF5500" />
                <param id="strength" type="float" label="Mix" default="0.7" min="0.0" max="1.0" />
                <processing engine="native" operation="solidcolor" />
            </effect>
            """.trimIndent()
        )
        FileOutputStream(replacementPng).use { it.write(createSolidPngBytes(Color.MAGENTA)) }

        val repo1 = XmlEffectRepository(appContext)
        // Clean any leftovers from previous runs if any
        repo1.effectsForTab("Outline").filter { it.source == XmlEffectSource.IMPORTED }.forEach {
            repo1.deleteImportedEffect(it)
        }

        val result = repo1.importFromUris(
            listOf(Uri.fromFile(xmlA), Uri.fromFile(pngA), Uri.fromFile(xmlB)),
            targetTab = "Outline"
        )
        assertEquals(2, result.importedEffects.size)
        assertTrue(result.errors.isEmpty())

        // Recreate repository to verify disk persistence across restart
        val repoRestarted = XmlEffectRepository(appContext)
        val persistedGlow = repoRestarted.findByName("Custom Glow")
        val persistedTint = repoRestarted.findByName("Duo Tint")
        assertNotNull("Custom Glow should persist after restart", persistedGlow)
        assertNotNull("Duo Tint should persist after restart", persistedTint)
        assertEquals(XmlEffectSource.IMPORTED, persistedGlow!!.source)
        assertNotNull("CustomGlow.png should auto-match by file stem", persistedGlow.thumbnailPath)
        assertTrue(File(persistedGlow.thumbnailPath!!).exists())

        // Replace thumbnail on Duo Tint
        val attached = repoRestarted.attachThumbnailFromUri(persistedTint!!, Uri.fromFile(replacementPng))
        assertTrue(attached)
        val updatedTint = repoRestarted.findByName("Duo Tint")!!
        assertNotNull(updatedTint.thumbnailPath)
        assertTrue(File(updatedTint.thumbnailPath!!).exists())

        // Delete imported effects; built-ins stay untouched
        assertTrue(repoRestarted.deleteImportedEffect(persistedGlow))
        assertTrue(repoRestarted.deleteImportedEffect(updatedTint))
        assertNull(repoRestarted.findByName("Custom Glow"))
        assertNull(repoRestarted.findByName("Duo Tint"))
        assertNotNull(repoRestarted.findByName("Outline"))
        assertNotNull(repoRestarted.findByName("3D"))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun runtimeEngineExecutesNativeOperationsAndFlagsUnsupported3DMesh() {
        val src = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
            for (y in 20 until 44) {
                for (x in 20 until 44) {
                    setPixel(x, y, Color.argb(255, 240, 240, 240))
                }
            }
        }

        // 1. Soft glow expands non-transparent halo around sprite
        val glowEffect = AppliedXmlEffect(
            effectName = "Soft Glow",
            enabled = true,
            params = mapOf("strength" to "0.7", "outsideAlpha" to "1.0", "radius" to "0.5")
        )
        assertTrue(
            "Glow bleed padding expected > 0",
            XmlEffectRuntimeEngine.computeRequiredBleedPx(listOf(glowEffect)) > 0
        )
        val glowRes = XmlEffectRuntimeEngine.applyXmlEffectsToBitmap(
            sourceBmp = src,
            appliedEffects = listOf(glowEffect)
        )
        assertEquals(XmlEffectExecutionStatus.APPLIED, glowRes.status)
        val cx = glowRes.bitmap.width / 2
        val cy = glowRes.bitmap.height / 2
        assertNotEquals(Color.TRANSPARENT, glowRes.bitmap.getPixel(cx, cy))
        assertTrue(
            "Outer glow should illuminate pixels outside the source square",
            Color.alpha(glowRes.bitmap.getPixel(18, 32)) > 0
        )

        // 2. Solid color tint transforms pixel chromatic channels cleanly
        val tintDef = XmlEffectParser.parse(
            """
            <effect name="Solid Matte" tab="Outline">
                <param id="color" type="color" label="Color" default="#FF00FF00" />
                <param id="alpha" type="float" label="Alpha" default="1.0" min="0.0" max="1.0" />
                <processing engine="native" operation="solidcolor" />
            </effect>
            """.trimIndent(),
            "solidmatte.xml",
            "/tmp/solidmatte.xml",
            XmlEffectSource.IMPORTED
        ).getOrThrow()
        val tintRes = XmlEffectRuntimeEngine.applyXmlEffectsToBitmap(
            sourceBmp = src,
            appliedEffects = listOf(AppliedXmlEffect("Solid Matte", enabled = true, params = tintDef.defaultParamValues())),
            definitionsOverride = listOf(tintDef)
        )
        assertEquals(XmlEffectExecutionStatus.APPLIED, tintRes.status)
        val centerTintPixel = tintRes.bitmap.getPixel(32, 32)
        assertTrue("Green channel should dominate", Color.green(centerTintPixel) > Color.red(centerTintPixel))

        // 3. Unsupported 3D mesh shader returns structured UNSUPPORTED diagnostic (never crashes)
        val meshXml = """
            <effect name="S3D Box" tab="Outline">
                <shader type="vertex" glsl="attribute vec3 aPosition; void main(){ gl_Position = vec4(aPosition, 1.0); }" />
                <processing engine="shader" operation="shader" />
            </effect>
        """.trimIndent()
        val meshDef = XmlEffectParser.parse(meshXml, "s3d-box.xml", "/tmp/s3d-box.xml", XmlEffectSource.IMPORTED).getOrThrow()
        val meshRes = XmlEffectRuntimeEngine.applyXmlEffectsToBitmap(
            sourceBmp = src,
            appliedEffects = listOf(AppliedXmlEffect("S3D Box", enabled = true)),
            definitionsOverride = listOf(meshDef)
        )
        assertEquals(XmlEffectExecutionStatus.UNSUPPORTED, meshRes.status)
        assertNotNull(meshRes.diagnosticMessage)
        assertTrue(meshRes.diagnosticMessage!!.contains("S3D Box"))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun outlineTabRendersImportButtonAndDynamicallyBuildsControlsFromImportedXml() {
        val vm = StudioViewModel(appContext)
        // Clean any leftover imported effects before UI test
        runBlocking {
            vm.xmlEffects.value.filter { it.source == XmlEffectSource.IMPORTED }.forEach {
                vm.xmlEffectRepository.deleteImportedEffect(it)
            }
        }
        vm.createNewProject()
        val textId = vm.addTextLayer("XML UI")!!

        val customXmlFile = File(appContext.cacheDir, "ui_neon_spark.xml").apply {
            writeText(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <effect name="Neon Spark" tab="Outline" category="Glow">
                    <param id="strength" type="float" label="Spark Strength" default="0.4" min="0.0" max="1.0" format="percent_direct" resetButton="true" />
                    <param id="blendMode" type="selector" label="Blend Mode" default="0" style="chips">
                        <option label="Screen" value="0" />
                        <option label="Overlay" value="1" />
                    </param>
                    <param id="glowColor" type="color" label="Spark Color" default="#FF00E5FF" />
                    <param id="outerOnly" type="switch" label="Outer Bloom" default="true" />
                    <processing engine="native" operation="soft_glow" />
                </effect>
                """.trimIndent()
            )
        }
        val customPngFile = File(appContext.cacheDir, "ui_neon_spark.png").apply {
            writeBytes(createSolidPngBytes(Color.CYAN, 24))
        }

        var importLauncherClicks = 0
        composeRule.setContent {
            PixelForgeTheme {
                EditorScreen(
                    viewModel = vm,
                    onNavigateBack = {},
                    onOpenFontLibrary = {},
                    onImportXmlEffectsDirect = { importLauncherClicks++ }
                )
            }
        }
        composeRule.waitForIdle()

        // 1. Open Outline tab -> built-ins + Import button appear
        composeRule.onNodeWithTag("bottom_tool_outline").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("outline_mode_card_outline").assertIsDisplayed()
        composeRule.onNodeWithTag("outline_import_effect_button").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1, importLauncherClicks)

        // 2. Import custom XML + PNG directly through ViewModel API
        vm.importXmlEffectsFromUris(listOf(Uri.fromFile(customXmlFile), Uri.fromFile(customPngFile)))
        composeRule.waitUntil(timeoutMillis = 5000) {
            vm.xmlEffects.value.any { it.name == "Neon Spark" }
        }
        composeRule.waitForIdle()

        val cardTag = "outline_mode_card_ui_neon_spark"
        composeRule.onNodeWithTag(cardTag).performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // 3. Dynamic XML detail header, controls, slider, selector, switch render without hardcoded code
        composeRule.onNodeWithTag("outline_detail_back_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Neon Spark", substring = false).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("xml_slider_strength").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Spark Color").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("xml_selector_blendMode_1").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("xml_switch_outerOnly").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("outline_effect_toggle_switch").performScrollTo().assertTextContains("Opacity ON")

        // Slide strength right -> updates draft without committing yet
        composeRule.onNodeWithTag("xml_slider_strength").performScrollTo().performTouchInput {
            down(center)
            moveBy(Offset(90f, 0f))
            up()
        }
        composeRule.waitForIdle()

        val draftAfterEdit = vm.outlineDraftXmlEffects.value[textId]
            ?.firstOrNull { it.effectName == "Neon Spark" }
        assertNotNull(draftAfterEdit)
        assertEquals("1", draftAfterEdit!!.params["blendMode"])
        assertEquals(
            0,
            (StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer).xmlEffects.size
        )

        // 4. Back without Apply discards uncommitted changes on the layer
        composeRule.onNodeWithTag("outline_detail_back_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(0, (StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer).xmlEffects.size)

        // 5. Re-open, select choice, tap Apply -> commits XML effect to layer
        composeRule.onNodeWithTag(cardTag).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Spark Color").performScrollTo()
        composeRule.onNodeWithTag("xml_selector_blendMode_1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("outline_effect_apply_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        val committed = (StudioViewModel.findLayerRecursive(vm.document.value.layers, textId) as TextLayer)
            .xmlEffects.firstOrNull { it.effectName == "Neon Spark" }
        assertNotNull("Apply must persist XML effect to layer", committed)
        assertTrue(committed!!.enabled)
        assertEquals("1", committed.params["blendMode"])

        // 6. Deleting imported card cleans it up from library and layer
        composeRule.onNodeWithTag("outline_delete_imported_ui_neon_spark").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5000) {
            vm.xmlEffects.value.none { it.name == "Neon Spark" }
        }
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag(cardTag).fetchSemanticsNodes().size)
    }
}
