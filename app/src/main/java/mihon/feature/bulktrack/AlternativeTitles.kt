package mihon.feature.bulktrack

private val HEADING = Regex(
    """^[\W_]*(?:alt(?:ernat(?:ive|e))?\.?\s*(?:names?|titles?)|associated names?|synonyms)\s*\**\s*(?::|$)[\s*_]*""",
    RegexOption.IGNORE_CASE,
)
private val BULLET = Regex("""^\s*(?:[-+•・]|\*(?!\*))\s*""")
// Sources escape Markdown characters in the names
private val ESCAPE = Regex("""\\(\p{Punct})""")
private val SEPARATOR = Regex("""\s*(?:[;|•]|\s/\s)\s*""")

/** Reads the other names some sources list in descriptions, after the heading or as a list below it. */
internal fun findAlternativeTitles(description: String?): List<String> {
    val lines = description.orEmpty().lines()
    val start = lines.indexOfFirst { HEADING.containsMatchIn(it) }
    if (start == -1) return emptyList()

    val inline = lines[start].replaceFirst(HEADING, "")
    val listed = lines.drop(start + 1)
        .dropWhile { it.isBlank() }
        .takeWhile { BULLET.containsMatchIn(it) }
        .map { it.replaceFirst(BULLET, "") }

    return (inline.split(SEPARATOR) + listed)
        .map { it.replace(ESCAPE, "$1").trim() }
        .filter { title -> title.any { it.isLetterOrDigit() } }
        .distinct()
}
