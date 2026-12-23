package tech.mmarca.openlink

import android.os.Bundle

/**
 * The reference of a shadow training (version 10, "Schattentraining"): a compact copy of an
 * earlier workout on the same route, which the wearable runs against and shows how far ahead or
 * behind it is. Carried in [OpenLinkRecordingRequest.shadow]; the device offers
 * [OpenLinkRecordingFeature.SHADOW].
 *
 * The reference is a table: at [distanceMeters] [i] the earlier workout had run
 * [elapsedSeconds] [i] seconds (a pause not counted). Heart rate and power are optional columns of
 * the same length. [routeLatMicro] and [routeLonMicro] are the earlier route's polyline, in
 * microdegrees, which the wearable matches its own GPS track against, with a tolerance it chooses.
 *
 * The shadow is sped up by the target: the reference time of every point is multiplied by
 * `1 - targetImprovementPercent / 100`, then reduced by `targetImprovementSeconds` spread
 * evenly over the distance (which [valid] keeps below the sped-up duration, so the shadow still finishes after it starts); both absent or 0 is the same pace. A pause of the shadow is never made up.
 *
 * Size: at most [MAX_POINTS] table points and [MAX_ROUTE_POINTS] route points, about 13 KB as a
 * text line on the watch link, under its 16 KB budget. [valid] holds the bounds.
 */
