package io.github.personan1.trainingloop.ui.history

import android.content.res.Resources
import io.github.personan1.trainingloop.core.CoreCalendar
import io.github.personan1.trainingloop.core.DateInterval
import io.github.personan1.trainingloop.core.Equipment
import io.github.personan1.trainingloop.core.SummaryPeriod
import io.github.personan1.trainingloop.core.TextExport
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.WorkoutWithEntries
import io.github.personan1.trainingloop.ui.common.ExerciseLookup
import io.github.personan1.trainingloop.ui.common.locale
import java.time.Instant
import java.time.LocalDate

/**
 * Workouts as text (SPEC D12, TECH T11; iOS `TextExport(exercises:unit:)` in ExportParts.swift): in the interface
 * language with its region (the resources' locale), names from [ExerciseLookup] ("Unknown Exercise" for a gone one).
 */
class HistoryTextExport(private val resources: Resources) {
    fun textExport(lookup: ExerciseLookup, unit: WeightUnit): TextExport =
        TextExport(unit = unit, locale = resources.locale) { id ->
            TextExport.ExerciseInfo(name = lookup.name(id, resources), addsWeight = lookup[id]?.equipment == Equipment.Bodyweight)
        }

    /** One record (the record screen's Share). */
    fun workout(record: WorkoutWithEntries, lookup: ExerciseLookup, unit: WeightUnit): String =
        textExport(lookup, unit).workout(record.exported)

    /** Several records, oldest first, with the period's totals; [interval] null for "all of them". */
    fun period(records: List<WorkoutWithEntries>, lookup: ExerciseLookup, unit: WeightUnit, interval: DateInterval?): String =
        textExport(lookup, unit).period(records.map { it.exported }, interval)
}

/** The export sheet's choice (iOS `HistoryExportView.Period`). */
enum class ExportPeriod { Week, Month, Year, All, Dates }

/** iOS `HistoryExportView.interval`: the chosen days; null for all of History. [from], [to] are days, inclusive. */
fun exportInterval(
    period: ExportPeriod,
    from: LocalDate,
    to: LocalDate,
    now: Instant,
    calendar: CoreCalendar,
): DateInterval? = when (period) {
    ExportPeriod.Week -> SummaryPeriod.Week.interval(now, calendar)
    ExportPeriod.Month -> SummaryPeriod.Month.interval(now, calendar)
    ExportPeriod.Year -> SummaryPeriod.Year.interval(now, calendar)
    ExportPeriod.All -> null
    ExportPeriod.Dates -> DateInterval(calendar.startOf(from), calendar.startOf(maxOf(from, to).plusDays(1)))
}
