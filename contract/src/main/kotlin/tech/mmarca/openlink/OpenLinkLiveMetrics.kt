package tech.mmarca.openlink

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

/**
 * The live figures of a workout a wearable records itself (version 9, capability `recording`,
 * device feature [OpenLinkRecordingFeature.LIVE_METRICS]), as the host last heard them. Every
 * figure is optional: a device sends what it measures, and a figure it does not have (no
 * heart-rate signal, no GPS fix, no plan) is null, never zero. They are for showing, never
 * logged, and never a Health Connect record: the host writes the workout itself.
 */
data class OpenLinkLiveMetrics(
    /** Seconds the workout has run, a pause not counted. */
    val elapsedSeconds: Int? = null,
    val heartRateBpm: Int? = null,
    /** The heart-rate zone, 1 first. */
    val zone: Int? = null,
    val distanceMeters: Int? = null,
    /** Decimetres a second, so a pace is computed without a float on the wire. */
    val speedDmPerSecond: Int? = null,
    val altitudeMeters: Int? = null,
    /** The step of the plan the workout is in, 0 first; null without a plan. */
    val stepIndex: Int? = null,
    /** Seconds left of that step, when it is a timed one. */
    val stepRemainingSeconds: Int? = null,
    val lapCount: Int? = null,
    /** When the figures were taken, the phone's clock. */
    val atMillis: Long = 0L,
    /** Version 10, a shadow training: seconds ahead of the shadow (+) or behind it (-) at this distance. */
    val shadowLeadSeconds: Int? = null,
    /** Version 10: metres ahead (+) or behind (-) the shadow at this elapsed time. */
    val shadowLeadMeters: Int? = null,
    /** Version 10: how many seconds a kilometre slower (+) or faster (-) than the shadow's pace here. */
    val shadowPaceDeltaSecPerKm: Int? = null,
    /** Version 10: heart rate minus the shadow's at this point, beats a minute. */
    val shadowHeartRateDeltaBpm: Int? = null,
    /** Version 10: power minus the shadow's at this point, watts. */
    val shadowPowerDeltaWatts: Int? = null,
) : Parcelable {
    /** These figures with every one outside what a workout can reach dropped: a null, not a clamp. */
    /** These figures without the version 10 shadow ones, for a peer that negotiated an older version. */
    fun withoutShadow(): OpenLinkLiveMetrics = copy(
        shadowLeadSeconds = null, shadowLeadMeters = null, shadowPaceDeltaSecPerKm = null,
        shadowHeartRateDeltaBpm = null, shadowPowerDeltaWatts = null,
    )

    fun valid(): OpenLinkLiveMetrics = copy(
        elapsedSeconds = elapsedSeconds?.takeIf { it in 0..MAX_ELAPSED_SECONDS },
        heartRateBpm = heartRateBpm?.takeIf { it in HEART_RATE_RANGE },
        zone = zone?.takeIf { it in 1..MAX_ZONE },
        distanceMeters = distanceMeters?.takeIf { it in 0..MAX_DISTANCE_METERS },
        speedDmPerSecond = speedDmPerSecond?.takeIf { it in 0..MAX_SPEED_DM_PER_SECOND },
        altitudeMeters = altitudeMeters?.takeIf { it in MIN_ALTITUDE_METERS..MAX_ALTITUDE_METERS },
        stepIndex = stepIndex?.takeIf { it in 0..MAX_STEP_INDEX },
        stepRemainingSeconds = stepRemainingSeconds?.takeIf { it in 0..MAX_ELAPSED_SECONDS },
        lapCount = lapCount?.takeIf { it in 0..MAX_LAPS },
        atMillis = atMillis.coerceAtLeast(0L),
        shadowLeadSeconds = shadowLeadSeconds?.takeIf { it in -MAX_SHADOW_SECONDS..MAX_SHADOW_SECONDS },
        shadowLeadMeters = shadowLeadMeters?.takeIf { it in -MAX_DISTANCE_METERS..MAX_DISTANCE_METERS },
        shadowPaceDeltaSecPerKm = shadowPaceDeltaSecPerKm?.takeIf { it in -MAX_PACE_DELTA..MAX_PACE_DELTA },
        shadowHeartRateDeltaBpm = shadowHeartRateDeltaBpm?.takeIf { it in -MAX_HEART_RATE_DELTA..MAX_HEART_RATE_DELTA },
        shadowPowerDeltaWatts = shadowPowerDeltaWatts?.takeIf { it in -MAX_POWER_DELTA..MAX_POWER_DELTA },
    )

    /** Nothing in it: no figure to show. */
    val isEmpty: Boolean
        get() = elapsedSeconds == null && heartRateBpm == null && zone == null && distanceMeters == null &&
            speedDmPerSecond == null && altitudeMeters == null && stepIndex == null &&
            stepRemainingSeconds == null && lapCount == null && shadowLeadSeconds == null &&
            shadowLeadMeters == null && shadowPaceDeltaSecPerKm == null && shadowHeartRateDeltaBpm == null &&
            shadowPowerDeltaWatts == null

    fun toBundle(): Bundle = Bundle().apply {
        putNullableInt(KEY_ELAPSED, elapsedSeconds)
        putNullableInt(KEY_HEART_RATE, heartRateBpm)
        putNullableInt(KEY_ZONE, zone)
        putNullableInt(KEY_DISTANCE, distanceMeters)
        putNullableInt(KEY_SPEED, speedDmPerSecond)
        putNullableInt(KEY_ALTITUDE, altitudeMeters)
        putNullableInt(KEY_STEP_INDEX, stepIndex)
        putNullableInt(KEY_STEP_REMAINING, stepRemainingSeconds)
        putNullableInt(KEY_LAPS, lapCount)
        putLong(KEY_AT, atMillis)
        putNullableInt(KEY_SHADOW_LEAD_S, shadowLeadSeconds)
        putNullableInt(KEY_SHADOW_LEAD_M, shadowLeadMeters)
        putNullableInt(KEY_SHADOW_PACE, shadowPaceDeltaSecPerKm)
        putNullableInt(KEY_SHADOW_HR, shadowHeartRateDeltaBpm)
        putNullableInt(KEY_SHADOW_POWER, shadowPowerDeltaWatts)
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) = dest.writeFields(toBundle())

    companion object {
        /** A day and a half: longer than any workout a wearable records. */
        const val MAX_ELAPSED_SECONDS = 36 * 3600
        val HEART_RATE_RANGE = 30..250
        const val MAX_ZONE = 5
        const val MAX_DISTANCE_METERS = 5_000_000
        const val MAX_SPEED_DM_PER_SECOND = 1500
        const val MIN_ALTITUDE_METERS = -500
        const val MAX_ALTITUDE_METERS = 9000
        const val MAX_STEP_INDEX = 99
        const val MAX_LAPS = 9999
        const val MAX_SHADOW_SECONDS = 36 * 3600
        const val MAX_PACE_DELTA = 3600
        const val MAX_HEART_RATE_DELTA = 200
        const val MAX_POWER_DELTA = 3000

        private const val KEY_ELAPSED = "elapsedSeconds"
        private const val KEY_HEART_RATE = "heartRateBpm"
        private const val KEY_ZONE = "zone"
        private const val KEY_DISTANCE = "distanceMeters"
        private const val KEY_SPEED = "speedDmPerSecond"
        private const val KEY_ALTITUDE = "altitudeMeters"
        private const val KEY_STEP_INDEX = "stepIndex"
        private const val KEY_STEP_REMAINING = "stepRemainingSeconds"
        private const val KEY_LAPS = "lapCount"
        private const val KEY_AT = "atMillis"
        private const val KEY_SHADOW_LEAD_S = "shadowLeadSeconds"
        private const val KEY_SHADOW_LEAD_M = "shadowLeadMeters"
        private const val KEY_SHADOW_PACE = "shadowPaceDeltaSecPerKm"
        private const val KEY_SHADOW_HR = "shadowHeartRateDeltaBpm"
        private const val KEY_SHADOW_POWER = "shadowPowerDeltaWatts"

        fun fromBundle(bundle: Bundle): OpenLinkLiveMetrics = OpenLinkLiveMetrics(
            elapsedSeconds = bundle.getNullableInt(KEY_ELAPSED),
            heartRateBpm = bundle.getNullableInt(KEY_HEART_RATE),
            zone = bundle.getNullableInt(KEY_ZONE),
            distanceMeters = bundle.getNullableInt(KEY_DISTANCE),
            speedDmPerSecond = bundle.getNullableInt(KEY_SPEED),
            altitudeMeters = bundle.getNullableInt(KEY_ALTITUDE),
            stepIndex = bundle.getNullableInt(KEY_STEP_INDEX),
            stepRemainingSeconds = bundle.getNullableInt(KEY_STEP_REMAINING),
            lapCount = bundle.getNullableInt(KEY_LAPS),
            atMillis = bundle.getLong(KEY_AT, 0L),
            shadowLeadSeconds = bundle.getNullableInt(KEY_SHADOW_LEAD_S),
            shadowLeadMeters = bundle.getNullableInt(KEY_SHADOW_LEAD_M),
            shadowPaceDeltaSecPerKm = bundle.getNullableInt(KEY_SHADOW_PACE),
            shadowHeartRateDeltaBpm = bundle.getNullableInt(KEY_SHADOW_HR),
            shadowPowerDeltaWatts = bundle.getNullableInt(KEY_SHADOW_POWER),
        )

        @JvmField
        val CREATOR: Parcelable.Creator<OpenLinkLiveMetrics> = parcelableCreator(::fromBundle) { arrayOfNulls(it) }
    }
}
