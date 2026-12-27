package mk.ry.redollars.ui.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.getSelectedText
import androidx.compose.ui.unit.dp
import mk.ry.redollars.ui.render.copyBody

internal fun TextFieldValue.toggleFormat(tag: String): TextFieldValue {
    val left = "[$tag]"
    val right = "[/$tag]"
    val start = selection.min
    val end = selection.max
    if (text.startsWith(left, start - left.length) && text.startsWith(right, end)) {
        val plain = text.removeRange(end, end + right.length).removeRange(start - left.length, start)
        return TextFieldValue(plain, TextRange(selection.start - left.length, selection.end - left.length))
    }
    val body = text.replaceRange(start, end, left + text.substring(start, end) + right)
    return TextFieldValue(body, TextRange(selection.start + left.length, selection.end + left.length))
}

private val formats = listOf("加粗" to "b", "斜体" to "i", "下划线" to "u", "删除线" to "s",
    "剧透" to "mask", "代码" to "code", "引用" to "quote", "链接" to "url")

@Composable
internal fun FormatBar(onFormat: (String) -> Unit, onDismiss: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            formats.forEach { (label, tag) ->
                TextButton(onClick = { onFormat(tag) }, contentPadding = PaddingValues(horizontal = 10.dp)) {
                    Text(label)
                }
            }
        }
        IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "关闭格式栏") }
    }
}

@Composable
internal fun SelectMessageText(message: String, onDismiss: () -> Unit, onCopy: (String) -> Unit) {
    var field by remember(message) { mutableStateOf(TextFieldValue(copyBody(message))) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择文字") },
        text = {
            BasicTextField(value = field, onValueChange = { field = it }, readOnly = true,
                modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface))
        },
        confirmButton = {
            TextButton(onClick = {
                onCopy(if (field.selection.collapsed) field.text else field.getSelectedText().text)
            }) { Text(if (field.selection.collapsed) "复制全部" else "复制选中") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
