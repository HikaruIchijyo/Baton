package com.qip.sbar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Bg = Color(0xFF070B14); val S1 = Color(0xFF0E1524); val S2 = Color(0xFF151E33); val S3 = Color(0xFF1D2842)
val Tx = Color(0xFFE8ECF7); val Mu = Color(0xFF8B96B3); val Pr = Color(0xFF7AA7FF); val On = Color(0xFF06142E)
val CS = Color(0xFFFF7A7A); val CB = Color(0xFFFFC46B); val CA = Color(0xFF6BE0B0); val CR = Color(0xFF7AA7FF)

@Composable fun QipTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(primary = Pr, onPrimary = On, background = Bg, surface = S1, onSurface = Tx, onBackground = Tx, surfaceVariant = S2),
    content = content
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); enableEdgeToEdge()
        setContent { QipTheme { QipApp() } }
    }
}
