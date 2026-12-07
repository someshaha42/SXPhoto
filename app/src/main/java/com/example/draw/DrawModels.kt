package com.example.draw

import kotlinx.serialization.Serializable

@Serializable
enum class DrawToolMode(val label: String) {
    BRUSH("Brush"),
    ERASER("Eraser")
}

@Serializable
enum class DrawBrushPreset(
    val id: String,
    val displayName: String,
    val defaultSizePx: Float,
    val taperEnds: Boolean,
    val edgeSoftness: Float,
    val magneticSnap: Float,
    val widthMultiplier: Float = 1f
) {
    DIP_PEN_HARD(
        id = "dip_pen_hard",
        displayName = "Dip Pen (Hard)",
        defaultSizePx = 20.0f,
        taperEnds = true,
        edgeSoftness = 0f,
        magneticSnap = 0.08f,
        widthMultiplier = 1.0f
    ),
    FELT_TIP_HARD(
        id = "felt_tip_hard",
        displayName = "Felt Tip Pen (Hard)",
        defaultSizePx = 12.0f,
        taperEnds = false,
        edgeSoftness = 0f,
        magneticSnap = 0.05f,
        widthMultiplier = 0.92f
    ),
    PEN_FADE(
        id = "pen_fade",
        displayName = "Pen (Fade)",
        defaultSizePx = 24.0f,
        taperEnds = true,
        edgeSoftness = 0.42f,
        magneticSnap = 0.10f,
        widthMultiplier = 1.15f
    ),
    MAGNET_LINE(
        id = "magnet_line",
        displayName = "Magnet Line",
        defaultSizePx = 16.0f,
        taperEnds = false,
        edgeSoftness = 0f,
        magneticSnap = 0.65f,
        widthMultiplier = 1.05f
    ),
    DIGITAL_PEN(
        id = "digital_pen",
        displayName = "Digital Pen",
        defaultSizePx = 8.0f,
        taperEnds = false,
        edgeSoftness = 0f,
        magneticSnap = 0.12f,
        widthMultiplier = 0.68f
    )
}

enum class DrawStabilizerMethod(val label: String) {
    REAL_TIME("Real Time"),
    AFTER("After")
}

enum class DrawColorTab(val label: String) {
    PALETTE("Palette"),
    RGB("RGB"),
    HSB("HSB")
}

enum class DrawPopupPanel {
    NONE,
    TOOL_MODE,
    BRUSH_PRESETS,
    COLOR_PICKER,
    STABILIZER
}

data class DrawStabilizerConfig(
    val setForCurrentBrush: Boolean = false,
    val method: DrawStabilizerMethod = DrawStabilizerMethod.REAL_TIME,
    val constantLevel: Int = 0,     // 0 = OFF, 1..10
    val fastStrokesLevel: Int = 0,  // 0 = OFF, 1..10
    val useLegacyStabilization: Boolean = false
)

@Serializable
data class VectorStrokePoint(
    val x: Float,
    val y: Float,
    val timeMs: Long = 0L
)

@Serializable
data class VectorDrawingStroke(
    val points: List<VectorStrokePoint>,
    val toolMode: DrawToolMode = DrawToolMode.BRUSH,
    val preset: DrawBrushPreset = DrawBrushPreset.DIP_PEN_HARD,
    val brushSizePx: Float = 20f,
    val widthScale: Float = 1f,
    val opacity: Float = 1f,
    val colorArgb: Int = 0xFF000000.toInt(),
    val referenceWidth: Float = 2800f,
    val referenceHeight: Float = 2800f
)

data class DrawToolState(
    val toolMode: DrawToolMode = DrawToolMode.BRUSH,
    val preset: DrawBrushPreset = DrawBrushPreset.DIP_PEN_HARD,
    val brushSizePx: Float = 20.0f,
    val brushOpacity: Float = 1.0f,
    val brushColorArgb: Int = 0xFF000000.toInt(),
    val previousColorArgb: Int = 0xFF000000.toInt(),
    val slidersVisible: Boolean = true,
    val activePopup: DrawPopupPanel = DrawPopupPanel.NONE,
    val activeColorTab: DrawColorTab = DrawColorTab.PALETTE,
    val paletteColors: List<Int> = DEFAULT_PALETTE_COLORS,
    val globalStabilizer: DrawStabilizerConfig = DrawStabilizerConfig(),
    val perBrushStabilizers: Map<DrawBrushPreset, DrawStabilizerConfig> = emptyMap()
) {
    val activeStabilizer: DrawStabilizerConfig
        get() = perBrushStabilizers[preset]?.takeIf { it.setForCurrentBrush } ?: globalStabilizer

    companion object {
        val DEFAULT_PALETTE_COLORS: List<Int> = listOf(
            0xFF000000.toInt(), // Black
            0xFFFFFFFF.toInt(), // White
            0xFFFF0000.toInt(), // Red
            0xFFFF4D00.toInt(), // Red-Orange
            0xFFFF9900.toInt(), // Orange
            0xFFFFFF00.toInt(), // Yellow
            0xFF99FF00.toInt(), // Lime
            0xFF00FF00.toInt(), // Green
            0xFF00FF4D.toInt(), // Emerald
            0xFF00FF99.toInt(), // Mint
            0xFF00FFB3.toInt(), // Aqua
            0xFF00FFFF.toInt(), // Cyan
            0xFF00B3FF.toInt(), // Sky Blue
            0xFF0066FF.toInt(), // Royal Blue
            0xFF0000FF.toInt(), // Blue
            0xFF6600FF.toInt(), // Indigo
            0xFF9900FF.toInt(), // Violet
            0xFFFF00FF.toInt(), // Magenta
            0xFFFF0099.toInt(), // Hot Pink
            0xFFFF004D.toInt(), // Crimson Rose
            0xFFFFF8E1.toInt(), // Cream
            0xFFFFECB3.toInt(), // Light Amber
            0xFFFFE0B2.toInt(), // Peach
            0xFFFFCC99.toInt(), // Apricot
            0xFFC69C6D.toInt()  // Warm Tan
        )
    }
}
