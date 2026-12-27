package mk.ry.redollars.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.luminance
import androidx.activity.compose.LocalActivity
import androidx.core.view.WindowCompat
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = Color(0xFFC32F65), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD8E6), onPrimaryContainer = Color(0xFF47162D),
    background = Color(0xFFF1F1F7), onBackground = Color(0xFF222332),
    surface = Color.White, onSurface = Color(0xFF20212E),
    surfaceVariant = Color(0xFFF1EDF4), onSurfaceVariant = Color(0xFF626375),
    surfaceContainer = Color(0xFFF6F4F8), surfaceContainerHigh = Color(0xFFECE9F1),
    outlineVariant = Color(0xFFE6E4EC),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFF91B8), onPrimary = Color(0xFF421329),
    primaryContainer = Color(0xFF592F48), onPrimaryContainer = Color(0xFFFFEDF4),
    background = Color(0xFF101119), onBackground = Color(0xFFF5F3FA),
    surface = Color(0xFF191B25), onSurface = Color(0xFFF3F2FA),
    surfaceVariant = Color(0xFF30313F), onSurfaceVariant = Color(0xFFB7B8CC),
    surfaceContainer = Color(0xFF222532), surfaceContainerHigh = Color(0xFF2D303E),
    outlineVariant = Color(0xFF343644),
)

enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"), LIGHT("浅色"), DARK("深色")
}

private val BaseType = Typography()

@Composable
fun RedollarsTheme(
    dynamicColor: Boolean,
    mode: ThemeMode,
    chatSize: Int,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkColors
        else -> LightColors
    }
    val window = LocalActivity.current?.window
    val view = LocalView.current
    SideEffect {
        if (window != null) {
            val bars = WindowCompat.getInsetsController(window, view)
            val light = colors.surface.luminance() > .5f
            bars.isAppearanceLightStatusBars = light
            bars.isAppearanceLightNavigationBars = light
        }
    }
    val typography = BaseType.copy(bodyMedium = BaseType.bodyMedium.copy(
        fontSize = chatSize.sp, lineHeight = (chatSize + 7).sp, letterSpacing = 0.sp,
    ))
    MaterialTheme(colorScheme = colors, typography = typography, content = content)
}
