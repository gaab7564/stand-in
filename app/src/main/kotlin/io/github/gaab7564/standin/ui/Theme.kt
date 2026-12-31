package io.github.gaab7564.standin.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gaab7564.standin.Store

/** Material You: the colors come from the wallpaper. */
@Composable
fun StandInTheme(store: Store, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val settings by store.settings.collectAsStateWithLifecycle()
    MaterialExpressiveTheme(
        colorScheme =
            when {
                !isSystemInDarkTheme() -> dynamicLightColorScheme(context)
                settings.pureBlack -> dynamicDarkColorScheme(context).onBlack()
                else -> dynamicDarkColorScheme(context)
            },
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}

/**
 * Cards are lighter than the background, whatever the wallpaper, so that their edges are visible.
 */
private fun ColorScheme.onBlack(): ColorScheme {
    // Colors are mixed by how bright they look, so less than 0.2 is hardly different from black.
    fun gray(brightness: Float) = lerp(Color.Black, onSurface, brightness)
    return copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceDim = Color.Black,
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = gray(0.18f),
        surfaceContainer = gray(0.22f),
        surfaceContainerHigh = gray(0.25f),
        surfaceContainerHighest = gray(0.29f),
    )
}
