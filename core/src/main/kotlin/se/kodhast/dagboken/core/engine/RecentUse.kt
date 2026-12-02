package se.kodhast.dagboken.core.engine

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

// "Nyligen använt" (AKT-6, FAV-2): ett symptom eller en vid behov-medicin som använts inom fönstret står som chip, annars
// under "Fler" – ett fönster för båda.

/**
 * AKT-6, FAV-2: det som angetts eller tagits så här många dagar före dagen (eller samma dag) står som chip; annars under
 * "Fler". 3 dagar sedan = chip, 4 = meny. Ingen inställning.
 */
const val RECENT_USE_DAYS = 3

/** Dagarna vars loggar gör något aktuellt på [date] (AKT-6, FAV-2): [RECENT_USE_DAYS] dagar före till och med [date]. */
fun recentUseWindow(date: LocalDate): ClosedRange<LocalDate> = date.minus(RECENT_USE_DAYS, DateTimeUnit.DAY)..date
