package se.kodhast.dagboken.ui.common

import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.LocalDate
import se.kodhast.dagboken.core.engine.lastSymptomUse
import se.kodhast.dagboken.core.engine.recentSymptomWindow
import se.kodhast.dagboken.data.common.withFallback
import se.kodhast.dagboken.data.repository.ActivityRepository
import se.kodhast.dagboken.data.repository.IllnessRepository
import se.kodhast.dagboken.data.repository.ScreeningRepository
import se.kodhast.dagboken.data.repository.observeAllCheckins
import se.kodhast.ui.common.screenSharing

/**
 * Senast angivna symptom för formulärens symptomval (AKT-6, SCR-2, SJ-3) – en gång för måendearket, aktiviteten och
 * incheckningen: måendeloggarna, aktiviteterna och incheckningarna i [recentSymptomWindow] för postens dag, räknade
 * i `:core` ([lastSymptomUse]) till symptomets id → senast angiven dag. Läses om när dagen byts; tom utan dag och vid
 * läsfel (ett tillägg som inte får fälla formuläret, `withFallback`).
 */
class SymptomUse @Inject constructor(
    private val screenings: ScreeningRepository,
    private val activities: ActivityRepository,
    private val illnesses: IllnessRepository
) {
    /** Senast angiven dag per symptom för en post på [date] (`null` = inte läst än), följd medan formuläret är öppet ([sharing]). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun lastUse(
        date: Flow<LocalDate?>,
        scope: CoroutineScope,
        sharing: SharingStarted = screenSharing(forgetWhenStopped = false)
    ): StateFlow<Map<String, LocalDate>> = date.distinctUntilChanged().flatMapLatest { day ->
        if (day == null) {
            flowOf(emptyMap())
        } else {
            val window = recentSymptomWindow(day)
            combine(
                screenings.observeDays(window.start, window.endInclusive).withFallback(emptyList()),
                activities.observeDays(window.start, window.endInclusive).withFallback(emptyList()),
                illnesses.observeAllCheckins { _, checkins -> checkins.values.flatten() }.withFallback(emptyList())
            ) { s, a, c -> lastSymptomUse(s, a, c, window) }
        }
    }.distinctUntilChanged().stateIn(scope, sharing, emptyMap())
}
