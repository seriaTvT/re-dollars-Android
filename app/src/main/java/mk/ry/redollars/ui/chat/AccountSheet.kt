package mk.ry.redollars.ui.chat

import android.os.Build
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
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(cs.surfaceContainer).padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("聊天字号", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(onClick = { onSize(15) }, enabled = chatSize != 15) {
                        Text(if (chatSize == 15) "默认" else "恢复默认")
                    }
                }
                Surface(shape = RoundedCornerShape(4.dp, 16.dp, 16.dp, 16.dp),
                    color = cs.primaryContainer) {
                    Text("今晚一起看新番吗？", Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        style = MaterialTheme.typography.bodyMedium)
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
        if (!enabled && realtime) onRealtime(false)
        onPauseOrDispose {}
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("后台实时提醒", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        TextButton(onClick = {
            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName))
        }) { Text("系统通知设置") }
        Switch(checked = realtime, onCheckedChange = onRealtime, enabled = enabled)
    }
}
