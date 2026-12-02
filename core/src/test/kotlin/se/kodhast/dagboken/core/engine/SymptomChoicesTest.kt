package se.kodhast.dagboken.core.engine

import kotlin.test.assertEquals
import org.junit.Test
import se.kodhast.dagboken.core.model.Activity
import se.kodhast.dagboken.core.model.Checkin
import se.kodhast.dagboken.core.model.Option
import se.kodhast.dagboken.core.model.OptionIds
import se.kodhast.dagboken.core.model.OptionKind
import se.kodhast.dagboken.core.model.Screening
import se.kodhast.dagboken.core.model.SymptomScore

/** Symptomvalen i formulären (SCR-2, AKT-6, SJ-3): vilka som visas, vilka som står som chips och "Fler symptom". Fasta datum. */
class SymptomChoicesTest {

    private val on = day("2026-10-06")
    private val headache = Option("h", OptionKind.SYMPTOM, "Huvudvärk", sortOrder = 0)
    private val dizzy = Option("d", OptionKind.SYMPTOM, "Yrsel", sortOrder = 1)
    private val tired = Option("t", OptionKind.SYMPTOM, "Trötthet", sortOrder = 2)
    private val nausea = Option("n", OptionKind.SYMPTOM, "Illamående", sortOrder = 3)

    // ── Vilka som visas och i vilken ordning ──────────────────────────────

    @Test fun `aktiva symptom och de arkiverade som posten redan har`() {
        val archivedDizzy = dizzy.copy(archived = true)
        val archivedNausea = nausea.copy(archived = true)
        val walk = Option("w", OptionKind.ACTIVITY, "Promenad")
        val all = listOf(headache, archivedDizzy, archivedNausea, walk)
        assertEquals(listOf(headache), symptomChoices(all, emptyList()).all)
        assertEquals(listOf(archivedDizzy, headache), symptomChoices(all, listOf(SymptomScore("d", 3))).all)
        assertEquals(listOf(archivedDizzy), symptomChoices(all, listOf(SymptomScore("d", 3))).chips, "arkiverat men valt står som chip")
    }

    @Test fun `stjärnmärkta symptom först, sedan listans ordning`() {
        val favDizzy = dizzy.copy(favorite = true)
        val favNausea = nausea.copy(favorite = true)
        assertEquals(listOf(favDizzy, favNausea, headache, tired), symptomChoices(listOf(tired, favNausea, headache, favDizzy), emptyList()).all)
    }

    @Test fun `Övrigt har samma id som konverteraren ger det`() {
        assertEquals(OptionIds.of(OptionKind.SYMPTOM, "Övrigt"), OTHER_SYMPTOM_ID)
    }

    @Test fun `tom lista ger varken chips eller meny`() {
        assertEquals(SymptomChoices(emptyList(), emptyList()), symptomChoices(emptyList(), emptyList(), mapOf("h" to on), on))
    }

    // ── Chips och "Fler symptom" (AKT-6) ──────────────────────────────────

    @Test fun `ett symptom som valts under redigeringen står kvar som chip när det avmarkerats`() {
        val choices = symptomChoices(listOf(headache, dizzy, tired), emptyList(), date = on, kept = setOf("d"))
        assertEquals(listOf(dizzy), choices.chips)
        assertEquals(listOf(headache, tired), choices.more)
    }

    @Test fun `ett arkiverat symptom som valts under redigeringen visas kvar`() {
        val archivedDizzy = dizzy.copy(archived = true)
        assertEquals(listOf(archivedDizzy), symptomChoices(listOf(archivedDizzy, headache), emptyList(), kept = setOf("d")).chips)
    }

    @Test fun `valda och stjärnmärkta står som chips, övriga i menyn`() {
        val favTired = tired.copy(favorite = true)
        val choices = symptomChoices(listOf(headache, dizzy, favTired, nausea), listOf(SymptomScore("n", 2)))
        assertEquals(listOf(favTired, nausea), choices.chips)
        assertEquals(listOf(headache, dizzy), choices.more)
    }

