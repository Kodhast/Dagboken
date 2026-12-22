package se.kodhast.dagboken.ui.common

import androidx.activity.ComponentActivity
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Räknar gångerna appen öppnats på nytt från bakgrunden medan processen lever (HEM-22) – en ny process börjar om på 0.
 * En aktivitet som byggs om (rotation, temabyte) räknas inte, och inte heller flikbyten i appen. Bara i minnet.
 */
@Singleton
class AppOpenings @Inject constructor() {
    private val _count = MutableStateFlow(0)
    val count: StateFlow<Int> = _count.asStateFlow()

    /** Om appen lämnats sedan den senast visades. */
    private var left = false

    /** Följer [activity] – anropas i `onCreate`. */
    fun attach(activity: ComponentActivity) {
        activity.lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> left = !activity.isChangingConfigurations

                    Lifecycle.Event.ON_START -> if (left) {
                        left = false
                        opened()
                    }

                    else -> Unit
                }
            }
        )
    }

    /** Appen är öppnad på nytt från bakgrunden. */
    @VisibleForTesting
    internal fun opened() = _count.update { it + 1 }
}
