package mihon.feature.bulktrack

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.core.util.AtomicFile
import androidx.work.ExistingWorkPolicy
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.track.interactor.AddTracks
import eu.kanade.tachiyomi.data.track.Tracker
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.anilist.Anilist
import eu.kanade.tachiyomi.data.track.bangumi.Bangumi
import eu.kanade.tachiyomi.data.track.hikka.Hikka
import eu.kanade.tachiyomi.data.track.kitsu.Kitsu
import eu.kanade.tachiyomi.data.track.mangabaka.MangaBaka
import eu.kanade.tachiyomi.data.track.mangaupdates.MangaUpdates
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import eu.kanade.tachiyomi.data.track.myanimelist.MyAnimeList
import eu.kanade.tachiyomi.data.track.shikimori.Shikimori
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import logcat.LogPriority
import mihon.core.metro.AppCoroutineScope
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.i18n.MR
import java.io.File
import kotlin.time.Duration.Companion.seconds

/**
 * Holds the bulk tracking session, so it outlives the screen and, through a file, the process.
 * [BulkTrackWorker] does the pending searches and adds.
 */
@Inject
@SingleIn(AppScope::class)
class BulkTrackManager(
    private val context: Context,
    private val json: Json,
    private val getManga: GetManga,
    private val getTracks: GetTracks,
    private val getChaptersByMangaId: GetChaptersByMangaId,
    private val sourceManager: SourceManager,
    private val addTracks: AddTracks,
    private val trackerManager: TrackerManager,
    @AppCoroutineScope private val scope: CoroutineScope,
) {

    val state: StateFlow<State>
        field = MutableStateFlow(State())

    private var manualSearchJob: Job? = null

    private val file = AtomicFile(File(context.filesDir, "bulk_track.json"))

    private val restored = scope.async(Dispatchers.IO, start = CoroutineStart.LAZY) {
        state.value = load()
        scope.launch(Dispatchers.IO) { state.collect { save(it) } }
    }

    /** Must have returned before the session is read or changed. */
    suspend fun restore() {
        restored.await()
        // The worker may be gone, e.g. after a force stop
        if (state.value.hasPending) enqueue(ExistingWorkPolicy.KEEP)
    }

    fun tracker(id: Long): Tracker? = trackerManager.get(id)

    /** Adds [mangaIds] to the session, once for each of [trackers]. */
    fun start(trackers: List<Tracker>, mangaIds: Collection<Long>) {
        state.update { it.copy(preparing = true) }
        scope.launch(Dispatchers.IO) {
            val current = state.value.entries.associateBy { it.key }
            val added = mangaIds.flatMap { mangaId ->
                val tracked = getTracks.await(mangaId).map { it.trackerId }.toSet()
                trackers.mapNotNull { tracker ->
                    val old = current[EntryKey(tracker.id, mangaId)]
                    // A match that's still waiting, or was chosen by hand, must survive being selected again
                    if (old != null && old.status in KEPT_STATUSES) return@mapNotNull null
                    val status = if (tracker.id in tracked) Status.Tracked else Status.Searching
                    createEntry(tracker.id, mangaId, status)
                }
            }
            val keys = added.map { it.key }.toSet()
            val searching = added.filter { it.status == Status.Searching }.map { it.key }.toSet()
            state.update { state ->
                state.copy(
                    entries = (state.entries.filterNot { it.key in keys } + added)
                        .sortedWith(compareBy({ it.manga.title.lowercase() }, { it.trackerId })),
                    batch = if (state.hasPending) state.batch + searching else searching,
                    addBatch = if (state.hasPending) state.addBatch - keys else emptySet(),
                    preparing = false,
                )
            }
            enqueue(ExistingWorkPolicy.APPEND_OR_REPLACE)
        }
    }

    fun clear() {
        manualSearchJob?.cancel()
        context.workManager.cancelUniqueWork(WORK_NAME)
        state.value = State(loaded = true)
    }

    fun track() {
        if (state.value.isBusy) return
        val batch = state.value.entries.filter { it.status == Status.Matched }.map { it.key }.toSet()
        state.update { state ->
            state.copy(
                entries = state.entries.map { if (it.key in batch) it.copy(status = Status.Queued) else it },
                batch = batch,
                addBatch = batch,
            )
        }
        enqueue(ExistingWorkPolicy.APPEND_OR_REPLACE)
    }

    fun retryFailed() {
        if (state.value.isBusy) return
        val failed = state.value.entries.filter { it.status == Status.Failed }
        val adds = failed.filter { it.match != null }.map { it.key }.toSet()
        val batch = failed.map { it.key }.toSet()
        state.update { state ->
            state.copy(
                entries = state.entries.map {
                    when (it.key) {
                        in adds -> it.copy(status = Status.Queued, error = null)
                        in batch -> it.copy(status = Status.Searching, error = null)
                        else -> it
                    }
                },
                batch = batch,
                addBatch = adds,
            )
        }
        enqueue(ExistingWorkPolicy.APPEND_OR_REPLACE)
    }

    fun searchUnmatched() {
        if (state.value.isBusy) return
        val batch = state.value.entries.filter { it.status == Status.Unmatched }.map { it.key }.toSet()
        state.update { state ->
            state.copy(
                entries = state.entries.map { if (it.key in batch) it.copy(status = Status.Searching) else it },
                batch = batch,
                addBatch = emptySet(),
            )
        }
        enqueue(ExistingWorkPolicy.APPEND_OR_REPLACE)
    }

    fun setPrivate(private: Boolean) {
        state.update { it.copy(private = private) }
    }

    fun cancel() {
        context.workManager.cancelUniqueWork(WORK_NAME)
        val cancelled = context.stringResource(MR.strings.bulk_track_cancelled)
        state.update { state ->
            state.copy(
                entries = state.entries.map {
                    when (it.status) {
                        Status.Searching -> it.copy(status = Status.Failed, error = cancelled)
                        Status.Queued -> it.copy(status = Status.Matched)
                        else -> it
                    }
                },
            )
        }
    }

    /**
     * Does the pending searches and adds. Trackers are worked on at the same time, but each gets one request at a
     * time, as they rate limit their APIs.
     *
     * @return whether there was anything to do.
     */
    suspend fun processPending(onProgress: (State) -> Unit): Boolean {
        if (!state.value.hasPending) return false
        coroutineScope {
            trackerManager.trackers.forEach { launch { processPending(it.id, onProgress) } }
        }
        return true
    }

    private suspend fun processPending(trackerId: Long, onProgress: (State) -> Unit) {
        while (state.value.hasPending) {
            val current = state.value
            val entries = current.entries.filter { it.trackerId == trackerId }
            val entry = entries.firstOrNull { it.status == Status.Searching }
                ?: entries.firstOrNull { it.status == Status.Queued }
            if (entry == null) {
                // More may be added for this tracker while the others are still busy
                delay(REQUEST_DELAY)
                continue
            }
            onProgress(current)
            val tracker = tracker(trackerId)?.takeIf { it.isLoggedIn }
            if (tracker == null) {
                val error = context.stringResource(MR.strings.bulk_track_no_tracker)
                updateEntry(entry.key) { it.copy(status = Status.Failed, error = error) }
                continue
            }
            if (entry.status == Status.Searching) search(tracker, entry.manga) else add(tracker, entry)
            delay(REQUEST_DELAY)
        }
    }

    private suspend fun search(tracker: Tracker, manga: Manga) {
        try {
            val linked = findLinked(tracker, manga)
            val (match, results) = if (linked != null) {
                linked to listOf(linked)
            } else {
                searchByTitles(tracker, manga)
            }
            updateEntry(EntryKey(tracker.id, manga.id)) {
                it.copy(
                    status = if (match != null) Status.Matched else Status.Unmatched,
                    match = match,
                    matchedBy = when {
                        match == null -> null
                        linked != null -> MatchedBy.Link
                        else -> MatchedBy.Title
                    },
                    results = results,
                    error = null,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Could not search ${tracker.name} for ${manga.title}" }
            updateEntry(EntryKey(tracker.id, manga.id)) { it.copy(status = Status.Failed, error = e.describe()) }
        }
    }

    /** The series the source itself links to. Null to fall back to searching by title. */
    private suspend fun findLinked(tracker: Tracker, manga: Manga): TrackSearch? {
        val link = when (tracker) {
            is MyAnimeList -> TrackerLink.MyAnimeList
            is Anilist -> TrackerLink.AniList
            is MangaUpdates -> TrackerLink.MangaUpdates
            is MangaBaka -> TrackerLink.MangaBaka
            is Kitsu -> TrackerLink.Kitsu
            is Shikimori -> TrackerLink.Shikimori
            is Bangumi -> TrackerLink.Bangumi
            is Hikka -> TrackerLink.Hikka
            else -> return null
        }
        val id = link.findId(manga.description) ?: return null
        return try {
            tracker.search("id:$id").singleOrNull()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Could not look up ${tracker.name} ID $id for ${manga.title}" }
            null
        }.also {
            if (it == null) delay(REQUEST_DELAY)
        }
    }

    /** Returns the exact match, if any, and the results to choose from. */
    private suspend fun searchByTitles(tracker: Tracker, manga: Manga): Pair<TrackSearch?, List<TrackSearch>> {
        val alternatives = findAlternativeTitles(manga.description)
        val titles = listOf(manga.title) + alternatives
        val creators = listOfNotNull(manga.author, manga.artist)
        val results = tracker.search(manga.title.withoutBrackets())
        findExactMatch(titles, creators, results)?.let { return it to results }

        var fallback = results
        for (query in alternativeQueries(manga.title, alternatives)) {
            delay(REQUEST_DELAY)
            val found = tracker.search(query)
            findExactMatch(titles, creators, found)?.let { return it to found }
            if (fallback.isEmpty()) fallback = found
        }
        return null to fallback
    }

    private suspend fun add(tracker: Tracker, entry: Entry) {
        val mangaId = entry.manga.id
        try {
            // Binding modifies the track, so it gets its own copy
            val track = requireNotNull(entry.match).toSaved().toTrackSearch()
            track.manga_id = mangaId
            if (tracker.supportsPrivateTracking && state.value.private) track.private = true
            addTracks.bind(tracker, track, mangaId, keepStatus = true)
            updateEntry(entry.key) { it.copy(status = Status.Tracked, error = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Could not track ${entry.manga.title} on ${tracker.name}" }
            updateEntry(entry.key) { it.copy(status = Status.Failed, error = e.describe()) }
        }
    }

    fun searchManually(key: EntryKey, query: String) {
        val tracker = tracker(key.trackerId) ?: return
        manualSearchJob?.cancel()
        updateEntry(key) { it.copy(results = emptyList(), error = null) }
        state.update { it.copy(manualSearch = key) }
        manualSearchJob = scope.launch(Dispatchers.IO) {
            try {
                val results = tracker.search(query)
                updateEntry(key) {
                    it.copy(
                        status = when {
                            it.match != null -> Status.Matched
                            it.status == Status.Skipped -> Status.Skipped
                            else -> Status.Unmatched
                        },
                        results = results,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "Could not search ${tracker.name} for $query" }
                updateEntry(key) {
                    it.copy(status = if (it.match != null) Status.Matched else Status.Failed, error = e.describe())
                }
            }
            state.update { it.copy(manualSearch = null) }
        }
    }

    fun choose(key: EntryKey, result: TrackSearch?, private: Boolean = false) {
        result?.private = private
        updateEntry(key) {
            it.copy(
                status = if (result != null) Status.Matched else Status.Skipped,
                match = result,
                matchedBy = result?.let { MatchedBy.Choice },
                error = null,
            )
        }
    }

    private fun Exception.describe(): String = message ?: javaClass.simpleName

    private fun updateEntry(key: EntryKey, transform: (Entry) -> Entry) {
        state.update { state ->
            state.copy(entries = state.entries.map { if (it.key == key) transform(it) else it })
        }
    }

    private fun enqueue(policy: ExistingWorkPolicy) {
        BulkTrackWorker.enqueue(context.workManager, policy)
    }

    private suspend fun createEntry(trackerId: Long, mangaId: Long, status: Status): Entry? {
        val manga = getManga.await(mangaId) ?: return null
        val chapters = getChaptersByMangaId.await(mangaId, applyScanlatorFilter = true)
        return Entry(
            manga = manga,
            trackerId = trackerId,
            sourceName = sourceManager.getOrStub(manga.source).name,
            readCount = chapters.count { it.read },
            chapterCount = chapters.size,
            status = status,
        )
    }

    private suspend fun load(): State {
        return try {
            if (!file.baseFile.exists()) return State(loaded = true)
            val saved = json.decodeFromString<SavedState>(file.readFully().decodeToString())
            State(
                loaded = true,
                entries = saved.entries.mapNotNull { entry ->
                    createEntry(entry.trackerId, entry.mangaId, entry.status)?.copy(
                        match = entry.match?.toTrackSearch(),
                        matchedBy = entry.matchedBy,
                        results = entry.results.map { it.toTrackSearch() },
                        error = entry.error,
                    )
                },
                batch = saved.batch,
                addBatch = saved.addBatch,
                private = saved.private,
            )
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Could not restore the bulk tracking session" }
            State(loaded = true)
        }
    }

    private fun save(state: State) {
        val saved = SavedState(
            entries = state.entries.map { entry ->
                SavedEntry(
                    trackerId = entry.trackerId,
                    mangaId = entry.manga.id,
                    status = entry.status,
                    match = entry.match?.toSaved(),
                    matchedBy = entry.matchedBy,
                    results = entry.results.map { it.toSaved() },
                    error = entry.error,
                )
            },
            batch = state.batch,
            addBatch = state.addBatch,
            private = state.private,
        )
        try {
            val stream = file.startWrite()
            try {
                stream.write(json.encodeToString(saved).encodeToByteArray())
                file.finishWrite(stream)
            } catch (e: Exception) {
                file.failWrite(stream)
                throw e
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Could not save the bulk tracking session" }
        }
    }

    enum class Status { Searching, Matched, Unmatched, Skipped, Queued, Tracked, Failed }

    /** How [Entry.match] was found. */
    enum class MatchedBy { Link, Title, Choice }

    @Immutable
    data class Entry(
        val manga: Manga,
        val trackerId: Long,
        val sourceName: String,
        val readCount: Int,
        val chapterCount: Int,
        val status: Status,
        val match: TrackSearch? = null,
        val matchedBy: MatchedBy? = null,
        val results: List<TrackSearch> = emptyList(),
        val error: String? = null,
    ) {
        val key = EntryKey(trackerId, manga.id)
    }

    @Immutable
    data class State(
        val loaded: Boolean = false,
        val entries: List<Entry> = emptyList(),
        /** Entries of the run in progress, or of the last one. */
        val batch: Set<EntryKey> = emptySet(),
        /** The part of [batch] that was being added rather than only searched. */
        val addBatch: Set<EntryKey> = emptySet(),
        /** Adds every entry as private, on the trackers that support it. */
        val private: Boolean = false,
        val preparing: Boolean = false,
        val manualSearch: EntryKey? = null,
    ) {
        val hasPending = entries.any { it.status == Status.Searching || it.status == Status.Queued }
        val isBusy = preparing || hasPending
        val matchedCount = entries.count { it.status == Status.Matched }
        val trackedCount = entries.count { it.status == Status.Tracked && it.key in addBatch }
        val failedCount = entries.count { it.status == Status.Failed }
        val unmatchedCount = entries.count { it.status == Status.Unmatched }
    }

    companion object {
        const val WORK_NAME = "BulkTrack"

        // Most tracker clients don't throttle themselves, so bulk requests have to be spaced out
        private val REQUEST_DELAY = 1.seconds

        private val KEPT_STATUSES = setOf(Status.Searching, Status.Matched, Status.Queued)
    }
}
