package se.kodhast.dagboken.core.engine

import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import se.kodhast.dagboken.core.model.Dose
import se.kodhast.dagboken.core.model.DoseStatus
import se.kodhast.dagboken.core.model.Prescription
import se.kodhast.dagboken.core.model.PrnMedicine
import se.kodhast.dagboken.core.model.Slot

// Vid behov-doser (FAV-4, FAV-5, FAV-11, FAV-13, FAV-14, MED-11, MED-16) – port av 3.x `CheckCooldownUseCase`,
// `CheckDailyLimitUseCase` och beräkningsdelen av `LogVidBehovDosUseCase`. Samma regler för
// snabbvalet på Idag och för loggning i efterhand: allt utvärderas mot ögonblicket [at] dosen gäller.

/** Utfallet av en kontroll innan en vid behov-dos loggas. */
sealed interface PrnCheck {
    data object Allowed : PrnCheck

    /** Ett utfall som användaren kan bekräfta bort ("Ta ändå"): kylperioden (FAV-4) och dagar i rad (FAV-14). */
    sealed interface Confirmable : PrnCheck

    /** FAV-4: kylperioden pågår; [remaining] kvar till nästa dos. Användaren kan välja att ta dosen ändå. */
    data class Cooldown(val remaining: Duration) : Confirmable

    /** FAV-5: dagens gräns är nådd – blockerar alltid. */
    data object DailyLimitReached : PrnCheck

    /** FAV-14: dosen blir dag [day] i rad, över gränsen [limit]. Användaren kan välja att ta dosen ändå. */
    data class DaysInRow(val day: Int, val limit: Int) : Confirmable

    /** FAV-14: pausen efter en hel följd pågår till och med [lastDay]. Användaren kan välja att ta dosen ändå. */
    data class Pause(val lastDay: LocalDate) : Confirmable
}

/**
 * Om [dose] är en tagen dos av den här medicinen: loggad från den ([Dose.prnId]) eller med samma namn
 * oavsett skiftläge, som 3.x (som bara hade namnet – även en tagen receptdos med samma namn räknas).
 * Ett tomt namn matchar aldrig på namn, bara på [Dose.prnId].
 */
fun PrnMedicine.isTakenDoseOf(dose: Dose): Boolean = dose.status == DoseStatus.TAKEN &&
    (dose.prnId == id || (name.isNotBlank() && dose.name.equals(name, ignoreCase = true)))

/** När en tagen dos togs: [Dose.takenAt] (MED-14), annars [Dose.createdAt] (3.x `timestamp`). */
fun Dose.takenMoment(): Instant? = takenAt ?: createdAt

/**
 * FAV-4: kvarvarande kylperiod vid [at], räknat från den senaste tagna dosen vid eller före [at]
 * (MED-16: en dos loggad senare spärrar inte en tidigare). `null` när ingen kylperiod pågår –
 * [PrnMedicine.minHoursBetween] 0 eller mindre, ingen tidigare dos, eller perioden har gått ut.
 */
fun PrnMedicine.cooldownRemaining(doses: Iterable<Dose>, at: Instant): Duration? {
    if (minHoursBetween <= 0) return null
    val last = doses.filter(::isTakenDoseOf).mapNotNull { it.takenMoment() }.filter { it <= at }.maxOrNull() ?: return null
    val remaining = minHoursBetween.hours - (at - last)
    return remaining.takeIf { it.isPositive() }
}

/** FAV-5: antalet tagna doser av den här medicinen ([isTakenDoseOf]) på [date]. */
fun PrnMedicine.takenOn(doses: Iterable<Dose>, date: LocalDate): Int = doses.count { it.date == date && isTakenDoseOf(it) }

/** FAV-14: dagarna med minst en tagen dos av den här medicinen ([isTakenDoseOf]). */
private fun PrnMedicine.doseDays(doses: Iterable<Dose>): Set<LocalDate> = doses.filter(::isTakenDoseOf).mapNotNullTo(HashSet()) { it.date }

/** FAV-14: dagar utan dos som inte bryter en följd – en kort lucka räknas inte som vila för slemhinnan. */
const val MAX_GAP_DAYS = 2

/** FAV-14: den senaste dosdagen i [from] eller upp till [MAX_GAP_DAYS] dagar före – `null` om luckan är längre. */
private fun Set<LocalDate>.latestWithinGap(from: LocalDate): LocalDate? = (0..MAX_GAP_DAYS).map { from.minus(it, DateTimeUnit.DAY) }.firstOrNull { it in this }

/**
 * FAV-14: antalet dosdagar i följden som slutar på [last] (0 om [last] saknar dos). Högst [MAX_GAP_DAYS] dagar utan dos
 * mellan två dosdagar bryter inte följden; luckdagarna räknas inte.
 */
