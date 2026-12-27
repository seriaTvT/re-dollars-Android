package mk.ry.redollars

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Called on the main thread. Only a failed silent attempt consumes the retry budget. */
internal class SessionRecovery(
    private val scope: CoroutineScope,
    private val restore: () -> Unit,
    private val waitForRetry: suspend (Long) -> Unit = { delay(it) },
) {
    private val delays = longArrayOf(2_000, 8_000)
    private var failures = 0
    private var available = false
    private var timer: Job? = null
    var pending by mutableStateOf(false)
        private set
    var exhausted by mutableStateOf(false)
        private set

    fun update(foreground: Boolean, online: Boolean) {
        available = foreground && online
        if (!available) {
            timer?.cancel()
            timer = null
        } else schedule()
    }

    fun request() {
        if (exhausted) return
        pending = true
        schedule()
    }

    fun failed(temporary: Boolean, silent: Boolean) {
        if (!temporary || !silent) return reset()
        if (++failures > delays.size) {
            exhausted = true
            return
        }
        request()
    }

    private fun schedule() {
        if (!available || !pending || timer?.isActive == true) return
        if (failures == 0) {
            pending = false
            restore()
            return
        }
        timer = scope.launch {
            waitForRetry(delays[failures - 1])
            timer = null
            pending = false
            restore()
        }
    }

    fun reset() {
        timer?.cancel()
        timer = null
        failures = 0
        pending = false
        exhausted = false
    }
}
