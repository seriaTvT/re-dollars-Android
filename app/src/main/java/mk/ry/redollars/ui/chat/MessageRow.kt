package mk.ry.redollars.ui.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import mk.ry.redollars.ui.render.LocalImageViewer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import mk.ry.redollars.ui.theme.incomingBubble
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import android.content.ClipData
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import mk.ry.redollars.ui.render.SmileyImage
import coil3.compose.AsyncImage
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import mk.ry.redollars.net.MessageDto
import mk.ry.redollars.ui.render.BBCodeMessage
import mk.ry.redollars.ui.render.ReplyHeader
import mk.ry.redollars.ui.render.avatarUrl
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timeFmt: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

private val AVATAR = 34.dp

/**
 * A chat bubble. [isOwn] flips it to the right with a primary tint. [firstInGroup] /
 * [lastInGroup] mark the ends of a run of consecutive messages from the same author:
 * the incoming header shows the author and time, outgoing groups end with the time, and the
 * bubble corners on the author's side are squared off to read as one group.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageRow(
    m: MessageDto,
    isOwn: Boolean,
    firstInGroup: Boolean,
    lastInGroup: Boolean,
    showTime: Boolean,
    ownUid: Long? = null,
    canModify: Boolean = false,
    online: Boolean = false,
    onShowProfile: (Long) -> Unit = {},
    onMention: () -> Unit = {},
    onReact: (String) -> Unit = {},
    onReply: () -> Unit = {},
    onEdit: () -> Unit = {},
    onDelete: () -> Unit = {},
    onJumpTo: (Long) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val maxBubble = (LocalConfiguration.current.screenWidthDp * 0.79f).dp.coerceAtMost(480.dp)
    val openViewer = LocalImageViewer.current
    val clipboard = LocalClipboard.current
    val sticker = remember(m.message, m.replyDetails, m.isDeleted) {
        if (!m.isDeleted && m.replyDetails == null) standaloneSticker(m.message) else null
    }
    val bubble = if (isOwn) cs.primaryContainer else cs.incomingBubble
    val nameColor = remember(m.color, bubble) {
        runCatching { Color(android.graphics.Color.parseColor(m.color)) }.getOrNull()?.let { raw ->
            // Keep custom nickname hues readable against both bubble palettes.
            var color = raw.copy(alpha = 1f)
            val bg = bubble.luminance() + .05f
            repeat(8) {
                val fg = color.luminance() + .05f
                if (maxOf(bg, fg) / minOf(bg, fg) < 4.5f) color = lerp(color, cs.onSurface, .22f)
            }
            color
        }
    }

    // Swipe-to-reply (useSwipeToReply.ts): drag the row right with elastic resistance;
    // past the threshold, releasing starts a reply. The indicator scales/fades in behind.
    val swipeOffset = remember(m.id) { Animatable(0f) }
    val rowScope = rememberCoroutineScope()
    val swipeTriggerPx = with(LocalDensity.current) { 40.dp.toPx() }
    val swipeModifier = if (!m.isDeleted && ownUid != null) {
        Modifier.pointerInput(m.id, m.message) {
            val maxPull = 60.dp.toPx()
            val ease = 62.dp.toPx()
            var raw = 0f
            var armed = false
            detectHorizontalDragGestures(
                onDragStart = { raw = 0f; armed = false },
                onDragCancel = { rowScope.launch { swipeOffset.animateTo(0f, spring()) } },
                onDragEnd = {
                    rowScope.launch {
                        swipeOffset.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                    }
                    if (armed) onReply()
                },
            ) { change, delta ->
                raw = (raw + delta).coerceAtLeast(0f)
                val eased = maxPull * (1f - exp(-raw / ease))
                val reached = eased >= swipeTriggerPx
                if (reached && !armed) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                armed = reached
                if (eased != swipeOffset.value) {
                    change.consume()
                    rowScope.launch { swipeOffset.snapTo(eased) }
                }
            }
        }
    } else {
        Modifier
    }

    Box(modifier.fillMaxWidth()) {
        val swipeProgress = (swipeOffset.value / swipeTriggerPx).coerceIn(0f, 1f)
        if (swipeProgress > 0f) {
            Surface(
                shape = CircleShape,
                color = cs.primaryContainer,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 10.dp)
                    .size(28.dp)
                    .graphicsLayer {
                        alpha = swipeProgress
                        scaleX = 0.5f + 0.5f * swipeProgress
                        scaleY = 0.5f + 0.5f * swipeProgress
                    },
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "回复",
                    tint = cs.onPrimaryContainer,
                    modifier = Modifier.padding(5.dp),
                )
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 12.dp, top = if (firstInGroup) 9.dp else 2.dp)
                .offset { IntOffset(swipeOffset.value.roundToInt(), 0) }
                .then(swipeModifier),
            horizontalArrangement = if (isOwn) Arrangement.End else Arrangement.Start,
        ) {
            if (!isOwn) {
                if (firstInGroup) {
                    Box {
                        AsyncImage(
                            // 'l' (not 's'): a 48px small avatar upscaled into the 34dp
                            // circle looks blurry on hi-DPI screens; the large source
                            // stays crisp and Coil downscales it once.
                            model = avatarUrl(m.avatar, 'l'),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(AVATAR)
                                .clip(CircleShape)
                                .combinedClickable(
                                    onClick = { onShowProfile(m.uid) },
                                    // Long-press to @mention the author in the composer.
                                    onLongClick = if (ownUid != null) onMention else null,
                                ),
                        )
                        if (online) {
                            Box(
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(cs.surface)
                                    .padding(1.5.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF34C759)),
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.width(AVATAR))
                }
                Spacer(Modifier.width(8.dp))
            }

            Column(
                horizontalAlignment = if (isOwn) Alignment.End else Alignment.Start,
                modifier = Modifier.widthIn(max = maxBubble),
            ) {
                var showQuickReact by remember { mutableStateOf(false) }
                var selecting by remember(m.id, m.message) { mutableStateOf(false) }
                if (selecting && !m.isDeleted) {
                    SelectMessageText(m.message, onDismiss = { selecting = false }) { text ->
                        rowScope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("消息", text))) }
                        selecting = false
                    }
                }
                var showDeleteConfirm by remember { mutableStateOf(false) }

                if (showDeleteConfirm) {
                    AlertDialog(
                        onDismissRequest = { showDeleteConfirm = false },
                        title = { Text("删除消息？") },
                        text = { Text("删除后，所有人都将无法看到这条消息。") },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    showDeleteConfirm = false
                                    onDelete()
                                },
                            ) { Text("删除", color = MaterialTheme.colorScheme.error) }
                        },
                        dismissButton = {
                            TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
                        },
                    )
                }

                val openMenu = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    showQuickReact = true
                }
                Box {
                    Surface(
                        color = if (sticker != null) Color.Transparent else bubble,
                        contentColor = if (isOwn) cs.onPrimaryContainer else cs.onSurface,
                        shape = bubbleShape(isOwn, firstInGroup, lastInGroup),
                    ) {
                        // Keep the press indication inside Surface's grouped bubble outline.
                        Column(
                            Modifier.combinedClickable(
                                onClick = { sticker?.let { openViewer(it) } },
                                enabled = !m.isDeleted,
                                onLongClick = openMenu,
                            ).padding(
                                horizontal = if (sticker == null) 12.dp else 4.dp,
                                vertical = if (sticker != null) 3.dp else 7.dp,
                            ),
                        ) {
                            if (firstInGroup && !isOwn) {
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(bottom = 2.dp)) {
                                    Text(
                                        text = m.nickname.ifBlank { "uid ${m.uid}" },
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
                                        fontWeight = FontWeight.Bold,
                                        color = nameColor ?: cs.primary,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    MessageTime(m.timestamp)
                                }
                            }
                            if (m.isDeleted) {
                                Text(
                                    text = "消息已删除",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontStyle = FontStyle.Italic,
                                )
                            } else if (sticker != null) {
                                SmileyImage(
                                    model = sticker, contentDescription = "查看表情",
                                    modifier = Modifier.size(if (m.message.trim().startsWith("(bgm")) 52.dp else 112.dp),
                                )
                            } else {
                                m.replyDetails?.let { reply ->
                                    ReplyHeader(
                                        reply,
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .then(
                                                m.replyToId?.let { target ->
                                                    Modifier.clickable { onJumpTo(target) }
                                                } ?: Modifier,
                                            ),
                                    )
                                }
                                if (showTime && (isOwn || !firstInGroup)) {
                                    TimedBody(m.timestamp, stretch = m.replyDetails != null) {
                                        BBCodeMessage(m.message, m.linkPreviews, onLongPress = openMenu, onShowProfile = onShowProfile)
                                    }
                                } else {
                                    BBCodeMessage(m.message, m.linkPreviews, onLongPress = openMenu, onShowProfile = onShowProfile)
                                }
                            }
                            if ((m.isDeleted || sticker != null) && showTime && (isOwn || !firstInGroup)) {
                                MessageTime(m.timestamp, Modifier.align(Alignment.End))
                            }
                        }
                    }

                    if (showQuickReact && !m.isDeleted) {
                        MessageMenu(
                            message = m, ownUid = ownUid, canModify = canModify,
                            onDismiss = { showQuickReact = false },
                            onReply = onReply, onMention = onMention, onEdit = onEdit,
                            onDelete = { showDeleteConfirm = true }, onReact = onReact,
                            onSelect = { selecting = true },
                            onCopy = { body ->
                                rowScope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("消息", body))) }
                            },
                        )
                    }
                }

                ReactionChips(m.reactions, ownUid, onToggle = onReact)
            }
        }
    }
}

/** Fit a timestamp beside short content without forcing longer text to wrap. */
@Composable
private fun TimedBody(timestamp: Long, stretch: Boolean, body: @Composable () -> Unit) {
    Layout(content = {
        Box { body() }
        MessageTime(timestamp)
    }) { children, constraints ->
        val content = children[0].measure(constraints)
        val time = children[1].measure(constraints)
        val together = content.width + 9.dp.roundToPx() + time.width
        val inline = together <= constraints.maxWidth
        val width = when {
            stretch -> constraints.maxWidth
            inline -> together
            else -> maxOf(content.width, time.width)
        }
        val height = if (inline) maxOf(content.height, time.height) else content.height + time.height
        layout(width, height) {
            content.placeRelative(0, 0)
            time.placeRelative(width - time.width, height - time.height)
        }
    }
}

@Composable
private fun MessageTime(timestamp: Long, modifier: Modifier = Modifier) {
    Text(
        timeFmt.format(Instant.ofEpochSecond(timestamp)),
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

internal fun bubbleShape(isOwn: Boolean, first: Boolean, last: Boolean): RoundedCornerShape {
    val big = 21.dp
    val small = 7.dp
    return if (isOwn) {
        RoundedCornerShape(
            topStart = big,
            topEnd = if (first) 9.dp else small,
            bottomEnd = if (last) big else small,
            bottomStart = big,
        )
    } else {
        RoundedCornerShape(
            topStart = if (first) 9.dp else small,
            topEnd = big,
            bottomEnd = big,
            bottomStart = if (last) big else small,
        )
    }
}