private fun Set<LocalDate>.runEndingOn(last: LocalDate): Int {
    var n = 0
    var day: LocalDate? = last.takeIf { it in this }
    while (day != null) {
        n++
        day = latestWithinGap(day.minus(1, DateTimeUnit.DAY))
    }
    return n
}

/**
 * FAV-14: antalet dosdagar i den pågående följden på [date], [date] medräknad om den har en dos – 0 utan gräns eller
 * följd. Räknaren före gränsen ("7/10").
 */
fun PrnMedicine.daysInRowOn(doses: Iterable<Dose>, date: LocalDate): Int {
    if (maxDaysInRow <= 0) return 0
    val days = doseDays(doses)
    return days.latestWithinGap(date)?.let(days::runEndingOn) ?: 0
}

/**
 * FAV-14: gränsen för dagar i rad på [date] – `null` när ingen gräns är satt eller den inte är passerad. Dagarna räknas
 * i kalenderdagar (dosens dag, som dagsgränsen), och högst [MAX_GAP_DAYS] dagar utan dos bryter inte följden. Har
 * följden före [date] redan [PrnMedicine.maxDaysInRow] dosdagar blir en dos dag max + 1 ([PrnCheck.DaysInRow]). Annars:
 * slutade en följd på minst max dosdagar för färre än [PrnMedicine.pauseDays] dagar sedan pågår pausen till och med
 * slutdagen + pauseDays ([PrnCheck.Pause]); en dos under pausen förlänger den inte.
 */
fun PrnMedicine.daysInRowCheck(doses: Iterable<Dose>, date: LocalDate): PrnCheck? {
    if (maxDaysInRow <= 0) return null
    val days = doseDays(doses)
    val before = days.latestWithinGap(date.minus(1, DateTimeUnit.DAY))?.let(days::runEndingOn) ?: 0
    if (before >= maxDaysInRow) return PrnCheck.DaysInRow(before + 1, maxDaysInRow)
    // Senaste möjliga slutdag först: en följd som slutade på `end` (ingen dos inom luckan efter, och luckan passerad
    // före date) ger paus till och med end + pauseDays.
    for (back in 1..pauseDays) {
        val end = date.minus(back, DateTimeUnit.DAY)
        val gapEnd = end.plus(MAX_GAP_DAYS + 1, DateTimeUnit.DAY)
        val ended = end in days && gapEnd < date && (1..MAX_GAP_DAYS + 1).none { end.plus(it, DateTimeUnit.DAY) in days }
        if (ended && days.runEndingOn(end) >= maxDaysInRow) return PrnCheck.Pause(end.plus(pauseDays, DateTimeUnit.DAY))
    }
    return null
}

/** FAV-5: om dagens gräns är nådd på [date] ([PrnMedicine.maxPerDay] 0 = obegränsat). */
fun PrnMedicine.dailyLimitReached(doses: Iterable<Dose>, date: LocalDate): Boolean = maxPerDay > 0 && takenOn(doses, date) >= maxPerDay

/**
 * Dagarna vars doser [checkDose] behöver se vid [at] (FAV-4, FAV-5, MED-16): från dagen max([PrnMedicine.minHoursBetween],
 * 24) timmar före [at] – dagsgränsen gäller hela dagen – och en vecka till (kylperioden mäts på tagningstiden, och
 * en äldre dos kan ha bockats av nyss), till och med dagen för [at]. Samma urval för loggningen och formulärets
 * kontroll i efterhand.
 */
fun PrnMedicine.checkDays(at: Instant, zone: TimeZone): ClosedRange<LocalDate> {
    val window = maxOf(minHoursBetween, MIN_LOOKBACK_HOURS).hours
    val date = at.toLocalDateTime(zone).date
    val from = (at - window).toLocalDateTime(zone).date.minus(EXTRA_LOOKBACK_DAYS, DateTimeUnit.DAY)
    // FAV-14: en följd på max dosdagar med luckor som slutade för upp till pauseDays dagar sedan, och luckan före den.
    val streakFrom = date.minus(maxDaysInRow * (MAX_GAP_DAYS + 1) + pauseDays + MAX_GAP_DAYS + 1, DateTimeUnit.DAY)
    return (if (maxDaysInRow > 0) minOf(from, streakFrom) else from)..date
}

/** Dagsgränsen (FAV-5) gäller dagen för dosen, så minst ett dygn bakåt läses. */
private const val MIN_LOOKBACK_HOURS = 24

/** Dagar extra bakåt för doser vars dag ligger före tagningstiden (avbockade i efterhand). */
private const val EXTRA_LOOKBACK_DAYS = 7

