package com.williamsfyi.clock.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Post's orange as a full Material 3 scheme (seed #B3330C), shared with Post, Post Calendar and Post Contacts. */
object PostScheme {
    val light: ColorScheme = lightColorScheme(
        primary = Color(0xFFB3330C), onPrimary = Color.White, primaryContainer = Color(0xFFFFDBCF), onPrimaryContainer = Color(0xFF3A0B00),
        inversePrimary = Color(0xFFFFB59A),
        secondary = Color(0xFF77574C), onSecondary = Color.White, secondaryContainer = Color(0xFFFFDBCF), onSecondaryContainer = Color(0xFF2C160D),
        tertiary = Color(0xFF6A5F2F), onTertiary = Color.White, tertiaryContainer = Color(0xFFF3E3A7), onTertiaryContainer = Color(0xFF221B00),
        background = Color(0xFFFFF8F6), onBackground = Color(0xFF231917),
        surface = Color(0xFFFFF8F6), onSurface = Color(0xFF231917), surfaceVariant = Color(0xFFF5DED7), onSurfaceVariant = Color(0xFF53433F),
        surfaceTint = Color(0xFFB3330C), inverseSurface = Color(0xFF392E2B), inverseOnSurface = Color(0xFFFFEDE8),
        error = Color(0xFFBA1A1A), onError = Color.White, errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
        outline = Color(0xFF85736E), outlineVariant = Color(0xFFD8C2BB), scrim = Color.Black,
        surfaceBright = Color(0xFFFFF8F6), surfaceDim = Color(0xFFE8D6D2),
        surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFFF1ED), surfaceContainer = Color(0xFFFCEAE5),
        surfaceContainerHigh = Color(0xFFF7E4DF), surfaceContainerHighest = Color(0xFFF1DFDA),
    )
    val dark: ColorScheme = darkColorScheme(
        primary = Color(0xFFFFB59A), onPrimary = Color(0xFF5C1900), primaryContainer = Color(0xFF842400), onPrimaryContainer = Color(0xFFFFDBCF),
        inversePrimary = Color(0xFFB3330C),
        secondary = Color(0xFFE7BDB0), onSecondary = Color(0xFF442A20), secondaryContainer = Color(0xFF5D4035), onSecondaryContainer = Color(0xFFFFDBCF),
        tertiary = Color(0xFFD6C68D), onTertiary = Color(0xFF393005), tertiaryContainer = Color(0xFF51461A), onTertiaryContainer = Color(0xFFF3E3A7),
        background = Color(0xFF19120F), onBackground = Color(0xFFF1DFDA),
        surface = Color(0xFF19120F), onSurface = Color(0xFFF1DFDA), surfaceVariant = Color(0xFF53433F), onSurfaceVariant = Color(0xFFD8C2BB),
        surfaceTint = Color(0xFFFFB59A), inverseSurface = Color(0xFFF1DFDA), inverseOnSurface = Color(0xFF392E2B),
        error = Color(0xFFFFB4AB), onError = Color(0xFF690005), errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
        outline = Color(0xFFA08C87), outlineVariant = Color(0xFF53433F), scrim = Color.Black,
        surfaceBright = Color(0xFF423733), surfaceDim = Color(0xFF19120F),
        surfaceContainerLowest = Color(0xFF140C0A), surfaceContainerLow = Color(0xFF231917), surfaceContainer = Color(0xFF271D1B),
        surfaceContainerHigh = Color(0xFF322825), surfaceContainerHighest = Color(0xFF3D3230),
    )
}

/** Colours of Clock itself: the railway face, and the green/red of the fastest and slowest lap. */
object ClockColors {
    val faceRim = listOf(Color(0xFFF4F5F7), Color(0xFFB9BCC3))
    val face = Color.White
    val ink = Color(0xFF111111)
    val seconds = Color(0xFFE8453C)
    val nightFace = Color(0xFF2B2D31)
    val nightRim = listOf(Color(0xFF4A4C52), Color(0xFF1F2023))
    val nightInk = Color(0xFFF1F1F1)
    val fastest = Color(0xFF34A853)
    val slowest = Color(0xFFE8453C)
    val sleep = Color(0xFFF2A33A)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PostClockTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialExpressiveTheme(colorScheme = if (dark) PostScheme.dark else PostScheme.light, motionScheme = MotionScheme.expressive(), typography = PostTypography, content = content)
}
