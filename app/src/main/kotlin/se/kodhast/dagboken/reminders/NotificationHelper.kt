package se.kodhast.dagboken.reminders

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.core.os.bundleOf
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.datetime.LocalDate
import se.kodhast.dagboken.R
import se.kodhast.dagboken.core.engine.PeriodEnding
import se.kodhast.dagboken.core.model.Dose
import se.kodhast.dagboken.core.model.Occasion
import se.kodhast.dagboken.core.model.Slot
import se.kodhast.dagboken.ui.common.doseText
import se.kodhast.dagboken.ui.common.label
import se.kodhast.dagboken.ui.common.title
import se.kodhast.dagboken.ui.moment.MomentActivity
import se.kodhast.ui.components.R as UiR

/**
 * Notiskanalerna och påminnelsernas notiser (NOT-1, NOT-9…NOT-12, NOT-17; skill notifications-alarms). Alla
 * notiser är **privata** på låsskärmen: där syns bara en offentlig version utan medicinnamn eller annat
 * hälsoinnehåll (skill data-privacy-security). Varje tidpunkt och tillfälle har sin egen notis, så att
 * morgonens "Markera tagen" finns kvar när lunchens påminnelse kommer. Alla PendingIntents är explicita och
 * `FLAG_IMMUTABLE`. Saknas behörigheten att visa notiser postas ingenting (NOT-16 visar det på Påminnelser).
 * Alla notiser ligger i en grupp: med två eller fler finns en gruppnotis, så att statusraden visar en ikon och
 * panelen en Dagboken-grupp med varje notis för sig (NOT-22).
 */
