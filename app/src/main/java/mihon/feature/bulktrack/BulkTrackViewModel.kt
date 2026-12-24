package mihon.feature.bulktrack

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactoryKey
import eu.kanade.domain.track.interactor.AddTracks
import eu.kanade.tachiyomi.data.track.EnhancedTracker
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.core.metro.AppCoroutineScope
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.interactor.GetTracks
import kotlin.time.Duration.Companion.seconds

@AssistedInject
class BulkTrackViewModel(
    @Assisted private val mangaIds: Collection<Long>,
    private val getManga: GetManga,
    private val getTracks: GetTracks,
    private val addTracks: AddTracks,
    private val getChaptersByMangaId: GetChaptersByMangaId,
    private val sourceManager: SourceManager,
    @AppCoroutineScope private val appScope: CoroutineScope,
    trackerManager: TrackerManager,
) : ViewModel() {

    @AssistedFactory
    @ManualViewModelAssistedFactoryKey
    @ContributesIntoMap(AppScope::class)
    interface Factory : ManualViewModelAssistedFactory {
        fun create(mangaIds: Collection<Long>): BulkTrackViewModel
    }

    // Enhanced trackers only work with their own sources and bind without searching
    val trackers = trackerManager.loggedInTrackers().filterNot { it is EnhancedTracker }

    val state: StateFlow<State>
        field = MutableStateFlow(State())

    private var job: Job? = null
    private var manualSearchJob: Job? = null

    fun selectTracker(tracker: Tracker) {
        job?.cancel()
        state.value = State(tracker = tracker)
        job = viewModelScope.launch(Dispatchers.IO) {
            val entries = mangaIds.mapNotNull { getManga.await(it) }
                .sortedBy { it.title.lowercase() }
                .map { manga ->
                    val tracked = getTracks.await(manga.id).any { it.trackerId == tracker.id }
                    val chapters = getChaptersByMangaId.await(manga.id, applyScanlatorFilter = true)
                    Entry(
                        manga = manga,
                        sourceName = sourceManager.getOrStub(manga.source).name,
                        readCount = chapters.count { it.read },
                        chapterCount = chapters.size,
                        status = if (tracked) Status.Tracked else Status.Searching,
                    )
                }
            state.update { it.copy(entries = entries) }

            entries.filter { it.status == Status.Searching }
                .forEach {
                    search(tracker, it.manga)
                    delay(REQUEST_DELAY)
                }
        }
    }

    // One at a time, as trackers rate limit their APIs
    private suspend fun search(tracker: Tracker, manga: Manga) {
        try {
            val results = tracker.search(manga.title)
            val match = findExactMatch(manga.title, results)
            updateEntry(manga.id) {
                it.copy(
                    status = if (match != null) Status.Matched else Status.Unmatched,
                    match = match,
                    results = results,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Could not search ${tracker.name} for ${manga.title}" }
            updateEntry(manga.id) { it.copy(status = Status.Failed, error = e) }
        }
    }

    private fun findExactMatch(title: String, results: List<TrackSearch>): TrackSearch? {
        val wanted = title.normalize()
        return results
            .filter { it.title.normalize() == wanted && !it.publishing_type.contains("novel", ignoreCase = true) }
            .singleOrNull()
    }

    private fun String.normalize() = lowercase().filter { it.isLetterOrDigit() }

    fun searchManually(mangaId: Long, query: String) {
        val tracker = state.value.tracker ?: return
        updateEntry(mangaId) { it.copy(status = Status.Searching, results = emptyList(), error = null) }
        manualSearchJob?.cancel()
        manualSearchJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val results = tracker.search(query)
                updateEntry(mangaId) { it.copy(status = it.statusForMatch(), results = results) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "Could not search ${tracker.name} for $query" }
                updateEntry(mangaId) {
                    it.copy(status = if (it.match != null) Status.Matched else Status.Failed, error = e)
                }
            }
        }
    }

    private fun Entry.statusForMatch() = if (match != null) Status.Matched else Status.Unmatched

    fun choose(mangaId: Long, result: TrackSearch?, private: Boolean = false) {
        result?.private = private
        updateEntry(mangaId) {
            it.copy(status = if (result != null) Status.Matched else Status.Unmatched, match = result)
        }
    }

    fun track() {
        val tracker = state.value.tracker ?: return
        if (state.value.isBusy) return
        state.update { it.copy(isAdding = true) }
        appScope.launch(Dispatchers.IO) {
            state.value.entries
                .filter { it.status == Status.Matched }
                .forEach { entry ->
                    val match = entry.match ?: return@forEach
                    val status = try {
                        match.manga_id = entry.manga.id
                        addTracks.bind(tracker, match, entry.manga.id)
                        Status.Tracked
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.WARN, e) { "Could not track ${entry.manga.title} on ${tracker.name}" }
                        Status.Failed
                    }
                    updateEntry(entry.manga.id) { it.copy(status = status) }
                    delay(REQUEST_DELAY)
                }
            state.update { it.copy(isAdding = false) }
        }
    }

    private fun updateEntry(mangaId: Long, transform: (Entry) -> Entry) {
        state.update { state ->
            state.copy(entries = state.entries.map { if (it.manga.id == mangaId) transform(it) else it })
        }
    }

    private companion object {
        // Most tracker clients don't throttle themselves, so bulk requests have to be spaced out
        val REQUEST_DELAY = 1.seconds
    }

    enum class Status { Searching, Matched, Unmatched, Tracked, Failed }

    @Immutable
    data class Entry(
        val manga: Manga,
        val sourceName: String,
        val readCount: Int,
        val chapterCount: Int,
        val status: Status,
        val match: TrackSearch? = null,
        val results: List<TrackSearch> = emptyList(),
        val error: Exception? = null,
    )

    @Immutable
    data class State(
        val tracker: Tracker? = null,
        val entries: List<Entry> = emptyList(),
        val isAdding: Boolean = false,
    ) {
        val isBusy = isAdding || entries.any { it.status == Status.Searching }
        val matchedCount = entries.count { it.status == Status.Matched }
    }
}
