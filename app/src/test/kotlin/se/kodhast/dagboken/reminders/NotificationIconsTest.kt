package se.kodhast.dagboken.reminders

import android.Manifest
import android.app.NotificationManager
import android.graphics.Bitmap
import android.graphics.Canvas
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
                val name = context.resources.getResourceEntryName(icon.resId)
                name.takeIf { runCatching { icon.loadDrawable(context) }.getOrNull() == null }
            }
        }.distinct()
        assertTrue(failed.isEmpty(), "Notisikoner som plattformen inte kan rita: $failed")
    }

    /** Ritar notisikonen i 48 × 48 och läser en punkt mitt i arkets högra kant (inte i en urstansning). */
    private fun iconColor(): Int {
        val drawable = checkNotNull(context.getDrawable(R.drawable.ic_notification))
        val bitmap = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, 48, 48)
        drawable.draw(Canvas(bitmap))
        return bitmap.getPixel(36, 18)
    }

    @Test
    fun `notisikonen är själv ritad i notisfärgen för One UIs färgade statusrad (NOT-1)`() {
        assertEquals(context.getColor(R.color.notification_accent), iconColor())
    }

    @Test
    @Config(qualifiers = "night")
    fun `notisikonen i mörkt läge är solgul (NOT-1)`() {
        assertEquals(context.getColor(R.color.notification_accent), iconColor())
    }
}
