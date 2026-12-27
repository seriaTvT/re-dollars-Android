package mk.ry.redollars.listen

import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job

/** The caller owns a dedicated request coroutine. Cancellation ends before queue submission. */
internal class RoomUpload {
    private val percent = MutableStateFlow<Int?>(null)
    val progress = percent.asStateFlow()
    private var active: Job? = null

    suspend fun prepare(upload: suspend ((Int) -> Unit) -> RoomAction.Upload): RoomAction.Upload {
        val job = currentCoroutineContext().job
        synchronized(this) {
            check(active == null)
            active = job
            percent.value = 0
        }
        try {
            val result = upload { value ->
                synchronized(this) {
                    if (active === job && job.isActive) percent.value = value
                }
            }
            job.ensureActive()
            return result
        } finally {
            synchronized(this) {
                active = null
                percent.value = null
            }
        }
    }

    @Synchronized fun cancel(): Boolean {
        val job = active?.takeIf { it.isActive } ?: return false
        job.cancel()
        return true
    }
}
