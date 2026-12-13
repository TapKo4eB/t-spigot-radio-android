package net.tspigot.radio.ui.activities

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.tspigot.radio.AppSettings
import net.tspigot.radio.BuildConfig
import net.tspigot.radio.R
import net.tspigot.radio.data.cover.SongCoverRepository
import net.tspigot.radio.data.cover.moveItemByDelta
import net.tspigot.radio.data.cover.reorderByDefaultIds
import net.tspigot.radio.ui.theme.TSpigotRadioTheme
import net.tspigot.radio.ui.theme.UpdateGreen
import net.tspigot.radio.ui.viewmodel.CoverProviderOption
import net.tspigot.radio.ui.viewmodel.SettingsUiState
import net.tspigot.radio.ui.viewmodel.SettingsViewModel
import net.tspigot.radio.update.ReleaseInfo
import net.tspigot.radio.update.UpdateCheckStatus
import net.tspigot.radio.update.UpdateDownloadStatus
import net.tspigot.radio.update.UpdateNotifier
import net.tspigot.radio.update.UpdateState

class SettingsActivity : ComponentActivity() {
    private val viewModel: SettingsViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        viewModel.downloadOrInstallUpdate(this)
    }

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
                    onSetCoverProviders = viewModel::setCoverProviders,
                    onSetCustomUrlsEnabled = viewModel::setCustomUrlsEnabled,
                    onSetCustomRadioUrl = viewModel::setCustomRadioUrl,
                    onSetCustomChatUrl = viewModel::setCustomChatUrl,
                    onCheckForUpdates = viewModel::checkForUpdates,
                    onDownloadOrInstallUpdate = { handleUpdateDownloadClick(state.updateState) },
                    onBack = { finish() }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.refresh()
    }

    private fun handleUpdateDownloadClick(updateState: UpdateState) {
        if (!BuildConfig.ENABLE_SELF_UPDATE) return
        val ready = updateState.downloadStatus is UpdateDownloadStatus.ReadyToInstall
        if (!ready &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !UpdateNotifier.hasNotificationPermission(this)
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        viewModel.downloadOrInstallUpdate(this)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(
    state: SettingsUiState,
    onSetChatName: (String) -> Unit,
    onSetBookmarkOnLike: (Boolean) -> Unit,
    onSetLargeBuffer: (Boolean) -> Unit,
    onSetCoverProviders: (List<CoverProviderOption>) -> Unit,
    onSetCustomUrlsEnabled: (Boolean) -> Unit,
    onSetCustomRadioUrl: (String) -> Unit,
    onSetCustomChatUrl: (String) -> Unit,
    onCheckForUpdates: () -> Unit,
    onDownloadOrInstallUpdate: () -> Unit,
    onBack: () -> Unit,
    versionName: String = BuildConfig.VERSION_NAME,
    enableSelfUpdate: Boolean = BuildConfig.ENABLE_SELF_UPDATE,
) {
    val chatName = state.chatName
    var showDialog by rememberSaveable { mutableStateOf(false) }
    var showCoverProvidersDialog by rememberSaveable { mutableStateOf(false) }
    var showCustomRadioUrlDialog by rememberSaveable { mutableStateOf(false) }
    var showCustomChatUrlDialog by rememberSaveable { mutableStateOf(false) }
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
            item {
                val activeSummary = state.coverProviders
                    .filter { it.enabled }
                    .joinToString(separator = " → ") { it.displayName }
                    .ifEmpty { stringResource(R.string.settings_cover_providers_disabled) }
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_cover_providers_title)) },
                    supportingContent = { Text(activeSummary) },
                    modifier = Modifier.clickable { showCoverProvidersDialog = true }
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

            if (enableSelfUpdate) {
                item { SettingsGroupHeader(stringResource(R.string.settings_group_updates)) }
                item {
                    UpdateSettingsItem(
                        updateState = state.updateState,
                        onCheckForUpdates = onCheckForUpdates,
                        onDownloadOrInstallUpdate = onDownloadOrInstallUpdate
                    )
                }
            }

            item { SettingsGroupHeader(stringResource(R.string.settings_group_customize)) }
            item {
                val customUrlsSubtextHtml = stringResource(R.string.settings_custom_urls_subtitle)
                val customUrlsSubtext = remember(customUrlsSubtextHtml) {
                    AnnotatedString.fromHtml(customUrlsSubtextHtml)
                }
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_custom_urls_title)) },
                    supportingContent = if (state.customUrlsEnabled) {
                        { Text(customUrlsSubtext) }
                    } else {
                        null
                    },
                    trailingContent = {
                        Switch(
                            checked = state.customUrlsEnabled,
                            onCheckedChange = onSetCustomUrlsEnabled
                        )
                    }
                )
            }
            item {
                AnimatedVisibility(visible = state.customUrlsEnabled) {
                    Column {
                        ListItem(
                            headlineContent = {
                                Text(stringResource(R.string.settings_custom_radio_url_title))
                            },
                            supportingContent = {
                                Text(
                                    state.customRadioUrl.ifBlank {
                                        stringResource(R.string.settings_not_set)
                                    }
                                )
                            },
                            trailingContent = {
                                IconButton(
                                    enabled = state.customRadioUrl.isNotEmpty(),
                                    onClick = { onSetCustomRadioUrl("") }
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.undo),
                                        contentDescription = stringResource(
                                            R.string.content_desc_reset_custom_radio_url
                                        )
                                    )
                                }
                            },
                            modifier = Modifier.clickable { showCustomRadioUrlDialog = true }
                        )
                        ListItem(
                            headlineContent = {
                                Text(stringResource(R.string.settings_custom_chat_url_title))
                            },
                            supportingContent = {
                                Column {
                                    Text(
                                        state.customChatUrl.ifBlank {
                                            stringResource(R.string.settings_not_set)
                                        }
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_custom_chat_url_note),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            trailingContent = {
                                IconButton(
                                    enabled = state.customChatUrl.isNotEmpty(),
                                    onClick = { onSetCustomChatUrl("") }
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.undo),
                                        contentDescription = stringResource(
                                            R.string.content_desc_reset_custom_chat_url
                                        )
                                    )
                                }
                            },
                            modifier = Modifier.clickable { showCustomChatUrlDialog = true }
                        )
                    }
                }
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

    if (showCoverProvidersDialog) {
        CoverProvidersDialog(
            providers = state.coverProviders,
            onDismiss = { showCoverProvidersDialog = false },
            onSave = { updated ->
                onSetCoverProviders(updated)
                showCoverProvidersDialog = false
            }
        )
    }

    if (showCustomRadioUrlDialog) {
        CustomUrlDialog(
            title = stringResource(R.string.settings_custom_radio_url_title),
            initialValue = state.customRadioUrl,
            placeholder = stringResource(R.string.settings_custom_radio_url_placeholder),
            note = null,
            errorMessage = stringResource(R.string.settings_custom_radio_url_error),
            isValid = AppSettings::isValidRadioUrl,
            onDismiss = { showCustomRadioUrlDialog = false },
            onSave = { updated ->
                onSetCustomRadioUrl(updated)
                showCustomRadioUrlDialog = false
            }
        )
    }

    if (showCustomChatUrlDialog) {
        CustomUrlDialog(
            title = stringResource(R.string.settings_custom_chat_url_title),
            initialValue = state.customChatUrl,
            placeholder = stringResource(R.string.settings_custom_chat_url_placeholder),
            note = stringResource(R.string.settings_custom_chat_url_note),
            errorMessage = stringResource(R.string.settings_custom_chat_url_error),
            isValid = AppSettings::isValidChatUrl,
            onDismiss = { showCustomChatUrlDialog = false },
            onSave = { updated ->
                onSetCustomChatUrl(updated)
                showCustomChatUrlDialog = false
            }
        )
    }
}

