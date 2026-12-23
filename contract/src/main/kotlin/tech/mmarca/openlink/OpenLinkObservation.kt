package tech.mmarca.openlink

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

/**
 * One timestamped value a host collected (version 8, capability [OpenLink.CAPABILITY_OBSERVATIONS]):
 * a morning sleep rating, a flag that an alarm was set, later a stress window. The host collects,
 * the client computes. The meaning lives in [key], not in the contract: a new kind of
 * observation is a new key the host offers ([OpenLinkObservationKey]), never a new method.
 */
data class OpenLinkObservation(
    /** Namespaced, lower case, dots between the parts: `sleep.rating`, `sleep.alarm_set`. */
    val key: String,
    /** When it was observed (the start, for one that lasts), epoch milliseconds. */
    val atMillis: Long,
    /** The value; a flag is 0.0 or 1.0, a rating its number. See the key's [OpenLinkObservationKey.unit]. */
    val value: Double,
    /** How long it lasted, for a window; 0 for a point. */
    val durationMillis: Long = 0L,
    /** The device it came from, as [OpenLinkDevice.id]; null if none or unknown. */
    val deviceId: String? = null,
) : Parcelable {

    fun toBundle(): Bundle = Bundle().apply {
        putString(KEY_KEY, key)
        putLong(KEY_AT, atMillis)
        putDouble(KEY_VALUE, value)
        if (durationMillis != 0L) putLong(KEY_DURATION, durationMillis)
        if (deviceId != null) putString(KEY_DEVICE, deviceId)
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) = dest.writeFields(toBundle())

    companion object {
        /** The most observations in one answer to `getObservations`. */
        const val MAX_PER_ANSWER: Int = 500

        /** The most keys a host offers, and so the most [OpenLinkObservationKey]s in an answer. */
        const val MAX_KEYS: Int = 64

        private const val KEY_KEY = "key"
        private const val KEY_AT = "atMillis"
        private const val KEY_VALUE = "value"
        private const val KEY_DURATION = "durationMillis"
        private const val KEY_DEVICE = "deviceId"

        /** Reads what a writer one version apart sent too; one without a key or a time is read as such and dropped by [page]. */
        fun fromBundle(bundle: Bundle): OpenLinkObservation = OpenLinkObservation(
            key = bundle.getString(KEY_KEY).orEmpty(),
            atMillis = bundle.getLong(KEY_AT, 0L),
            value = bundle.getDouble(KEY_VALUE, Double.NaN),
            durationMillis = bundle.getLong(KEY_DURATION, 0L),
            deviceId = bundle.getString(KEY_DEVICE),
        )

        /**
         * The answer to `getObservations(key, sinceMillis)`: the observations of [key] (every key
         * when it is null) that happened after [sinceMillis], oldest first, up to [MAX_PER_ANSWER].
         * Ones with no key or a value that is not a number are left out. When the page is full
         * the observations at the time of its last one stay in with it, so a client that
         * continues from that time loses none; the page may then exceed the limit by those.
         */
        fun page(observations: List<OpenLinkObservation>, key: String?, sinceMillis: Long): List<OpenLinkObservation> {
            val ordered = observations
                .filter { it.key.isNotEmpty() && !it.value.isNaN() && it.atMillis > sinceMillis && (key == null || it.key == key) }
                .sortedBy { it.atMillis }
            if (ordered.size <= MAX_PER_ANSWER) return ordered
            val lastAt = ordered[MAX_PER_ANSWER - 1].atMillis
            return ordered.takeWhile { it.atMillis <= lastAt }
        }

        @JvmField
        val CREATOR: Parcelable.Creator<OpenLinkObservation> = parcelableCreator(::fromBundle) { arrayOfNulls(it) }
    }
}

/** A kind of observation a host offers: what a client can ask `getObservations` for. */
data class OpenLinkObservationKey(
    /** The key, as in [OpenLinkObservation.key]. */
    val key: String,
    /** What the value is in, free text for a person or a client: `rating 1-5`, `flag`, `percent`; null if none. */
    val unit: String? = null,
) : Parcelable {

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) = dest.writeFields(
        Bundle().apply {
            putString(KEY_KEY, key)
            if (unit != null) putString(KEY_UNIT, unit)
        },
    )

    companion object {
        private const val KEY_KEY = "key"
        private const val KEY_UNIT = "unit"

        fun fromBundle(bundle: Bundle): OpenLinkObservationKey =
            OpenLinkObservationKey(bundle.getString(KEY_KEY).orEmpty(), bundle.getString(KEY_UNIT))

        @JvmField
        val CREATOR: Parcelable.Creator<OpenLinkObservationKey> = parcelableCreator(::fromBundle) { arrayOfNulls(it) }
    }
}
