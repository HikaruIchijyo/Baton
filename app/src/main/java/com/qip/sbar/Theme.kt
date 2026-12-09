package com.qip.sbar

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val Bg = Color(0xFF060A13); val Bg2 = Color(0xFF0B1224)
val S1 = Color(0xFF0E1526); val S2 = Color(0xFF151E36); val S3 = Color(0xFF1D2948)
val Line = Color(0xFF26345C)
val Tx = Color(0xFFEAEEFA); val Mu = Color(0xFF8E9AB8); val Pr = Color(0xFF7AA7FF); val Pr2 = Color(0xFF5B8CFF); val On = Color(0xFF06142E)
val CS = Color(0xFFFF7A7A); val CB = Color(0xFFFFC46B); val CA = Color(0xFF6BE0B0); val CR = Color(0xFF7AA7FF)
val R14 = RoundedCornerShape(14.dp)
val Shapes18 = RoundedCornerShape(18.dp)

@Composable fun QipTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Pr, onPrimary = On, secondary = CA, background = Bg, onBackground = Tx,
        surface = S1, onSurface = Tx, surfaceVariant = S2, onSurfaceVariant = Mu,
        outline = Line, outlineVariant = Line, error = CS,
        surfaceContainer = S2, surfaceContainerHigh = S3, surfaceContainerHighest = S3
    ),
    content = content
)
