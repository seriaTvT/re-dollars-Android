package mk.ry.redollars.ui.chat

import android.Manifest
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.ui.draw.shadow
import androidx.compose.material.icons.filled.Check
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import mk.ry.redollars.ui.theme.floatingSurface
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil3.compose.AsyncImage
import mk.ry.redollars.VoiceDraft
import mk.ry.redollars.net.MessageDto
import mk.ry.redollars.net.UserSearchDto
import kotlinx.coroutines.flow.MutableStateFlow
import mk.ry.redollars.ui.render.LocalAudioPlayer
import mk.ry.redollars.ui.render.Smilies
import mk.ry.redollars.ui.render.avatarUrl
import mk.ry.redollars.ui.render.MessagePreview

private val EmojiPanelIcon by lazy {
    ImageVector.Builder("Smile", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round) {
            moveTo(2.5f, 12f)
            arcToRelative(9.5f, 9.5f, 0f, true, true, 19f, 0f)
            arcToRelative(9.5f, 9.5f, 0f, true, true, -19f, 0f)
            moveTo(9f, 9.5f)
            verticalLineTo(10f)
            moveTo(15f, 9.5f)
            verticalLineTo(10f)
            moveTo(8.5f, 14f)
            curveTo(10f, 17f, 14f, 17f, 15.5f, 14f)
        }
    }.build()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatComposer(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    uid: Long?,
    sending: Boolean,
    uploading: Boolean,
    onCancelUpload: () -> Unit,
    restoring: Boolean,
    waitingForNetwork: Boolean,
    onRetryRecovery: (() -> Unit)?,
    status: String?,
    focusRequest: Int,
    onJumpTo: (Long) -> Unit,
    replyTo: MessageDto?,
    onCancelReply: () -> Unit,
    editing: Boolean,
    onCancelEdit: () -> Unit,
    mentionCandidates: List<UserSearchDto>,
    onPickMention: (UserSearchDto) -> Unit,
    onInsertSmiley: (String) -> Unit,
    favorites: List<String>,
    onPickSticker: (String) -> Unit,
    onUploadFavorite: (Uri) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onAttachImages: (List<Uri>) -> Unit,
    onAttachFile: (Uri) -> Unit,
    recordingVoice: Boolean,
    recordSeconds: Int,
    voiceDraft: VoiceDraft?,
    onStartVoice: () -> Unit,
    onStopVoice: () -> Unit,
    onCancelVoice: () -> Unit,
    onSend: (String) -> Unit,
    onLogin: () -> Unit,
) {
    val enabled = uid != null
    val smileys = remember(value.text) { InlineSmileys(value.text) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val scroll = rememberScrollState()
    LaunchedEffect(layout, value.selection, scroll.viewportSize) {
        val result = layout ?: return@LaunchedEffect
        val index = smileys.originalToTransformed(value.selection.end)
        if (index > result.layoutInput.text.length || scroll.viewportSize <= 0) return@LaunchedEffect
        val cursor = result.getCursorRect(index)
        if (cursor.top < scroll.value) scroll.scrollTo(cursor.top.toInt())
        else if (cursor.bottom > scroll.value + scroll.viewportSize)
            scroll.scrollTo(cursor.bottom.toInt() - scroll.viewportSize)
    }
    var formatting by rememberSaveable { mutableStateOf(false) }
    var showSmilies by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val inputFocus = remember { FocusRequester() }
    LaunchedEffect(focusRequest) {
        if (focusRequest > 0 && enabled && !restoring && !recordingVoice && !showSmilies) {
            inputFocus.requestFocus()
            keyboard?.show()
        }
    }
    val cs = MaterialTheme.colorScheme
    // Keyboard and smiley panel are mutually exclusive: the panel folds away the moment
    // the IME shows (e.g. the user taps the text field). Opening the panel hides the
    // keyboard below, so this effect never fights the toggle.
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    val navigation = WindowInsets.navigationBars
    val screenHeight = LocalConfiguration.current.screenHeightDp
    var panelHeight by remember(screenHeight) { mutableStateOf(298.dp) }
    val imeVisible = WindowInsets.isImeVisible
    LaunchedEffect(imeVisible) { if (imeVisible) showSmilies = false }
    // A back gesture closes the panel before it can pop the screen.
    BackHandler(enabled = enabled && formatting && !imeVisible) { formatting = false }
    BackHandler(enabled = showSmilies) { showSmilies = false }
    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) onStartVoice() }
    val startVoiceChecked = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            onStartVoice()
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val attachLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 9),
    ) { uris -> if (uris.isNotEmpty()) onAttachImages(uris) }
    val stickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri -> uri?.let(onUploadFavorite) }
    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri -> uri?.let(onAttachFile) }

    Surface(color = if (enabled) Color.Transparent else cs.surface, contentColor = cs.onSurface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()
            .then(if (showSmilies) Modifier else Modifier.imePadding())) {
            if (uploading) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(status ?: "正在上传…", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                    TextButton(onClick = onCancelUpload) { Text("取消上传") }
                }
            } else if (status != null) {
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, top = 6.dp),
                )
            }
            if (enabled && mentionCandidates.isNotEmpty()) {
                MentionSuggestions(mentionCandidates, onPickMention)
            }
            if (enabled && editing) {
                EditStrip(onCancelEdit)
            } else if (enabled && replyTo != null) {
                ReplyStrip(replyTo, { onJumpTo(replyTo.id) }, onCancelReply)
            }
            if (restoring) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 21.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("正在恢复登录…", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                }
            } else if (waitingForNetwork) {
                Text("联网后自动恢复登录", Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                    style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            } else if (!enabled && onRetryRecovery != null) {
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.Center) {
                    FilledTonalButton(onClick = onRetryRecovery) { Text("重试恢复登录") }
                    TextButton(onClick = onLogin) { Text("重新授权") }
                }
            } else if (!enabled) {
                FilledTonalButton(
                    onClick = onLogin,
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                ) {
                    Icon(Icons.Filled.AccountCircle, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("登录并授权 Bangumi")
                }
            } else {
                if (formatting && !recordingVoice) {
                    FormatBar(onFormat = { tag ->
                        onValueChange(value.toggleFormat(tag))
                        inputFocus.requestFocus()
                        if (!showSmilies) keyboard?.show()
                    }, onDismiss = { formatting = false })
                }
                DraftPreview(smileys.attachments, value, onValueChange)
                if (voiceDraft != null) {
                    VoiceStrip(voiceDraft, onCancelVoice)
                }
                if (recordingVoice) {
                    RecordingBar(recordSeconds, onCancelVoice, onStopVoice)
                } else {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Box {
                            var showAttach by remember { mutableStateOf(false) }
                            IconButton(
                                onClick = { showAttach = true },
                                modifier = Modifier.size(48.dp).shadow(2.dp, CircleShape).background(cs.floatingSurface),
                            ) {
                                Icon(
                                    Icons.Filled.Add,
                                    contentDescription = "附件",
                                    tint = cs.primary,
                                )
                            }
                            DropdownMenu(
                                shape = RoundedCornerShape(20.dp),
                                expanded = showAttach,
                                onDismissRequest = { showAttach = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("图片") },
                                    onClick = {
                                        showAttach = false
                                        attachLauncher.launch(
                                            PickVisualMediaRequest(
                                                ActivityResultContracts.PickVisualMedia.ImageOnly,
                                            ),
                                        )
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("视频 / 文件") },
                                    onClick = {
                                        showAttach = false
                                        fileLauncher.launch("*/*")
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (formatting) "关闭格式栏" else "文字格式") },
                                    onClick = {
                                        showAttach = false
                                        formatting = !formatting
                                    },
                                )
                                if (!editing) DropdownMenuItem(
                                    text = { Text("语音消息") },
                                    onClick = {
                                        showAttach = false
                                        startVoiceChecked()
                                    },
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Row(
                            Modifier.weight(1f).shadow(2.dp, RoundedCornerShape(24.dp)).background(cs.floatingSurface),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            BasicTextField(
                                value = value,
                                onValueChange = { onValueChange(smileys.normalize(value, it)) },
                                visualTransformation = smileys,
                                onTextLayout = { layout = it },
                                textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                                cursorBrush = SolidColor(cs.primary),
                                modifier = Modifier.weight(1f).focusRequester(inputFocus)
                                    .padding(start = 18.dp, top = 12.dp, bottom = 12.dp)
                                    .heightIn(max = 132.dp).verticalScroll(scroll),
                                decorationBox = { field ->
                                    Box {
                                        if (value.text.isEmpty()) Text(
                                            when {
                                                editing -> "编辑消息…"
                                                replyTo != null -> "回复…"
                                                else -> "输入消息…"
                                            }, color = cs.onSurfaceVariant,
                                        )
                                        field()
                                        smileys.Images(layout)
                                    }
                                },
                            )
                            IconButton(onClick = {
                                showSmilies = !showSmilies
                                if (showSmilies) {
                                    // Reserve the keyboard's last visible height while the IME retracts.
                                    val height = ime.getBottom(density) - navigation.getBottom(density)
                                    if (height > 0) panelHeight = with(density) { height.toDp() }
                                    keyboard?.hide()
                                } else {
                                    inputFocus.requestFocus()
                                    keyboard?.show()
                                }
                            }) {
                                Icon(
                                    EmojiPanelIcon,
                                    contentDescription = if (showSmilies) "切换到键盘" else "表情",
                                    tint = if (showSmilies) cs.primary else cs.onSurfaceVariant,
                                )
                            }
                        }
                        val hasContent = value.text.isNotBlank() || voiceDraft?.url != null
                        val busy = sending || uploading
                        AnimatedVisibility(
                            visible = hasContent || busy,
                            enter = expandHorizontally(expandFrom = Alignment.End),
                            exit = shrinkHorizontally(shrinkTowards = Alignment.End),
                        ) {
                            FilledIconButton(
                                modifier = Modifier.padding(start = 8.dp).size(48.dp),
                                shape = CircleShape,
                                onClick = { onSend(value.text.trim()) },
                                enabled = hasContent && !busy && (voiceDraft == null || voiceDraft.url != null),
                            ) {
                                when {
                                    busy -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                    editing -> Icon(Icons.Filled.Check, contentDescription = "保存")
                                    else -> Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "发送")
                                }
                            }
                        }
                    }
                }
                if (showSmilies) {
                    SmileyPicker(
                        onPick = onInsertSmiley,
                        uid = uid,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                            .background(cs.surface).padding(bottom = 8.dp),
                        columns = GridCells.Adaptive(minSize = 44.dp),
                        // 50 dp tab strip plus the bottom inset inside the panel.
                        gridHeight = (panelHeight.coerceAtMost((screenHeight * .48f).dp) - 58.dp)
                            .coerceAtLeast(88.dp),
                        groups = Smilies.composerGroups,
                        favorites = favorites,
                        onPickSticker = onPickSticker,
                        onUploadFavorite = {
                            stickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        onRemoveFavorite = onRemoveFavorite,
                    )
                }
            }
        }
    }
}

