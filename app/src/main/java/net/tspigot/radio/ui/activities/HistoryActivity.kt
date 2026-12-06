package net.tspigot.radio.ui.activities

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import net.tspigot.radio.ui.viewmodel.HistoryUiState
import net.tspigot.radio.ui.viewmodel.HistoryViewModel
import net.tspigot.radio.util.HistoryLine

class HistoryActivity : ComponentActivity() {
    private val viewModel: HistoryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            TSpigotRadioTheme {
                HistoryScreen(
                    state = state,
                    onToggleShowAll = viewModel::toggleShowAll,
                    onBookmark = viewModel::bookmark,
                    onBack = { finish() }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.startRefreshing()
    }

    override fun onStop() {
        viewModel.stopRefreshing()
        super.onStop()
    }
}

internal fun keyHistoryEntries(entries: List<NowPlaying>): List<Pair<String, NowPlaying>> {
    val seen = HashMap<String, Int>(entries.size)
    return entries.map { entry ->
        val baseKey = "${entry.id}-${entry.lastPlayEpoch}-${entry.title}-${entry.artist}"
        val occurrence = seen.getOrDefault(baseKey, 0)
        seen[baseKey] = occurrence + 1
        val uniqueKey = if (occurrence == 0) baseKey else "$baseKey#$occurrence"
        uniqueKey to entry
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    state: HistoryUiState,
    onToggleShowAll: () -> Unit,
    onBookmark: (NowPlaying) -> Boolean,
    onBack: () -> Unit
) {
    val entries = state.entries
    val showAll = state.showAll
    val visibleEntries = remember(entries, showAll) { state.visibleEntries }
    val keyedEntries = remember(visibleEntries) { keyHistoryEntries(visibleEntries) }

    val timeFormat = remember { DateTimeFormatter.ofPattern("HH:mm:ss", Locale.getDefault()) }

    val listState = rememberLazyListState()

    var menuExpandedFor by remember { mutableStateOf<String?>(null) }

    val context = LocalContext.current
    val toast = rememberTimedToastController()

    LaunchedEffect(entries) {
        val wasAtTop = listState.firstVisibleItemIndex == 0 &&
                listState.firstVisibleItemScrollOffset == 0
        if (wasAtTop && entries.isNotEmpty()) {
            withFrameNanos { }
            listState.animateScrollToItem(0)
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.title_history)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.arrow_back),
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onToggleShowAll) {
                        Icon(
                            painter = painterResource(
                                if (showAll)
                                    R.drawable.expand_content
                                else
                                    R.drawable.collapse_content
                            ),
                            contentDescription = if (showAll) {
                                stringResource(R.string.content_desc_show_main_tracks)
                            } else {
                                stringResource(R.string.content_desc_show_all_tracks)
                            }
                        )
                    }
                }
            )
        }
    ) { padding ->
        val layoutDirection = LocalLayoutDirection.current
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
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
                items(keyedEntries, key = { it.first }) { (entryKey, entry) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().animateItem(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SelectionContainer(modifier = Modifier.weight(1f)) {
                            HistoryLine(entry, timeFormat)
                        }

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
                                    text = { Text(stringResource(R.string.action_bookmark)) },
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(R.drawable.bookmark_add),
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        menuExpandedFor = null
                                        val added = onBookmark(entry)
                                        val msg = if (added) {
                                            context.applicationContext.getString(R.string.toast_song_bookmarked)
                                        } else {
                                            context.applicationContext.getString(R.string.toast_song_already_bookmarked)
                                        }
                                        toast.show(msg)
                                    }
                                )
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
