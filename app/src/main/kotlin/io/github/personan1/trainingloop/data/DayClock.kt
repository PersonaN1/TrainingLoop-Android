package io.github.personan1.trainingloop.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.app.LocaleManager
import android.content.res.Resources
import android.os.Build
import androidx.core.content.ContextCompat
import io.github.personan1.trainingloop.core.CoreCalendar
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * iOS `Calendar.current` on Android: the device's time zone and the first weekday of the system *region*. Android
 * 13+ makes `Locale.getDefault()` the per-app language, while iOS takes `firstWeekday` from the Region setting
 * whatever the app's language, so the system's first locale is read instead (see [regionLocale]).
 */
fun CoreCalendar.Companion.device(): CoreCalendar = CoreCalendar.current(regionLocale())

/** The application, for [LocaleManager]; set by [installRegionLocale]. */
@Volatile
private var regionContext: Context? = null

/** Lets [regionLocale] ask [LocaleManager] for the system locales. Called first thing in `Application.onCreate`. */
fun installRegionLocale(context: Context) {
    regionContext = context.applicationContext
}

/**
 * The system's first locale (its region), not the per-app language. With a per-app language (Android 13+) the
 * process applies that language to `Resources.getSystem()` too, so only [LocaleManager.getSystemLocales] still has
 * the system's; before 13, and without [installRegionLocale] (unit tests), the system configuration has it.
 */
fun regionLocale(context: Context? = regionContext): Locale {
    val system = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && context != null) {
        context.getSystemService(LocaleManager::class.java)?.systemLocales?.takeUnless { it.isEmpty }?.get(0)
    } else {
        null
    }
    return system ?: Resources.getSystem().configuration.locales.get(0) ?: Locale.getDefault()
}

/** "Today" as the screens see it: the date in [calendar]'s zone, and that calendar (zone and first weekday). */
data class CurrentDay(val calendar: CoreCalendar, val date: LocalDate)

/**
 * The current day, zone and first weekday as one flow, so screens that cache "today" (History, the summary, the
 * calendar and the week on Workouts) work it out again when any of them changes: iOS reads `Calendar.current` and
 * `.now` at render time. [day] changes on a time, time-zone, date or locale broadcast, at the next midnight, and on
 * [refresh] (the activity coming back, a workout saved after midnight). Equal values are not emitted again.
 */
class DayClock(
    private val calendar: () -> CoreCalendar = { CoreCalendar.device() },
    private val now: () -> Instant = Instant::now,
) {
    private val _day = MutableStateFlow(read())
    val day: StateFlow<CurrentDay> = _day.asStateFlow()

    private fun read(): CurrentDay = calendar().let { CurrentDay(it, it.localDate(now())) }

    /** Reads the day, zone and first weekday again; a no-op for the screens when nothing changed. */
    fun refresh() {
        _day.value = read()
    }

    /**
     * Listens for the system broadcasts and ticks at every midnight on [scope], for the life of the process.
     * The midnight delay may run late while the device sleeps; the date broadcast and [refresh] cover that.
     */
    fun start(context: Context, scope: CoroutineScope) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = refresh()
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_LOCALE_CHANGED)
        }
        // System broadcasts reach a not-exported receiver.
        ContextCompat.registerReceiver(context.applicationContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch {
            day.collectLatest { current ->
                while (true) {
                    val next = current.calendar.startOf(current.date.plusDays(1))
                    delay(Duration.between(now(), next).toMillis().coerceAtLeast(0) + MIDNIGHT_SLACK_MILLIS)
                    refresh()
                }
            }
        }
    }

    private companion object {
        /** A moment after midnight, so the new day is read even when the timer runs a little early. */
        const val MIDNIGHT_SLACK_MILLIS = 1_000L
    }
}
