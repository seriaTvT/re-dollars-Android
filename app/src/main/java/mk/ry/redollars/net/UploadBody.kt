package mk.ry.redollars.net

import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody
import okio.Buffer
import okio.BufferedSink
import okio.source
import java.io.IOException
import java.io.InputStream

/** Treat provider metadata as a hint. Never write more than the declared or permitted size. */
internal class UploadBody(
    mime: String,
    private val declared: Long,
    private val limit: Long,
    private val progress: ((Int) -> Unit)? = null,
    private val open: () -> InputStream?,
) : RequestBody() {
    private val type = mime.toMediaTypeOrNull()
    override fun contentType() = type
    override fun contentLength() = if (declared > 0) declared else -1L
    override fun isOneShot() = true

    override fun writeTo(sink: BufferedSink) {
        if (declared > limit) throw IOException("文件超过大小限制")
        val max = if (declared > 0) declared else limit
        try {
            val input = open() ?: throw IOException("无法读取文件")
            input.source().use { source ->
                val buffer = Buffer()
                var written = 0L
                while (true) {
                    val count = source.read(buffer, minOf(64 * 1024L, max - written + 1))
                    if (count < 0) break
                    if (count > max - written) throw IOException("文件大小超出限制或发生变化")
                    sink.write(buffer, count)
                    written += count
                    if (declared > 0) progress?.invoke((written * 100 / declared).toInt())
                }
                if (written == 0L || (declared > 0 && written != declared)) throw IOException("文件为空或读取不完整")
            }
        } catch (e: RuntimeException) {
            throw IOException("无法读取文件，请重新选择", e)
        }
    }
}
