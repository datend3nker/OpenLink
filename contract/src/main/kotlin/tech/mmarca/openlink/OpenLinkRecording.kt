package tech.mmarca.openlink

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

/**
 * Asks the host to run a recording session on a wearable. In [OpenLinkRecordingMode.STREAM]
 * (version 1, the default) the host keeps the wearable's live readings flowing for the
 * session's duration and reports them under the same session id to a live subscription. In
 * [OpenLinkRecordingMode.RECORD] (version 2) the wearable records the workout itself and the
 * host saves it to Health Connect; [exerciseType] is the Health Connect exercise type it
 * records. A repeated request for the same session id changes nothing, so a client may send
 * it again to take a session back after it restarted.
 */
data class OpenLinkRecordingRequest(
    /** Chosen by the client, unique per recording; the live subscription names it too. */
    val sessionId: String,
    val exerciseType: Int = 0,
    val startedAtMillis: Long = 0L,
    /** Null: every device that supports recording. Required in [OpenLinkRecordingMode.RECORD]. */
    val deviceId: String? = null,
    val mode: OpenLinkRecordingMode = OpenLinkRecordingMode.STREAM,
    /**
     * A goal for a [OpenLinkRecordingMode.RECORD] workout, which the wearable shows and cues on: `time:1800`,
     * `distance:5000`, `calories:400`, `zone:2`, `pace:10000:3300`, `interval:60:60:8`, or a plan of up to 20
     * steps, each a distance in metres (`d`) or a time in seconds (`t`) and, where the pace is to be held, `p`
     * and the fastest and slowest seconds a kilometre: `plan:d2000:d3000p240-299:d2000` ([isGoal]); null for none.
     * A host or a wearable that does not know it, or one that cannot measure it, ignores it and the workout runs without.
     */
    val goal: String? = null,
    /**
     * Version 9: the user's maximum heart rate, which the wearable computes its zones from when
     * [zoneBounds] is empty. Null: the wearable uses what it has. Only 30..250 counts.
     */
    val maxHeartRateBpm: Int? = null,
    /**
     * Version 9: the lowest heart rate of each zone, zone 1 first, as the client counts them, so
     * the zone a wearable shows is the zone the client shows. Strictly rising, each 30..250, at
     * most [MAX_ZONES]; anything else is no bounds at all.
     */
    val zoneBounds: List<Int> = emptyList(),
    /** Version 9: the units the wearable shows its figures in; null: its own. */
    val units: OpenLinkUnits? = null,
    /**
     * Version 10: where the workout takes its position from. [OpenLinkGpsSource.PHONE] only if the
     * device offered [OpenLinkRecordingFeature.PHONE_GPS]; a host without it records with the
     * watch's GPS, whatever is asked. Default [OpenLinkGpsSource.WATCH], which is also what an
     * older client means.
     */
    val gpsSource: OpenLinkGpsSource = OpenLinkGpsSource.WATCH,
    /**
     * Version 10: the reference to run against, only for a device that offered
     * [OpenLinkRecordingFeature.SHADOW]. [OpenLinkShadow.valid] decides: one that does not fit is
     * no shadow, and the workout runs as it would without.
     */
    val shadow: OpenLinkShadow? = null,
) : Parcelable {
    fun toBundle(): Bundle = Bundle().apply {
        putString(KEY_SESSION, sessionId)
        putInt(KEY_EXERCISE_TYPE, exerciseType)
        putLong(KEY_STARTED_AT, startedAtMillis)
        if (deviceId != null) putString(KEY_DEVICE, deviceId)
        putString(KEY_MODE, mode.name)
        if (goal != null) putString(KEY_GOAL, goal)
        putNullableInt(KEY_MAX_HR, maxHeartRateBpm)
        if (zoneBounds.isNotEmpty()) putIntegerArrayList(KEY_ZONE_BOUNDS, ArrayList(zoneBounds))
        if (units != null) putString(KEY_UNITS, units.name)
        if (gpsSource != OpenLinkGpsSource.WATCH) putString(KEY_GPS_SOURCE, gpsSource.name)
        if (shadow != null) putBundle(KEY_SHADOW, shadow.toBundle())
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) = dest.writeFields(toBundle())

    companion object {
        private const val KEY_SESSION = "sessionId"
        private const val KEY_EXERCISE_TYPE = "exerciseType"
        private const val KEY_STARTED_AT = "startedAtMillis"
        private const val KEY_DEVICE = "deviceId"
        private const val KEY_MODE = "mode"
        private const val KEY_GOAL = "goal"
        private const val KEY_MAX_HR = "maxHeartRateBpm"
        private const val KEY_ZONE_BOUNDS = "zoneBounds"
        private const val KEY_UNITS = "units"
        private const val KEY_GPS_SOURCE = "gpsSource"
        private const val KEY_SHADOW = "shadow"

        /** The most heart-rate zones a request names bounds for. */
        const val MAX_ZONES = 5

        /** [zoneBounds] as sent: strictly rising plausible heart rates, at most [MAX_ZONES], else none. */
        fun validZoneBounds(bounds: List<Int>): List<Int> =
            if (bounds.size <= MAX_ZONES && bounds.all { it in OpenLinkLiveMetrics.HEART_RATE_RANGE } &&
                bounds.zipWithNext().all { (a, b) -> a < b }
            ) bounds else emptyList()
        private val GOAL = Regex("[a-z]{1,12}(:[0-9]{1,6}){0,3}")
        private val PLAN = Regex("plan(:[dt][0-9]{1,6}(p[0-9]{3}-[0-9]{3}|h[0-9]{2,3}-[0-9]{2,3})?){1,20}")
        private val PACE = Regex("p([0-9]{3})-([0-9]{3})")

        /**
         * Whether [text] has a goal's shape: a lower-case name and up to three numbers, colons between, or a
         * plan's, each pace in it the fastest first.
         */
        fun isGoal(text: String?): Boolean = text != null && (GOAL.matches(text) || isPlan(text))

        private fun isPlan(text: String): Boolean = PLAN.matches(text) &&
            PACE.findAll(text).all { it.groupValues[1].toInt() <= it.groupValues[2].toInt() }

        fun fromBundle(bundle: Bundle): OpenLinkRecordingRequest = OpenLinkRecordingRequest(
            sessionId = bundle.getString(KEY_SESSION) ?: "",
            exerciseType = bundle.getInt(KEY_EXERCISE_TYPE, 0),
            startedAtMillis = bundle.getLong(KEY_STARTED_AT, 0L),
            deviceId = bundle.getString(KEY_DEVICE),
            mode = bundle.getEnumOrNull<OpenLinkRecordingMode>(KEY_MODE) ?: OpenLinkRecordingMode.STREAM,
            goal = bundle.getString(KEY_GOAL)?.takeIf(::isGoal),
            maxHeartRateBpm = bundle.getNullableInt(KEY_MAX_HR)?.takeIf { it in OpenLinkLiveMetrics.HEART_RATE_RANGE },
            zoneBounds = validZoneBounds(bundle.getIntegerArrayList(KEY_ZONE_BOUNDS).orEmpty()),
            units = bundle.getEnumOrNull<OpenLinkUnits>(KEY_UNITS),
            gpsSource = bundle.getEnumOrNull<OpenLinkGpsSource>(KEY_GPS_SOURCE) ?: OpenLinkGpsSource.WATCH,
            shadow = bundle.getBundle(KEY_SHADOW)?.let(OpenLinkShadow::fromBundle)?.valid(),
        )

        @JvmField
        val CREATOR: Parcelable.Creator<OpenLinkRecordingRequest> = parcelableCreator(::fromBundle) { arrayOfNulls(it) }
    }
}

