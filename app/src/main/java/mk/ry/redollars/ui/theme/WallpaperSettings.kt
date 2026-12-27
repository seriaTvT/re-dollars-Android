package mk.ry.redollars.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.core.content.edit
import androidx.compose.runtime.setValue
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.ErrorResult
import coil3.request.CachePolicy
import coil3.size.Scale
import coil3.toBitmap
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WallpaperSettings(private val context: Context, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    private val directory = File(context.noBackupFilesDir, "wallpapers")
    var photo by mutableStateOf(prefs.getString("photo", null)?.let { File(directory, it) }?.takeIf { it.isFile })
        private set
    var usePhoto by mutableStateOf(photo != null && prefs.getBoolean("use_photo", false))
        private set
    var style by mutableStateOf(ChatWallpaper.entries.firstOrNull {
        it.name == prefs.getString("wallpaper", null)
    } ?: ChatWallpaper.PIXEL)
        private set
    var intensity by mutableIntStateOf(prefs.getInt("pattern", 50).coerceIn(0, 100))
        private set
    var blurred by mutableStateOf(prefs.getBoolean("photo_blur", false))
        private set
    var importing by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    fun select(preset: ChatWallpaper) {
        style = preset
        usePhoto = false
        failed = false
        prefs.edit { putString("wallpaper", preset.name).putBoolean("use_photo", false) }
    }

    fun setPattern(value: Int) {
        intensity = value.coerceIn(0, 100)
        prefs.edit { putInt("pattern", intensity) }
    }

    fun toggleBlur() {
        blurred = !blurred
        prefs.edit { putBoolean("photo_blur", blurred) }
    }

    fun selectPhoto() {
        usePhoto = photo != null
        prefs.edit { putBoolean("use_photo", usePhoto) }
    }

    fun removePhoto() {
        val previous = photo
        photo = null
        failed = false
        usePhoto = false
        prefs.edit { remove("photo").remove("use_photo") }
        scope.launch(Dispatchers.IO) { previous?.delete() }
    }

    fun importPhoto(uri: Uri) {
        if (importing) return
        importing = true
        failed = false
        scope.launch {
            var pending: File? = null
            try {
                val file = withContext(Dispatchers.IO) {
                    require(uri.scheme == "content")
                    val request = ImageRequest.Builder(context).data(uri).size(1920, 1920)
                        .scale(Scale.FIT).allowHardware(false).memoryCachePolicy(CachePolicy.DISABLED)
                        .diskCachePolicy(CachePolicy.DISABLED).build()
                    val result = context.imageLoader.execute(request)
                    if (result is ErrorResult) throw result.throwable
                    val bitmap = checkNotNull(result.image).toBitmap()
                    directory.mkdirs()
                    File.createTempFile("photo-", ".jpg", directory).also { target ->
                        pending = target
                        target.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
                    }
                }
                val previous = photo
                photo = file
                usePhoto = true
                prefs.edit { putString("photo", file.name).putBoolean("use_photo", true) }
                pending = null
                withContext(Dispatchers.IO) { previous?.delete() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally {
                pending?.delete()
                importing = false
            }
        }
    }
}
