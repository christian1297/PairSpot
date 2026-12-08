package io.github.christian1297.pairspot.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.christian1297.pairspot.R

private val HELP_SECTIONS = listOf(
    R.string.help_what_title to R.string.help_what_text,
    R.string.help_conditions_title to R.string.help_conditions_text,
    R.string.help_service_title to R.string.help_service_text,
    R.string.help_restart_title to R.string.help_restart_text,
    R.string.help_starter_title to R.string.help_starter_text,
    R.string.help_privacy_title to R.string.help_privacy_text,
)

private val PARAGRAPH_BREAK = Regex("\\n\\s*\\n")

@Composable
private fun TextPage(padding: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** "How PairSpot works". */
@Composable
internal fun HelpScreen(padding: PaddingValues) = TextPage(padding) {
    HELP_SECTIONS.forEach { (title, text) ->
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
    }
}

/** Own license (MIT) and the Apache 2.0 text of the bundled AndroidX/Compose libraries. */
@Composable
internal fun LicensesScreen(padding: PaddingValues) = TextPage(padding) {
    val resources = LocalResources.current
    // The license file is hard-wrapped at 80 columns; join each paragraph so it wraps to the screen.
    val paragraphs = remember(resources) {
        resources.openRawResource(R.raw.apache_2_0).bufferedReader().use { it.readText() }
            .split(PARAGRAPH_BREAK)
            .map { paragraph -> paragraph.lines().joinToString(" ") { it.trim() }.trim() }
            .filter { it.isNotEmpty() }
    }
    Text(stringResource(R.string.licenses_intro), style = MaterialTheme.typography.bodyLarge)
    Text(stringResource(R.string.licenses_components), style = MaterialTheme.typography.bodyLarge)
    HorizontalDivider()
    paragraphs.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
}
