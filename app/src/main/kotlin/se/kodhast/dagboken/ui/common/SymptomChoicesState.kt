package se.kodhast.dagboken.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import kotlinx.datetime.LocalDate
import se.kodhast.dagboken.core.engine.SymptomChoices
import se.kodhast.dagboken.core.engine.symptomChoices
import se.kodhast.dagboken.core.model.Option
import se.kodhast.dagboken.core.model.SymptomScore

/**
 * Symptomvalen för ett formulär (AKT-6, SCR-2, SJ-3) – en gång för måendearket, aktiviteten och incheckningen:
 * [symptomChoices] med den lagrade postens ([stored]) och formulärets ([current]) symptom, och de som valts tidigare
 * under redigeringen, så att ett symptom som väljs ur "Fler symptom" och sedan avmarkeras står kvar som chip tills
 * formuläret stängs (efter sparning räknas det med i [lastUse]).
 */
@Composable
fun rememberSymptomChoices(
    options: List<Option>,
    stored: List<SymptomScore>,
    current: List<SymptomScore>,
    lastUse: Map<String, LocalDate>,
    date: LocalDate?
): SymptomChoices {
    // Inte ett tillstånd: det som valts läggs till efter kompositionen och läses vid nästa, som kommer med nästa ändring.
    val picked = remember { HashSet<String>() }
    SideEffect { current.forEach { picked += it.optionId } }
    return remember(options, stored, current, lastUse, date) { symptomChoices(options, stored + current, lastUse, date, picked.toSet()) }
}
