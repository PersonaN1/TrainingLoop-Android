package io.github.personan1.trainingloop.ui.exercisedetail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.personan1.trainingloop.core.ExerciseStats
import io.github.personan1.trainingloop.core.WeightUnit
import io.github.personan1.trainingloop.data.AppSettingsValues
import io.github.personan1.trainingloop.data.ExerciseEntity
import io.github.personan1.trainingloop.data.ExerciseRepository
import io.github.personan1.trainingloop.data.ExerciseWorkout
import io.github.personan1.trainingloop.data.HistoryRepository
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The exercise as the screen knows it: not read yet, gone (deleted elsewhere) or there. */
sealed interface ExerciseLoad {
    data object Loading : ExerciseLoad

    data object Missing : ExerciseLoad

    data class Loaded(val exercise: ExerciseEntity) : ExerciseLoad
}

/** The chart's choices (iOS `@State metric, period, seconds`). */
data class ChartChoice(
    val metric: ExerciseStats.Metric = ExerciseStats.Metric.BestWeight,
    val period: ChartPeriod = ChartPeriod.ThreeMonths,
    /** The chart's set time for reps in a set time (SPEC D27); null picks the most done. */
    val seconds: Int? = null,
)

/** History read in the background (TECH T12); [workouts] null until the first read is done. */
data class HistoryLoad(val workouts: List<ExerciseWorkout>? = null, val stats: ExerciseStats = ExerciseStats(emptyList()))

data class ExerciseDetailUiState(
    val exercise: ExerciseLoad = ExerciseLoad.Loading,
    val history: HistoryLoad = HistoryLoad(),
    val choice: ChartChoice = ChartChoice(),
    val unit: WeightUnit = WeightUnit.Kg,
) {
    /** The chart's metrics: weighted ones only when some set had weight (iOS `metrics`). */
    val metrics: List<ExerciseStats.Metric>
        get() {
            val exercise = (exercise as? ExerciseLoad.Loaded)?.exercise ?: return emptyList()
            return ExerciseStats.Metric.available(exercise.measure, exercise.weighted && history.stats.hasWeight)
        }
}

/** What "Duplicate" does (SPEC D8): open the editor on a copy, or say the limit is reached. */
sealed interface DuplicateResult {
    data object LimitReached : DuplicateResult

    data class Copy(val sourceId: UUID, val name: String) : DuplicateResult
}

/** How the exercise leaves the catalog (iOS `Removal`). */
enum class Removal { Hide, Archive, Delete }

/**
 * iOS `ExerciseDetailView`'s state and actions: the exercise, its history and statistics, the chart's choices
 * and the catalog actions (SPEC D8, D10). [inWorkout] tells whether the running workout uses an exercise.
 */
class ExerciseDetailViewModel(
    private val exerciseId: UUID,
    private val exercises: ExerciseRepository,
    private val history: HistoryRepository,
    settings: Flow<AppSettingsValues>,
    private val inWorkout: (UUID) -> Boolean,
) : ViewModel() {
    private val historyState = MutableStateFlow(HistoryLoad())
    private val choice = MutableStateFlow(ChartChoice())
    private var loadJob: Job? = null

    /** Set once the exercise leaves the catalog: the screen is closing and must not close again. */
    var leaving: Boolean = false
        private set

    private val exerciseFlow: Flow<ExerciseLoad> = exercises.observe(exerciseId)
        .map<ExerciseEntity?, ExerciseLoad> { it?.let(ExerciseLoad::Loaded) ?: ExerciseLoad.Missing }
        .onStart { emit(ExerciseLoad.Loading) }

    val state: StateFlow<ExerciseDetailUiState> =
        combine(exerciseFlow, historyState, choice, settings) { exercise, history, choice, values ->
            ExerciseDetailUiState(exercise, history, choice, values.weightUnit)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExerciseDetailUiState())

    /** Reads the history again; the screen calls it each time it shows, as a workout may have been edited. */
    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val read = history.exerciseHistory(exerciseId)
            historyState.value = HistoryLoad(read.workouts, read.stats)
            val exercise = exercises.get(exerciseId) ?: return@launch
            val metrics = ExerciseStats.Metric.available(exercise.measure, exercise.weighted && read.stats.hasWeight)
            choice.update { if (it.metric !in metrics && metrics.isNotEmpty()) it.copy(metric = metrics.first()) else it }
        }
    }

    /** Waits for the read started by [load] (tests). */
    suspend fun awaitLoad() {
        loadJob?.join()
    }

    fun selectMetric(metric: ExerciseStats.Metric) = choice.update { it.copy(metric = metric) }

    fun selectPeriod(period: ChartPeriod) = choice.update { it.copy(period = period) }

    fun selectSeconds(seconds: Int) = choice.update { it.copy(seconds = seconds) }

    /** "Duplicate": refused at the custom exercise limit (D8, D15), else a free "Name (2)". */
    suspend fun duplicate(): DuplicateResult? {
        val exercise = exercises.get(exerciseId) ?: return null
        if (!exercises.canAddCustom()) return DuplicateResult.LimitReached
        return DuplicateResult.Copy(exercise.id, exercises.copyName(exercise))
    }

    /** History, a template or the running workout use it: "Delete" archives it instead (SPEC D8). */
    suspend fun keepsRecords(): Boolean = exercises.keepsRecords(exerciseId, inWorkout(exerciseId))

    /**
     * Takes the exercise out of the catalog. The screen goes back right after; the write finishes even when this
     * view model is cleared meanwhile.
     */
    fun remove(removal: Removal): Job {
        leaving = true
        return viewModelScope.launch {
            withContext(NonCancellable) {
                when (removal) {
                    Removal.Hide -> exercises.setHidden(exerciseId, true)
                    Removal.Archive -> exercises.setArchived(exerciseId, true)
                    // Checked again at the moment of deleting: something may have started using it.
                    Removal.Delete -> if (keepsRecords()) {
                        exercises.setArchived(exerciseId, true)
                    } else {
                        exercises.delete(exerciseId)
                    }
                }
            }
        }
    }

    /** Current choice, for tests. */
    val chartChoice: StateFlow<ChartChoice> get() = choice.asStateFlow()
}
