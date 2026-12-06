package com.example.ui.theme

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import com.example.R

@Immutable
data class UiMotionSpecs(
    val panelEnterMs: Int = 220,
    val panelExitMs: Int = 180,
    val overlayFadeInMs: Int = 200,
    val overlayFadeOutMs: Int = 160,
    val dialogScaleFadeMs: Int = 200
) {
    fun panelEnterTransition(): EnterTransition =
        fadeIn(animationSpec = tween(durationMillis = panelEnterMs)) +
            slideInVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ) { it / 6 }

    fun panelExitTransition(): ExitTransition =
        fadeOut(animationSpec = tween(durationMillis = panelExitMs)) +
            slideOutVertically(animationSpec = tween(durationMillis = panelExitMs)) { it / 6 }

    fun overlayFadeInTransition(): EnterTransition =
        fadeIn(animationSpec = tween(durationMillis = overlayFadeInMs))

    fun overlayFadeOutTransition(): ExitTransition =
        fadeOut(animationSpec = tween(durationMillis = overlayFadeOutMs))
}

@Immutable
data class PackagedUiResourceSnapshot(
    @DrawableRes val threeDRotateIcon: Int = R.drawable.ic_3d_rotate,
    @DrawableRes val threeDScaleIcon: Int = R.drawable.ic_3d_scale,
    @DrawableRes val threeDSkewIcon: Int = R.drawable.ic_3d_skew
)

object UiResourceLoader {
    fun loadMotionSpecs(@Suppress("UNUSED_PARAMETER") context: Context? = null): UiMotionSpecs =
        UiMotionSpecs()

    fun packagedResourceSnapshot(): PackagedUiResourceSnapshot = PackagedUiResourceSnapshot()
}

@Composable
fun rememberUiMotionSpecs(): UiMotionSpecs = remember { UiResourceLoader.loadMotionSpecs() }
