package io.github.christian1297.pairspot.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.christian1297.pairspot.R

/** On wide displays (tablets, foldables, landscape) the content does not stretch over the full width. */
private val MAX_CONTENT_WIDTH = 640.dp

internal enum class Page { MAIN, HELP, LICENSES }

/** Root of the UI: top bar, page switching (main, help, licenses) and the setup before that. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PairSpotApp(model: UiModel, actions: UiActions) {
    val snackbar = remember { SnackbarHostState() }
    val refreshedText = stringResource(R.string.refreshed)
    LaunchedEffect(model.refreshedCount) {
        if (model.refreshedCount > 0) {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(refreshedText, duration = SnackbarDuration.Short)
        }
    }
    var page by rememberSaveable { mutableStateOf(Page.MAIN) }
    BackHandler(enabled = page != Page.MAIN) { page = Page.MAIN }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (page != Page.MAIN) {
                        IconButton(onClick = { page = Page.MAIN }) {
                            Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.button_back))
                        }
                    }
                },
                title = {
                    Text(
                        stringResource(
                            when (page) {
                                Page.MAIN -> R.string.app_name
                                Page.HELP -> R.string.button_help
                                Page.LICENSES -> R.string.button_licenses
                            },
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    if (model.setupDone && page == Page.MAIN) {
                        IconButton(onClick = actions::refreshWithFeedback, enabled = !model.refreshing) {
                            if (model.refreshing) {
                                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                            } else {
                                Icon(painterResource(R.drawable.ic_refresh), stringResource(R.string.button_refresh))
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = MAX_CONTENT_WIDTH)) {
                when {
                    page == Page.HELP -> HelpScreen(padding)
                    page == Page.LICENSES -> LicensesScreen(padding)
                    model.setupDone -> MainScreen(model, actions, padding, onOpen = { page = it })
                    else -> SetupScreen(model, actions, padding)
                }
            }
        }
    }
}
