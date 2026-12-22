package se.kodhast.dagboken.ui.common

import androidx.activity.ComponentActivity
import kotlin.test.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController

/** Appöppningarna (HEM-22) mot en riktig aktivitet: bakgrunden räknas, en ombyggd aktivitet och en dialog ovanpå gör det inte. */
@RunWith(RobolectricTestRunner::class)
class AppOpeningsTest {
    private val openings = AppOpenings()

    private fun created(): ActivityController<ComponentActivity> = Robolectric.buildActivity(ComponentActivity::class.java).create().also { openings.attach(it.get()) }

    @Test
    fun `första starten är noll, och varje återkomst från bakgrunden räknas`() {
        val controller = created().start().resume()
        assertEquals(0, openings.count.value)
        repeat(2) { controller.pause().stop().restart().start().resume() }
        assertEquals(2, openings.count.value)
    }

    @Test
    fun `en paus utan att appen lämnas räknas inte`() {
        created().start().resume().pause().resume()
        assertEquals(0, openings.count.value)
    }

    @Test
    fun `en ombyggd aktivitet räknas inte`() {
        created().start().resume().recreate()
        created().start().resume()
        assertEquals(0, openings.count.value)
    }
}
