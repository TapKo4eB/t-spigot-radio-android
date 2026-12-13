package net.tspigot.radio.ui.viewmodel

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.tspigot.radio.AppSettings
import net.tspigot.radio.BuildConfig
import net.tspigot.radio.R
import net.tspigot.radio.data.BookmarkStore
import net.tspigot.radio.data.NowPlaying
import net.tspigot.radio.data.RadioApi
import net.tspigot.radio.data.cover.SongCoverLog
import net.tspigot.radio.data.cover.SongCoverQuery
import net.tspigot.radio.data.cover.SongCoverRepository
import net.tspigot.radio.service.BufferProgress
import net.tspigot.radio.service.PlaybackService
import net.tspigot.radio.update.UpdateRepository
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private val NON_MUSIC_COVER_TYPES = setOf("COMMERCIAL", "BUMP")

data class PlayerUiState(
    val connected: Boolean = false,
    val userWantsPlaying: Boolean = false,
    val mainId: Int? = null,
    val mainLastPlayEpoch: Long? = null,
    val mainTitle: String = "t spigot radio",
    val mainArtist: String = "only real music",
    val otherTracks: List<Pair<String, String>> = emptyList(),
    val statusMessage: String? = null,
    val slogan: String = "",
    val backgroundImage: Bitmap? = null,
    val coverArt: Bitmap? = null,
    val isFavorited: Boolean = false,
    val isCustomRadio: Boolean = false,
    val isUpdateAvailable: Boolean = false
)

internal data class PlayerStatusStrings(
    val buffering: String,
    val noNetwork: String,
    val playbackError: (String) -> String
)

internal fun formatByteCount(bytes: Long): String {
    val safeBytes = bytes.coerceAtLeast(0L)
    return when {
        safeBytes < 1024L -> "$safeBytes B"
        safeBytes < 1024L * 1024L -> "${safeBytes / 1024L} KB"
        else -> String.format(Locale.US, "%.1f MB", safeBytes / (1024.0 * 1024.0))
    }
}

internal fun formatBufferingStatus(baseLabel: String, progress: BufferProgress?): String {
    if (progress == null || progress.targetBufferMs <= 0L) return baseLabel
    val clampedBufferedMs = progress.bufferedMs.coerceIn(0L, progress.targetBufferMs)
    return "$baseLabel [${formatByteCount(progress.bytesTransferred)} \u00B7 $clampedBufferedMs/${progress.targetBufferMs} ms]"
}

internal fun resolvePlayerStatusMessage(
    errorCodeName: String?,
    playWhenReady: Boolean,
    isPlaying: Boolean,
    hasNetwork: Boolean,
    strings: PlayerStatusStrings,
    bufferProgress: BufferProgress? = null
): String? {
    val wantsPlaying = errorCodeName == null && playWhenReady
    return when {
        errorCodeName != null -> if (hasNetwork) {
            strings.playbackError(errorCodeName)
        } else {
            strings.noNetwork
        }
        wantsPlaying && !isPlaying -> if (hasNetwork) {
            formatBufferingStatus(strings.buffering, bufferProgress)
        } else {
            strings.noNetwork
        }
        else -> null
    }
}

internal fun buildCoverQuery(
    title: String,
    artist: String,
    album: String?,
    trackType: String?,
    placeholderTitles: Set<String>,
    placeholderArtists: Set<String>
): SongCoverQuery? {
    if (trackType != null && trackType in NON_MUSIC_COVER_TYPES) return null
    val trimmedTitle = title.trim()
    if (trimmedTitle.isEmpty() || trimmedTitle in placeholderTitles) return null
    val trimmedArtist = artist.trim().takeUnless { it in placeholderArtists }.orEmpty()
    val trimmedAlbum = album?.trim()?.takeIf { it.isNotEmpty() }
    return SongCoverQuery(
        title = trimmedTitle,
        artist = trimmedArtist,
        album = trimmedAlbum
    )
}

internal fun computePlayerUiState(
    current: PlayerUiState,
    mainId: Int?,
    mainLastPlayEpoch: Long?,
    title: String,
    artist: String,
    otherTracks: List<Pair<String, String>>,
    playWhenReady: Boolean,
    hasError: Boolean,
    statusMessage: String?,
    isCustomRadio: Boolean = false
): PlayerUiState {
    val sameTrack = title == current.mainTitle && artist == current.mainArtist
    return current.copy(
        connected = true,
        userWantsPlaying = !hasError && playWhenReady,
        mainId = mainId,
        mainLastPlayEpoch = mainLastPlayEpoch,
        mainTitle = title,
        mainArtist = artist,
        otherTracks = otherTracks,
        statusMessage = statusMessage,
        coverArt = if (sameTrack) current.coverArt else null,
        isFavorited = !isCustomRadio && current.isFavorited && sameTrack,
        isCustomRadio = isCustomRadio
    )
}