/**
 * What a recorded workout gives beyond its Health Connect session (version 2): only figures
 * Health Connect has no type for. Pauses go to Health Connect as pause segments, and splits as
 * laps, so they are not here. Every field is optional: a device fills what it measured.
 */
data class OpenLinkWorkoutSummary(
    /** Seconds spent in each heart-rate zone, zone 1 first. */
    val zoneSeconds: List<Int> = emptyList(),
    /** The lowest heart rate of each zone, zone 1 first, as the host counted them. */
    val zoneLowerBoundsBpm: List<Int> = emptyList(),
    /** Banister's training impulse over the workout. */
    val trimp: Double? = null,
    /** How far the heart rate fell in the first and second minute after the stop. */
    val heartRateRecovery1MinBpm: Int? = null,
    val heartRateRecovery2MinBpm: Int? = null,
    /**
     * Version 10: the stretches the phone recorded while the watch was away, oldest first, at most
     * [OpenLinkPhoneSegment.MAX_SEGMENTS]; empty on an older host and when there were none. A client
     * reads them only if the device offered [OpenLinkRecordingFeature.PHONE_SEGMENTS].
     */
    val phoneSegments: List<OpenLinkPhoneSegment> = emptyList(),
) {
    fun toBundle(): Bundle = Bundle().apply {
        putIntegerArrayList(KEY_ZONE_SECONDS, ArrayList(zoneSeconds))
        putIntegerArrayList(KEY_ZONE_BOUNDS, ArrayList(zoneLowerBoundsBpm))
        putNullableDouble(KEY_TRIMP, trimp)
        putNullableInt(KEY_HRR_1, heartRateRecovery1MinBpm)
        putNullableInt(KEY_HRR_2, heartRateRecovery2MinBpm)
        if (phoneSegments.isNotEmpty()) {
            val v = OpenLinkPhoneSegment.valid(phoneSegments)
            putLongArray(KEY_SEG_START, v.map { it.startMillis }.toLongArray())
            putLongArray(KEY_SEG_END, v.map { it.endMillis }.toLongArray())
            putIntArray(KEY_SEG_DISTANCE, v.map { it.distanceMeters ?: ABSENT }.toIntArray())
            putIntArray(KEY_SEG_ASCENT, v.map { it.ascentMeters ?: ABSENT }.toIntArray())
        }
    }

    companion object {
        private const val KEY_ZONE_SECONDS = "zoneSeconds"
        private const val KEY_ZONE_BOUNDS = "zoneLowerBoundsBpm"
        private const val KEY_TRIMP = "trimp"
        private const val KEY_HRR_1 = "heartRateRecovery1MinBpm"
        private const val KEY_HRR_2 = "heartRateRecovery2MinBpm"
        private const val KEY_SEG_START = "phoneSegmentStart"
        private const val KEY_SEG_END = "phoneSegmentEnd"
        private const val KEY_SEG_DISTANCE = "phoneSegmentDistance"
        private const val KEY_SEG_ASCENT = "phoneSegmentAscent"
        private const val ABSENT = Int.MIN_VALUE

        private fun segments(bundle: Bundle): List<OpenLinkPhoneSegment> {
            val starts = bundle.getLongArray(KEY_SEG_START) ?: return emptyList()
            val ends = bundle.getLongArray(KEY_SEG_END) ?: return emptyList()
            val distances = bundle.getIntArray(KEY_SEG_DISTANCE)
            val ascents = bundle.getIntArray(KEY_SEG_ASCENT)
            return OpenLinkPhoneSegment.valid(
                starts.indices.take(OpenLinkPhoneSegment.MAX_SEGMENTS).mapNotNull { i ->
                    val end = ends.getOrNull(i) ?: return@mapNotNull null
                    OpenLinkPhoneSegment(
                        starts[i], end,
                        distances?.getOrNull(i)?.takeIf { it != ABSENT },
                        ascents?.getOrNull(i)?.takeIf { it != ABSENT },
                    )
                },
            )
        }

        fun fromBundle(bundle: Bundle): OpenLinkWorkoutSummary = OpenLinkWorkoutSummary(
            zoneSeconds = bundle.getIntegerArrayList(KEY_ZONE_SECONDS).orEmpty(),
            zoneLowerBoundsBpm = bundle.getIntegerArrayList(KEY_ZONE_BOUNDS).orEmpty(),
            trimp = bundle.getNullableDouble(KEY_TRIMP),
            heartRateRecovery1MinBpm = bundle.getNullableInt(KEY_HRR_1),
            heartRateRecovery2MinBpm = bundle.getNullableInt(KEY_HRR_2),
            phoneSegments = segments(bundle),
        )
    }
}

