package se.kodhast.dagboken.core.engine

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import se.kodhast.dagboken.core.model.Activity
import se.kodhast.dagboken.core.model.Checkin
import se.kodhast.dagboken.core.model.Option
import se.kodhast.dagboken.core.model.OptionIds
import se.kodhast.dagboken.core.model.OptionKind
import se.kodhast.dagboken.core.model.Screening
import se.kodhast.dagboken.core.model.SymptomScore

// Symptomvalen i formulären (SCR-2, AKT-6, SJ-3) – vilka alternativ som visas, vilka som står som chips och vilket som är "Övrigt".

/**
 * "Övrigt" bland symptomen (AKT-6, SCR-2): 3.x:s fasta alternativ för egen beskrivning, med samma id som
 * konverteraren gav det och Listor ger det ([OptionIds.of]) – ett namnbyte behåller id:t och därmed fritexten.
 */
val OTHER_SYMPTOM_ID: String = OptionIds.of(OptionKind.SYMPTOM, OptionIds.OTHER)

/**
 * AKT-6: ett symptom som angetts i en måendelogg, aktivitet eller incheckning så här många dagar före postens dag (eller
 * samma dag) står som chip; annars under "Fler symptom". 3 dagar sedan = chip, 4 = meny. Ingen inställning.
 */
const val RECENT_SYMPTOM_DAYS = 3

/** Dagarna vars loggar gör ett symptom aktuellt för en post på [date] (AKT-6): [RECENT_SYMPTOM_DAYS] dagar före till och med [date]. */
fun recentSymptomWindow(date: LocalDate): ClosedRange<LocalDate> = date.minus(RECENT_SYMPTOM_DAYS, DateTimeUnit.DAY)..date

/**
 * Symptomen i ett formulär (AKT-6): [chips] står som chips, [more] under "Fler symptom (N)" – båda i listans ordning
 * (stjärnmärkta först, sedan `sortOrder`).
 */
data class SymptomChoices(val chips: List<Option>, val more: List<Option>) {
    /** Alla symptom som går att välja: chipsen och sedan menyn. */
    val all: List<Option> get() = chips + more
}

/**
 * Symptomen som går att välja i ett formulär (SCR-2, AKT-6, SJ-3): listans aktiva symptom, stjärnmärkta först och sedan i
 * listans ordning (som favoriterna i [typeChoices]), och de arkiverade som posten har ([chosen]) – så att en ändrad post
 * visar sina symptom med namn. Som chips står de valda ([chosen]: den lagrade postens och formulärets), de
 * stjärnmärkta och de som enligt [lastUse] (symptomets id → senast angiven dag, [lastSymptomUse]) angetts inom
 * [recentSymptomWindow] för postens dag [date]; övriga står under "Fler symptom". Utan [date] avgör bara valda och
 * stjärnmärkta. [kept] är symptom som valts tidigare under samma redigering: de står kvar som chips också när de
 * avmarkerats, så att ett chip inte flyttar till menyn mitt i redigeringen. Ordningen är densamma i båda delarna,
 * så att ett chip inte hoppar när det väljs.
 */
fun symptomChoices(
    options: List<Option>,
    chosen: List<SymptomScore>,
    lastUse: Map<String, LocalDate> = emptyMap(),
    date: LocalDate? = null,
    kept: Set<String> = emptySet()
): SymptomChoices {
    val ids = chosen.mapTo(HashSet(kept)) { it.optionId }
    val window = date?.let(::recentSymptomWindow)
    val (chips, more) = options
        .filter { it.kind == OptionKind.SYMPTOM && (!it.archived || it.id in ids) }
        .sortedWith(compareByDescending<Option> { it.favorite }.thenBy { it.sortOrder })
        .partition { option -> option.id in ids || option.favorite || (window != null && lastUse[option.id]?.let { it in window } == true) }
    return SymptomChoices(chips, more)
}

/**
 * AKT-6: senast angiven dag per symptom (id → dag) ur måendeloggarna, aktiviteterna och incheckningarna – varje
 * symptom i en posts `symptoms` räknas som angett, också utan poäng (från 3.x). Bara poster med en dag i [within]
 * räknas, så att en senare post inte skymmer en inom fönstret.
 */
fun lastSymptomUse(
    screenings: List<Screening>,
    activities: List<Activity>,
    checkins: List<Checkin>,
    within: ClosedRange<LocalDate>
): Map<String, LocalDate> {
    val posts = screenings.map { it.date to it.symptoms } + activities.map { it.date to it.symptoms } + checkins.map { it.date to it.symptoms }
    val last = HashMap<String, LocalDate>()
    for ((date, symptoms) in posts) {
        if (date == null || date !in within) continue
        symptoms.forEach { symptom -> last.merge(symptom.optionId, date) { old, new -> maxOf(old, new) } }
    }
    return last
}
