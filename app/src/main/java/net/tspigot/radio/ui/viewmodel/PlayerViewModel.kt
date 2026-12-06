package net.tspigot.radio.ui.viewmodel

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.tspigot.radio.AppSettings
import net.tspigot.radio.R
import net.tspigot.radio.data.BookmarkStore
import net.tspigot.radio.data.NowPlaying
import net.tspigot.radio.data.RadioApi
import net.tspigot.radio.service.PlaybackService
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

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
    val isFavorited: Boolean = false
)

internal data class PlayerStatusStrings(
    val buffering: String,
    val noNetwork: String,
    val playbackError: (String) -> String
)

internal fun resolvePlayerStatusMessage(
    errorCodeName: String?,
    playWhenReady: Boolean,
    isPlaying: Boolean,
    hasNetwork: Boolean,
    strings: PlayerStatusStrings
): String? {
    val wantsPlaying = errorCodeName == null && playWhenReady
    return when {
        errorCodeName != null -> if (hasNetwork) {
            strings.playbackError(errorCodeName)
        } else {
            strings.noNetwork
        }
        wantsPlaying && !isPlaying -> if (hasNetwork) {
            strings.buffering
        } else {
            strings.noNetwork
        }
        else -> null
    }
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
    statusMessage: String?
): PlayerUiState = current.copy(
    connected = true,
    userWantsPlaying = !hasError && playWhenReady,
    mainId = mainId,
    mainLastPlayEpoch = mainLastPlayEpoch,
    mainTitle = title,
    mainArtist = artist,
    otherTracks = otherTracks,
    statusMessage = statusMessage,
    isFavorited = current.isFavorited && title == current.mainTitle && artist == current.mainArtist
)

class PlayerViewModel(application: Application) : AndroidViewModel(application) {
    private val _uiState = MutableStateFlow(
        PlayerUiState(
            mainTitle = application.getString(R.string.app_name),
            mainArtist = application.getString(R.string.default_artist)
        )
    )
    val uiState = _uiState.asStateFlow()

    private var controller: MediaController? = null
    private var cleared = false
    private var changingPlayback = false
    private var pollingJob: Job? = null
    private var lastSloganMark: TimeMark? = null
    private var lastImageMark: TimeMark? = null
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (!cleared && !changingPlayback) updatePlayerState(player)
        }
    }
    private val controllerFuture = MediaController.Builder(
        application,
        SessionToken(application, ComponentName(application, PlaybackService::class.java))
    ).buildAsync()

    init {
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
    }

    fun startRefreshing() {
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
        if (current.isFavorited || !sendLike()) return false
        val app = getApplication<Application>()
        val added = AppSettings.getBookmarkOnLike(app) && BookmarkStore.addBookmark(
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
        val metadata = player.mediaMetadata
        val title = metadata.title?.toString() ?: app.getString(R.string.app_name)
        val artist = metadata.artist?.toString() ?: app.getString(R.string.default_artist)
        val extras = metadata.extras
        val mainId = extras?.takeIf { it.containsKey(PlaybackService.EXTRA_MAIN_ID) }
            ?.getInt(PlaybackService.EXTRA_MAIN_ID)
        val mainLastPlayEpoch = extras
            ?.takeIf { it.containsKey(PlaybackService.EXTRA_MAIN_LAST_PLAY_EPOCH) }
            ?.getLong(PlaybackService.EXTRA_MAIN_LAST_PLAY_EPOCH)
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
            strings = PlayerStatusStrings(
                buffering = app.getString(R.string.status_buffering),
                noNetwork = app.getString(R.string.status_no_network),
                playbackError = { code -> app.getString(R.string.status_playback_error, code) }
            )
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
                statusMessage = status
            )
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
        stopRefreshing()
        controller?.removeListener(listener)
        controller = null
        MediaController.releaseFuture(controllerFuture)
        super.onCleared()
    }
}
