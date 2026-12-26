package mihon.feature.bulktrack

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class AlternativeTitlesTest {

    @Test
    fun `reads a list below the heading`() {
        val description = """
            A story.

            **Alternative Names:**

            - Space Cheon-ma 3077
            * 우주천마 3077

            **Links:**
            - [AniList](https://anilist.co/manga/1)
        """.trimIndent()

        findAlternativeTitles(description) shouldBe listOf("Space Cheon-ma 3077", "우주천마 3077")
    }

    @Test
    fun `reads names after the heading`() {
        findAlternativeTitles("Alternative Titles: Jonjae; Reason to Live / Existence") shouldBe
            listOf("Jonjae", "Reason to Live", "Existence")
    }

    @Test
    fun `unescapes Markdown characters`() {
        findAlternativeTitles("""**Alternative Names:**\n- \[Color\] Jonjae\n- \*Two\*""".replace("\\n", "\n")) shouldBe
            listOf("[Color] Jonjae", "*Two*")
    }

    @Test
    fun `searches original and Latin names first`() {
        alternativeQueries("Existence", listOf("Existence (Kwang Jin)", "Істота", "Jonjae", "존재")) shouldBe
            listOf("존재", "Jonjae", "Істота")
    }

    @Test
    fun `ignores descriptions without the heading`() {
        findAlternativeTitles("Synonyms of power are everywhere.\n- Not a title") shouldBe emptyList()
    }
}