data class OpenLinkShadow(
    /** The earlier workout's id in the client, a label only, at most [MAX_ID_CHARS] characters. */
    val referenceId: String,
    /** A short label for the screen, e.g. a date such as `2026-05-14`, at most [MAX_LABEL_CHARS]. */
    val label: String,
    val durationSeconds: Int,
    val distanceMeters: Int,
    /** The table's distances, metres, strictly rising from the start. */
    val pointDistanceMeters: List<Int>,
    /** The table's elapsed seconds, never falling; as long as [pointDistanceMeters]. */
    val pointElapsedSeconds: List<Int>,
    /** Optional: the heart rate at each point; empty, or as long as the table. */
    val pointHeartRateBpm: List<Int> = emptyList(),
    /** Optional: the power at each point, watts; empty, or as long as the table. */
    val pointPowerWatts: List<Int> = emptyList(),
    /** Optional route, microdegrees; empty, or both as long as each other. */
    val routeLatMicro: List<Int> = emptyList(),
    val routeLonMicro: List<Int> = emptyList(),
    /** How much faster than the reference to be, percent; null or 0: the same pace. */
    val targetImprovementPercent: Int? = null,
    /** How many seconds faster than the reference over the whole distance; null or 0: none. */
    val targetImprovementSeconds: Int? = null,
) {
    /**
     * This shadow as it may cross, or null when the table cannot be run against (no id, a table
     * that is too short, too long, out of order or out of range). An optional column that does not
     * fit is dropped whole, never repaired; a target out of range is dropped.
     */
    fun valid(): OpenLinkShadow? {
        if (referenceId.isEmpty() || referenceId.length > MAX_ID_CHARS || referenceId.any { it.isISOControl() }) return null
        if (label.length > MAX_LABEL_CHARS || label.any { it.isISOControl() }) return null
        if (durationSeconds !in 1..OpenLinkLiveMetrics.MAX_ELAPSED_SECONDS) return null
        if (distanceMeters !in 1..OpenLinkLiveMetrics.MAX_DISTANCE_METERS) return null
        val n = pointDistanceMeters.size
        if (n !in MIN_POINTS..MAX_POINTS || pointElapsedSeconds.size != n) return null
        if (pointDistanceMeters.any { it !in 0..OpenLinkLiveMetrics.MAX_DISTANCE_METERS } ||
            pointDistanceMeters.zipWithNext().any { (a, b) -> a >= b }
        ) return null
        if (pointElapsedSeconds.any { it !in 0..OpenLinkLiveMetrics.MAX_ELAPSED_SECONDS } ||
            pointElapsedSeconds.zipWithNext().any { (a, b) -> a > b }
        ) return null
        val heartRate = pointHeartRateBpm.takeIf { it.size == n && it.all { bpm -> bpm in OpenLinkLiveMetrics.HEART_RATE_RANGE } }.orEmpty()
        val power = pointPowerWatts.takeIf { it.size == n && it.all { w -> w in 0..MAX_POWER_WATTS } }.orEmpty()
        val route = routeLatMicro.size == routeLonMicro.size && routeLatMicro.size in MIN_ROUTE_POINTS..MAX_ROUTE_POINTS &&
            routeLatMicro.all { it in -MAX_LAT_MICRO..MAX_LAT_MICRO } && routeLonMicro.all { it in -MAX_LON_MICRO..MAX_LON_MICRO }
        val percent = targetImprovementPercent?.takeIf { it in 0..MAX_IMPROVEMENT_PERCENT }
        val sped = durationSeconds.toLong() * (100 - (percent ?: 0)) / 100
        return copy(
            pointHeartRateBpm = heartRate,
            pointPowerWatts = power,
            routeLatMicro = if (route) routeLatMicro else emptyList(),
            routeLonMicro = if (route) routeLonMicro else emptyList(),
            targetImprovementPercent = percent,
            // Never a target that would make the shadow reach the finish at or before the start.
            targetImprovementSeconds = targetImprovementSeconds?.takeIf { it in 0..MAX_IMPROVEMENT_SECONDS && it < sped },
        )
    }

    fun toBundle(): Bundle = Bundle().apply {
        putString(KEY_ID, referenceId)
        putString(KEY_LABEL, label)
        putInt(KEY_DURATION, durationSeconds)
        putInt(KEY_DISTANCE, distanceMeters)
        putIntArray(KEY_POINT_DISTANCE, pointDistanceMeters.toIntArray())
        putIntArray(KEY_POINT_ELAPSED, pointElapsedSeconds.toIntArray())
        if (pointHeartRateBpm.isNotEmpty()) putIntArray(KEY_POINT_HR, pointHeartRateBpm.toIntArray())
        if (pointPowerWatts.isNotEmpty()) putIntArray(KEY_POINT_POWER, pointPowerWatts.toIntArray())
        if (routeLatMicro.isNotEmpty()) {
            putIntArray(KEY_ROUTE_LAT, routeLatMicro.toIntArray())
            putIntArray(KEY_ROUTE_LON, routeLonMicro.toIntArray())
        }
        putNullableInt(KEY_PERCENT, targetImprovementPercent)
        putNullableInt(KEY_SECONDS, targetImprovementSeconds)
    }

    companion object {
        const val MIN_POINTS = 2
        const val MAX_POINTS = 200
        const val MIN_ROUTE_POINTS = 2
        const val MAX_ROUTE_POINTS = 400
        const val MAX_ID_CHARS = 64
        const val MAX_LABEL_CHARS = 24
        const val MAX_POWER_WATTS = 3000
        const val MAX_IMPROVEMENT_PERCENT = 50
        const val MAX_IMPROVEMENT_SECONDS = 3600
        const val MAX_LAT_MICRO = 90_000_000
        const val MAX_LON_MICRO = 180_000_000

        private const val KEY_ID = "referenceId"
        private const val KEY_LABEL = "label"
        private const val KEY_DURATION = "durationSeconds"
        private const val KEY_DISTANCE = "distanceMeters"
        private const val KEY_POINT_DISTANCE = "pointDistanceMeters"
        private const val KEY_POINT_ELAPSED = "pointElapsedSeconds"
        private const val KEY_POINT_HR = "pointHeartRateBpm"
        private const val KEY_POINT_POWER = "pointPowerWatts"
        private const val KEY_ROUTE_LAT = "routeLatMicro"
        private const val KEY_ROUTE_LON = "routeLonMicro"
        private const val KEY_PERCENT = "targetImprovementPercent"
        private const val KEY_SECONDS = "targetImprovementSeconds"

        /** Reads what the bundle holds, unchecked: [valid] decides. A missing table is an empty one. */
        fun fromBundle(bundle: Bundle): OpenLinkShadow = OpenLinkShadow(
            referenceId = bundle.getString(KEY_ID) ?: "",
            label = bundle.getString(KEY_LABEL) ?: "",
            durationSeconds = bundle.getInt(KEY_DURATION, 0),
            distanceMeters = bundle.getInt(KEY_DISTANCE, 0),
            pointDistanceMeters = bundle.getIntArray(KEY_POINT_DISTANCE)?.toList().orEmpty(),
            pointElapsedSeconds = bundle.getIntArray(KEY_POINT_ELAPSED)?.toList().orEmpty(),
            pointHeartRateBpm = bundle.getIntArray(KEY_POINT_HR)?.toList().orEmpty(),
            pointPowerWatts = bundle.getIntArray(KEY_POINT_POWER)?.toList().orEmpty(),
            routeLatMicro = bundle.getIntArray(KEY_ROUTE_LAT)?.toList().orEmpty(),
            routeLonMicro = bundle.getIntArray(KEY_ROUTE_LON)?.toList().orEmpty(),
            targetImprovementPercent = bundle.getNullableInt(KEY_PERCENT),
            targetImprovementSeconds = bundle.getNullableInt(KEY_SECONDS),
        )
    }
}
