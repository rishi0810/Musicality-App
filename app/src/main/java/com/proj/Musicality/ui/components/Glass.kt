package com.proj.Musicality.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/**
 * Glass look for controls that sit on artwork colors. It is built only from [tint], the color of
 * the text and icons on that surface, so it suits any artwork. [selection] fills it in, from 0 to 1;
 * content on a filled surface should use a color readable on [tint].
 */
fun Modifier.glass(shape: Shape, tint: Color = Color.White, selection: Float = 0f): Modifier {
    // Light text needs a slightly darker backing to stay readable on bright artwork colors.
    val scrim = if (tint.luminance() > 0.5f) Color.Black.copy(alpha = 0.16f) else Color.Transparent
    return this
        .clip(shape)
        .background(scrim)
        .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.18f), tint.copy(alpha = 0.07f))))
        .background(tint.copy(alpha = 0.92f * selection))
        .border(1.dp, Brush.verticalGradient(listOf(tint.copy(alpha = 0.42f), tint.copy(alpha = 0.12f))), shape)
}
