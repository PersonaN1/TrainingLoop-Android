package io.github.personan1.trainingloop.tips

/**
 * First-run hints (SPEC D25, DESIGN V15), ported from iOS `Tips.swift` (TipKit) and `CalendarLegendTip`
 * (`CalendarParts.swift`). [id] is the persisted key, the iOS tip ID without its generation suffix. Each tip shows
 * once and goes away after its close button or after the action it talks about.
 */
enum class Tip(val id: String) {
    /** Top of the Workouts tab: what the example templates do. Done when closed. */
    TemplatesIntro("templatesIntro"),

    /** Long press on a template is invisible otherwise; after the intro and once a template has been opened. */
    TemplateActions("templateActions"),

    /** Workouts tab, after the intro: the week strip there can be turned off (SPEC D26). Done when the setting changes. */
    WeekToggle("weekToggle"),

    /** On the template preview's Start button. Done when the workout is started there. */
    Start("start"),

    /** First visit to the Calendar: what the dots mean. Done when the legend (ⓘ) is opened. */
    CalendarLegend("calendarLegend"),

    /** Top of the Exercises tab: every exercise has its chart and records. Done once a detail screen opens. */
    ExerciseStats("exerciseStats"),

    /** On Exercises → Select, after the statistics tip is done. */
    MergeExercises("mergeExercises"),

    /** On the exercise type in the custom exercise editor (SPEC D27). */
    ExerciseTypes("exerciseTypes"),

    /** Top of History: workouts go out as text. Done once the export or Select is opened. */
    ShareHistory("shareHistory"),

    /** Under the first unfinished both-sides exercise of a workout (D23). Done once a set is split. */
    SplitSet("splitSet"),

    /** On the summary of the first workout. Done once it is saved. */
    History("history"),
}

/**
 * The iOS launch arguments `-hideTips` / `-showAllTips` (TipKit `hideAllTipsForTesting` / `showAllTipsForTesting`),
 * for store screenshots and UI checks. Held in memory for the process, never stored.
 */
sealed interface TipsTesting {
    /** No tip shows. */
    data object HideAll : TipsTesting

    /** Every tip shows, whatever its rules or an earlier close, until it is closed in this process ([closed]). */
    data class ShowAll(val closed: Set<String> = emptySet()) : TipsTesting
}

/**
 * What the user has closed or done, and the display rules over it. Immutable: every event returns a new state.
 * The flags are the TipKit `@Parameter`s of the iOS app.
 */
data class TipsState(
    val dismissed: Set<String> = emptySet(),
    /** iOS `TemplateActionsTip.introDone`: the Workouts intro tip is closed. */
    val introDone: Boolean = false,
    /** iOS `TemplateActionsTip.openedTemplate`: a template preview has been opened. */
    val openedTemplate: Boolean = false,
    /** iOS `MergeExercisesTip.statsTipDone`. */
    val statsTipDone: Boolean = false,
    /** Launch override, not persisted. */
    val testing: TipsTesting? = null,
) {
    fun isEligible(tip: Tip): Boolean = when (val testing = testing) {
        TipsTesting.HideAll -> false
        is TipsTesting.ShowAll -> tip.id !in testing.closed
        null -> tip.id !in dismissed && when (tip) {
            Tip.TemplateActions -> introDone && openedTemplate
            Tip.WeekToggle -> introDone
            Tip.MergeExercises -> statsTipDone
            Tip.TemplatesIntro, Tip.Start, Tip.CalendarLegend, Tip.ExerciseStats, Tip.ExerciseTypes,
            Tip.ShareHistory, Tip.SplitSet, Tip.History,
            -> true
        }
    }

    /** Whether [tip] is closed for good (an event about it changes nothing). */
    fun isDone(tip: Tip): Boolean = when (val testing = testing) {
        is TipsTesting.ShowAll -> tip.id in testing.closed
        else -> tip.id in dismissed
    }

    /**
     * The close button, tapping outside a popup, or the action the tip speaks about. Closing the intro unlocks the
     * template actions and week tips (iOS `onTipInvalidated(introTip)`), closing the statistics tip the merge tip.
     */
    fun dismiss(tip: Tip): TipsState = copy(
        dismissed = dismissed + tip.id,
        introDone = introDone || tip == Tip.TemplatesIntro,
        statsTipDone = statsTipDone || tip == Tip.ExerciseStats,
        testing = testing.afterClosing(tip),
    )

    /** A template preview opened (iOS `TemplateActionsTip.openedTemplate = true`). */
    fun openedTemplate(): TipsState = copy(openedTemplate = true)
}

/** [tip] closed under the launch override: with [TipsTesting.ShowAll] it goes away for the rest of the process. */
fun TipsTesting?.afterClosing(tip: Tip): TipsTesting? =
    if (this is TipsTesting.ShowAll) copy(closed = closed + tip.id) else this
