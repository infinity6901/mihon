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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.track.TrackerSearch
import eu.kanade.presentation.util.Screen
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource

/** Without [mangaIds], shows the session already there. */
class BulkTrackScreen(private val mangaIds: Collection<Long> = emptyList()) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val viewModel = metroViewModel<BulkTrackViewModel>()
        val manager = viewModel.manager
        val state by manager.state.collectAsState()
        var picked by rememberSaveable { mutableStateOf(mangaIds.isEmpty()) }
        var checked by rememberSaveable { mutableStateOf(emptyList<Long>()) }
        var choosingFor by remember { mutableStateOf<EntryKey?>(null) }
        // Held here so the list keeps its position while the search screen replaces it
        val listState = rememberLazyListState()

        val choosing = state.entries.find { it.key == choosingFor }
        val choosingTracker = choosing?.let { manager.tracker(it.trackerId) }
        if (choosing != null && choosingTracker != null) {
            val close = { choosingFor = null }
            val textFieldState = rememberTextFieldState(choosing.manga.title.withoutBrackets())
            var selected by remember(choosing.key) { mutableStateOf(choosing.match) }
            BackHandler(onBack = close)
            TrackerSearch(
                state = textFieldState,
                onDispatchQuery = {
                    val query = textFieldState.text.toString()
                    if (query.isNotBlank()) {
                        selected = null
                        manager.searchManually(choosing.key, query)
                    }
                },
                queryResult = when {
                    state.manualSearch == choosing.key -> null
                    choosing.results.isEmpty() && choosing.error != null -> Result.failure(Exception(choosing.error))
                    else -> Result.success(choosing.results)
                },
                selected = selected,
                onSelectedChange = { selected = it },
                onConfirmSelection = { private ->
                    selected?.let { manager.choose(choosing.key, it, private) }
                    close()
                },
                onDismissRequest = close,
                supportsPrivateTracking = choosingTracker.supportsPrivateTracking,
                confirmLabel = stringResource(MR.strings.bulk_track_select),
                onSkip = {
                    manager.choose(choosing.key, null)
                    close()
                },
            )
            return
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.bulk_track_title),
                    navigateUp = navigator::pop,
                    actions = {
                        if (picked && state.entries.isNotEmpty()) {
                            TextButton(onClick = manager::clear) {
                                Text(stringResource(MR.strings.bulk_track_clear))
                            }
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            },
            bottomBar = {
                val showPicker = !picked && state.loaded && viewModel.trackers.isNotEmpty()
                if (showPicker) {
                    Button(
                        onClick = {
                            manager.start(viewModel.trackers.filter { it.id in checked }, mangaIds)
                            picked = true
                        },
                        enabled = checked.isNotEmpty(),
                        modifier = Modifier
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .fillMaxWidth()
                            .padding(16.dp),
                    ) {
                        Text(stringResource(MR.strings.bulk_track_start))
                    }
                } else if (picked && state.entries.isNotEmpty()) {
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
                        val toggle = {
                            checked = if (tracker.id in checked) checked - tracker.id else checked + tracker.id
                        }
                        ListItem(
                            headlineContent = { Text(tracker.name) },
                            leadingContent = { Checkbox(checked = tracker.id in checked, onCheckedChange = null) },
                            modifier = Modifier.clickable(onClick = toggle),
                        )
                    }
                } else if (state.entries.isEmpty()) {
                    if (!state.preparing) {
                        item { ListItem(headlineContent = { Text(stringResource(MR.strings.bulk_track_empty)) }) }
                    }
                } else {
                    items(state.entries, key = { "${it.trackerId}-${it.manga.id}" }) { entry ->
                        BulkTrackItem(
                            entry = entry,
                            trackerName = manager.tracker(entry.trackerId)?.name.orEmpty(),
                            enabled = entry.status != BulkTrackManager.Status.Tracked &&
                                entry.status != BulkTrackManager.Status.Searching &&
                                entry.status != BulkTrackManager.Status.Queued,
                            onClick = { choosingFor = entry.key },
                        )
                    }
                }
            }
        }
    }
}
