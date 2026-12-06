package net.tspigot.radio.ui.activities

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.format.DateTimeFormatter
import java.util.Locale
import net.tspigot.radio.R
import net.tspigot.radio.data.NowPlaying
import net.tspigot.radio.ui.screens.TimedToastHost
import net.tspigot.radio.ui.screens.rememberTimedToastController
import net.tspigot.radio.ui.theme.TSpigotRadioTheme
import net.tspigot.radio.ui.viewmodel.BookmarksUiState
import net.tspigot.radio.ui.viewmodel.BookmarksViewModel
import net.tspigot.radio.util.HistoryLine

class BookmarksActivity : ComponentActivity() {
    private val viewModel: BookmarksViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            TSpigotRadioTheme {
                BookmarksScreen(
                    state = state,
                    onSelect = viewModel::select,
                    onRemove = viewModel::remove,
                    onUndoRemoval = viewModel::undoRemoval,
                    onBack = { finish() }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.refresh()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun BookmarksScreen(
    state: BookmarksUiState,
    onSelect: (Set<String>) -> Unit,
    onRemove: (List<NowPlaying>) -> List<IndexedValue<NowPlaying>>,
    onUndoRemoval: (List<IndexedValue<NowPlaying>>) -> Unit,
    onBack: () -> Unit
) {
    val entries = state.entries
    val selectedKeys = state.selectedKeys
    var menuExpandedFor by remember { mutableStateOf<String?>(null) }
    var bulkMenuExpanded by remember { mutableStateOf(false) }

    val timeFormat = remember { DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()) }
    val selectionMode = selectedKeys.isNotEmpty()

    BackHandler(enabled = selectionMode) {
        onSelect(emptySet())
    }

    val context = LocalContext.current
    val toast = rememberTimedToastController()

    fun removeBookmarks(toRemove: List<NowPlaying>) {
        val removed = onRemove(toRemove)
        if (removed.isEmpty()) return
        val msg = if (removed.size == 1) {
            context.applicationContext.getString(R.string.toast_bookmark_removed)
        } else {
            context.applicationContext.getString(R.string.toast_bookmarks_removed_plural, removed.size)
        }
        toast.show(
            message = msg,
            actionLabel = context.applicationContext.getString(R.string.action_undo),
            onAction = { onUndoRemoval(removed) }
        )
    }

    fun copyBookmarksToClipboard(tracks: List<NowPlaying>) {
        if (tracks.isEmpty()) {
            toast.show(context.applicationContext.getString(R.string.toast_no_bookmarks_to_copy))
            return
        }
        val text = tracks.joinToString("\n") { track ->
            val title = track.title.orEmpty()
            val artist = track.artist.orEmpty()
            if (artist.isBlank()) title else "$title by $artist"
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("Bookmarks", text)
        clipboard.setPrimaryClip(clip)
        toast.show(context.applicationContext.getString(R.string.toast_bookmarks_copied))
    }

    Scaffold(
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (selectionMode) {
                            stringResource(R.string.selected_count_format, selectedKeys.size)
                        } else {
                            stringResource(R.string.title_activity_bookmarks)
                        }
                    )
                },
                navigationIcon = {
                    IconButton(onClick = {
                        if (selectionMode) onSelect(emptySet()) else onBack()
                    }) {
                        Icon(
                            painter = painterResource(
                                if (selectionMode) R.drawable.close else R.drawable.arrow_back
                            ),
                            contentDescription = if (selectionMode) {
                                stringResource(R.string.content_desc_cancel_selection)
                            } else {
                                stringResource(R.string.action_back)
                            }
                        )
                    }
                },
                actions = {
                    if (selectionMode) {
                        Box {
                            IconButton(onClick = { bulkMenuExpanded = true }) {
                                Icon(
                                    painter = painterResource(R.drawable.more_horiz),
                                    contentDescription = stringResource(R.string.content_desc_more_options)
                                )
                            }
                            DropdownMenu(
                                expanded = bulkMenuExpanded,
                                onDismissRequest = { bulkMenuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_copy_selected)) },
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(R.drawable.copy_all),
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        bulkMenuExpanded = false
                                        val selectedTracks = entries.filter { it.bookmarkKey() in selectedKeys }
                                        onSelect(emptySet())
                                        copyBookmarksToClipboard(selectedTracks)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_remove)) },
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(R.drawable.bookmark_remove),
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        bulkMenuExpanded = false
                                        val toRemove = entries.filter { it.bookmarkKey() in selectedKeys }
                                        onSelect(emptySet())
                                        removeBookmarks(toRemove)
                                    }
                                )
                            }
                        }
                    } else {
                        IconButton(onClick = { copyBookmarksToClipboard(entries) }) {
                            Icon(
                                painter = painterResource(R.drawable.copy_all),
                                contentDescription = stringResource(R.string.content_desc_copy_bookmarks)
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        val layoutDirection = LocalLayoutDirection.current
        Box(modifier = Modifier.fillMaxSize()) {

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .consumeWindowInsets(padding),
                contentPadding = PaddingValues(
                    start = padding.calculateStartPadding(layoutDirection) + 12.dp,
                    top = padding.calculateTopPadding(),
                    end = padding.calculateEndPadding(layoutDirection) + 12.dp,
                    bottom = padding.calculateBottomPadding()
                ),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(entries, key = { it.bookmarkKey() }) { entry ->
                    val entryKey = entry.bookmarkKey()
                    val selected = entryKey in selectedKeys

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem()
                            .combinedClickable(
                                onClick = {
                                    if (selectionMode) {
                                        onSelect(
                                            if (selected) selectedKeys - entryKey
                                            else selectedKeys + entryKey
                                        )
                                    }
                                },
                                onLongClick = {
                                    if (!selectionMode) onSelect(setOf(entryKey))
                                }
                            )
                            .background(if (selected) Color(0xFF2A2A2A) else Color.Transparent)
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AnimatedVisibility(visible = selectionMode) {
                            Icon(
                                painter = painterResource(
                                    if (selected) R.drawable.select_check_box
                                    else R.drawable.check_box_outline_blank
                                ),
                                contentDescription = if (selected) {
                                    stringResource(R.string.content_desc_selected)
                                } else {
                                    stringResource(R.string.content_desc_not_selected)
                                },
                                modifier = Modifier.padding(start = 8.dp, end = 8.dp)
                            )
                        }

                        HistoryLine(entry, timeFormat, Modifier.weight(1f))


                        if (!selectionMode) {
                            Box {
                                IconButton(onClick = { menuExpandedFor = entryKey }) {
                                    Icon(
                                        painter = painterResource(R.drawable.more_vert),
                                        contentDescription = stringResource(R.string.content_desc_more_options)
                                    )
                                }
                                DropdownMenu(
                                    expanded = menuExpandedFor == entryKey,
                                    onDismissRequest = { menuExpandedFor = null }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.action_remove)) },
                                        leadingIcon = {
                                            Icon(
                                                painter = painterResource(R.drawable.bookmark_remove),
                                                contentDescription = null
                                            )
                                        },
                                        onClick = {
                                            menuExpandedFor = null
                                            removeBookmarks(listOf(entry))
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            TimedToastHost(
                controller = toast,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        start = padding.calculateStartPadding(layoutDirection),
                        end = padding.calculateEndPadding(layoutDirection),
                        bottom = padding.calculateBottomPadding()
                    )
                    .padding(16.dp)
            )
        }
    }
}