class PlayerViewModel(application: Application) : AndroidViewModel(application) {
    private val _uiState = MutableStateFlow(
        AppSettings.isUsingCustomRadioUrl(application).let { customRadio ->
            PlayerUiState(
                mainTitle = application.getString(
                    if (customRadio) R.string.custom_radio_title else R.string.app_name
                ),
                mainArtist = application.getString(
                    if (customRadio) R.string.custom_radio_artist else R.string.default_artist
                ),
                isCustomRadio = customRadio
            )
        }
    )
    val uiState = _uiState.asStateFlow()

    private val coverRepository: SongCoverRepository = SongCoverRepository.default
    private var controller: MediaController? = null
    private var cleared = false
    private var changingPlayback = false
    private var pollingJob: Job? = null
    private var coverJob: Job? = null
    private var lastCoverQuery: SongCoverQuery? = null
    private var lastCoverHadNetwork: Boolean = true
    private var lastActiveCoverProviderIds: List<String> = emptyList()
    private var lastSloganMark: TimeMark? = null
    private var lastImageMark: TimeMark? = null
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (!cleared && !changingPlayback) updatePlayerState(player)
        }
    }
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (cleared) return@OnSharedPreferenceChangeListener
        when (key) {
            AppSettings.KEY_COVER_PROVIDER_PREFS -> {
                viewModelScope.launch {
                    syncCoverProviderPreferences(refreshCurrentCover = true)
                }
            }
            AppSettings.KEY_CUSTOM_URLS_ENABLED,
            AppSettings.KEY_CUSTOM_RADIO_URL -> {
                viewModelScope.launch {
                    val activeController = controller
                    if (activeController != null) {
                        updatePlayerState(activeController)
                    } else {
                        val app = getApplication<Application>()
                        val isCustomRadio = AppSettings.isUsingCustomRadioUrl(app)
                        _uiState.update {
                            if (isCustomRadio) {
                                it.copy(
                                    mainId = null,
                                    mainLastPlayEpoch = null,
                                    mainTitle = app.getString(R.string.custom_radio_title),
                                    mainArtist = app.getString(R.string.custom_radio_artist),
                                    otherTracks = emptyList(),
                                    coverArt = null,
                                    isFavorited = false,
                                    isCustomRadio = true,
                                )
                            } else {
                                it.copy(isCustomRadio = false)
                            }
                        }
                    }
                }
            }
        }
    }
    private val controllerFuture = MediaController.Builder(
        application,
        SessionToken(application, ComponentName(application, PlaybackService::class.java))
    ).buildAsync()

    init {
        syncCoverProviderPreferences(refreshCurrentCover = false)
        application
            .getSharedPreferences(AppSettings.PREFS, Context.MODE_PRIVATE)
            .registerOnSharedPreferenceChangeListener(prefsListener)
        controllerFuture.addListener({
            if (!cleared) {
                try {
                    val connectedController = controllerFuture.get()
                    controller = connectedController
                    connectedController.addListener(listener)
                    updatePlayerState(connectedController)
                } catch (_: Exception) {
                    _uiState.update {
                        it.copy(statusMessage = application.getString(R.string.status_playback_service_error))
                    }
                }
            }
        }, ContextCompat.getMainExecutor(application))
        viewModelScope.launch {
            PlaybackService.bufferProgress.collect { progress ->
                if (!cleared) {
                    controller?.let { activeController ->
                        updateBufferingStatus(activeController, progress)
                    }
                }
            }
        }
        if (BuildConfig.ENABLE_SELF_UPDATE) {
            viewModelScope.launch {
                UpdateRepository.state.collect { updateState ->
                    if (!cleared) {
                        _uiState.update { it.copy(isUpdateAvailable = updateState.isUpdateAvailable) }
                    }
                }
            }
        }
    }

    fun startRefreshing() {
        syncCoverProviderPreferences(refreshCurrentCover = true)
        if (BuildConfig.ENABLE_SELF_UPDATE) {
            UpdateRepository.checkForUpdates(getApplication(), manual = false)
        }
        if (pollingJob?.isActive == true) return
        pollingJob = viewModelScope.launch {
            launch { BookmarkStore.loadBookmarks(getApplication()) }
            launch {
                lastSloganMark?.let { mark ->
                    val remaining = 90.seconds - mark.elapsedNow()
                    if (remaining > Duration.ZERO) delay(remaining)
                }
                while (isActive) {
                    val slogan = RadioApi.slogan()
                    lastSloganMark = TimeSource.Monotonic.markNow()
                    _uiState.update { it.copy(slogan = slogan) }
                    delay(90.seconds)
                }
            }
            launch {
                lastImageMark?.let { mark ->
                    val remaining = 120.seconds - mark.elapsedNow()
                    if (remaining > Duration.ZERO) delay(remaining)
                }
                while (isActive) {
                    RadioApi.backgroundImage()?.let { bitmap ->
                        _uiState.update { it.copy(backgroundImage = bitmap) }
                    }
                    lastImageMark = TimeSource.Monotonic.markNow()
                    delay(120.seconds)
                }
            }
        }
    }

    fun stopRefreshing() {
        pollingJob?.cancel()
        pollingJob = null
    }

    fun togglePlayback() {
        val player = controller ?: return
        val wantsPlaying = !_uiState.value.userWantsPlaying
        changingPlayback = true
        try {
            // Preserve the live-stream reset: Play must never resume an old buffer.
            player.playWhenReady = false
            player.stop()
            player.seekToDefaultPosition()
            if (wantsPlaying) {
                player.prepare()
                player.play()
            }
        } finally {
            changingPlayback = false
            updatePlayerState(player)
        }
    }

    /** Returns whether a new bookmark was added, so the UI can animate it. */
    fun likeCurrentTrack(sendLike: () -> Boolean): Boolean {
        val current = _uiState.value
        val app = getApplication<Application>()
        if (current.isCustomRadio || AppSettings.isUsingCustomRadioUrl(app)) return false
        if (current.isFavorited || !sendLike()) return false
        val added = AppSettings.getBookmarkOnLike(app) &&
            BookmarkStore.addBookmark(
                app,
                NowPlaying(
                    id = current.mainId,
                    title = current.mainTitle,
                    artist = current.mainArtist,
                    lastPlayEpoch = current.mainLastPlayEpoch ?: (System.currentTimeMillis() / 1000)
                )
            )
        _uiState.update { it.copy(isFavorited = true) }
        return added
    }

    private fun updatePlayerState(player: Player) {
        val app = getApplication<Application>()
        val isCustomRadio = AppSettings.isUsingCustomRadioUrl(app)
        val metadata = player.mediaMetadata
        val title = if (isCustomRadio) {
            app.getString(R.string.custom_radio_title)
        } else {
            metadata.title?.toString() ?: app.getString(R.string.app_name)
        }
        val artist = if (isCustomRadio) {
            app.getString(R.string.custom_radio_artist)
        } else {
            metadata.artist?.toString() ?: app.getString(R.string.default_artist)
        }
        val album = if (isCustomRadio) null else metadata.albumTitle?.toString()
        val extras = if (isCustomRadio) null else metadata.extras
        val mainId = extras?.takeIf { it.containsKey(PlaybackService.EXTRA_MAIN_ID) }
            ?.getInt(PlaybackService.EXTRA_MAIN_ID)
        val mainLastPlayEpoch = extras
            ?.takeIf { it.containsKey(PlaybackService.EXTRA_MAIN_LAST_PLAY_EPOCH) }
            ?.getLong(PlaybackService.EXTRA_MAIN_LAST_PLAY_EPOCH)
        val mainType = extras?.getString(PlaybackService.EXTRA_MAIN_TYPE)
        val otherTitles = extras?.getStringArrayList(PlaybackService.EXTRA_OTHER_TITLES).orEmpty()
        val otherArtists = extras?.getStringArrayList(PlaybackService.EXTRA_OTHER_ARTISTS).orEmpty()
        val otherTracks = otherTitles.indices.map { index ->
            otherTitles[index] to otherArtists.getOrElse(index) { "" }
        }

        val error = player.playerError
        val hasNetwork = hasInternetConnection()
        val status = resolvePlayerStatusMessage(
            errorCodeName = error?.errorCodeName,
            playWhenReady = player.playWhenReady,
            isPlaying = player.isPlaying,
            hasNetwork = hasNetwork,
            strings = buildStatusStrings(app),
            bufferProgress = PlaybackService.bufferProgress.value
        )

        _uiState.update {
            computePlayerUiState(
                current = it,
                mainId = mainId,
                mainLastPlayEpoch = mainLastPlayEpoch,
                title = title,
                artist = artist,
                otherTracks = otherTracks,
                playWhenReady = player.playWhenReady,
                hasError = error != null,
                statusMessage = status,
                isCustomRadio = isCustomRadio
            )
        }

        requestCoverArtIfNeeded(
            title = title,
            artist = artist,
            album = album,
            trackType = mainType,
            hasNetwork = hasNetwork
        )
    }

    private fun updateBufferingStatus(player: Player, progress: BufferProgress?) {
        val app = getApplication<Application>()
        val error = player.playerError
        val wantsPlaying = error == null && player.playWhenReady
        val hasNetwork = if (error != null || (wantsPlaying && !player.isPlaying)) {
            hasInternetConnection()
        } else {
            true
        }
        val status = resolvePlayerStatusMessage(
            errorCodeName = error?.errorCodeName,
            playWhenReady = player.playWhenReady,
            isPlaying = player.isPlaying,
            hasNetwork = hasNetwork,
            strings = buildStatusStrings(app),
            bufferProgress = progress
        )
        _uiState.update { current ->
            if (current.statusMessage == status) current else current.copy(statusMessage = status)
        }
    }

    private fun buildStatusStrings(app: Application) = PlayerStatusStrings(
        buffering = app.getString(R.string.status_buffering),
        noNetwork = app.getString(R.string.status_no_network),
        playbackError = { code -> app.getString(R.string.status_playback_error, code) }
    )

    private fun requestCoverArtIfNeeded(
        title: String,
        artist: String,
        album: String?,
        trackType: String?,
        hasNetwork: Boolean
    ) {
        val app = getApplication<Application>()
        val query = if (AppSettings.isUsingCustomRadioUrl(app)) {
            null
        } else {
            buildCoverQuery(
                title = title,
                artist = artist,
                album = album,
                trackType = trackType,
                placeholderTitles = setOf(
                    app.getString(R.string.app_name),
                    app.getString(R.string.unknown_track),
                    app.getString(R.string.custom_radio_title),
                    "t spigot radio",
                    "Unknown track"
                ),
                placeholderArtists = setOf(
                    app.getString(R.string.default_artist),
                    app.getString(R.string.unknown_artist),
                    app.getString(R.string.custom_radio_artist),
                    "only real music",
                    "Unknown artist"
                )
            )
        }

        if (query == null) {
            if (lastCoverQuery != null) {
                SongCoverLog.d(
                    "[viewModel] Clearing cover: skipping lookup for " +
                        "title=\"$title\" type=${trackType ?: "none"}"
                )
            }
            coverJob?.cancel()
            coverJob = null
            lastCoverQuery = null
            _uiState.update { if (it.coverArt != null) it.copy(coverArt = null) else it }
            return
        }

        val retryAfterReconnect = query == lastCoverQuery &&
            !lastCoverHadNetwork &&
            hasNetwork &&
            _uiState.value.coverArt == null &&
            coverJob?.isActive != true

        if (query == lastCoverQuery && !retryAfterReconnect) return

        launchCoverLookup(
            query = query,
            hasNetwork = hasNetwork,
            reason = if (retryAfterReconnect) "Retrying" else "Requesting"
        )
    }

    private fun syncCoverProviderPreferences(refreshCurrentCover: Boolean) {
        val prefs = AppSettings.getCoverProviderPreferences(getApplication())
        val activeIds = prefs.filter { it.enabled }.map { it.id }
        val changed = activeIds != lastActiveCoverProviderIds
        lastActiveCoverProviderIds = activeIds
        coverRepository.applyPreferences(prefs)

        if (!changed || !refreshCurrentCover) return

        val query = lastCoverQuery ?: return
        _uiState.update { if (it.coverArt != null) it.copy(coverArt = null) else it }
        if (activeIds.isEmpty()) {
            SongCoverLog.d("[viewModel] Clearing cover: all cover providers disabled")
            coverJob?.cancel()
            coverJob = null
            return
        }

        launchCoverLookup(
            query = query,
            hasNetwork = hasInternetConnection(),
            reason = "Refreshing after provider settings change"
        )
    }

    private fun launchCoverLookup(
        query: SongCoverQuery,
        hasNetwork: Boolean,
        reason: String,
    ) {
        SongCoverLog.d(
            "[viewModel] $reason cover for " +
                "title=\"${query.title}\" artist=\"${query.artist}\" " +
                "album=\"${query.album.orEmpty()}\" hasNetwork=$hasNetwork"
        )
        lastCoverQuery = query
        lastCoverHadNetwork = hasNetwork
        coverJob?.cancel()
        coverJob = viewModelScope.launch {
            val cover = coverRepository.getCover(query)
            if (lastCoverQuery == query) {
                SongCoverLog.d(
                    "[viewModel] Cover lookup finished for title=\"${query.title}\": " +
                        if (cover != null) "${cover.width}x${cover.height}" else "none"
                )
                _uiState.update { it.copy(coverArt = cover) }
            }
        }
    }

    private fun hasInternetConnection(): Boolean {
        val cm = getApplication<Application>()
            .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork
        return network != null && cm.getNetworkCapabilities(network)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    override fun onCleared() {
        cleared = true
        getApplication<Application>()
            .getSharedPreferences(AppSettings.PREFS, Context.MODE_PRIVATE)
            .unregisterOnSharedPreferenceChangeListener(prefsListener)
        stopRefreshing()
        coverJob?.cancel()
        coverJob = null
        controller?.removeListener(listener)
        controller = null
        MediaController.releaseFuture(controllerFuture)
        super.onCleared()
    }
}
