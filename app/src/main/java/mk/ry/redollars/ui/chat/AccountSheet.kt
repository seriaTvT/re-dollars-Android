package mk.ry.redollars.ui.chat

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import mk.ry.redollars.ui.theme.WallpaperSettings
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import mk.ry.redollars.ui.theme.ChatWallpaper
import mk.ry.redollars.ui.theme.wallpaper
import mk.ry.redollars.ui.theme.incomingBubble
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import mk.ry.redollars.SessionInfo
import mk.ry.redollars.net.Config
import mk.ry.redollars.ui.render.avatarUrl
import mk.ry.redollars.ui.theme.ThemeMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSheet(
    session: SessionInfo?,
    realtime: Boolean,
    onRealtime: (Boolean) -> Unit,
    wallpaper: WallpaperSettings,
    backdrop: Modifier,
    mode: ThemeMode,
    onMode: (ThemeMode) -> Unit,
    dynamicColor: Boolean,
    onToggleColor: () -> Unit,
    chatSize: Int,
    onSize: (Int) -> Unit,
    onBlockManager: () -> Unit,
    onLogout: () -> Unit,
    onDismiss: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val cs = MaterialTheme.colorScheme
    var confirmLogout by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // Keep the expanded anchor independent of the sheet's animated top inset.
        contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom) },
        containerColor = cs.surface,
    ) {
        Column(Modifier.fillMaxWidth()
            .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * .77f)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("外观与账号", style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "关闭设置") }
            }
            if (session != null) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                        .background(Brush.horizontalGradient(listOf(cs.primaryContainer, cs.surfaceContainer)))
                        .clickable(onClickLabel = "查看 Bangumi 主页") {
                            uriHandler.openUri("${Config.BGM_HOST}/user/${session.uid}")
                        }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AsyncImage(avatarUrl(session.avatar), null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(58.dp).clip(CircleShape))
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(session.name, style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold, color = cs.onPrimaryContainer,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("已完成 Bangumi 授权", style = MaterialTheme.typography.bodySmall,
                            color = cs.onPrimaryContainer)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                }
            }
            if (session != null) AlertSettings(realtime, onRealtime)
            Text("外观", style = MaterialTheme.typography.labelLarge, color = cs.primary)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ThemeMode.entries.forEachIndexed { index, option ->
                    SegmentedButton(
                        selected = mode == option, onClick = { onMode(option) },
                        shape = SegmentedButtonDefaults.itemShape(index, ThemeMode.entries.size),
                        icon = {},
                    ) { Text(option.label) }
                }
            }
            if (Build.VERSION.SDK_INT >= 31) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("系统动态配色", style = MaterialTheme.typography.titleSmall)
                        Text(if (dynamicColor) "使用设备主题色" else "使用 Bangumi 粉",
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                    Switch(checked = dynamicColor, onCheckedChange = { onToggleColor() })
                }
            }
            WallpaperPicker(wallpaper)
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(cs.surfaceContainer).padding(16.dp),
            ) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .then(backdrop).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(shape = bubbleShape(isOwn = false, first = true, last = true), color = cs.incomingBubble) {
                        Text("今晚一起看新番吗？", Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    Surface(Modifier.align(Alignment.End), shape = bubbleShape(isOwn = true, first = true, last = true),
                        color = cs.primaryContainer) {
                        Text("好呀，八点见！", Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (wallpaper.usePhoto) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("模糊照片", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Switch(checked = wallpaper.blurred, onCheckedChange = { wallpaper.toggleBlur() })
                    }
                } else if (wallpaper.style != ChatWallpaper.PLAIN && wallpaper.style != ChatWallpaper.MIST) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("图案浓度", style = MaterialTheme.typography.titleSmall)
                        Slider(value = wallpaper.intensity.toFloat(), onValueChange = { wallpaper.setPattern(it.toInt()) },
                            valueRange = 0f..100f, steps = 19, modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
                        TextButton(onClick = { wallpaper.setPattern(50) }, enabled = wallpaper.intensity != 50) {
                            Text(if (wallpaper.intensity == 50) "默认" else "重置")
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("聊天字号", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { onSize(15) }, enabled = chatSize != 15) {
                        Text(if (chatSize == 15) "默认" else "恢复默认")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("小", fontSize = 13.sp)
                    Slider(value = chatSize.toFloat(), onValueChange = { onSize(it.toInt()) },
                        valueRange = 13f..21f, steps = 7, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
                    Text("大", fontSize = 21.sp)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = onBlockManager) { Text("屏蔽管理") }
                Spacer(Modifier.weight(1f))
                if (session != null) TextButton(onClick = { confirmLogout = true }) {
                    Text("退出登录", color = cs.error)
                }
            }
        }
    }
    if (confirmLogout) AlertDialog(
        onDismissRequest = { confirmLogout = false },
        title = { Text("退出登录？") },
        text = { Text("当前账号的草稿和本机登录状态将被清除。仍可浏览公开消息。") },
        confirmButton = { TextButton(onClick = onLogout) { Text("退出", color = cs.error) } },
        dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("取消") } },
    )
}

@Composable
private fun AlertSettings(realtime: Boolean, onRealtime: (Boolean) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val manager = context.getSystemService(android.app.NotificationManager::class.java)
    fun allowed() = manager.areNotificationsEnabled() &&
        manager.getNotificationChannel("mentions")?.importance != android.app.NotificationManager.IMPORTANCE_NONE
    var enabled by remember { mutableStateOf(allowed()) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        enabled = allowed()
        onPauseOrDispose {}
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("后台实时提醒", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        TextButton(onClick = {
            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName))
        }) { Text("系统通知设置") }
        Switch(checked = realtime, onCheckedChange = onRealtime, enabled = enabled || realtime)
    }
}

@Composable
private fun WallpaperPicker(settings: WallpaperSettings) {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { it?.let(settings::importPhoto) }
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("聊天背景", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (settings.photo != null) {
                if (!settings.usePhoto) TextButton(onClick = settings::selectPhoto) { Text("使用照片") }
                TextButton(onClick = settings::removePhoto, enabled = !settings.importing) { Text("移除") }
            }
            TextButton(enabled = !settings.importing, onClick = {
                picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
            }) {
                Text(when {
                    settings.importing -> "处理中…"
                    settings.photo != null -> "换照片"
                    else -> "从相册选择"
                })
            }
        }
        if (settings.failed) Text("无法读取图片，请换一张试试", color = cs.error,
            style = MaterialTheme.typography.bodySmall)
        BoxWithConstraints {
            val gap = 6.dp
            val count = ChatWallpaper.entries.size
            val tileWidth = ((maxWidth - gap * (count - 1)) / count).coerceIn(48.dp, 84.dp)
            Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(gap)) {
                ChatWallpaper.entries.forEach { style ->
                    val active = !settings.usePhoto && settings.style == style
                    val shape = RoundedCornerShape(16.dp)
                    Column(Modifier.width(tileWidth).clip(shape).selectable(active, enabled = !settings.importing, role = Role.RadioButton) { settings.select(style) },
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(tileWidth, 60.dp)
                            .border(if (active) 2.dp else 1.dp, if (active) cs.primary else cs.outlineVariant, shape)
                            .padding(4.dp).clip(RoundedCornerShape(12.dp)).wallpaper(style, miniature = true))
                        Text(style.label, Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.labelMedium,
                            color = if (active) cs.primary else cs.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
