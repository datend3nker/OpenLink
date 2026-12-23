package tech.mmarca.openlink

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

/**
 * One night as the client shows it (version 10, capability `sleep`), after its own choice of
 * source, merging and window, so the host's wearable shows the same night. [epochDay] is the
 * local date of waking up. Every figure is optional: null is "not known", never zero. Minutes are
 * of one night, 0..[MAX_MINUTES]; [bedStartMinute] and [bedEndMinute] are minutes of the local day,
 * 0..1439, the bed time possibly the evening before.
 */
data class OpenLinkSleepNight(
    val epochDay: Long,
    val asleepMinutes: Int? = null,
    val awakeMinutes: Int? = null,
    val remMinutes: Int? = null,
    val lightMinutes: Int? = null,
    val deepMinutes: Int? = null,
    val inBedMinutes: Int? = null,
    val bedStartMinute: Int? = null,
    val bedEndMinute: Int? = null,
) {
    /** This night with every figure outside its range dropped, or null if the date is out of range or nothing is left. */
    fun valid(): OpenLinkSleepNight? {
        if (epochDay !in EPOCH_DAYS) return null
        val v = copy(
            asleepMinutes = asleepMinutes?.takeIf { it in 0..MAX_MINUTES },
            awakeMinutes = awakeMinutes?.takeIf { it in 0..MAX_MINUTES },
            remMinutes = remMinutes?.takeIf { it in 0..MAX_MINUTES },
            lightMinutes = lightMinutes?.takeIf { it in 0..MAX_MINUTES },
            deepMinutes = deepMinutes?.takeIf { it in 0..MAX_MINUTES },
            inBedMinutes = inBedMinutes?.takeIf { it in 0..MAX_MINUTES },
            bedStartMinute = bedStartMinute?.takeIf { it in 0 until MINUTES_PER_DAY },
            bedEndMinute = bedEndMinute?.takeIf { it in 0 until MINUTES_PER_DAY },
        )
        return v.takeUnless { it.isEmpty }
    }

    /** No figure at all. */
    val isEmpty: Boolean
        get() = asleepMinutes == null && awakeMinutes == null && remMinutes == null && lightMinutes == null &&
            deepMinutes == null && inBedMinutes == null && bedStartMinute == null && bedEndMinute == null

    companion object {
        const val MAX_MINUTES = 1440
        const val MINUTES_PER_DAY = 1440

        /** 1970-01-01 to about the year 2243: any real date. */
        val EPOCH_DAYS = 0L..100_000L
    }
}

/**
 * The nights a client shares with the host (version 10, capability `sleep`), client to host: all
 * of them it wants shown, so a list replaces what the client said before and an empty one removes
 * them. At most [MAX_NIGHTS], one per [OpenLinkSleepNight.epochDay] (the last given wins); the
 * newest are kept when there are more. [valid] drops what does not fit, on both sides.
 * Columns, as the other parcelables: about 14 x 9 integers, far below any size limit.
 */
data class OpenLinkSleepNights(val nights: List<OpenLinkSleepNight> = emptyList()) : Parcelable {
    /** Only what may cross, newest [MAX_NIGHTS] days, oldest first. */
    fun valid(): OpenLinkSleepNights =
        OpenLinkSleepNights(
            nights.mapNotNull { it.valid() }.associateBy { it.epochDay }.values
                .sortedBy { it.epochDay }.takeLast(MAX_NIGHTS),
        )

    fun toBundle(): Bundle = Bundle().apply {
        putLongArray(KEY_DAYS, nights.map { it.epochDay }.toLongArray())
        putIntArray(KEY_ASLEEP, column { it.asleepMinutes })
        putIntArray(KEY_AWAKE, column { it.awakeMinutes })
        putIntArray(KEY_REM, column { it.remMinutes })
        putIntArray(KEY_LIGHT, column { it.lightMinutes })
        putIntArray(KEY_DEEP, column { it.deepMinutes })
        putIntArray(KEY_IN_BED, column { it.inBedMinutes })
        putIntArray(KEY_BED_START, column { it.bedStartMinute })
        putIntArray(KEY_BED_END, column { it.bedEndMinute })
    }