@Composable
private fun CustomUrlDialog(
    title: String,
    initialValue: String,
    placeholder: String,
    note: String?,
    errorMessage: String,
    isValid: (String) -> Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var draft by rememberSaveable(initialValue) { mutableStateOf(initialValue) }
    val valid = isValid(draft)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    isError = !valid,
                    placeholder = { Text(placeholder) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    supportingText = if (!valid) {
                        { Text(errorMessage) }
                    } else if (note != null) {
                        { Text(note) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { onSave(draft.trim()) }
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun CoverProvidersDialog(
    providers: List<CoverProviderOption>,
    onDismiss: () -> Unit,
    onSave: (List<CoverProviderOption>) -> Unit,
) {
    val defaultOrderIds = remember { SongCoverRepository.defaultProviders.map { it.id } }
    var draft by remember(providers) { mutableStateOf(providers) }
    val isDefaultOrder = draft.map { it.id } == defaultOrderIds

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_cover_providers_title)) },
        text = {
            CoverProvidersEditorContent(
                providers = draft,
                onMove = { index, delta -> draft = moveItemByDelta(draft, index, delta) },
                onToggle = { id, checked ->
                    draft = draft.map { item ->
                        if (item.id == id) item.copy(enabled = checked) else item
                    }
                }
            )
        },
        confirmButton = {
            CoverProvidersDialogActions(
                isDefaultOrder = isDefaultOrder,
                onResetOrder = {
                    draft = reorderByDefaultIds(draft, defaultOrderIds) { it.id }
                },
                onDismiss = onDismiss,
                onSave = { onSave(draft) }
            )
        }
    )
}

