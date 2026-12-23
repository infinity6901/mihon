package mihon.feature.bulktrack

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.assistedMetroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.track.TrackerSearch
import eu.kanade.presentation.util.Screen
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource

class BulkTrackScreen(private val mangaIds: Collection<Long>) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val viewModel = assistedMetroViewModel<BulkTrackViewModel, BulkTrackViewModel.Factory> {
            create(mangaIds = mangaIds)
        }
        val state by viewModel.state.collectAsState()
        var choosingFor by remember { mutableStateOf<Long?>(null) }
        // Held here so the list keeps its position while the search screen replaces it
        val listState = rememberLazyListState()

        val choosing = state.entries.find { it.manga.id == choosingFor }
        val activeTracker = state.tracker
        if (choosing != null && activeTracker != null) {
            val close = { choosingFor = null }
            val textFieldState = rememberTextFieldState(choosing.manga.title)
            var selected by remember(choosing.manga.id) { mutableStateOf(choosing.match) }
            BackHandler(onBack = close)
            TrackerSearch(
                state = textFieldState,
                onDispatchQuery = {
                    val query = textFieldState.text.toString()
                    if (query.isNotBlank()) {
                        selected = null
                        viewModel.searchManually(choosing.manga.id, query)
                    }
                },
                queryResult = when (choosing.status) {
                    BulkTrackViewModel.Status.Searching -> null
                    BulkTrackViewModel.Status.Failed -> Result.failure(Exception())
                    else -> Result.success(choosing.results)
                },
                selected = selected,
                onSelectedChange = { selected = it },
                onConfirmSelection = { private ->
                    selected?.let { viewModel.choose(choosing.manga.id, it, private) }
                    close()
                },
                onDismissRequest = close,
                supportsPrivateTracking = activeTracker.supportsPrivateTracking,
                confirmLabel = stringResource(MR.strings.bulk_track_select),
                onSkip = {
                    viewModel.choose(choosing.manga.id, null)
                    close()
                },
            )
            return
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = state.tracker?.name ?: stringResource(MR.strings.action_track),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
            bottomBar = {
                if (state.tracker != null) {
                    Button(
                        onClick = viewModel::track,
                        enabled = !state.isBusy && state.matchedCount > 0,
                        modifier = Modifier
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .fillMaxWidth()
                            .padding(16.dp),
                    ) {
                        Text(stringResource(MR.strings.bulk_track_confirm, state.matchedCount))
                    }
                }
            },
        ) { contentPadding ->
            LazyColumn(state = listState, contentPadding = contentPadding) {
                if (state.tracker == null) {
                    if (viewModel.trackers.isEmpty()) {
                        item { ListItem(headlineContent = { Text(stringResource(MR.strings.bulk_track_no_tracker)) }) }
                    }
                    items(viewModel.trackers, key = { it.id }) { tracker ->
                        ListItem(
                            headlineContent = { Text(tracker.name) },
                            modifier = Modifier.clickable { viewModel.selectTracker(tracker) },
                        )
                    }
                } else {
                    items(state.entries, key = { it.manga.id }) { entry ->
                        ListItem(
                            headlineContent = { Text(entry.manga.title) },
                            supportingContent = { Text(entry.description()) },
                            modifier = Modifier.clickable(
                                enabled = !state.isAdding &&
                                    entry.status != BulkTrackViewModel.Status.Tracked &&
                                    entry.status != BulkTrackViewModel.Status.Searching,
                            ) { choosingFor = entry.manga.id },
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun BulkTrackViewModel.Entry.description(): String {
        return when (status) {
            BulkTrackViewModel.Status.Searching -> stringResource(MR.strings.bulk_track_searching)
            BulkTrackViewModel.Status.Matched -> "→ ${match?.title.orEmpty()}"
            BulkTrackViewModel.Status.Unmatched -> stringResource(MR.strings.bulk_track_unmatched)
            BulkTrackViewModel.Status.Tracked -> stringResource(MR.strings.bulk_track_tracked)
            BulkTrackViewModel.Status.Failed -> stringResource(MR.strings.bulk_track_failed)
        }
    }
}