    @Test fun `angett inom tre dagar står som chip, fyra dagar sedan i menyn`() {
        val lastUse = mapOf(
            "h" to on,
            "d" to day("2026-10-03"),
            "t" to day("2026-10-02")
        )
        val choices = symptomChoices(listOf(headache, dizzy, tired, nausea), emptyList(), lastUse, on)
        assertEquals(listOf(headache, dizzy), choices.chips, "idag och 3 dagar sedan")
        assertEquals(listOf(tired, nausea), choices.more, "4 dagar sedan och aldrig")
    }

    @Test fun `utan postens dag avgör bara valda och stjärnmärkta`() {
        val choices = symptomChoices(listOf(headache, dizzy), emptyList(), mapOf("h" to on), date = null)
        assertEquals(emptyList(), choices.chips)
        assertEquals(listOf(headache, dizzy), choices.more)
    }

    @Test fun `en senare dag än postens gör inte symptomet aktuellt`() {
        val choices = symptomChoices(listOf(headache), emptyList(), mapOf("h" to day("2026-10-07")), on)
        assertEquals(listOf(headache), choices.more)
    }

    @Test fun `Övrigt följer samma regel som andra symptom`() {
        val other = Option(OTHER_SYMPTOM_ID, OptionKind.SYMPTOM, "Övrigt", sortOrder = 9)
        assertEquals(listOf(other), symptomChoices(listOf(headache, other), emptyList(), mapOf(OTHER_SYMPTOM_ID to day("2026-10-04")), on).chips)
        assertEquals(listOf(headache, other), symptomChoices(listOf(headache, other), emptyList(), emptyMap(), on).more)
    }

    @Test fun `ordningen är densamma oavsett uppdelning – ett valt chip hoppar inte`() {
        val all = listOf(nausea, tired, dizzy, headache)
        val before = symptomChoices(all, emptyList(), mapOf("t" to on), on)
        val after = symptomChoices(all, listOf(SymptomScore("h", 1)), mapOf("t" to on), on)
        assertEquals(listOf(tired), before.chips)
        assertEquals(listOf(headache, tired), after.chips)
        assertEquals(listOf(headache, dizzy, tired, nausea), after.all.sortedBy { it.sortOrder })
        assertEquals(listOf(dizzy, nausea), after.more)
    }

    // ── Senast angivet (AKT-6) ────────────────────────────────────────────

    @Test fun `senast angiven dag per symptom ur blandade loggar`() {
        val window = recentSymptomWindow(on)
        val screenings = listOf(
            Screening("s1", day("2026-10-03"), symptoms = listOf(SymptomScore("h", 4))),
            Screening("s2", day("2026-10-05"), symptoms = listOf(SymptomScore("d", null)))
        )
        val activities = listOf(Activity("a1", day("2026-10-04"), symptoms = listOf(SymptomScore("h", 2), SymptomScore("t", 0))))
        val checkins = listOf(
            Checkin("c1", on, symptoms = listOf(SymptomScore("t", 1))),
            Checkin("c2", day("2026-10-01"), symptoms = listOf(SymptomScore("n", 6))),
            Checkin("c3", day("2026-10-08"), symptoms = listOf(SymptomScore("h", 6))),
            Checkin("c4", null, symptoms = listOf(SymptomScore("n", 6)))
        )
        assertEquals(
            mapOf("h" to day("2026-10-04"), "d" to day("2026-10-05"), "t" to on),
            lastSymptomUse(screenings, activities, checkins, window),
            "poäng null räknas som angett; utanför fönstret och utan dag räknas inte"
        )
    }

    @Test fun `fönstret är tre dagar före till och med postens dag`() {
        assertEquals(day("2026-10-03")..on, recentSymptomWindow(on))
        assertEquals(3, RECENT_SYMPTOM_DAYS)
    }
}
