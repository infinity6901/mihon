package mihon.feature.bulktrack

import eu.kanade.tachiyomi.data.track.model.TrackSearch
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class TitleMatchingTest {

    private val oneShot = result(1, "Hero Killer", "Daiki Kase")
    private val manhwa = result(2, "Hero Killer", "Beolkkul")

    @Test
    fun `removes brackets and their contents`() {
        "Hero Killer (Beolkkul)".withoutBrackets() shouldBe "Hero Killer"
        "[Official] Hero Killer 【Color】".withoutBrackets() shouldBe "Hero Killer"
        "(Oshi no Ko)".withoutBrackets() shouldBe "(Oshi no Ko)"
    }

    @Test
    fun `matches a title followed by brackets`() {
        findExactMatch(listOf("Hero Killer (Color)"), emptyList(), listOf(manhwa)) shouldBe manhwa
    }

    @Test
    fun `tells apart series with the same title by who is in brackets`() {
        findExactMatch(listOf("Hero Killer (Beolkkul)"), emptyList(), listOf(oneShot, manhwa)) shouldBe manhwa
    }

    @Test
    fun `leaves the choice open when the creator is unknown`() {
        findExactMatch(listOf("Hero Killer"), emptyList(), listOf(oneShot, manhwa)) shouldBe null
    }

    @Test
    fun `matches one of the tracker's alternative titles`() {
        val series = result(3, "Sal-ui", "Someone").apply { alternative_titles = listOf("Reason to Live") }
        findExactMatch(listOf("Reason to Live"), emptyList(), listOf(manhwa, series)) shouldBe series
    }

    @Test
    fun `prefers a main title over another series' alternative title`() {
        val other = result(3, "Another", "Someone").apply { alternative_titles = listOf("Hero Killer") }
        findExactMatch(listOf("Hero Killer"), emptyList(), listOf(other, manhwa)) shouldBe manhwa
    }

    private fun result(id: Long, name: String, author: String) = TrackSearch.create(1).apply {
        remote_id = id
        title = name
        authors = listOf(author)
    }
}
