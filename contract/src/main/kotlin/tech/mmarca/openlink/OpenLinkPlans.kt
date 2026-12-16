package tech.mmarca.openlink

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

/**
 * One workout plan the user made in the client: a [name] they chose and its [goal], the goal
 * id of a plan of steps (`steps:d2000:d3000p240-299:d2000`, see [OpenLinkRecordingRequest.goal]), for
 * the workout type [exerciseType] (a Health Connect `EXERCISE_TYPE_*` value) or [ANY_TYPE], which
 * a wearable offers for every type.
 */
data class OpenLinkPlan(val name: String, val goal: String, val exerciseType: Int = ANY_TYPE) {
    /** Whether the name is a short line of text and the goal is a plan of steps. */
    val isValid: Boolean
        get() = name == name.trim() && name.length in 1..MAX_NAME_CHARS && name.none { it.isISOControl() } &&
            goal.startsWith(STEPS_PREFIX) && OpenLinkRecordingRequest.isGoal(goal) && exerciseType >= ANY_TYPE

    companion object {
        const val ANY_TYPE: Int = -1
        const val MAX_NAME_CHARS: Int = 24
        private const val STEPS_PREFIX = "steps:"
    }
}

/**
 * The plans a client shares with the host (version 6, capability `plans`), client to host: all
 * of them, so a list replaces what the client said before and an empty one removes them. At
 * most [MAX_PLANS]; a plan that does not fit [OpenLinkPlan.isValid] is dropped by [valid] on
 * both sides, as are plans past the limit and a second plan with a name already taken.
 */
data class OpenLinkPlans(val plans: List<OpenLinkPlan> = emptyList()) : Parcelable {
    /** Only what may cross, in the order given. */
    fun valid(): OpenLinkPlans =
        OpenLinkPlans(plans.filter { it.isValid }.distinctBy { it.name }.take(MAX_PLANS))

    fun toBundle(): Bundle = Bundle().apply {
        putStringArrayList(KEY_NAMES, ArrayList(plans.map { it.name }))
        putStringArrayList(KEY_GOALS, ArrayList(plans.map { it.goal }))
        putIntArray(KEY_TYPES, plans.map { it.exerciseType }.toIntArray())
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) = dest.writeFields(toBundle())

    companion object {
        const val MAX_PLANS: Int = 8
        private const val KEY_NAMES = "names"
        private const val KEY_GOALS = "goals"
        private const val KEY_TYPES = "types"

        val EMPTY = OpenLinkPlans()

        /** Reads every plan the bundle holds, so [valid] can drop and a receiver can count them. */
        fun fromBundle(bundle: Bundle): OpenLinkPlans {
            val names = bundle.getStringArrayList(KEY_NAMES).orEmpty()
            val goals = bundle.getStringArrayList(KEY_GOALS).orEmpty()
            val types = bundle.getIntArray(KEY_TYPES) ?: IntArray(0)
            return OpenLinkPlans(names.zip(goals).mapIndexed { i, (name, goal) -> OpenLinkPlan(name, goal, types.getOrElse(i) { OpenLinkPlan.ANY_TYPE }) })
        }

        @JvmField
        val CREATOR: Parcelable.Creator<OpenLinkPlans> = parcelableCreator(::fromBundle) { arrayOfNulls(it) }
    }
}
