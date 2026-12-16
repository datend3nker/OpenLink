package tech.mmarca.openlink

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class OpenLinkPlansTest {

    private val goal = "steps:d2000:d3000p240-299:d2000"

    @Test
    fun `a named plan of steps crosses`() {
        val plans = OpenLinkPlans(listOf(OpenLinkPlan("Intervals", goal)))

        assertThat(plans.valid()).isEqualTo(plans)
    }

    @Test
    fun `a plan holds the workout type it is for, or any`() {
        val plans = OpenLinkPlans(
            listOf(
                OpenLinkPlan("Any", goal),
                OpenLinkPlan("Run", goal, exerciseType = 56),
                OpenLinkPlan("Nonsense", goal, exerciseType = -2),
            ),
        )

        assertThat(plans.valid().plans.map { it.name to it.exerciseType })
            .containsExactly("Any" to OpenLinkPlan.ANY_TYPE, "Run" to 56)
    }

    @Test
    fun `only a plan of steps is a plan`() {
        val plans = OpenLinkPlans(
            listOf(
                OpenLinkPlan("Flat", "time:1800"),
                OpenLinkPlan("Pace", "pace:10000:3300"),
                OpenLinkPlan("Broken", "steps:x2000"),
                OpenLinkPlan("Good", goal),
            ),
        )

        assertThat(plans.valid().plans.map { it.name }).containsExactly("Good")
    }

    @Test
    fun `a name is one trimmed line of 24 characters`() {
        val plans = OpenLinkPlans(
            listOf(
                OpenLinkPlan("", goal),
                OpenLinkPlan(" padded ", goal),
                OpenLinkPlan("two\nlines", goal),
                OpenLinkPlan("x".repeat(25), goal),
                OpenLinkPlan("x".repeat(24), goal),
            ),
        )

        assertThat(plans.valid().plans.map { it.name }).containsExactly("x".repeat(24))
    }

    @Test
    fun `a second plan under a name is dropped and the list stops at eight`() {
        val same = OpenLinkPlans(listOf(OpenLinkPlan("A", goal), OpenLinkPlan("A", "steps:d1000")))
        val many = OpenLinkPlans((1..12).map { OpenLinkPlan("Plan $it", goal) })

        assertThat(same.valid().plans.map { it.goal }).containsExactly(goal)
        assertThat(many.valid().plans.map { it.name }).containsExactly(
            "Plan 1", "Plan 2", "Plan 3", "Plan 4", "Plan 5", "Plan 6", "Plan 7", "Plan 8",
        ).inOrder()
    }

    @Test
    fun `plans need version 6`() {
        assertThat(OpenLink.usableAt(OpenLink.ALL_CAPABILITIES, 5)).doesNotContain(OpenLink.CAPABILITY_PLANS)
        assertThat(OpenLink.usableAt(OpenLink.ALL_CAPABILITIES, 6)).contains(OpenLink.CAPABILITY_PLANS)
    }
}
