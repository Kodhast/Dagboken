package se.kodhast.dagboken.reminders

import android.Manifest
import android.app.NotificationManager
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import se.kodhast.dagboken.R
import se.kodhast.dagboken.core.engine.PeriodEnding
import se.kodhast.dagboken.core.model.Dose
import se.kodhast.dagboken.core.model.Occasion
import se.kodhast.dagboken.core.model.Slot

/**
 * NOT-1, NOT-4: systemet ritar notisernas ikoner med plattformens egen `VectorDrawable` (inte Compose). En ikon vars
 * `pathData` plattformens tolk inte klarar – t.ex. bågflaggor utan mellanrum (`a6 6 0 01-8.943 0`) – gör att notisen
 * aldrig visas, fast appen postat den. Därför läses varje notisikon här med den riktiga tolken (`GraphicsMode.NATIVE`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotificationIconsTest {

    private val context = RuntimeEnvironment.getApplication()
    private val helper = NotificationHelper(context)
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val today = LocalDate(2026, 5, 6)

    @Test
    fun `varje notisikon går att rita med plattformens vektortolk`() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        helper.createChannels()
        helper.postMedReminder(Slot.MORNING, today, listOf(Dose("d1", date = today, slot = Slot.MORNING, name = "Levaxin", dose = "100", unit = "µg")))
        helper.postMoodReminder(Occasion.LUNCH)
        helper.postMoodReminder(Occasion.DINNER, MomentLaunch(Occasion.DINNER, LocalTime(18, 0), 30, question = true, takeover = false))
        helper.postPeriodReminder(listOf(PeriodEnding.PrescriptionEnds("p", "Levaxin", today)))

        val posted = shadowOf(manager).allNotifications
        assertEquals(5, posted.size, "fyra påminnelser och gruppnotisen (NOT-22)")
        val failed = posted.flatMap { n ->
            val icons = listOf(n.smallIcon) + n.actions.orEmpty().mapNotNull { it.getIcon() }
            icons.mapNotNull { icon ->
                val name = if (icon.type == Icon.TYPE_RESOURCE) context.resources.getResourceEntryName(icon.resId) else "smallIcon"
                name.takeIf { runCatching { icon.loadDrawable(context) }.getOrNull() == null }
            }
        }.distinct()
        assertTrue(failed.isEmpty(), "Notisikoner som plattformen inte kan rita: $failed")
    }

    /**
     * Postar en notis och läser dess ikon: den ska vara en bitmapp (en vektorikon antas vara en siluett och färgas
     * alltid vit i statusraden). Svaret är de helt täckande färgerna, den vanligaste först (kanterna är kantutjämnade).
     */
    private fun iconColors(): List<Int> {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        helper.createChannels()
        helper.postMoodReminder(Occasion.LUNCH)
        val drawable = checkNotNull(shadowOf(manager).allNotifications.single().smallIcon.loadDrawable(context))
        assertTrue(drawable is BitmapDrawable, "notisikonen ska vara en bitmapp, inte en vektor")
        val bitmap = drawable.bitmap
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels.filter { it ushr 24 == 0xFF }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    }

    /** Arket i notisfärgen och Kodhästs prickar i sin egen färg – samma kontroll i ljust och mörkt läge. */
    private fun assertSheetAndDots() {
        val colors = iconColors()
        assertEquals(context.getColor(R.color.notification_accent), colors.first())
        assertTrue(context.getColor(R.color.notification_dots) in colors, "prickarna ska ha sin egen färg")
    }

    @Test
    fun `notisikonen är en bitmapp – teal ark med solgula prickar (NOT-1)`() = assertSheetAndDots()

    @Test
    @Config(qualifiers = "night")
    fun `notisikonen i mörkt läge – solgult ark med teal prickar (NOT-1)`() = assertSheetAndDots()
}