    /** A column with [ABSENT] for null. */
    private fun column(of: (OpenLinkSleepNight) -> Int?): IntArray = nights.map { of(it) ?: ABSENT }.toIntArray()

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) = dest.writeFields(toBundle())

    companion object {
        const val MAX_NIGHTS = 14
        private const val ABSENT = Int.MIN_VALUE
        private const val KEY_DAYS = "days"
        private const val KEY_ASLEEP = "asleep"
        private const val KEY_AWAKE = "awake"
        private const val KEY_REM = "rem"
        private const val KEY_LIGHT = "light"
        private const val KEY_DEEP = "deep"
        private const val KEY_IN_BED = "inBed"
        private const val KEY_BED_START = "bedStart"
        private const val KEY_BED_END = "bedEnd"

        val EMPTY = OpenLinkSleepNights()

        /** Reads every night the bundle holds (at most a generous bound), so [valid] can drop and a receiver can count. */
        fun fromBundle(bundle: Bundle): OpenLinkSleepNights {
            val days = bundle.getLongArray(KEY_DAYS) ?: return EMPTY
            fun col(key: String, i: Int): Int? = bundle.getIntArray(key)?.getOrNull(i)?.takeIf { it != ABSENT }
            return OpenLinkSleepNights(
                days.take(MAX_READ).mapIndexed { i, day ->
                    OpenLinkSleepNight(
                        day, col(KEY_ASLEEP, i), col(KEY_AWAKE, i), col(KEY_REM, i), col(KEY_LIGHT, i),
                        col(KEY_DEEP, i), col(KEY_IN_BED, i), col(KEY_BED_START, i), col(KEY_BED_END, i),
                    )
                },
            )
        }

        /** A reader looks at no more than this many entries, however many arrive. */
        private const val MAX_READ = 256

        @JvmField
        val CREATOR: Parcelable.Creator<OpenLinkSleepNights> = parcelableCreator(::fromBundle) { arrayOfNulls(it) }
    }
}

/**
 * The client asks the host to show the morning sleep rating on its wearable (version 10,
 * capability `sleep`), once the client has computed the night [epochDay] (the local date of waking
 * up): the [score] (0..100) and [asleepMinutes] are shown with the question "how did you sleep?",
 * answered 1 to 5. The answer comes back as [OpenLinkSleepRating]. Wording, language and layout are
 * the host's. Both figures are optional.
 */
data class OpenLinkSleepRatingPrompt(
    val epochDay: Long,
    val score: Int? = null,
    val asleepMinutes: Int? = null,
) : Parcelable {
    /** This prompt with a figure out of range dropped, or null if the date is out of range. */
    fun valid(): OpenLinkSleepRatingPrompt? =
        if (epochDay !in OpenLinkSleepNight.EPOCH_DAYS) null else copy(
            score = score?.takeIf { it in 0..100 },
            asleepMinutes = asleepMinutes?.takeIf { it in 0..OpenLinkSleepNight.MAX_MINUTES },
        )

    fun toBundle(): Bundle = Bundle().apply {
        putLong(KEY_DAY, epochDay)
        putNullableInt(KEY_SCORE, score)
        putNullableInt(KEY_ASLEEP, asleepMinutes)
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) = dest.writeFields(toBundle())

    companion object {
        private const val KEY_DAY = "epochDay"
        private const val KEY_SCORE = "score"
        private const val KEY_ASLEEP = "asleepMinutes"

        fun fromBundle(bundle: Bundle): OpenLinkSleepRatingPrompt =
            OpenLinkSleepRatingPrompt(bundle.getLong(KEY_DAY, -1L), bundle.getNullableInt(KEY_SCORE), bundle.getNullableInt(KEY_ASLEEP))

        @JvmField
        val CREATOR: Parcelable.Creator<OpenLinkSleepRatingPrompt> = parcelableCreator(::fromBundle) { arrayOfNulls(it) }
    }
}

/** The person's answer to a sleep rating question (version 10): [rating] 1 to 5 for the night [epochDay]. */
object OpenLinkSleepRating {
    val RATINGS = 1..5
}