@Composable
private fun CoverProvidersDialogActions(
    isDefaultOrder: Boolean,
    onResetOrder: () -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(
            enabled = !isDefaultOrder,
            onClick = onResetOrder
        ) {
            Text(stringResource(R.string.action_reset_order))
        }
        Spacer(modifier = Modifier.weight(1f))
        TextButton(onClick = onDismiss) {
            Text(stringResource(R.string.action_cancel))
        }
        Spacer(modifier = Modifier.width(8.dp))
        TextButton(onClick = onSave) {
            Text(stringResource(R.string.action_save))
        }
    }
}

@Composable
private fun CoverProvidersEditorContent(
    providers: List<CoverProviderOption>,
    onMove: (index: Int, delta: Int) -> Unit,
    onToggle: (id: String, enabled: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = stringResource(R.string.settings_cover_providers_dialog_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        providers.forEachIndexed { index, provider ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    enabled = index > 0,
                    onClick = { onMove(index, -1) },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.arrow_up),
                        contentDescription = stringResource(
                            R.string.content_desc_move_provider_up,
                            provider.displayName
                        ),
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    enabled = index < providers.lastIndex,
                    onClick = { onMove(index, 1) },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.arrow_down),
                        contentDescription = stringResource(
                            R.string.content_desc_move_provider_down,
                            provider.displayName
                        ),
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = provider.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (provider.enabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                )
                Switch(
                    checked = provider.enabled,
                    onCheckedChange = { checked -> onToggle(provider.id, checked) }
                )
            }
        }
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
private const val GITHUB_URL = "https://github.com/lfwb/t-spigot-radio-android"
private val AboutBackgroundTint = ComposeColor(0xFF363C47)
private val AboutForeground = ComposeColor(0xFF87868F)

@Composable
private fun SettingsAboutBox(versionName: String) {
    val footerColor = AboutForeground
    val baseStyle = MaterialTheme.typography.bodyMedium
    val footerStyle = baseStyle.copy(
        fontSize = baseStyle.fontSize * 1.25,
        lineHeight = baseStyle.lineHeight * 1.35
    )
    val uriHandler = LocalUriHandler.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HorizontalDivider()
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.about_background),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(AboutBackgroundTint),
                modifier = Modifier.matchParentSize()
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = 20.dp, end = 16.dp, bottom = 24.dp),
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
}

