package mihon.feature.bulktrack

import eu.kanade.tachiyomi.data.track.model.TrackSearch
import kotlinx.serialization.Serializable

@Serializable
internal data class SavedState(
    val entries: List<SavedEntry>,
    val batch: Set<EntryKey>,
    val addBatch: Set<EntryKey>,
    val private: Boolean,
)

/** A series can be in a session once per tracker. */
@Serializable
data class EntryKey(val trackerId: Long, val mangaId: Long)

@Serializable
internal data class SavedEntry(
    val trackerId: Long,
    val mangaId: Long,
    val status: BulkTrackManager.Status,
    val match: SavedMatch?,
    val matchedBy: BulkTrackManager.MatchedBy? = null,
    val results: List<SavedMatch>,
    val error: String?,
)

@Serializable
internal data class SavedMatch(
    val trackerId: Long,
    val remoteId: Long,
    val libraryId: Long?,
    val title: String,
    val totalChapters: Long,
    val score: Double,
    val private: Boolean,
    val trackingUrl: String,
    val coverUrl: String,
    val summary: String,
    val publishingStatus: String,
    val publishingType: String,
    val startDate: String,
    val authors: List<String>,
    val artists: List<String>,
)

internal fun TrackSearch.toSaved() = SavedMatch(
    trackerId = tracker_id,
    remoteId = remote_id,
    libraryId = library_id,
    title = title,
    totalChapters = total_chapters,
    score = score,
    private = private,
    trackingUrl = tracking_url,
    coverUrl = cover_url,
    summary = summary,
    publishingStatus = publishing_status,
    publishingType = publishing_type,
    startDate = start_date,
    authors = authors,
    artists = artists,
)

internal fun SavedMatch.toTrackSearch() = TrackSearch.create(trackerId).also {
    it.remote_id = remoteId
    it.library_id = libraryId
    it.title = title
    it.total_chapters = totalChapters
    it.score = score
    it.private = private
    it.tracking_url = trackingUrl
    it.cover_url = coverUrl
    it.summary = summary
    it.publishing_status = publishingStatus
    it.publishing_type = publishingType
    it.start_date = startDate
    it.authors = authors
    it.artists = artists
}
