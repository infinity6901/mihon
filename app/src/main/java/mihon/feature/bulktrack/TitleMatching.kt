package mihon.feature.bulktrack

import eu.kanade.tachiyomi.data.track.model.TrackSearch

private val BRACKETED = Regex("""\(([^()]*)\)|\[([^\[\]]*)]|\{([^{}]*)\}|（([^（）]*)）|【([^【】]*)】""")
private val CREATOR_SEPARATOR = Regex("""[,&/;]""")

/** Sources append authors and other notes in brackets, which trackers don't have in their titles. */
internal fun String.withoutBrackets(): String {
    return replace(BRACKETED, " ")
        .replace(Regex("""\s+"""), " ")
        .trim()
        .ifEmpty { this }
}

internal fun String.normalizedTitle(): String = withoutBrackets().lowercase().filter { it.isLetterOrDigit() }

/**
 * The only result with one of [titles], ignoring novels. If several series share the title, the only one by one of
 * [creators] or by whoever is named in brackets in [titles].
 */
internal fun findExactMatch(titles: List<String>, creators: List<String>, results: List<TrackSearch>): TrackSearch? {
    val wanted = titles.map { it.normalizedTitle() }.toSet()
    val comics = results.filterNot { it.publishing_type.contains("novel", ignoreCase = true) }
    // A series' main title says more than another's alternative one, so those only count if no main title matches
    val matches = comics.filter { it.title.normalizedTitle() in wanted }.ifEmpty {
        comics.filter { result -> result.alternative_titles.any { it.normalizedTitle() in wanted } }
    }
    if (matches.size <= 1) return matches.firstOrNull()

    val bracketed = titles.flatMap { title ->
        BRACKETED.findAll(title).map { match -> match.groupValues.drop(1).joinToString("") }.toList()
    }
    val names = (creators + bracketed)
        .flatMap { it.split(CREATOR_SEPARATOR) }
        .map { it.normalizedName() }
        .filter { it.isNotEmpty() }
        .toSet()
    return matches.singleOrNull { match ->
        (match.authors + match.artists).any { it.normalizedName() in names }
    }
}

private fun String.normalizedName() = lowercase().filter { it.isLetterOrDigit() }
