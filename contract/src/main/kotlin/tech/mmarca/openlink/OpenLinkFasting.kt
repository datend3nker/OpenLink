package tech.mmarca.openlink

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

/** One fast (version 11): it starts at [startMillis] and ends at [endMillis], both absolute epoch milliseconds. */
data class OpenLinkFastingWindow(val startMillis: Long, val endMillis: Long) {
    /** Both times real, the end after the start, and no longer than [MAX_DURATION_MILLIS]. */
    val isValid: Boolean
        get() = startMillis in OpenLinkFasting.TIMES && endMillis in OpenLinkFasting.TIMES &&
            endMillis - startMillis in 1..MAX_DURATION_MILLIS

    companion object {
        /** A bound against nonsense, not advice: what is safe is the client's to decide. */
        const val MAX_DURATION_MILLIS = 48L * 60 * 60 * 1000
    }
}

/** What the two fasting messages share. */
object OpenLinkFasting {
    /** Real times: after 1970 and before about the year 2243. */
    val TIMES = 1L..8_640_000_000_000L
}

/**
 * The fasting plan a client shares with the host (version 11, capability `fasting`), client to
 * host: the current fast and the coming ones, so the host's wearable runs on without the phone,
 * the preset's [label], and the times to remind of a meal or of water. It replaces what the
 * client said before; an empty one ([isEmpty]) clears it. No food, weight or calorie figure is
 * part of it. [valid] bounds it, on both sides.
 */
data class OpenLinkFastingPlan(
    val windows: List<OpenLinkFastingWindow> = emptyList(),
    val label: String = "",
    val mealReminderMillis: List<Long> = emptyList(),
    val waterReminderMillis: List<Long> = emptyList(),
) : Parcelable {
    /** No window and no reminder: nothing to show, whatever the label says. */
    val isEmpty: Boolean
        get() = windows.isEmpty() && mealReminderMillis.isEmpty() && waterReminderMillis.isEmpty()

    /**
     * Only what may cross: windows by start, one that is not valid or overlaps an earlier one
     * dropped, the first [MAX_WINDOWS] of them; reminder times real, once each, in order, the
     * first [MAX_MEAL_REMINDERS] and [MAX_WATER_REMINDERS]; the label without control characters,
     * at most [MAX_LABEL_LENGTH] long. An empty plan has no label.
     */
    fun valid(): OpenLinkFastingPlan {
        val kept = mutableListOf<OpenLinkFastingWindow>()
        for (window in windows.filter { it.isValid }.sortedBy { it.startMillis }) {
            if (kept.size == MAX_WINDOWS) break
            if (kept.isEmpty() || window.startMillis >= kept.last().endMillis) kept += window
        }
        val plan = OpenLinkFastingPlan(
            windows = kept,
            label = label.filterNot { it.isISOControl() }.trim().let(::cut),
            mealReminderMillis = mealReminderMillis.reminders(MAX_MEAL_REMINDERS),
            waterReminderMillis = waterReminderMillis.reminders(MAX_WATER_REMINDERS),
        )
        return if (plan.isEmpty) EMPTY else plan
    }

    private fun List<Long>.reminders(max: Int): List<Long> =
        filter { it in OpenLinkFasting.TIMES }.distinct().sorted().take(max)

    /** At most [MAX_LABEL_LENGTH] characters, never half of a surrogate pair. */
    private fun cut(text: String): String {
        val cut = text.take(MAX_LABEL_LENGTH)
        return if (cut.lastOrNull()?.isHighSurrogate() == true) cut.dropLast(1) else cut
    }

    fun toBundle(): Bundle = Bundle().apply {
        putLongArray(KEY_STARTS, windows.map { it.startMillis }.toLongArray())
        putLongArray(KEY_ENDS, windows.map { it.endMillis }.toLongArray())
        putString(KEY_LABEL, label)
        putLongArray(KEY_MEALS, mealReminderMillis.toLongArray())
        putLongArray(KEY_WATER, waterReminderMillis.toLongArray())
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) = dest.writeFields(toBundle())

    companion object {
        const val MAX_WINDOWS = 14
        const val MAX_LABEL_LENGTH = 32
        const val MAX_MEAL_REMINDERS = 64
        const val MAX_WATER_REMINDERS = 128

        /** A reader looks at no more than this many entries of a list, however many arrive. */
        private const val MAX_READ = 256
        private const val KEY_STARTS = "starts"
        private const val KEY_ENDS = "ends"
        private const val KEY_LABEL = "label"
        private const val KEY_MEALS = "meals"
        private const val KEY_WATER = "water"

        val EMPTY = OpenLinkFastingPlan()

        fun fromBundle(bundle: Bundle): OpenLinkFastingPlan {
            fun longs(key: String): List<Long> = bundle.getLongArray(key)?.take(MAX_READ).orEmpty()
            return OpenLinkFastingPlan(
                windows = longs(KEY_STARTS).zip(longs(KEY_ENDS)) { start, end -> OpenLinkFastingWindow(start, end) },
                label = bundle.getString(KEY_LABEL).orEmpty(),
                mealReminderMillis = longs(KEY_MEALS),
                waterReminderMillis = longs(KEY_WATER),
            )
        }

        @JvmField
        val CREATOR: Parcelable.Creator<OpenLinkFastingPlan> = parcelableCreator(::fromBundle) { arrayOfNulls(it) }
    }
}

/** What the person did with the fasting timer on the wearable (version 11). */
enum class OpenLinkFastingAction {
    /** Began a fast now, ahead of or outside the plan. */
    START,

    /** Ended the running fast early; the plan's later fasts stand. */
    BREAK,

    /** Turned the fasting timer off: no further fast until the client sends a plan. */
    STOP,
}

/**
 * One such action (version 11, capability `fasting`), host to client: [action] at [atMillis]
 * (the wearable's clock). [id] names it, chosen once by the wearable or the host, so a client
 * that hears it again applies it once. A host holds it until a client acknowledges it.
 */
data class OpenLinkFastingEvent(
    val id: String,
    val action: OpenLinkFastingAction,
    val atMillis: Long,
) : Parcelable {
    /** This event, or null if the id or the time does not fit. */
    fun valid(): OpenLinkFastingEvent? = takeIf { isId(id) && atMillis in OpenLinkFasting.TIMES }

    fun toBundle(): Bundle = Bundle().apply {
        putString(KEY_ID, id)
        putString(KEY_ACTION, action.name)
        putLong(KEY_AT, atMillis)
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) = dest.writeFields(toBundle())

    companion object {
        private const val KEY_ID = "id"
        private const val KEY_ACTION = "action"
        private const val KEY_AT = "at"
        private val ID = Regex("[A-Za-z0-9_-]{1,64}")

        /** Whether [id] can name an event: 1 to 64 letters, digits, `-` or `_`, as a UUID is. */
        fun isId(id: String): Boolean = ID.matches(id)

        /** An action this reader does not know leaves the id empty, so [valid] drops the event. */
        fun fromBundle(bundle: Bundle): OpenLinkFastingEvent {
            val action = bundle.getEnumOrNull<OpenLinkFastingAction>(KEY_ACTION)
            return OpenLinkFastingEvent(
                id = if (action == null) "" else bundle.getString(KEY_ID).orEmpty(),
                action = action ?: OpenLinkFastingAction.STOP,
                atMillis = bundle.getLong(KEY_AT),
            )
        }

        @JvmField
        val CREATOR: Parcelable.Creator<OpenLinkFastingEvent> = parcelableCreator(::fromBundle) { arrayOfNulls(it) }
    }
}
