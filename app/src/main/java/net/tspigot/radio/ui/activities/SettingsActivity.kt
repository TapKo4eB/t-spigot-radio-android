package net.tspigot.radio.ui.activities

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.tspigot.radio.BuildConfig
import net.tspigot.radio.R
import net.tspigot.radio.ui.theme.TSpigotRadioTheme
import net.tspigot.radio.ui.viewmodel.SettingsUiState
import net.tspigot.radio.ui.viewmodel.SettingsViewModel

class SettingsActivity : ComponentActivity() {
    private val viewModel: SettingsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            TSpigotRadioTheme {
                SettingsScreen(
                    state = state,
                    onSetChatName = viewModel::setChatName,
                    onSetBookmarkOnLike = viewModel::setBookmarkOnLike,
                    onSetLargeBuffer = viewModel::setLargeBuffer,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(
    state: SettingsUiState,
    onSetChatName: (String) -> Unit,
    onSetBookmarkOnLike: (Boolean) -> Unit,
    onSetLargeBuffer: (Boolean) -> Unit,
    onBack: () -> Unit,
    versionName: String = BuildConfig.VERSION_NAME
) {
    val chatName = state.chatName
    var showDialog by rememberSaveable { mutableStateOf(false) }
    val bookmarkOnLike = state.bookmarkOnLike

    Scaffold(
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.title_settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.arrow_back),
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(padding),
            contentPadding = padding
        ) {
            item { SettingsGroupHeader(stringResource(R.string.settings_group_chat)) }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_set_chat_name)) },
                    supportingContent = { Text(chatName.ifBlank { stringResource(R.string.settings_not_set) }) },
                    trailingContent = {
                        IconButton(
                            enabled = chatName.isNotEmpty(),
                            onClick = {
                                onSetChatName("")
                            }
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.undo),
                                contentDescription = stringResource(R.string.content_desc_reset_chat_name)
                            )
                        }
                    },
                    modifier = Modifier.clickable { showDialog = true }
                )
            }

            item { SettingsGroupHeader(stringResource(R.string.settings_group_interface)) }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_bookmark_on_like)) },
                    trailingContent = {
                        Switch(
                            checked = bookmarkOnLike,
                            onCheckedChange = onSetBookmarkOnLike
                        )
                    }
                )
            }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_large_buffer_title)) },
                    supportingContent = { Text(stringResource(R.string.settings_large_buffer_subtitle)) },
                    trailingContent = {
                        Switch(
                            checked = state.largeBuffer,
                            onCheckedChange = onSetLargeBuffer
                        )
                    }
                )
            }

            item { SettingsGroupHeader(stringResource(R.string.settings_group_tts)) }
            item {
                val context = LocalContext.current
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_tts_title)) },
                    supportingContent = { Text(stringResource(R.string.settings_tts_subtitle)) },
                    modifier = Modifier.clickable {
                        try {
                            context.startActivity(Intent("com.android.settings.TTS_SETTINGS"))
                        } catch (_: Exception) {
                            context.startActivity(Intent(Settings.ACTION_SETTINGS))
                        }
                    }
                )
            }

            item {
                SettingsAboutBox(versionName = versionName)
            }
        }
    }

    if (showDialog) {
        var draft by rememberSaveable(showDialog) { mutableStateOf(chatName) }
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(stringResource(R.string.settings_set_chat_name)) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onSetChatName(draft)
                    showDialog = false
                }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

@Composable
private fun SettingsGroupHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)
    )
}

private const val GRIEFSOFT_URL = "https://griefsoft.org"
private const val GITHUB_URL = "https://github.com/TapKo4eB/t-spigot-radio-android"

@Composable
private fun SettingsAboutBox(versionName: String) {
    val footerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    val baseStyle = MaterialTheme.typography.bodyMedium
    val footerStyle = baseStyle.copy(
        fontSize = baseStyle.fontSize * 1.25,
        lineHeight = baseStyle.lineHeight * 1.35
    )
    val uriHandler = LocalUriHandler.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HorizontalDivider()
        Spacer(modifier = Modifier.height(20.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_about_app),
                style = footerStyle,
                color = footerColor,
                textAlign = TextAlign.Center
            )
            Text(
                text = buildAnnotatedString {
                    append(stringResource(R.string.settings_about_brought_by))
                    append(" ")
                    withLink(
                        LinkAnnotation.Url(
                            url = GRIEFSOFT_URL,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    fontWeight = FontWeight.Bold,
                                    textDecoration = TextDecoration.Underline
                                )
                            ),
                            linkInteractionListener = {
                                try {
                                    uriHandler.openUri(GRIEFSOFT_URL)
                                } catch (_: Exception) {
                                }
                            }
                        )
                    ) {
                        append(stringResource(R.string.settings_about_author))
                    }
                },
                style = footerStyle,
                color = footerColor,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.settings_about_version, versionName),
                style = footerStyle,
                color = footerColor,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            IconButton(
                onClick = {
                    try {
                        uriHandler.openUri(GITHUB_URL)
                    } catch (_: Exception) {
                    }
                }
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.github),
                    contentDescription = stringResource(R.string.content_desc_open_github),
                    tint = footerColor,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun SettingsScreenPreview() {
    TSpigotRadioTheme {
        SettingsScreen(
            state = SettingsUiState(chatName = "Listener", bookmarkOnLike = true, largeBuffer = false),
            onSetChatName = {},
            onSetBookmarkOnLike = {},
            onSetLargeBuffer = {},
            onBack = {},
            versionName = "0.0.15"
        )
    }
}
