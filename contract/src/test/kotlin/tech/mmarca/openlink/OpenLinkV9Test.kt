package tech.mmarca.openlink

import android.os.Parcel
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OpenLinkV9Test {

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

    private fun shadow(points: Int = 5) = OpenLinkShadow(
        referenceId = "run-1", label = "2026-05-14", durationSeconds = 1500, distanceMeters = 5000,
        pointDistanceMeters = List(points) { it * 1000 }, pointElapsedSeconds = List(points) { it * 300 },
        pointHeartRateBpm = List(points) { 140 + it }, pointPowerWatts = List(points) { 200 + it },
        routeLatMicro = List(10) { 48_000_000 + it * 100 }, routeLonMicro = List(10) { 16_000_000 + it * 100 },
        targetImprovementPercent = 2, targetImprovementSeconds = 30,
    )

    @Test
    fun `the protocol is 9 and sleep starts at 9`() {
        assertThat(OpenLink.PROTOCOL_VERSION).isEqualTo(9)
        assertThat(OpenLink.usableAt(OpenLink.ALL_CAPABILITIES, 8)).doesNotContain(OpenLink.CAPABILITY_SLEEP)
        assertThat(OpenLink.usableAt(OpenLink.ALL_CAPABILITIES, 9)).contains(OpenLink.CAPABILITY_SLEEP)
    }

    @Test
    fun `sleep nights round trip with nulls and drop what is out of range`() {
        val nights = OpenLinkSleepNights(
            listOf(
                OpenLinkSleepNight(19_000, asleepMinutes = 420, remMinutes = 90, bedStartMinute = 1400, bedEndMinute = 400),
                OpenLinkSleepNight(19_001, asleepMinutes = 5000, deepMinutes = 60, bedStartMinute = 1440),
                OpenLinkSleepNight(19_002, asleepMinutes = -1),
                OpenLinkSleepNight(-3, asleepMinutes = 400),
                OpenLinkSleepNight(19_000, asleepMinutes = 430),
            ),
        )

        val valid = roundTrip(nights, OpenLinkSleepNights.CREATOR).valid()

        assertThat(valid.nights.map { it.epochDay }).containsExactly(19_000L, 19_001L).inOrder()
        assertThat(valid.nights[0].asleepMinutes).isEqualTo(430)
        assertThat(valid.nights[1]).isEqualTo(OpenLinkSleepNight(19_001, deepMinutes = 60))
        assertThat(roundTrip(nights.valid(), OpenLinkSleepNights.CREATOR)).isEqualTo(nights.valid())
    }

    @Test
    fun `at most 14 nights, the newest`() {
        val nights = OpenLinkSleepNights((1L..40L).map { OpenLinkSleepNight(it, asleepMinutes = 400) })

        assertThat(nights.valid().nights.map { it.epochDay }).isEqualTo((27L..40L).toList())
        assertThat(roundTrip(nights, OpenLinkSleepNights.CREATOR).nights).hasSize(40)
    }

    @Test
    fun `a rating prompt round trips and checks its figures`() {
        val prompt = OpenLinkSleepRatingPrompt(19_000, 72, 415)

        assertThat(roundTrip(prompt, OpenLinkSleepRatingPrompt.CREATOR)).isEqualTo(prompt)
        assertThat(OpenLinkSleepRatingPrompt(19_000, 101, 5000).valid()).isEqualTo(OpenLinkSleepRatingPrompt(19_000))
        assertThat(OpenLinkSleepRatingPrompt(-1).valid()).isNull()
    }

    @Test
    fun `a shadow round trips inside a request and stays under the size budget`() {
        val full = shadow(200).copy(
            pointDistanceMeters = List(200) { it * 50 }, pointElapsedSeconds = List(200) { it * 15 },
            routeLatMicro = List(400) { 48_000_000 + it }, routeLonMicro = List(400) { 16_000_000 + it },
        )
        val request = OpenLinkRecordingRequest("s1", deviceId = "w1", mode = OpenLinkRecordingMode.RECORD, gpsSource = OpenLinkGpsSource.PHONE, shadow = full)

        val read = roundTrip(request, OpenLinkRecordingRequest.CREATOR)

        assertThat(read.gpsSource).isEqualTo(OpenLinkGpsSource.PHONE)
        assertThat(read.shadow).isEqualTo(full.valid())
        // 200 x 4 columns and 400 x 2 route values, each a short decimal: well under 16 KB as text.
        val text = with(full) { listOf(pointDistanceMeters, pointElapsedSeconds, pointHeartRateBpm, pointPowerWatts, routeLatMicro, routeLonMicro) }
            .sumOf { column -> column.sumOf { it.toString().length + 1 } }
        assertThat(text).isLessThan(16 * 1024)
    }

    @Test
    fun `a request of version 8 reads as watch GPS without a shadow`() {
        val read = roundTrip(OpenLinkRecordingRequest("s1"), OpenLinkRecordingRequest.CREATOR)

        assertThat(read.gpsSource).isEqualTo(OpenLinkGpsSource.WATCH)
        assertThat(read.shadow).isNull()
    }

    @Test
    fun `a shadow that cannot be run against is no shadow, an optional column that does not fit is dropped`() {
        assertThat(shadow().copy(referenceId = "").valid()).isNull()
        assertThat(shadow().copy(pointDistanceMeters = listOf(0, 1000, 1000, 2000, 3000)).valid()).isNull()
        assertThat(shadow().copy(pointElapsedSeconds = listOf(0, 300, 200, 400, 500)).valid()).isNull()
        assertThat(shadow(201).valid()).isNull()
        assertThat(shadow(1).valid()).isNull()
        val trimmed = shadow().copy(pointHeartRateBpm = listOf(1, 2), routeLonMicro = emptyList(), targetImprovementPercent = 90).valid()!!
        assertThat(trimmed.pointHeartRateBpm).isEmpty()
        assertThat(trimmed.routeLatMicro).isEmpty()
        assertThat(trimmed.routeLonMicro).isEmpty()
        assertThat(trimmed.targetImprovementPercent).isNull()
        assertThat(trimmed.pointPowerWatts).hasSize(5)
    }

    @Test
    fun `a broken shadow in a request read from a bundle is dropped, the request survives`() {
        val request = OpenLinkRecordingRequest("s1", shadow = shadow().copy(pointElapsedSeconds = emptyList()))

        assertThat(roundTrip(request, OpenLinkRecordingRequest.CREATOR).shadow).isNull()
    }

    @Test
    fun `live metrics carry the shadow fields and drop what is out of range`() {
        val metrics = OpenLinkLiveMetrics(
            shadowLeadSeconds = 12, shadowLeadMeters = -40, shadowPaceDeltaSecPerKm = -8,
            shadowHeartRateDeltaBpm = 3, shadowPowerDeltaWatts = -15,
        )

        assertThat(roundTrip(metrics, OpenLinkLiveMetrics.CREATOR)).isEqualTo(metrics)
        assertThat(metrics.valid()).isEqualTo(metrics)
        assertThat(OpenLinkLiveMetrics(shadowLeadSeconds = 10_000_000, shadowHeartRateDeltaBpm = 900).valid())
            .isEqualTo(OpenLinkLiveMetrics())
        assertThat(OpenLinkLiveMetrics(shadowLeadSeconds = 5).isEmpty).isFalse()
    }

    @Test
    fun `a summary carries phone segments, at most 8, valid ones only`() {
        val segments = (1..10).map { OpenLinkPhoneSegment(it * 1_000_000L, it * 1_000_000L + 600_000, distanceMeters = 1000 + it, ascentMeters = if (it % 2 == 0) it else null) } +
            OpenLinkPhoneSegment(5_000, 4_000)
        val summary = OpenLinkWorkoutSummary(phoneSegments = segments)

        val read = roundTrip(OpenLinkRecordingState("s1", "w1", OpenLinkRecordingPhase.STOPPED, summary = summary), OpenLinkRecordingState.CREATOR).summary!!

        assertThat(read.phoneSegments).hasSize(8)
        assertThat(read.phoneSegments.first()).isEqualTo(segments.first())
        assertThat(read.phoneSegments[1].ascentMeters).isEqualTo(2)
        assertThat(roundTrip(OpenLinkRecordingState("s1", "w1", OpenLinkRecordingPhase.STOPPED, summary = OpenLinkWorkoutSummary()), OpenLinkRecordingState.CREATOR).summary!!.phoneSegments).isEmpty()
    }

    @Test
    fun `a seconds target that would end the shadow before it starts is dropped`() {
        val v = shadow().copy(targetImprovementSeconds = 1500).valid()!!
        assertThat(v.targetImprovementSeconds).isNull()
        assertThat(shadow().copy(targetImprovementPercent = 50, targetImprovementSeconds = 750).valid()!!.targetImprovementSeconds).isNull()
        assertThat(shadow().copy(targetImprovementPercent = 50, targetImprovementSeconds = 749).valid()!!.targetImprovementSeconds).isEqualTo(749)
    }

    @Test
    fun `a version 8 peer is sent no phone segments and no shadow figures`() {
        val seg = OpenLinkPhoneSegment(1_000, 2_000, 10)
        val state = OpenLinkRecordingState("s1", "w1", OpenLinkRecordingPhase.STOPPED, summary = OpenLinkWorkoutSummary(phoneSegments = listOf(seg)))

        assertThat(state.forVersion(8).summary!!.phoneSegments).isEmpty()
        assertThat(state.forVersion(9).summary!!.phoneSegments).containsExactly(seg)
        assertThat(OpenLinkLiveMetrics(heartRateBpm = 120, shadowLeadSeconds = 4).withoutShadow()).isEqualTo(OpenLinkLiveMetrics(heartRateBpm = 120))
    }
}
