package tech.mmarca.openlink

import android.os.Bundle
import android.os.Parcel
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OpenLinkFastingTest {

    private fun <T : android.os.Parcelable> roundTrip(value: T, creator: android.os.Parcelable.Creator<T>): T {
        val parcel = Parcel.obtain()
        try {
            value.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            return creator.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
    }

    private val hour = 3_600_000L

    private fun window(startHour: Long, hours: Long = 16) = OpenLinkFastingWindow(startHour * hour, (startHour + hours) * hour)

    @Test
    fun `the protocol is 11 and fasting starts at 11`() {
        assertThat(OpenLink.PROTOCOL_VERSION).isEqualTo(11)
        assertThat(OpenLink.usableAt(OpenLink.ALL_CAPABILITIES, 10)).doesNotContain(OpenLink.CAPABILITY_FASTING)
        assertThat(OpenLink.usableAt(OpenLink.ALL_CAPABILITIES, 11)).contains(OpenLink.CAPABILITY_FASTING)
    }

    @Test
    fun `a plan round trips`() {
        val plan = OpenLinkFastingPlan(listOf(window(20), window(44)), "16:8", listOf(36 * hour), listOf(38 * hour, 40 * hour))

        assertThat(roundTrip(plan, OpenLinkFastingPlan.CREATOR)).isEqualTo(plan)
        assertThat(plan.valid()).isEqualTo(plan)
    }

    @Test
    fun `a plan drops windows that do not fit and overlaps, and keeps the first 14`() {
        val bad = listOf(window(0), OpenLinkFastingWindow(5 * hour, 5 * hour), window(1000, 49), OpenLinkFastingWindow(-1, hour))
        val plan = OpenLinkFastingPlan(bad + window(30) + window(40) + (3L..30L).map { window(it * 24) })

        val starts = plan.valid().windows.map { it.startMillis / hour }

        assertThat(starts).isEqualTo(listOf(30L) + (3L..15L).map { it * 24 })
    }

    @Test
    fun `reminders and label are bounded, and an empty plan has no label`() {
        val plan = OpenLinkFastingPlan(
            label = " 16:8\n" + "x".repeat(27) + "\uD83C\uDF4E",
            mealReminderMillis = (100L downTo 1L).toList() + listOf(1L, 0L, -5L),
            waterReminderMillis = (1L..300L).toList(),
        ).valid()

        assertThat(plan.label).isEqualTo("16:8" + "x".repeat(27))
        assertThat(plan.mealReminderMillis).isEqualTo((1L..64L).toList())
        assertThat(plan.waterReminderMillis).hasSize(128)
        assertThat(OpenLinkFastingPlan(label = "16:8").valid()).isEqualTo(OpenLinkFastingPlan.EMPTY)
    }

    @Test
    fun `an event round trips, and one with a bad id, time or unknown action is dropped`() {
        val event = OpenLinkFastingEvent("0f8b6c1e-1c2d-4a5b-9e8f-001122334455", OpenLinkFastingAction.START, 5 * hour)

        assertThat(roundTrip(event, OpenLinkFastingEvent.CREATOR)).isEqualTo(event)
        assertThat(event.valid()).isEqualTo(event)
        assertThat(event.copy(id = "").valid()).isNull()
        assertThat(event.copy(id = "a".repeat(65)).valid()).isNull()
        assertThat(event.copy(atMillis = 0).valid()).isNull()
        val unknown = Bundle(event.toBundle()).apply { putString("action", "PAUSE") }
        assertThat(OpenLinkFastingEvent.fromBundle(unknown).valid()).isNull()
    }
}
