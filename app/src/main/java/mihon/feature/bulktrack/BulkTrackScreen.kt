package mihon.feature.bulktrack

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.track.TrackerSearch
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.util.system.toast
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource

/** Without [mangaIds], shows the session already there. */
class BulkTrackScreen(private val mangaIds: Collection<Long> = emptyList()) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val viewModel = metroViewModel<BulkTrackViewModel>()
        val manager = viewModel.manager
        val state by manager.state.collectAsState()
        var picked by rememberSaveable { mutableStateOf(mangaIds.isEmpty()) }
        LaunchedEffect(state.loaded) {
            if (state.loaded && !picked && state.isBusy) {
                picked = true
                context.toast(MR.strings.bulk_track_busy)
            }
        }
        val activeTracker = manager.tracker().takeIf { picked }
        var choosingFor by remember { mutableStateOf<Long?>(null) }
        // Held here so the list keeps its position while the search screen replaces it
        val listState = rememberLazyListState()

        val choosing = state.entries.find { it.manga.id == choosingFor }
        if (choosing != null && activeTracker != null) {
            val close = { choosingFor = null }
            val textFieldState = rememberTextFieldState(choosing.manga.title.withoutBrackets())
            var selected by remember(choosing.manga.id) { mutableStateOf(choosing.match) }
            BackHandler(onBack = close)
            TrackerSearch(
                state = textFieldState,
                onDispatchQuery = {
                    val query = textFieldState.text.toString()
                    if (query.isNotBlank()) {
                        selected = null
                        manager.searchManually(choosing.manga.id, query)
                    }
                },
                queryResult = when {
                    state.manualSearch == choosing.manga.id -> null
                    choosing.results.isEmpty() && choosing.error != null -> Result.failure(Exception(choosing.error))
                    else -> Result.success(choosing.results)
                },
                selected = selected,
                onSelectedChange = { selected = it },
                onConfirmSelection = { private ->
                    selected?.let { manager.choose(choosing.manga.id, it, private) }
                    close()
                },
                onDismissRequest = close,
                supportsPrivateTracking = activeTracker.supportsPrivateTracking,
                confirmLabel = stringResource(MR.strings.bulk_track_select),
                onSkip = {
                    manager.choose(choosing.manga.id, null)
                    close()
                },
            )
            return
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = activeTracker?.name ?: stringResource(MR.strings.action_track),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
            bottomBar = {
                if (activeTracker != null) {
                    Column(
                        modifier = Modifier
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (!state.isBusy && (state.failedCount > 0 || state.trackedCount > 0)) {
                            Text(
                                stringResource(MR.strings.bulk_track_result, state.trackedCount, state.failedCount),
                            )
                        }
                        if (!state.isBusy && state.failedCount > 0) {
                            TextButton(onClick = manager::retryFailed) {
                                Text(stringResource(MR.strings.bulk_track_retry))
                            }
                        }
                        Button(
                            onClick = manager::track,
                            enabled = !state.isBusy && state.matchedCount > 0,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(MR.strings.bulk_track_confirm, state.matchedCount))
                        }
                    }
                }
            },
        ) { contentPadding ->
            LazyColumn(state = listState, contentPadding = contentPadding) {
                if (!state.loaded) return@LazyColumn
                if (!picked) {
                    if (viewModel.trackers.isEmpty()) {
                        item { ListItem(headlineContent = { Text(stringResource(MR.strings.bulk_track_no_tracker)) }) }
                    }
                    items(viewModel.trackers, key = { it.id }) { tracker ->
                        ListItem(
                            headlineContent = { Text(tracker.name) },
                            modifier = Modifier.clickable {
                                manager.start(tracker, mangaIds)
                                picked = true
                            },
                        )
                    }
                } else if (activeTracker == null) {
                    item { ListItem(headlineContent = { Text(stringResource(MR.strings.bulk_track_empty)) }) }
                } else {
                    items(state.entries, key = { it.manga.id }) { entry ->
                        BulkTrackItem(
                            entry = entry,
                            enabled = entry.status != BulkTrackManager.Status.Tracked &&
                                entry.status != BulkTrackManager.Status.Searching &&
                                entry.status != BulkTrackManager.Status.Queued,
                            onClick = { choosingFor = entry.manga.id },
                        )
                    }
                }
            }
        }
    }
}
