package io.github.christian1297.pairspot.starter.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak

/**
 * Hyphenation and balanced lines: long words break cleanly instead of leaving a single word
 * alone on the last line, at any display width and font size.
 */
private fun TextStyle.readable() = copy(hyphens = Hyphens.Auto, lineBreak = LineBreak.Paragraph)

private val StarterTypography = Typography().run {
    copy(
        displayLarge = displayLarge.readable(),
        displayMedium = displayMedium.readable(),
        displaySmall = displaySmall.readable(),
        headlineLarge = headlineLarge.readable(),
        headlineMedium = headlineMedium.readable(),
        headlineSmall = headlineSmall.readable(),
        titleLarge = titleLarge.readable(),
        titleMedium = titleMedium.readable(),
        titleSmall = titleSmall.readable(),
        bodyLarge = bodyLarge.readable(),
        bodyMedium = bodyMedium.readable(),
        bodySmall = bodySmall.readable(),
        labelLarge = labelLarge.readable(),
        labelMedium = labelMedium.readable(),
        labelSmall = labelSmall.readable(),
    )
}

/** Material You: colors from the wallpaper (minSdk 36, so always available). */
@Composable
fun StarterTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val scheme = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    MaterialTheme(colorScheme = scheme, typography = StarterTypography, content = content)
}