/**
 * Where a recording session stands on one device. [reason] is a code, never a message.
 * [summary] comes with `STOPPED` of a recorded workout (version 2); the host may report
 * `STOPPED` again with a fuller one, as the heart-rate recovery is known two minutes later.
 */
data class OpenLinkRecordingState(
    val sessionId: String,
    val deviceId: String,
    val phase: OpenLinkRecordingPhase,
    val reason: String? = null,
    val atMillis: Long = 0L,
    val summary: OpenLinkWorkoutSummary? = null,
) : Parcelable {
    fun toBundle(): Bundle = Bundle().apply {
        putString(KEY_SESSION, sessionId)
        putString(KEY_DEVICE, deviceId)
        putString(KEY_PHASE, phase.name)
        if (reason != null) putString(KEY_REASON, reason)
        putLong(KEY_AT, atMillis)
        if (summary != null) putBundle(KEY_SUMMARY, summary.toBundle())
    }

    /**
     * This state as a peer that negotiated [version] may read it: a version 1 client reads a
     * phase it does not know as a failure, so to it a pause is still a recording.
     */
    fun forVersion(version: Int): OpenLinkRecordingState {
        var out = this
        if (phase == OpenLinkRecordingPhase.PAUSED && version < 2) out = out.copy(phase = OpenLinkRecordingPhase.RECORDING)
        // Version 10 data goes only to a peer that negotiated 10.
        if (version < OpenLink.RECORDING_V10_VERSION && summary?.phoneSegments?.isNotEmpty() == true) {
            out = out.copy(summary = summary.copy(phoneSegments = emptyList()))
        }
        return out
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) = dest.writeFields(toBundle())

    companion object {
        private const val KEY_SESSION = "sessionId"
        private const val KEY_DEVICE = "deviceId"
        private const val KEY_PHASE = "phase"
        private const val KEY_REASON = "reason"
        private const val KEY_AT = "atMillis"
        private const val KEY_SUMMARY = "summary"

        /** The reason codes hosts send; the last three are version 2. */
        const val REASON_NO_DEVICE = "no_device"
        const val REASON_NOT_CONNECTED = "not_connected"
        const val REASON_UNSUPPORTED = "unsupported"
        const val REASON_STOPPED_BY_CLIENT = "stopped_by_client"
        const val REASON_HOST_STOPPED = "host_stopped"
        const val REASON_STOPPED_ON_DEVICE = "stopped_on_device"
        const val REASON_BUSY = "busy"
        const val REASON_NO_ASSOCIATION = "no_association"
        const val REASON_NO_GPS = "no_gps"

        fun fromBundle(bundle: Bundle): OpenLinkRecordingState = OpenLinkRecordingState(
            sessionId = bundle.getString(KEY_SESSION) ?: "",
            deviceId = bundle.getString(KEY_DEVICE) ?: "",
            phase = bundle.getEnumOrNull<OpenLinkRecordingPhase>(KEY_PHASE) ?: OpenLinkRecordingPhase.FAILED,
            reason = bundle.getString(KEY_REASON),
            atMillis = bundle.getLong(KEY_AT, 0L),
            summary = bundle.getBundle(KEY_SUMMARY)?.let(OpenLinkWorkoutSummary::fromBundle),
        )

        @JvmField
        val CREATOR: Parcelable.Creator<OpenLinkRecordingState> = parcelableCreator(::fromBundle) { arrayOfNulls(it) }
    }
}

