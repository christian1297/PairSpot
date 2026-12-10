package io.github.christian1297.pairspot.starter.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.christian1297.pairspot.starter.R

/** Content of the status card. [progress] shows a spinner instead of the icon. */
internal data class HeroModel(
    @param:DrawableRes val icon: Int,
    val title: String,
    val text: String? = null,
    val container: Color,
    val content: Color,
    val progress: Boolean = false,
    val overline: String? = null,
    /** Errors are announced at once, everything else politely. */
    val urgent: Boolean = false,
)

/** Large status card at the top, as in PairSpot: the essentials at a glance. */
@Composable
internal fun StatusHero(hero: HeroModel) {
    // One card that changes in place: colors blend, icon and texts fade. The spinner stays while only
    // the step text changes, and there is a single node for TalkBack at any time.
    val colorSpec = tween<Color>(FADE_MS)
    val container by animateColorAsState(hero.container, colorSpec, label = "container")
    val content by animateColorAsState(hero.content, colorSpec, label = "content")
    Card(colors = CardDefaults.cardColors(containerColor = container, contentColor = content)) {
        Row(
            Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {
                    heading()
                    liveRegion = if (hero.urgent) LiveRegionMode.Assertive else LiveRegionMode.Polite
                }
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(shape = CircleShape, color = content.copy(alpha = 0.12f)) {
                AnimatedContent(
                    targetState = if (hero.progress) 0 else hero.icon,
                    transitionSpec = { fadeThrough() },
                    label = "icon",
                    modifier = Modifier.padding(14.dp).size(36.dp),
                    contentAlignment = Alignment.Center,
                ) { icon ->
                    if (icon == 0) {
                        CircularProgressIndicator(Modifier.size(32.dp), color = content, strokeWidth = 3.dp)
                    } else {
                        Icon(painterResource(icon), contentDescription = null, tint = content)
                    }
                }
            }
            Spacer(Modifier.size(16.dp))
            // Constant height: an invisible title plus two text lines reserve the space, so the card
            // does not jump when the state changes; the actual text is centered within it.
            Box(contentAlignment = Alignment.CenterStart) {
                Column(Modifier.alpha(0f).clearAndSetSemantics {}) {
                    // During setup the step line is reserved too, so a failure text does not grow the card.
                    if (hero.overline != null) Text(" ", style = MaterialTheme.typography.labelLarge)
                    Text(" ", style = MaterialTheme.typography.titleLarge)
                    Text(" ", style = MaterialTheme.typography.bodyMedium, minLines = 2)
                }
                AnimatedContent(
                    targetState = Triple(hero.overline, hero.title, hero.text),
                    transitionSpec = { fadeThrough() },
                    label = "texts",
                ) { (overline, title, text) ->
                    Column {
                        overline?.let { Text(it, style = MaterialTheme.typography.labelLarge) }
                        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        text?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
        }
    }
}

/** Short Material "fade through": the old content fades out quickly, the new one fades in after it. */
internal const val FADE_MS = 200

internal fun fadeThrough(): ContentTransform =
    fadeIn(tween(FADE_MS, delayMillis = FADE_MS / 3)) togetherWith fadeOut(tween(FADE_MS / 3))

/** Card with a title row (optional action on the right) and content. */
@Composable
internal fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                )
                action?.invoke()
            }
            content()
        }
    }
}

/** A problem with an optional way to fix it; sits on an errorContainer card. */
@Composable
internal fun WarningItem(text: String, onOpen: (() -> Unit)?) {
    ListItem(
        leadingContent = { Icon(painterResource(R.drawable.ic_warning), contentDescription = null) },
        trailingContent = onOpen?.let { { TextButton(onClick = it) { Text(stringResource(R.string.button_open)) } } },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            headlineColor = MaterialTheme.colorScheme.onErrorContainer,
            leadingIconColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
    ) { Text(text) }
}

/**
 * One hint: icon, short title, optional detail. The text button sits below the text, not beside it,
 * so the text keeps the full width and does not break into ragged lines.
 */
@Composable
internal fun HintItem(@DrawableRes icon: Int, title: String, detail: String?, action: String?, onAction: () -> Unit) {
    ListItem(
        leadingContent = { Icon(painterResource(icon), contentDescription = null) },
        supportingContent = if (detail == null && action == null) null else {
            {
                Column {
                    detail?.let { Text(it) }
                    // Pulled left by the button's inner padding, so its label lines up with the text.
                    action?.let { TextButton(onClick = onAction, modifier = Modifier.offset(x = (-12).dp)) { Text(it) } }
                }
            }
        },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            leadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    ) { Text(title) }
}



/** List rows sit on cards, so they draw no background of their own. */
@Composable
internal fun transparentListItemColors() = ListItemDefaults.colors(containerColor = Color.Transparent)