/**
 * FAV-4, FAV-5, FAV-14, MED-16: får en dos loggas vid [at]? Dagsgränsen (dagen för [at] i [zone]) kontrolleras
 * alltid; kylperioden och därefter dagar i rad hoppas över med [force], efter att användaren bekräftat.
 */
fun PrnMedicine.checkDose(doses: Iterable<Dose>, at: Instant, zone: TimeZone, force: Boolean = false): PrnCheck {
    val date = at.toLocalDateTime(zone).date
    if (dailyLimitReached(doses, date)) return PrnCheck.DailyLimitReached
    if (force) return PrnCheck.Allowed
    return cooldownRemaining(doses, at)?.let(PrnCheck::Cooldown) ?: daysInRowCheck(doses, date) ?: PrnCheck.Allowed
}

/**
 * FAV-13: läget för en vid behov-medicin innan man trycker – samma regler som trycket ([checkDose]: dagsgränsen före
 * kylperioden), så att markeringen i chipet och i "Fler" aldrig säger något annat än trycket.
 */
sealed interface PrnAvailability {
    /** Dosen kan tas nu. */
    data object Ok : PrnAvailability

    /** FAV-4: kylperioden pågår; en dos går bra från [nextAllowed] (den senaste tagna dosen + kylperioden, i verkliga timmar). */
    data class Cooldown(val nextAllowed: Instant) : PrnAvailability

    /** FAV-5: dagens gräns är nådd – [taken] tagna av [limit] på dagen. */
    data class DailyLimit(val taken: Int, val limit: Int) : PrnAvailability

    /** FAV-14: en dos nu blir dag [day] i rad, över gränsen [limit]. */
    data class DaysInRow(val day: Int, val limit: Int) : PrnAvailability

    /** FAV-14: pausen pågår till och med [lastDay]. */
    data class Pause(val lastDay: LocalDate) : PrnAvailability
}

/**
 * FAV-13: läget vid [now] ur [doses] (dagarna i [checkDays], som trycket läser), med dagen för [now] i [zone] för
 * dagsgränsen. Räknas om när [now] går (minutklockan på Idag), så att markeringen försvinner av sig själv.
 */
fun PrnMedicine.availabilityAt(doses: Iterable<Dose>, now: Instant, zone: TimeZone): PrnAvailability = when (val check = checkDose(doses, now, zone)) {
    PrnCheck.Allowed -> PrnAvailability.Ok
    is PrnCheck.Cooldown -> PrnAvailability.Cooldown(now + check.remaining)
    PrnCheck.DailyLimitReached -> PrnAvailability.DailyLimit(takenOn(doses, now.toLocalDateTime(zone).date), maxPerDay)
    is PrnCheck.DaysInRow -> PrnAvailability.DaysInRow(check.day, check.limit)
    is PrnCheck.Pause -> PrnAvailability.Pause(check.lastDay)
}

/**
 * Dosen som loggas från vid behov-medicinen vid [at]: tagen, med medicinens tidpunkt, dos och
 * anteckning som förval (MED-11) och [Dose.prnId] satt. [id] är ett nytt dokument-id.
 */
fun PrnMedicine.takenDose(id: String, at: Instant, zone: TimeZone): Dose = asNeededDose(id, at, zone, slot, name, strength, dose, unit, note).copy(prnId = this.id)

/**
 * FAV-11: en extrados av receptets medicin vid [at] – en vid behov-dos utan receptkoppling (den ska
 * kunna raderas, inte hoppas över, MED-3), med dagens totala dos (REC-12) och receptets anteckning som
 * förval. Kylperiod och dagsgräns gäller inte (de hör till vid behov-medicinen).
 */
fun Prescription.extraDose(id: String, at: Instant, zone: TimeZone): Dose {
    val date = at.toLocalDateTime(zone).date
    return asNeededDose(id, at, zone, Slot.AS_NEEDED, name, strength, doseFor(date), unit, note)
}

private fun asNeededDose(
    id: String,
    at: Instant,
    zone: TimeZone,
    slot: Slot,
    name: String,
    strength: String,
    dose: String,
    unit: String,
    note: String?
): Dose {
    val local = at.toLocalDateTime(zone)
    return Dose(
        id = id,
        date = local.date,
        slot = slot,
        name = name,
        strength = strength,
        dose = dose,
        unit = unit,
        status = DoseStatus.TAKEN,
        // 3.x `tid` = `tagenTid` i hela minuter.
        plannedTime = LocalTime(local.hour, local.minute),
        takenAt = at,
        createdAt = at,
        note = note?.takeIf { it.isNotBlank() }
    )
}