/**
 * A stretch of a recorded workout that the phone recorded while the watch was away (version 10,
 * [OpenLinkWorkoutSummary.phoneSegments]): the wearable's own session has a gap there, and the host
 * filled it from the phone. The distance and the ascent are the phone's, null if it had none.
 */
data class OpenLinkPhoneSegment(
    val startMillis: Long,
    val endMillis: Long,
    val distanceMeters: Int? = null,
    val ascentMeters: Int? = null,
) {
    /** Whether this stretch is a real one: an end after the start, figures in range. */
    val isValid: Boolean
        get() = startMillis > 0 && endMillis > startMillis && endMillis - startMillis <= MAX_SPAN_MILLIS &&
            (distanceMeters == null || distanceMeters in 0..OpenLinkLiveMetrics.MAX_DISTANCE_METERS) &&
            (ascentMeters == null || ascentMeters in 0..MAX_ASCENT_METERS)

    companion object {
        const val MAX_SEGMENTS = 8
        const val MAX_ASCENT_METERS = 20_000
        private const val MAX_SPAN_MILLIS = OpenLinkLiveMetrics.MAX_ELAPSED_SECONDS * 1000L

        /** The valid ones among [segments], by start, at most [MAX_SEGMENTS]. */
        fun valid(segments: List<OpenLinkPhoneSegment>): List<OpenLinkPhoneSegment> =
            segments.filter { it.isValid }.sortedBy { it.startMillis }.take(MAX_SEGMENTS)
    }
}
