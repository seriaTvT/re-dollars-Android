package mk.ry.redollars.ui.chat

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import mk.ry.redollars.ui.render.SmileyImage
import coil3.compose.AsyncImage
import mk.ry.redollars.ui.render.Smilies

/**
 * Tabbed smiley picker for reactions, ported from ReactionPickerFloating.tsx:
 * [SmileyPicker] sized for the long-press dropdown (no favorites tab — reactions
 * are smiley codes only).
 */
@Composable
fun ReactionPicker(onPick: (String) -> Unit, modifier: Modifier = Modifier) =
    SmileyPicker(onPick, modifier.width(276.dp))

/**
 * Tabbed smiley picker over the TV/BGM/VS/500 groups (each tab represented by its
 * first smiley); tapping any smiley emits its code. Also backs the composer's
 * smiley panel (SmileyPanel.tsx), which sizes it full-width with adaptive columns
 * and passes [favorites] to add the saved-stickers tab (star): tap sends a sticker,
 * long-press removes it, and the leading tile uploads a new one.
 */
@Composable
fun SmileyPicker(
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
    columns: GridCells = GridCells.Fixed(7),
    gridHeight: Dp = 216.dp,
    uid: Long? = null,
    groups: List<Smilies.Group> = Smilies.pickerGroups,
    favorites: List<String>? = null,
    onPickSticker: (String) -> Unit = {},
    onUploadFavorite: () -> Unit = {},
    onRemoveFavorite: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("appearance", android.content.Context.MODE_PRIVATE) }
    val tabKey = if (favorites == null) "reaction_tab" else "composer_tab"
    var tabIndex by rememberSaveable(tabKey) { mutableIntStateOf(prefs.getInt(tabKey, 0)) }
    fun selectTab(index: Int) {
        tabIndex = index
        prefs.edit().putInt(tabKey, index).apply()
    }
    val historyKey = "recent_smiles_$uid"
    var recent by remember(uid) {
        mutableStateOf(prefs.getString(historyKey, null).orEmpty().split(' ')
            .filter { Smilies.urlFor(it) != null }.distinct().take(32))
    }
    var preview by remember { mutableStateOf<String?>(null) }
    fun pick(code: String) {
        if (uid != null) {
            recent = recentCodes(recent, code)
            prefs.edit().putString(historyKey, recent.joinToString(" ")).apply()
        }
        onPick(code)
    }
    preview?.let { code ->
        AlertDialog(
            onDismissRequest = { preview = null },
            text = {
                SmileyImage(
                    model = Smilies.urlFor(code), contentDescription = code,
                    modifier = Modifier.fillMaxWidth().height(144.dp).padding(12.dp),
                )
            },
            confirmButton = {
                TextButton(onClick = { preview = null; pick(code) }) {
                    Text(if (uid == null) "回应" else "插入表情")
                }
            },
            dismissButton = { TextButton(onClick = { preview = null }) { Text("取消") } },
        )
    }
    val favTabIndex = groups.size
    val maxTab = if (favorites != null) favTabIndex else favTabIndex - 1
    if (tabIndex > maxTab || (tabIndex < 0 && (uid == null || recent.isEmpty()))) tabIndex = 0
    val cs = MaterialTheme.colorScheme

    Column(modifier.padding(horizontal = 6.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)
            .clip(CircleShape).background(cs.surfaceContainer)
            .horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal = 4.dp, vertical = 2.dp)) {
            if (uid != null && recent.isNotEmpty()) {
                SmileyTab(tabIndex == -1, { selectTab(-1) }) {
                    Text("最近", style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (tabIndex == -1) cs.onPrimaryContainer else cs.onSurfaceVariant)
                }
            }
            groups.forEachIndexed { i, group ->
                SmileyTab(tabIndex == i, { selectTab(i) }) {
                    SmileyImage(
                        model = remember(group.iconCode) { Smilies.urlFor(group.iconCode) },
                        contentDescription = group.name,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            if (favorites != null) {
                SmileyTab(tabIndex == favTabIndex, { selectTab(favTabIndex) }) {
                    Icon(Icons.Filled.Star, contentDescription = "收藏贴纸",
                        tint = if (tabIndex == favTabIndex) cs.primary else cs.onSurfaceVariant,
                        modifier = Modifier.size(21.dp))
                }
            }
        }

        if (favorites != null && tabIndex == favTabIndex) {
            FavoritesGrid(favorites, gridHeight, onPickSticker, onUploadFavorite, onRemoveFavorite)
        } else {
            val group = if (tabIndex == -1) Smilies.Group("最近", recent, "")
                else groups[tabIndex.coerceIn(0, favTabIndex - 1)]
            if (group.isLarge) {
                LargeSmileyGrid(group, gridHeight, ::pick) { preview = it }
            } else {
                LazyVerticalGrid(
                    columns = columns,
                    modifier = Modifier.fillMaxWidth().height(gridHeight),
                ) {
                    items(group.codes, key = { it }) { code ->
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (favorites == null) 36.dp else 44.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .combinedClickable(onClick = { pick(code) }, onLongClick = { preview = code }),
                        ) {
                            SmileyImage(
                                model = remember(code) { Smilies.urlFor(code) },
                                contentDescription = code,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Large animated stickers (Musume/Blake) shown in bigger tiles under section headers
 *  (SmileyPanel.tsx large-smiley-mode); tapping inserts the sticker's code. */
@Composable
private fun LargeSmileyGrid(
    group: Smilies.Group, gridHeight: Dp, onPick: (String) -> Unit, onPreview: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 56.dp),
        modifier = Modifier.fillMaxWidth().height(gridHeight),
    ) {
        group.sections.forEach { section ->
            item(key = "hdr-${section.name}", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = section.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
                )
            }
            items(section.codes, key = { it }) { code ->
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .padding(3.dp)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .combinedClickable(onClick = { onPick(code) }, onLongClick = { onPreview(code) }),
                ) {
                    SmileyImage(
                        model = remember(code) { Smilies.urlFor(code) },
                        contentDescription = code,
                        modifier = Modifier.size(46.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FavoritesGrid(
    urls: List<String>,
    gridHeight: Dp,
    onPick: (String) -> Unit,
    onUpload: () -> Unit,
    onRemove: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var confirmRemove by remember { mutableStateOf<String?>(null) }

    confirmRemove?.let { url ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("从收藏中移除这张贴纸？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRemove = null
                        onRemove(url)
                    },
                ) { Text("移除", color = cs.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = null }) { Text("取消") }
            },
        )
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 68.dp),
        modifier = Modifier.fillMaxWidth().height(gridHeight),
    ) {
        item(key = "upload-tile") {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .padding(4.dp)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(cs.surfaceContainerHigh)
                    .clickable(onClick = onUpload),
            ) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = "上传贴纸",
                    tint = cs.onSurfaceVariant,
                )
            }
        }
        items(urls, key = { it }) { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .padding(4.dp)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .combinedClickable(
                        onClick = { onPick(url) },
                        onLongClick = { confirmRemove = url },
                    ),
            )
        }
    }
}

@Composable
private fun SmileyTab(selected: Boolean, onSelect: () -> Unit, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val color by animateColorAsState(if (selected) cs.primaryContainer else cs.surfaceContainer)
    Box(Modifier.size(42.dp, 36.dp).clip(CircleShape).background(color)
        .selectable(selected, role = Role.Tab, onClick = onSelect),
        contentAlignment = Alignment.Center) { content() }
}
