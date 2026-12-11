package se.kodhast.dagboken.ui.log

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import kotlin.math.ceil
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.DurationUnit
import se.kodhast.dagboken.R
import se.kodhast.dagboken.core.engine.PrnCheck
import se.kodhast.dagboken.core.model.PrnMedicine
import se.kodhast.ui.common.DateFormat
import se.kodhast.ui.components.ConfirmDialog

/**
 * En vid behov-dos som kan tas efter bekräftelse: "För tidigt" (FAV-4, [PrnCheck.Cooldown]) eller över gränsen för
 * dagar i rad och pausen (FAV-14, [PrnCheck.DaysInRow], [PrnCheck.Pause]) för [medicine].
 */
data class CooldownPrompt(val medicine: PrnMedicine, val check: PrnCheck.Confirmable) {
    /** "För tidigt": [remaining] kvar av kylperioden. */
    constructor(medicine: PrnMedicine, remaining: Duration) : this(medicine, PrnCheck.Cooldown(remaining))
}

/**
 * Frågan före en vid behov-dos som kan tas ändå (FAV-4, FAV-14): kvarvarande tid, dagar i rad eller pausen och "Ta ändå"
 * – en gång för snabbvalen på Idag och vid behov i efterhand (MED-16), som båda prövar med `DoseRepository.logAsNeeded`.
 */
@Composable
fun CooldownDialog(prompt: CooldownPrompt, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val name = prompt.medicine.displayName
    val (title, message) = when (val check = prompt.check) {
        is PrnCheck.Cooldown -> stringResource(R.string.today_cooldown_title) to cooldownText(R.string.today_cooldown_message, name, check)

        is PrnCheck.DaysInRow -> stringResource(R.string.today_days_in_row_title) to
            stringResource(R.string.today_days_in_row_message, name, check.day - 1, check.limit)

        is PrnCheck.Pause -> stringResource(R.string.today_pause_title) to
            stringResource(R.string.today_pause_message, name, DateFormat.short(check.lastDay))
    }
    ConfirmDialog(title, message, stringResource(R.string.today_take_anyway), onConfirm = onConfirm, onDismiss = onDismiss)
}

/** [format] med kvarvarande timmar, minuter och medicinens namn [name] ("Du bör vänta 1h 20m till för Alvedon."). */
@Composable
fun cooldownText(@StringRes format: Int, name: String, check: PrnCheck.Cooldown): String {
    val (hours, minutes) = check.remaining.hoursAndMinutes()
    return stringResource(format, hours.toString(), minutes.toString(), name)
}

/** Hela timmar och påbörjade minuter – "0h 1m" hellre än "0h 0m" när några sekunder återstår. */
private fun Duration.hoursAndMinutes(): Pair<Long, Int> = ceil(toDouble(DurationUnit.MINUTES)).toLong().minutes.toComponents { hours, minutes, _, _ -> hours to minutes }