private fun formatVoiceSeconds(seconds: Int): String =
    "%d:%02d".format(seconds / 60, seconds % 60)

/** Live recording state: pulsating-red timer, cancel, and a stop button. */
@Composable
private fun RecordingBar(seconds: Int, onCancel: () -> Unit, onStop: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(
            Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(cs.error),
        )
        Text(
            text = "Recording… ${formatVoiceSeconds(seconds)}",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = 8.dp).weight(1f),
        )
        IconButton(onClick = onCancel) {
            Icon(
                Icons.Filled.Close,
                contentDescription = "取消录音",
                tint = cs.onSurfaceVariant,
            )
        }
        FilledIconButton(onClick = onStop) {
            Spacer(
                Modifier
                    .size(12.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(cs.onPrimary),
            )
        }
    }
}

/** Recorded clip awaiting send: play/pause preview, upload status, cancel. */
@Composable
private fun VoiceStrip(draft: VoiceDraft, onCancel: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val player = LocalAudioPlayer.current
    val nowPlaying by (player?.nowPlaying ?: MutableStateFlow(null)).collectAsState()
    val source = draft.file.absolutePath
    val playing = nowPlaying == source
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 4.dp, top = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(cs.surfaceContainerHigh)
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.width(3.dp).fillMaxHeight().background(cs.secondary)) {}
        FilledTonalIconButton(
            onClick = { player?.toggle(source) },
            modifier = Modifier.padding(start = 8.dp).size(30.dp),
        ) {
            if (playing) {
                Spacer(
                    Modifier
                        .size(9.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(cs.primary),
                )
            } else {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = "播放录音",
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(
                text = "Voice message · ${formatVoiceSeconds(draft.durationSec)}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = cs.secondary,
            )
            Text(
                text = when {
                    draft.url != null -> "Ready to send"
                    draft.error != null -> "Upload failed: ${draft.error}"
                    else -> "Uploading…"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (draft.error != null) cs.error else cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onCancel) {
            Icon(
                Icons.Filled.Close,
                contentDescription = "删除录音",
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** Users matching the `@query` at the cursor; tapping one completes the mention. */
@Composable
private fun MentionSuggestions(
    candidates: List<UserSearchDto>,
    onPick: (UserSearchDto) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(cs.surfaceContainerHigh),
    ) {
        candidates.take(6).forEach { user ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onPick(user) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = avatarUrl(user.avatarUrl, 'm'),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(28.dp).clip(CircleShape),
                )
                Text(
                    text = user.nickname.ifBlank { user.username },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp),
                )
                Text(
                    text = "@${user.username}",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun EditStrip(onCancel: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 10.dp, end = 10.dp, top = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(cs.floatingSurface)
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.padding(start = 8.dp, top = 9.dp, bottom = 9.dp).width(3.dp)
            .fillMaxHeight().clip(CircleShape).background(cs.tertiary)) {}
        Text(
            text = "正在编辑消息",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = cs.tertiary,
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 10.dp),
        )
        IconButton(onClick = onCancel) {
            Icon(
                Icons.Filled.Close,
                contentDescription = "取消编辑",
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ReplyStrip(replyTo: MessageDto, onJump: () -> Unit, onCancel: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 10.dp, end = 10.dp, top = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(cs.floatingSurface)
            .clickable(onClickLabel = "查看原消息", onClick = onJump)
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.padding(start = 8.dp, top = 9.dp, bottom = 9.dp).width(3.dp)
            .fillMaxHeight().clip(CircleShape).background(cs.primary)) {}
        AsyncImage(
            model = avatarUrl(replyTo.avatar, 'l'),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.padding(start = 8.dp).size(24.dp).clip(CircleShape),
        )
        Column(Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(
                text = "回复 ${replyTo.nickname}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = cs.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            MessagePreview(
                content = replyTo.message,
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onCancel) {
            Icon(
                Icons.Filled.Close,
                contentDescription = "取消回复",
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