@Singleton
class NotificationHelper @Inject constructor(@ApplicationContext private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    /**
     * NOT-1: kanalerna – idempotent; anropas vid start och före varje notis. Stunden (NOT-20) har en egen kanal med hög
     * prioritet: bara den kan visa helskärm och heads-up (Måendepåminnelser är låg).
     */
    fun createChannels() {
        val system = context.getSystemService(NotificationManager::class.java) ?: return
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_MEDS, context.getString(R.string.notification_channel_meds_name), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = context.getString(R.string.notification_channel_meds_description) }
        )
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_SCREENING, context.getString(R.string.notification_channel_mood_name), NotificationManager.IMPORTANCE_LOW)
                .apply { description = context.getString(R.string.notification_channel_mood_description) }
        )
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_MOMENT, context.getString(R.string.notification_channel_moment_name), NotificationManager.IMPORTANCE_HIGH)
                .apply { description = context.getString(R.string.notification_channel_moment_description) }
        )
    }

    /**
     * NOT-20: om systemet låter appen visa helskärmsnotiser (behörigheten kan dras in från Android 14) – [reminderAccess].
     * Utbytbar i test: Robolectric har ingen skugga för `canUseFullScreenIntent`.
     */
    @VisibleForTesting
    internal var canUseFullScreen: () -> Boolean = { context.reminderAccess().fullScreen }

    /** Om appen får visa notiser (POST_NOTIFICATIONS från API 33, och inte avstängda i systemet) – [reminderAccess]. */
    fun canPost(): Boolean = context.reminderAccess().notifications

    /**
     * NOT-3, NOT-9, NOT-10, NOT-17: medicinpåminnelsen för [slot] – rubriken med tidpunktens namn, en rad per
     * otagen dos ("Levaxin 100 µg", dagens totala dos) och "Markera tagen" för doserna på [date]. Tom lista: ingen notis.
     */
    fun postMedReminder(slot: Slot, date: LocalDate, doses: List<Dose>) {
        if (doses.isEmpty()) return
        val body = doses.joinToString("\n") { it.title() }
        val markTaken = Intent(context, MedActionReceiver::class.java)
            .setAction(ReminderIntents.ACTION_MARK_TAKEN)
            .putExtra(ReminderIntents.EXTRA_SLOT, slot.wire)
            .putExtra(ReminderIntents.EXTRA_DATE, date.toString())
        val notification = builder(CHANNEL_MEDS, R.string.notification_med_public_title)
            .setContentTitle(context.getString(R.string.notification_med_title, context.getString(slot.label())))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .addExtras(bundleOf(EXTRA_BASE_TEXT to body))
            .setContentIntent(openApp(ReminderLaunch.TODAY, REQUEST_OPEN_MED_BASE + slot.ordinal))
            .addAction(
                UiR.drawable.ic_check,
                context.getString(R.string.notification_med_action_mark_taken),
                PendingIntent.getBroadcast(context, REQUEST_MARK_TAKEN_BASE + slot.ordinal, markTaken, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )
            .build()
        notify(medId(slot), notification)
    }

    /**
     * NOT-4, NOT-9, NOT-11: måendepåminnelsen för [occasion]; "Logga nu" öppnar Idag med tillfällets måendeark. Med
     * [moment] (NOT-20) är det tillfällets Stunden-notis – samma id, "Logga nu" kvar, plus "Starta Stunden" och tryck som
     * öppnar `MomentActivity`. Med [MomentLaunch.takeover] och systemets tillåtelse ([canUseFullScreen]) ligger den i kanalen Stunden
     * med helskärm (låst eller släckt skärm; annars visar systemet den som heads-up); annars är den en vanlig notis i
     * kanalen Måendepåminnelser. Notisen stängs inte av ett tryck: Inte nu lämnar den kvar, och "Logga nu"/"Välj
     * känslor" stänger den när appen öppnats ([dismiss]).
     */
    fun postMoodReminder(occasion: Occasion, moment: MomentLaunch? = null) {
        val logNow = openApp(ReminderLaunch.MOOD, REQUEST_LOG_MOOD_BASE + occasion.ordinal) { putExtra(ReminderIntents.EXTRA_OCCASION, occasion.wire) }
        val notification = if (moment == null) {
            builder(CHANNEL_SCREENING, R.string.notification_mood_public_title)
                .setContentTitle(context.getString(R.string.notification_mood_title, context.getString(occasion.label())))
                .setContentText(context.getString(R.string.notification_mood_text))
                .setContentIntent(openApp(ReminderLaunch.TODAY, REQUEST_OPEN_MOOD_BASE + occasion.ordinal))
                .addAction(UiR.drawable.ic_mood, context.getString(R.string.notification_mood_action_log_now), logNow)
        } else {
            val fullScreen = moment.takeover && canUseFullScreen()
            val start = openMoment(moment)
            builder(if (fullScreen) CHANNEL_MOMENT else CHANNEL_SCREENING, R.string.notification_moment_public_title)
                .setContentTitle(context.getString(R.string.notification_moment_title, context.getString(occasion.label())))
                .setContentText(context.getString(R.string.notification_moment_text))
                .setContentIntent(start)
                .setAutoCancel(false)
                .addAction(UiR.drawable.ic_mood, context.getString(R.string.notification_moment_action_start), start)
                .addAction(UiR.drawable.ic_mood, context.getString(R.string.notification_mood_action_log_now), logNow)
                .apply { if (fullScreen) setPriority(NotificationCompat.PRIORITY_HIGH).setFullScreenIntent(start, true) }
        }
        notify(moodId(occasion), notification.build())
    }

    /**
     * NOT-12: periodsluten i morgon i en samlad notis i kanalen Medicinpåminnelser; tryck öppnar Mediciner. Tom
     * lista: ingen notis.
     */
    fun postPeriodReminder(endings: List<PeriodEnding>) {
        val (title, body) = when {
            endings.isEmpty() -> return

            endings.size == 1 -> when (val ending = endings.single()) {
                is PeriodEnding.PrescriptionEnds ->
                    context.getString(R.string.notification_period_prescription_title, ending.name) to
                        context.getString(R.string.notification_period_prescription_text)

                is PeriodEnding.BoostEnds ->
                    context.getString(R.string.notification_period_boost_title, ending.name) to
                        context.getString(R.string.notification_period_boost_text, doseText(ending.newDose, ending.unit))
            }

            else -> context.resources.getQuantityString(R.plurals.notification_period_multi_title, endings.size, endings.size) to
                endings.joinToString(", ") { it.name }
        }
        val notification = builder(CHANNEL_MEDS, R.string.notification_period_public_title)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openApp(ReminderLaunch.MEDICINES, REQUEST_OPEN_PERIOD))
            .build()
        notify(NOTIFICATION_PERIOD, notification)
    }

    /**
     * NOT-10: "Markera tagen" gick inte att genomföra – notisen står kvar, tyst, med en rad överst om att markera i
     * appen. Texten byggs från notisens grundtext, så att raden aldrig upprepas vid fler försök. Finns notisen inte
     * längre händer inget.
     */
    @SuppressLint("MissingPermission") // en notis som redan visas uppdateras; canPost() prövas ändå
    fun markTakenFailed(slot: Slot) {
        val system = context.getSystemService(NotificationManager::class.java) ?: return
        val shown = system.activeNotifications.firstOrNull { it.id == medId(slot) }?.notification ?: return
        val failed = context.getString(R.string.notification_mark_taken_failed)
        val body = shown.extras.getCharSequence(EXTRA_BASE_TEXT)
        val text = listOfNotNull(failed, body).joinToString("\n")
        val updated = Notification.Builder.recoverBuilder(context, shown)
            .setContentText(failed)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setOnlyAlertOnce(true)
            .build()
        notify(medId(slot), updated)
    }

    /**
     * NOT-11: appen öppnades från en notis med [launch] – "Logga nu" stänger måendepåminnelsen för tillfället (en
     * notisåtgärd som öppnar appen stänger den inte själv).
     */
    fun dismiss(launch: ReminderLaunch) {
        if (launch is ReminderLaunch.LogMood) cancel(moodId(launch.occasion))
    }

    /** NOT-10: stänger medicinpåminnelsen för [slot] efter "Markera tagen". */
    fun cancelMed(slot: Slot) = cancel(medId(slot))

    /** AUTH-6: utloggad – inga notiser med den förra användarens innehåll står kvar. */
    fun cancelAll() = manager.cancelAll()

    /**
     * Bladet som färgad bitmapp, inte som vektor: systemet antar att en vektorikon är en enfärgad siluett och färgar den
     * alltid vit i statusraden, medan en bitmapp med egna färger kan visas i färg av One UI (som ICA:s ikon). Ritas vid
     * varje notis, så att färgen följer ljust och mörkt läge (NOT-1).
     */
    private fun smallIcon(): IconCompat {
        val px = (ICON_DP * context.resources.displayMetrics.density).toInt()
        val drawable = checkNotNull(ContextCompat.getDrawable(context, R.drawable.ic_notification))
        return IconCompat.createWithBitmap(drawable.toBitmap(px, px))
    }

    /**
     * Gemensamt för alla notiser: kanal, privat på låsskärmen med en offentlig version utan innehåll, och samma ikon –
     * "Bladet" ([R.drawable.ic_notification]) – i notisfärgen: teal i ljust läge, solgul i mörkt (NOT-1).
     */
    private fun builder(channel: String, publicTitle: Int): NotificationCompat.Builder {
        val icon = smallIcon()
        val public = NotificationCompat.Builder(context, channel)
            .setSmallIcon(icon)
            .setContentTitle(context.getString(publicTitle))
            .setContentText(context.getString(R.string.notification_public_text))
            .build()
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(icon)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setAutoCancel(true)
            .setGroup(GROUP)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
    }

    /**
     * NOT-22: gruppnotisen – finns när två eller fler av Dagbokens notiser visas, annars inte. Den larmar aldrig själv
     * (bara notiserna i gruppen), visar inget hälsoinnehåll och inget antal (en bortsvept notis går inte via appen, så
     * ett antal kunde bli fel), och tryck öppnar Idag. Den synkas när appen postar eller stänger en notis.
     */
    @SuppressLint("MissingPermission") // anropas efter canPost() eller för att stänga
    private fun syncSummary(posted: Int? = null, cancelled: Int? = null) {
        val system = context.getSystemService(NotificationManager::class.java) ?: return
        val shown = runCatching { system.activeNotifications }.getOrNull() ?: return
        val inGroup = shown.filter { it.notification.group == GROUP }.map { it.id }.toSet()
        val count = groupCount(inGroup, posted, cancelled)
        if (count < 2 || !canPost()) {
            manager.cancel(NOTIFICATION_SUMMARY)
            return
        }
        val summary = builder(CHANNEL_SCREENING, R.string.notification_summary_title)
            .setContentTitle(context.getString(R.string.notification_summary_title))
            .setContentText(context.getString(R.string.notification_summary_text))
            .setGroupSummary(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(ReminderLaunch.TODAY, REQUEST_OPEN_SUMMARY))
            .build()
        runCatching { manager.notify(NOTIFICATION_SUMMARY, summary) }
    }

    private fun cancel(id: Int) {
        manager.cancel(id)
        syncSummary(cancelled = id)
    }

    /** [openAppIntent] med [open] – Idag, måendearket eller Mediciner ([ReminderLaunch]) – som notisens PendingIntent. */
    private fun openApp(open: String, requestCode: Int, extras: Intent.() -> Unit = {}): PendingIntent {
        val intent = openAppIntent(context, open).apply(extras)
        return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /**
     * NOT-20: Stunden för [moment] – `MomentActivity` (explicit, inte exporterad) i en egen uppgift; samma
     * `requestCode` per tillfälle, så att en ny Stunden ersätter den förra.
     */
    private fun openMoment(moment: MomentLaunch): PendingIntent {
        val intent = moment.putInto(Intent(context, MomentActivity::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(context, REQUEST_MOMENT_BASE + moment.occasion.ordinal, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    @SuppressLint("MissingPermission") // canPost() prövar POST_NOTIFICATIONS
    private fun notify(id: Int, notification: Notification) {
        createChannels()
        if (!canPost()) return
        // canPost() har prövat POST_NOTIFICATIONS; SecurityException kan ändå komma om den dras in just nu.
        if (runCatching { manager.notify(id, notification) }.isSuccess) syncSummary(posted = id)
    }

    private fun medId(slot: Slot) = NOTIFICATION_MED_BASE + slot.ordinal

    private fun moodId(occasion: Occasion) = NOTIFICATION_MOOD_BASE + occasion.ordinal

    companion object {
        /** Statusradens ikonstorlek; bitmappen ritas i den storleken i skärmens täthet. */
        private const val ICON_DP = 24

        /**
         * NOT-22: antalet påminnelser i gruppen. `notify` och `cancel` är asynkrona i systemet, så [shown] (systemets
         * aktiva notiser i gruppen) saknar ofta den nyss postade och har kvar den nyss stängda – därför räknas de in
         * respektive bort här. Gruppnotisen själv räknas aldrig. (4.30.0 räknade bara [shown] och postade därför
         * aldrig gruppnotisen på telefonen.)
         */
        @VisibleForTesting
        internal fun groupCount(shown: Set<Int>, posted: Int?, cancelled: Int?): Int = (shown + setOfNotNull(posted) - setOfNotNull(cancelled, NOTIFICATION_SUMMARY)).size

        const val CHANNEL_MEDS = "meds"
        const val CHANNEL_SCREENING = "screening"
        const val CHANNEL_MOMENT = "moment"

        /** Medicinpåminnelsens doslista utan tillägg – grunden när notisen uppdateras ([markTakenFailed]). Gamla
         *  paketnamnet med avsikt: notiser från före paketbytet bär nyckeln (#418, [ReminderIntents]). */
        private const val EXTRA_BASE_TEXT = "se.partee71.dagboken.reminders.BASE_TEXT"

        private const val NOTIFICATION_MED_BASE = 100
        private const val NOTIFICATION_MOOD_BASE = 200
        private const val NOTIFICATION_PERIOD = 300
        private const val NOTIFICATION_SUMMARY = 400

        /** NOT-22: gruppen som samlar Dagbokens notiser under en ikon i statusraden. */
        private const val GROUP = "se.kodhast.dagboken.REMINDERS"

        private const val REQUEST_MARK_TAKEN_BASE = 1_000
        private const val REQUEST_OPEN_MED_BASE = 1_100
        private const val REQUEST_OPEN_MOOD_BASE = 1_200
        private const val REQUEST_LOG_MOOD_BASE = 1_300
        private const val REQUEST_OPEN_PERIOD = 1_400
        private const val REQUEST_MOMENT_BASE = 1_500
        private const val REQUEST_OPEN_SUMMARY = 1_600
    }
}