@Composable
private fun UpdateSettingsItem(
    updateState: UpdateState,
    onCheckForUpdates: () -> Unit,
    onDownloadOrInstallUpdate: () -> Unit,
) {
    val release = updateState.availableRelease
    if (release != null) {
        val downloadStatus = updateState.downloadStatus
        val isDownloading = downloadStatus is UpdateDownloadStatus.Downloading
        val subtitle = when (downloadStatus) {
            is UpdateDownloadStatus.Downloading -> {
                val percent = downloadStatus.progressPercent
                if (percent != null) {
                    stringResource(R.string.settings_update_downloading_percent, percent)
                } else {
                    stringResource(R.string.settings_update_downloading)
                }
            }
            is UpdateDownloadStatus.ReadyToInstall ->
                stringResource(R.string.settings_update_ready_to_install, release.version)
            is UpdateDownloadStatus.Failed ->
                stringResource(R.string.settings_update_download_failed)
            UpdateDownloadStatus.Idle -> {
                if (release.formattedDate.isNotBlank()) {
                    stringResource(
                        R.string.settings_update_available_subtitle,
                        release.version,
                        release.formattedDate
                    )
                } else {
                    stringResource(R.string.settings_update_available_subtitle_no_date, release.version)
                }
            }
        }

        ListItem(
            headlineContent = { Text(stringResource(R.string.settings_update_available)) },
            supportingContent = { Text(subtitle) },
            trailingContent = {
                if (isDownloading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        painter = painterResource(id = R.drawable.arrow_circle_down),
                        contentDescription = stringResource(R.string.content_desc_update_available),
                        tint = UpdateGreen
                    )
                }
            },
            modifier = Modifier.clickable(enabled = !isDownloading) {
                onDownloadOrInstallUpdate()
            }
        )
    } else {
        val isChecking = updateState.checkStatus is UpdateCheckStatus.Checking
        val subtitle: String? = when (updateState.checkStatus) {
            UpdateCheckStatus.Checking -> stringResource(R.string.settings_checking_for_updates)
            UpdateCheckStatus.UpToDate -> stringResource(R.string.settings_up_to_date)
            UpdateCheckStatus.Error -> stringResource(R.string.settings_update_check_failed)
            UpdateCheckStatus.Idle, is UpdateCheckStatus.Available -> null
        }

        ListItem(
            headlineContent = { Text(stringResource(R.string.settings_check_for_updates)) },
            supportingContent = subtitle?.let { text -> { Text(text) } },
            trailingContent = if (isChecking) {
                {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                }
            } else {
                null
            },
            modifier = Modifier.clickable(enabled = !isChecking) {
                onCheckForUpdates()
            }
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun SettingsScreenPreview() {
    TSpigotRadioTheme {
        SettingsScreen(
            state = SettingsUiState(
                chatName = "Listener",
                bookmarkOnLike = true,
                largeBuffer = false,
                coverProviders = listOf(
                    CoverProviderOption("itunes", "iTunes", enabled = true),
                    CoverProviderOption("musicbrainz", "MusicBrainz", enabled = true),
                    CoverProviderOption("deezer", "Deezer", enabled = true)
                )
            ),
            onSetChatName = {},
            onSetBookmarkOnLike = {},
            onSetLargeBuffer = {},
            onSetCoverProviders = {},
            onSetCustomUrlsEnabled = {},
            onSetCustomRadioUrl = {},
            onSetCustomChatUrl = {},
            onCheckForUpdates = {},
            onDownloadOrInstallUpdate = {},
            onBack = {},
            versionName = "0.0.15"
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun SettingsScreenCustomUrlsPreview() {
    TSpigotRadioTheme {
        SettingsScreen(
            state = SettingsUiState(
                chatName = "Listener",
                bookmarkOnLike = true,
                largeBuffer = false,
                coverProviders = listOf(
                    CoverProviderOption("itunes", "iTunes", enabled = true),
                    CoverProviderOption("musicbrainz", "MusicBrainz", enabled = true),
                    CoverProviderOption("deezer", "Deezer", enabled = true)
                ),
                customUrlsEnabled = true,
                customRadioUrl = "https://example.com/stream.mp3",
                customChatUrl = ""
            ),
            onSetChatName = {},
            onSetBookmarkOnLike = {},
            onSetLargeBuffer = {},
            onSetCoverProviders = {},
            onSetCustomUrlsEnabled = {},
            onSetCustomRadioUrl = {},
            onSetCustomChatUrl = {},
            onCheckForUpdates = {},
            onDownloadOrInstallUpdate = {},
            onBack = {},
            versionName = "0.0.15"
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun SettingsScreenUpdateAvailablePreview() {
    TSpigotRadioTheme {
        SettingsScreen(
            state = SettingsUiState(
                chatName = "Listener",
                bookmarkOnLike = true,
                largeBuffer = false,
                coverProviders = listOf(
                    CoverProviderOption("itunes", "iTunes", enabled = true),
                    CoverProviderOption("musicbrainz", "MusicBrainz", enabled = true),
                    CoverProviderOption("deezer", "Deezer", enabled = true)
                ),
                updateState = UpdateState(
                    checkStatus = UpdateCheckStatus.Available(
                        ReleaseInfo(
                            version = "0.0.16",
                            tagName = "v0.0.16",
                            publishedAtIso = "2026-12-13T15:00:00Z",
                            formattedDate = "Dec 13, 2026",
                            apkUrl = "https://github.com/TapKo4eB/t-spigot-radio-android/releases/download/v0.0.16/tspigotradio-v0.0.16.apk",
                            apkFileName = "tspigotradio-v0.0.16.apk",
                            apkSizeBytes = 5_242_880L
                        )
                    )
                )
            ),
            onSetChatName = {},
            onSetBookmarkOnLike = {},
            onSetLargeBuffer = {},
            onSetCoverProviders = {},
            onSetCustomUrlsEnabled = {},
            onSetCustomRadioUrl = {},
            onSetCustomChatUrl = {},
            onCheckForUpdates = {},
            onDownloadOrInstallUpdate = {},
            onBack = {},
            versionName = "0.0.15",
            enableSelfUpdate = true
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun CoverProvidersDialogPreview() {
    TSpigotRadioTheme {
        Surface {
            Column(modifier = Modifier.padding(24.dp)) {
                Text(
                    text = stringResource(R.string.settings_cover_providers_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(bottom = 16.dp)
                )
                CoverProvidersEditorContent(
                    providers = listOf(
                        CoverProviderOption("deezer", "Deezer", enabled = true),
                        CoverProviderOption("itunes", "iTunes", enabled = true),
                        CoverProviderOption("musicbrainz", "MusicBrainz", enabled = false)
                    ),
                    onMove = { _, _ -> },
                    onToggle = { _, _ -> }
                )
                Spacer(modifier = Modifier.height(24.dp))
                CoverProvidersDialogActions(
                    isDefaultOrder = false,
                    onResetOrder = {},
                    onDismiss = {},
                    onSave = {}
                )
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 412)
@Composable
private fun SettingsAboutBoxPreview() {
    TSpigotRadioTheme {
        Surface {
            SettingsAboutBox(versionName = "0.0.15")
        }
    }
}
