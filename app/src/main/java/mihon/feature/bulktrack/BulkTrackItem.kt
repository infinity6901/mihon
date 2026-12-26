package mihon.feature.bulktrack

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.text.capitalize
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.toLowerCase
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.track.SearchResultItemDetails
import eu.kanade.tachiyomi.data.track.model.TrackSearch
import eu.kanade.tachiyomi.source.model.SManga
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.ArrowForward
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.secondaryItemAlpha

@Composable
internal fun BulkTrackItem(
    entry: BulkTrackManager.Entry,
    trackerName: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.clickable(enabled = enabled, onClick = onClick)) {
        Row(
            modifier = Modifier.padding(MaterialTheme.padding.medium),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            LibraryEntry(entry, Modifier.weight(1f))
            Icon(
                imageVector = MaterialSymbols.AutoMirroredRounded.ArrowForward,
                contentDescription = null,
                modifier = Modifier.align(Alignment.CenterVertically),
            )
            TrackerEntry(entry, trackerName, Modifier.weight(1f))
        }
        HorizontalDivider()
    }
}

@Composable
private fun LibraryEntry(entry: BulkTrackManager.Entry, modifier: Modifier) {
    val manga = entry.manga
    Column(modifier) {
        MangaCover.Book(data = manga, modifier = Modifier.fillMaxWidth())
        EntryTitle(manga.title)
        Creators(listOfNotNull(manga.author, manga.artist))
        SecondaryText(entry.sourceName)
        SearchResultItemDetails(
            title = stringResource(MR.strings.track_status),
            text = stringResource(
                when (manga.status) {
                    SManga.ONGOING.toLong() -> MR.strings.ongoing
                    SManga.COMPLETED.toLong() -> MR.strings.completed
                    SManga.LICENSED.toLong() -> MR.strings.licensed
                    SManga.PUBLISHING_FINISHED.toLong() -> MR.strings.publishing_finished
                    SManga.CANCELLED.toLong() -> MR.strings.cancelled
                    SManga.ON_HIATUS.toLong() -> MR.strings.on_hiatus
                    else -> MR.strings.unknown
                },
            ),
        )
        SearchResultItemDetails(
            title = stringResource(MR.strings.chapters),
            text = "${entry.readCount} / ${entry.chapterCount}",
        )
    }
}

@Composable
private fun TrackerEntry(entry: BulkTrackManager.Entry, trackerName: String, modifier: Modifier) {
    val match = entry.match
    Column(modifier) {
        Text(text = trackerName, style = MaterialTheme.typography.labelLarge)
        if (match != null) {
            Match(match)
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(MangaCover.Book.ratio),
                contentAlignment = Alignment.Center,
            ) {
                if (entry.status == BulkTrackManager.Status.Searching) CircularProgressIndicator()
            }
        }
        val note = when (entry.status) {
            BulkTrackManager.Status.Skipped -> MR.strings.bulk_track_skipped
            BulkTrackManager.Status.Searching -> MR.strings.bulk_track_searching
            BulkTrackManager.Status.Matched -> when (entry.matchedBy) {
                BulkTrackManager.MatchedBy.Link -> MR.strings.bulk_track_matched_link
                BulkTrackManager.MatchedBy.Title -> MR.strings.bulk_track_matched_title
                BulkTrackManager.MatchedBy.Choice -> MR.strings.bulk_track_matched_choice
                null -> null
            }
            BulkTrackManager.Status.Unmatched -> MR.strings.bulk_track_unmatched
            BulkTrackManager.Status.Queued -> MR.strings.bulk_track_queued
            BulkTrackManager.Status.Tracked -> MR.strings.bulk_track_tracked
            BulkTrackManager.Status.Failed -> MR.strings.bulk_track_failed
        }
        if (note != null) {
            Text(
                text = if (entry.status == BulkTrackManager.Status.Failed) {
                    stringResource(note, entry.error.orEmpty())
                } else {
                    stringResource(note)
                },
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleSmall,
            )
        }
    }
}

@Composable
private fun Match(match: TrackSearch) {
    val locale = LocalLocale.current
    val type = match.publishing_type.toLowerCase(locale).capitalize(locale)
    val status = match.publishing_status.toLowerCase(locale).capitalize(locale)

    MangaCover.Book(data = match.cover_url, modifier = Modifier.fillMaxWidth())
    EntryTitle(match.title)
    Creators(match.authors + match.artists)
    if (type.isNotBlank()) {
        SearchResultItemDetails(title = stringResource(MR.strings.track_type), text = type)
    }
    if (match.start_date.isNotBlank()) {
        SearchResultItemDetails(title = stringResource(MR.strings.label_started), text = match.start_date)
    }
    if (status.isNotBlank()) {
        SearchResultItemDetails(title = stringResource(MR.strings.track_status), text = status)
    }
    if (match.total_chapters > 0) {
        SearchResultItemDetails(title = stringResource(MR.strings.chapters), text = "${match.total_chapters}")
    }
    if (match.score != -1.0) {
        SearchResultItemDetails(title = stringResource(MR.strings.score), text = "${match.score}")
    }
}

@Composable
private fun EntryTitle(title: String) {
    Text(
        text = title,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.titleSmall,
    )
}

@Composable
private fun Creators(names: List<String>) {
    if (names.isNotEmpty()) SecondaryText(names.distinct().joinToString())
}

@Composable
private fun SecondaryText(text: String) {
    Text(
        text = text,
        modifier = Modifier.secondaryItemAlpha(),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodySmall,
    )
}
