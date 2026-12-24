package mihon.feature.bulktrack

/** Trackers whose series pages sources link to in descriptions, with an ID their search accepts. */
internal enum class TrackerLink(pattern: String) {
    MyAnimeList("""myanimelist\.net/manga/(\d+)"""),
    AniList("""anilist\.co/manga/(\d+)"""),
    MangaUpdates("""mangaupdates\.com/series(?:/|\.html\?id=)([0-9a-z]+)"""),
    MangaBaka("""mangabaka\.(?:org|dev)/(\d+)"""),
    Kitsu("""kitsu\.(?:app|io)/manga/(\d+)(?![\w-])"""),
    Shikimori("""shikimori\.(?:one|me|io)/mangas/[a-z]*(\d+)"""),
    Bangumi("""(?:bangumi\.tv|bgm\.tv|chii\.in)/subject/(\d+)"""),
    Hikka("""hikka\.io/manga/([0-9a-z-]+)"""),
    ;

    private val regex = Regex(pattern, RegexOption.IGNORE_CASE)

    /** Null unless [description] links to exactly one series on this tracker. */
    fun findId(description: String?): String? {
        val id = regex.findAll(description.orEmpty())
            .map { it.groupValues[1] }
            .distinct()
            .singleOrNull()
            ?: return null
        // Old MangaUpdates links have decimal IDs, newer ones base 36, which can also be all digits
        val isBase36 = this == MangaUpdates && !description.orEmpty().contains("series.html?id=$id")
        return if (isBase36) id.lowercase().toLongOrNull(36)?.toString() else id
    }
}
