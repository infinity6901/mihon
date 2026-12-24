package mihon.feature.bulktrack

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class TrackerLinkTest {

    private val description = """
        **Links:**
        - [MyAnimeList](https://myanimelist.net/manga/123/Some_Title)
        - [AniList](https://anilist.co/manga/456)
        - [MangaUpdates](https://www.mangaupdates.com/series/10/some-title)
    """.trimIndent()

    @Test
    fun `reads IDs from links`() {
        TrackerLink.MyAnimeList.findId(description) shouldBe "123"
        TrackerLink.AniList.findId(description) shouldBe "456"
        TrackerLink.MangaUpdates.findId(description) shouldBe "36"
        TrackerLink.Kitsu.findId(description) shouldBe null
    }

    @Test
    fun `keeps decimal IDs of old MangaUpdates links`() {
        TrackerLink.MangaUpdates.findId("https://www.mangaupdates.com/series.html?id=10") shouldBe "10"
    }

    @Test
    fun `ignores links to several series`() {
        TrackerLink.AniList.findId("https://anilist.co/manga/1 https://anilist.co/manga/2") shouldBe null
    }
}
