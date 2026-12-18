package tech.mmarca.openlink

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class OpenLinkObservationTest {

    private fun obs(at: Long, key: String = "sleep.rating", value: Double = 4.0) = OpenLinkObservation(key, at, value)

    @Test
    fun `a page holds the observations after the time asked, oldest first`() {
        val page = OpenLinkObservation.page(listOf(obs(5), obs(1), obs(3)), key = null, sinceMillis = 1)

        assertThat(page.map { it.atMillis }).containsExactly(3L, 5L).inOrder()
    }

    @Test
    fun `a key asks for its own observations, null for all`() {
        val all = listOf(obs(1), obs(2, "sleep.alarm_set", 1.0), obs(3))

        assertThat(OpenLinkObservation.page(all, "sleep.alarm_set", 0).map { it.atMillis }).containsExactly(2L)
        assertThat(OpenLinkObservation.page(all, "stress.window", 0)).isEmpty()
        assertThat(OpenLinkObservation.page(all, null, 0)).hasSize(3)
    }

    @Test
    fun `one without a key or a number is left out`() {
        val page = OpenLinkObservation.page(listOf(obs(1, key = ""), obs(2, value = Double.NaN), obs(3)), null, 0)

        assertThat(page.map { it.atMillis }).containsExactly(3L)
    }

    @Test
    fun `a full page keeps every observation of its last time, so a cursor loses none`() {
        val rows = (1..OpenLinkObservation.MAX_PER_ANSWER).map { obs(it.toLong()) } +
            obs(OpenLinkObservation.MAX_PER_ANSWER.toLong(), "sleep.alarm_set") + obs(OpenLinkObservation.MAX_PER_ANSWER + 1L)

        val page = OpenLinkObservation.page(rows, null, 0)

        assertThat(page).hasSize(OpenLinkObservation.MAX_PER_ANSWER + 1)
        assertThat(page.last().atMillis).isEqualTo(OpenLinkObservation.MAX_PER_ANSWER.toLong())
    }
}
