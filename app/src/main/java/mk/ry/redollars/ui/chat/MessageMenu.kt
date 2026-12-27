package mk.ry.redollars.ui.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import mk.ry.redollars.net.MessageDto
import mk.ry.redollars.ui.render.SmileyImage
import mk.ry.redollars.ui.render.Smilies
import mk.ry.redollars.ui.render.copyBody
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val quickReactions = listOf(67, 63, 38, 124, 46, 106).map { "(bgm$it)" }
private val exactTime = DateTimeFormatter.ofPattern("MM-dd  HH:mm:ss")

@Composable
internal fun MessageMenu(
    message: MessageDto,
    ownUid: Long?,
    canModify: Boolean,
    onDismiss: () -> Unit,
    onReply: () -> Unit,
    onMention: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onReact: (String) -> Unit,
    onSelect: () -> Unit,
    onCopy: (String) -> Unit,
) {
    var more by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    fun react(code: String) {
        onDismiss()
        onReact(code)
    }
    DropdownMenu(
        expanded = true,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = cs.surfaceContainerHigh,
        shadowElevation = 10.dp,
        modifier = Modifier.width(288.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(message.nickname.ifBlank { "uid ${message.uid}" }, Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium, color = cs.primary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(exactTime.format(Instant.ofEpochSecond(message.timestamp).atZone(ZoneId.systemDefault())),
                Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant)
        }
        if (more && ownUid != null) {
            ReactionPicker(onPick = ::react)
        } else {
            if (ownUid != null) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp).fillMaxWidth()
                    .clip(CircleShape).background(cs.surface).padding(3.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    quickReactions.forEach { code ->
                        val mine = message.reactions.any { it.userId == ownUid && it.emoji == code }
                        SmileyImage(
                            model = Smilies.urlFor(code), contentDescription = code,
                            modifier = Modifier.weight(1f).aspectRatio(1f).clip(CircleShape)
                                .semantics { selected = mine }
                                .background(if (mine) cs.primaryContainer else cs.surface)
                                .clickable { react(code) }.padding(5.dp),
                        )
                    }
                    IconButton(onClick = { more = true }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Filled.Add, "更多表情", tint = cs.primary)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp)) {
                if (ownUid != null) {
                    Action("回复", onDismiss, onReply) {
                        val tint = LocalContentColor.current
                        Canvas(Modifier.size(22.dp)) {
                            val u = size.width / 24
                            drawPath(Path().apply {
                                moveTo(10*u, 4*u)
                                lineTo(2*u, 11*u)
                                lineTo(10*u, 18*u)
                                lineTo(10*u, 14*u)
                                quadraticTo(18*u, 14*u, 22*u, 20*u)
                                quadraticTo(21*u, 9*u, 10*u, 8*u)
                                close()
                            }, tint)
                        }
                    }
                    if (ownUid != message.uid) {
                        Action("提及", onDismiss, onMention) {
                            Text("@", fontSize = 19.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Action("复制", onDismiss, { onCopy(copyBody(message.message)) }) {
                    val tint = LocalContentColor.current
                    Canvas(Modifier.size(22.dp)) {
                        val u = size.width / 24
                        drawRoundRect(tint, Offset(8*u, 7*u), Size(12*u, 15*u), CornerRadius(2*u), Stroke(2*u))
                        drawPath(Path().apply {
                            moveTo(15*u, 4*u)
                            quadraticTo(15*u, 2*u, 13*u, 2*u)
                            lineTo(5*u, 2*u)
                            quadraticTo(3*u, 2*u, 3*u, 4*u)
                            lineTo(3*u, 15*u)
                            quadraticTo(3*u, 17*u, 5*u, 17*u)
                        }, tint, style = Stroke(2*u))
                    }
                }
                Action("选择", onDismiss, onSelect) {
                    Text("I", fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
                        fontSize = 20.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
                }
                if (ownUid == message.uid && canModify) {
                    Action("编辑", onDismiss, onEdit) { Icon(Icons.Filled.Edit, null, Modifier.size(21.dp)) }
                    Action("删除", onDismiss, onDelete, danger = true) { Icon(Icons.Filled.Delete, null, Modifier.size(21.dp)) }
                }
            }
        }
    }
}

@Composable
private fun RowScope.Action(
    label: String, onDismiss: () -> Unit, action: () -> Unit, danger: Boolean = false,
    icon: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalContentColor provides if (danger) cs.error else cs.onSurface) {
        Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable {
            onDismiss()
            action()
        }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { icon() }
            Text(label, Modifier.padding(top = 3.dp), style = MaterialTheme.typography.labelMedium)
        }
    }
}
