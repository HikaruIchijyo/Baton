package com.qip.sbar

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Stream style (see DESIGN.md). Glass tokens are translucent white over the glow backdrop.
val Bg = Color(0xFF0B0C0F); val Bg2 = Color(0xFF101216)
val S1 = Color(0x12FFFFFF); val S2 = Color(0x1AFFFFFF); val S3 = Color(0x24FFFFFF)
val Line = Color(0x29FFFFFF)
val Tx = Color(0xFFF5F1E8); val Mu = Color(0xFFA3A597)
val Pr = Color(0xFFC7F24A); val Pr2 = Color(0xFFC7F24A); val On = Color(0xFF0B0C0F)   // Pandan accent: interactive/selected only
val CS = Color(0xFFFF6A4D)   // coral: needs attention / critical
val CB = Color(0xFFFBBF24)   // amber: warning only
val CA = Color(0xFF4ADE80)   // green: ok / stable / done
val CR = Color(0xFF60A5FA)   // blue
/** S-B-A-R identity colours: small tiles only. */
val SBAR = listOf(Color(0xFFA78BFA), Color(0xFF60A5FA), Color(0xFF2DD4BF), Color(0xFFF472B6))
val GlassEdge = Brush.verticalGradient(listOf(Color(0x4DFFFFFF), Color(0x0FFFFFFF)))
val R14 = RoundedCornerShape(16.dp)
val Shapes18 = RoundedCornerShape(24.dp)

val Figtree = FontFamily(
    Font(R.font.figtree_regular, FontWeight.Normal), Font(R.font.figtree_regular, FontWeight.Medium),
    Font(R.font.figtree_semibold, FontWeight.SemiBold), Font(R.font.figtree_semibold, FontWeight.Bold)
)
val Display = FontFamily(
    Font(R.font.bricolage_bold, FontWeight.SemiBold), Font(R.font.bricolage_bold, FontWeight.Bold), Font(R.font.bricolage_bold, FontWeight.ExtraBold)
)
private fun st(sz: Int, ln: Int, w: FontWeight, tr: Float = 0f, f: FontFamily = Figtree) =
    TextStyle(fontFamily = f, fontSize = sz.sp, lineHeight = ln.sp, fontWeight = w, letterSpacing = tr.sp, fontFeatureSettings = "tnum")
val StreamTypography = Typography(
    displaySmall = st(40, 44, FontWeight.Bold, -1f, Display), headlineMedium = st(34, 38, FontWeight.Bold, -.8f, Display),
    headlineSmall = st(26, 31, FontWeight.Bold, -.5f, Display), titleLarge = st(22, 28, FontWeight.Bold, -.3f, Display),
    titleMedium = st(16, 22, FontWeight.SemiBold), titleSmall = st(14, 20, FontWeight.SemiBold, .1f),
    bodyLarge = st(16, 24, FontWeight.Normal), bodyMedium = st(14, 20, FontWeight.Normal), bodySmall = st(12, 16, FontWeight.Normal, .1f),
    labelLarge = st(14, 20, FontWeight.Medium), labelMedium = st(12, 16, FontWeight.Medium, .2f), labelSmall = st(11, 14, FontWeight.SemiBold, .9f)
)

/** Soft radial glows (accent top-left, violet right, cyan bottom): the backdrop behind glass cards. */
fun Modifier.glowBackdrop(primary: Color, strength: Float = 1f): Modifier = drawBehind {
    val w = size.width; val h = size.height
    drawRect(Brush.radialGradient(listOf(primary.copy(alpha = .30f * strength), Color.Transparent), Offset(w * .12f, h * .06f), w * .95f))
    drawRect(Brush.radialGradient(listOf(Color(0xFF7B5CFF).copy(alpha = .26f * strength), Color.Transparent), Offset(w * .98f, h * .34f), w * .95f))
    drawRect(Brush.radialGradient(listOf(Color(0xFF00A6C8).copy(alpha = .20f * strength), Color.Transparent), Offset(w * .28f, h), w * 1.05f))
}

@Composable fun QipTheme(content: @Composable () -> Unit) = MaterialTheme(
    // Menus and dialogs stay opaque (surfaceContainer*), only cards/chips are glass.
    colorScheme = darkColorScheme(
        primary = Pr, onPrimary = On, primaryContainer = Color(0xFF2F3E10), onPrimaryContainer = Color(0xFFDFF59A),
        secondary = Color(0xFFB8BBA9), onSecondary = Color(0xFF1E2014),
        background = Bg, onBackground = Tx, surface = Bg, onSurface = Tx,
        surfaceVariant = Color(0xFF1C1F26), onSurfaceVariant = Mu, outline = Color(0xFF6E7068), outlineVariant = Color(0xFF262930),
        surfaceContainerLowest = Color(0xFF08090B), surfaceContainerLow = Color(0xFF14161B), surfaceContainer = Color(0xFF1A1D23),
        surfaceContainerHigh = Color(0xFF1C1F26), surfaceContainerHighest = Color(0xFF252830), error = Color(0xFFFF8A73)
    ),
    typography = StreamTypography, content = content
)
