package mk.ry.redollars.ui.chat

import android.app.DatePickerDialog
import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.lazy.LazyListState
import kotlinx.coroutines.CancellationException
import mk.ry.redollars.net.HistoryPage
import java.time.LocalDate
import java.time.ZoneId

internal data class ReadingPoint(val id: Long, val offset: Int, val read: Long)

internal fun readingPoint(state: LazyListState, read: Long, live: Boolean): ReadingPoint? {
    if (state.isScrollInProgress || state.layoutInfo.visibleItemsInfo.isEmpty()) return null
    if (live && !state.canScrollForward) return ReadingPoint(0, 0, read)
    val row = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key is Long && it.offset + it.size > 0 }
        ?: return null
    return ReadingPoint(row.key as Long, (-row.offset).coerceAtLeast(0), read)
}

internal class ReadingStore(context: Context, uid: Long?) {
    private val prefs = context.getSharedPreferences("reading_${uid ?: 0}", Context.MODE_PRIVATE)
    fun load() = ReadingPoint(prefs.getLong("id", 0), prefs.getInt("offset", 0), prefs.getLong("read", 0))
    fun save(point: ReadingPoint) {
        prefs.edit().putLong("id", point.id).putInt("offset", point.offset).putLong("read", point.read).apply()
    }
}

@Composable
internal fun HistoryDatePicker(onDate: (LocalDate) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    DisposableEffect(context) {
        val today = LocalDate.now(ZoneId.of("Asia/Shanghai"))
        val dialog = DatePickerDialog(context, { _, y, m, d -> onDate(LocalDate.of(y, m + 1, d)) },
            today.year, today.monthValue - 1, today.dayOfMonth)
        dialog.datePicker.maxDate = today.atStartOfDay(ZoneId.systemDefault()).plusDays(1).toInstant().toEpochMilli() - 1
        dialog.setOnDismissListener { close() }
        dialog.show()
        onDispose { dialog.dismiss() }
    }
}

internal class HistoryNavigation(private val fetch: suspend (Long) -> HistoryPage?) {
    var page by mutableStateOf<HistoryPage?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    private var generation = 0

    fun reset() {
        cancelRequest()
        page = null
    }

    fun cancelRequest() {
        generation++
        error = null
        loading = false
    }

    suspend fun load(id: Long, older: Boolean? = null): Boolean {
        val request = ++generation
        loading = true
        error = null
        try {
            val result = fetch(id)
            if (request != generation) return false
            if (result == null) {
                error = "未找到这条消息"
                return false
            }
            page = if (older == null) result else page?.extend(result, older)
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (request == generation) error = "历史记录加载失败"
            return false
        } finally {
            if (request == generation) loading = false
        }
    }
}
