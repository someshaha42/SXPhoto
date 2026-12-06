package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.theme.StudioStyleTheme
import kotlin.math.abs

@Composable
fun DrawerDragCloseHandle(
    onDragDeltaY: (Float) -> Unit,
    onDragFinish: (Float) -> Unit,
    onTap: () -> Unit = {},
    pillColor: Color = StudioStyleTheme.colors.glassBorderHighlight,
    modifier: Modifier = Modifier
) {
    val liveOnDragDeltaY by rememberUpdatedState(onDragDeltaY)
    val liveOnDragFinish by rememberUpdatedState(onDragFinish)
    val liveOnTap by rememberUpdatedState(onTap)
    var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(30.dp)
            .onGloballyPositioned { handleCoords = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val activeId = down.id
                    fun toRootY(localPos: androidx.compose.ui.geometry.Offset): Float {
                        val c = handleCoords
                        return if (c != null && c.isAttached) c.localToRoot(localPos).y else localPos.y
                    }
                    val startRootY = toRootY(down.position)
                    var lastRootY = startRootY
                    var pastSlop = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == activeId } ?: event.changes.firstOrNull()
                            if (change == null || !change.pressed) break
                            val curRootY = toRootY(change.position)
                            val deltaY = curRootY - lastRootY
                            lastRootY = curRootY
                            if (!pastSlop) {
                                val totalDy = curRootY - startRootY
                                if (abs(totalDy) >= viewConfiguration.touchSlop * 0.5f) {
                                    pastSlop = true
                                    change.consume()
                                    liveOnDragDeltaY(totalDy)
                                }
                            } else if (deltaY != 0f) {
                                change.consume()
                                liveOnDragDeltaY(deltaY)
                            }
                        }
                    } finally {
                        if (!pastSlop) {
                            liveOnTap()
                        } else {
                            liveOnDragFinish(lastRootY - startRootY)
                        }
                    }
                }
            }
            .testTag("tool_drawer_drag_close_handle"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(38.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(pillColor)
        )
    }
}
