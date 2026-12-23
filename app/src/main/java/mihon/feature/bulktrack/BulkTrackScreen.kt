package mihon.feature.bulktrack

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
            LazyColumn(contentPadding = contentPadding) {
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

        state.entries.find { it.manga.id == choosingFor }?.let { entry ->
            var query by remember(entry.manga.id) { mutableStateOf(entry.manga.title) }
            AlertDialog(
                onDismissRequest = { choosingFor = null },
                title = { Text(entry.manga.title) },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextButton(
                            onClick = { viewModel.searchManually(entry.manga.id, query) },
                            enabled = query.isNotBlank() && entry.status != BulkTrackViewModel.Status.Searching,
                        ) {
                            Text(stringResource(MR.strings.action_search))
                        }
                        if (entry.results.isEmpty()) {
                            Text(entry.description())
                        }
                        entry.results.forEach { result ->
                            ListItem(
                                headlineContent = { Text(result.title) },
                                supportingContent = {
                                    Text(
                                        listOf(result.publishing_type, result.start_date)
                                            .filter { it.isNotBlank() }
                                            .joinToString(" • "),
                                    )
                                },
                                modifier = Modifier.clickable {
                                    viewModel.choose(entry.manga.id, result)
                                    choosingFor = null
                                },
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.choose(entry.manga.id, null)
                            choosingFor = null
                        },
                    ) {
                        Text(stringResource(MR.strings.bulk_track_skip))
                    }
                },
            )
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
