package net.tspigot.radio.service

import android.app.PendingIntent
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.tspigot.radio.AppSettings
import net.tspigot.radio.R
import net.tspigot.radio.AppConfig
import net.tspigot.radio.data.ChatRepository
import net.tspigot.radio.data.NowPlaying
import net.tspigot.radio.data.NowPlayingResponse
import net.tspigot.radio.data.RadioApi
import net.tspigot.radio.ui.activities.MainActivity
import net.tspigot.radio.widget.RadioWidget
import kotlin.time.Duration.Companion.seconds

class PlaybackService : MediaSessionService() {

    private var player: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private var trackJob: Job? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var prefsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private lateinit var audioAttributes: AudioAttributes
    private lateinit var mediaSourceFactory: DefaultMediaSourceFactory
    private lateinit var initialItem: MediaItem
    private lateinit var widgetSync: Player.Listener
    private var activeRadioUrl: String = AppSettings.DEFAULT_RADIO_URL
    private var activeIsCustomRadio: Boolean = false
    private val bufferTracker = BufferProgressTracker { progress ->
        _bufferProgress.value = progress
    }

    companion object {
        const val EXTRA_OTHER_TITLES = "net.tspigot.radio.extra.OTHER_TITLES"
        const val EXTRA_OTHER_ARTISTS = "net.tspigot.radio.extra.OTHER_ARTISTS"
        const val EXTRA_MAIN_ID = "net.tspigot.radio.extra.MAIN_ID"
        const val EXTRA_MAIN_LAST_PLAY_EPOCH = "net.tspigot.radio.extra.MAIN_LAST_PLAY_EPOCH"
        const val EXTRA_MAIN_TYPE = "net.tspigot.radio.extra.MAIN_TYPE"
        private const val ACTION_TOGGLE_TTS = "net.tspigot.radio.action.TOGGLE_TTS"
        internal val MAIN_TYPES = setOf("FULL_TRACK", "AMBIENCE", "BED", "COMMERCIAL", "BUMP")
        internal val OTHER_TYPES = setOf("VOICE", "ENV", "RHYTHM")

        private val _bufferProgress = MutableStateFlow<BufferProgress?>(null)
        val bufferProgress: StateFlow<BufferProgress?> = _bufferProgress.asStateFlow()
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()

        ChatRepository.acquire(this, this)

        audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(AppConfig.userAgent)
            .setTransferListener(bufferTracker.transferListener)

        mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(httpDataSourceFactory)

        val exo = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(buildLoadControl())
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player = exo

        activeRadioUrl = AppSettings.getEffectiveRadioUrl(this)
        activeIsCustomRadio = AppSettings.isUsingCustomRadioUrl(this)
        initialItem = buildStationMediaItem(activeRadioUrl, activeIsCustomRadio)

        exo.setMediaItem(initialItem)

        widgetSync = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = sync()
            override fun onPlaybackStateChanged(playbackState: Int) = sync()

            private fun sync() {
                val activePlayer = player ?: return
                bufferTracker.onPlaybackStateChanged(
                    playbackState = activePlayer.playbackState,
                    playWhenReady = activePlayer.playWhenReady
                )
                val playing = activePlayer.playWhenReady && activePlayer.playbackState != Player.STATE_IDLE
                ChatRepository.isPlaybackActive = playing
                if (!playing) {
                    ChatRepository.stopTtsSpeech()
                }
                serviceScope.launch { RadioWidget.setPlaying(this@PlaybackService, playing) }
            }
        }
        exo.addListener(widgetSync)

        val prefs = getSharedPreferences(AppSettings.PREFS, MODE_PRIVATE)
        prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                "large_buffer" -> recreatePlayerWithNewLoadControl()
                AppSettings.KEY_CUSTOM_URLS_ENABLED,
                AppSettings.KEY_CUSTOM_RADIO_URL -> syncRadioUrlIfChanged()
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)

        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val sessionCallback = object : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                val connectionResult = super.onConnect(session, controller)
                val availableSessionCommands = connectionResult.availableSessionCommands
                    .buildUpon()
                    .add(SessionCommand(ACTION_TOGGLE_TTS, Bundle.EMPTY))
                    .build()

                return MediaSession.ConnectionResult.accept(
                    availableSessionCommands,
                    session.player.availableCommands
                )
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle
            ): ListenableFuture<SessionResult> {
                if (customCommand.customAction == ACTION_TOGGLE_TTS) {
                    ChatRepository.toggleTts(this@PlaybackService)
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                return super.onCustomCommand(session, controller, customCommand, args)
            }
        }

        mediaSession = MediaSession.Builder(this, createSessionPlayer(exo))
            .setSessionActivity(pendingIntent)
            .setCallback(sessionCallback)
            .build()

        updateNotificationCustomLayout()

        serviceScope.launch {
            ChatRepository.isTtsEnabled.collect {
                updateNotificationCustomLayout()
            }
        }

        startTrackMetadataPollingIfNeeded()
    }

    private fun buildDefaultRadioMetadata(): MediaMetadata =
        MediaMetadata.Builder()
            .setTitle(getString(R.string.app_name))
            .setArtist(getString(R.string.default_artist))
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setExtras(Bundle.EMPTY)
            .build()

    private fun buildCustomRadioMetadata(): MediaMetadata =
        MediaMetadata.Builder()
            .setTitle(getString(R.string.custom_radio_title))
            .setArtist(getString(R.string.custom_radio_artist))
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setExtras(Bundle.EMPTY)
            .build()

    private fun buildStationMediaItem(radioUrl: String, isCustomRadio: Boolean): MediaItem =
        MediaItem.Builder()
            .setUri(radioUrl)
            .setMediaId(if (isCustomRadio) "station_custom" else "station_1")
            .setMediaMetadata(
                if (isCustomRadio) buildCustomRadioMetadata() else buildDefaultRadioMetadata()
            )
            .build()

    private fun startTrackMetadataPollingIfNeeded() {
        trackJob?.cancel()
        trackJob = null
        if (activeIsCustomRadio) return
        trackJob = serviceScope.launch {
            while (isActive) {
                val response = RadioApi.nowPlaying()
                if (!activeIsCustomRadio && response.tracks.isNotEmpty()) {
                    updateMetadata(response)
                }
                delay(10.seconds)
            }
        }
    }

    private fun syncRadioUrlIfChanged() {
        val newUrl = AppSettings.getEffectiveRadioUrl(this)
        val newIsCustom = AppSettings.isUsingCustomRadioUrl(this)
        if (newUrl == activeRadioUrl && newIsCustom == activeIsCustomRadio) return

        activeRadioUrl = newUrl
        activeIsCustomRadio = newIsCustom
        val newItem = buildStationMediaItem(newUrl, newIsCustom)
        initialItem = newItem

        val activePlayer = player
        if (activePlayer != null) {
            val wasPlaying = activePlayer.playWhenReady && activePlayer.playbackState != Player.STATE_IDLE
            bufferTracker.reset()
            activePlayer.stop()
            activePlayer.setMediaItem(newItem)
            if (wasPlaying) {
                activePlayer.prepare()
                activePlayer.play()
            }
        }

        startTrackMetadataPollingIfNeeded()
    }

    override fun onGetSession(
        controllerInfo: MediaSession.ControllerInfo
    ): MediaSession? = mediaSession

    private fun updateNotificationCustomLayout() {
        val ttsEnabled = AppSettings.getTtsEnabled(this)
        val toggleTtsCommand = SessionCommand(ACTION_TOGGLE_TTS, Bundle.EMPTY)
        val ttsButton = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setDisplayName(getString(if (ttsEnabled) R.string.tts_on else R.string.tts_off))
            .setCustomIconResId(if (ttsEnabled) R.drawable.text_to_speech else R.drawable.text_to_speech_off)
            .setSessionCommand(toggleTtsCommand)
            .build()

        mediaSession?.setCustomLayout(listOf(ttsButton))
    }

    private fun updateMetadata(response: NowPlayingResponse) {
        if (activeIsCustomRadio) return
        val player = player ?: return
        val currentItem = player.currentMediaItem ?: return
        val selected = selectTrackMetadata(
            tracks = response.tracks,
            unknownTrack = getString(R.string.unknown_track),
            unknownArtist = getString(R.string.unknown_artist)
        ) ?: return

        val extras = currentItem.mediaMetadata.extras?.let(::Bundle) ?: Bundle()
        selected.mainId?.let { extras.putInt(EXTRA_MAIN_ID, it) } ?: extras.remove(EXTRA_MAIN_ID)
        selected.mainLastPlayEpoch?.let {
            extras.putLong(EXTRA_MAIN_LAST_PLAY_EPOCH, it)
        } ?: extras.remove(EXTRA_MAIN_LAST_PLAY_EPOCH)
        selected.mainType?.let { extras.putString(EXTRA_MAIN_TYPE, it) } ?: extras.remove(EXTRA_MAIN_TYPE)
        if (selected.otherTitles.isNotEmpty()) {
            extras.putStringArrayList(EXTRA_OTHER_TITLES, ArrayList(selected.otherTitles))
            extras.putStringArrayList(EXTRA_OTHER_ARTISTS, ArrayList(selected.otherArtists))
        } else {
            extras.remove(EXTRA_OTHER_TITLES)
            extras.remove(EXTRA_OTHER_ARTISTS)
        }

        val updatedItem = currentItem.buildUpon()
            .setMediaMetadata(
                currentItem.mediaMetadata.buildUpon()
                    .setTitle(selected.title)
                    .setArtist(selected.artist)
                    .setAlbumTitle(selected.album)
                    .setExtras(extras)
                    .build()
            )
            .build()

        player.replaceMediaItem(0, updatedItem)
    }

    @OptIn(UnstableApi::class)
    private fun buildLoadControl(): LoadControl {
        val isLargeBuffer = AppSettings.getLargeBuffer(this)
        val minBufferMs = if (isLargeBuffer) 30_000 else DefaultLoadControl.DEFAULT_MIN_BUFFER_MS
        val maxBufferMs = if (isLargeBuffer) 120_000 else DefaultLoadControl.DEFAULT_MAX_BUFFER_MS
        val bufferForPlaybackMs = if (isLargeBuffer) {
            15_000
        } else {
            DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS
        }
        val bufferForPlaybackAfterRebufferMs = if (isLargeBuffer) {
            15_000
        } else {
            DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
        }
        bufferTracker.updateBufferThresholds(
            initialBufferMs = bufferForPlaybackMs.toLong(),
            rebufferMs = bufferForPlaybackAfterRebufferMs.toLong()
        )
        val delegate = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                minBufferMs,
                maxBufferMs,
                bufferForPlaybackMs,
                bufferForPlaybackAfterRebufferMs
            )
            .build()
        return bufferTracker.wrapLoadControl(delegate)
    }

    @OptIn(UnstableApi::class)
    private fun createSessionPlayer(exo: ExoPlayer): Player = object : ForwardingPlayer(exo) {
        override fun getMediaMetadata(): MediaMetadata =
            if (activeIsCustomRadio) buildCustomRadioMetadata() else super.getMediaMetadata()

        override fun play() {
            if (playbackState == STATE_IDLE) {
                prepare()
            }
            super.play()
        }

        override fun setPlayWhenReady(playWhenReady: Boolean) {
            if (playWhenReady && playbackState == STATE_IDLE) {
                prepare()
            }
            super.setPlayWhenReady(playWhenReady)
        }
    }

    @OptIn(UnstableApi::class)
    private fun recreatePlayerWithNewLoadControl() {
        val oldPlayer = player ?: return
        val wasPlayWhenReady = oldPlayer.playWhenReady
        val wasPlaying = oldPlayer.playbackState != Player.STATE_IDLE && wasPlayWhenReady
        val currentItem = oldPlayer.currentMediaItem ?: initialItem

        bufferTracker.reset()
        val newPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(buildLoadControl())
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        oldPlayer.removeListener(widgetSync)
        oldPlayer.stop()
        oldPlayer.release()

        player = newPlayer
        newPlayer.setMediaItem(currentItem)
        newPlayer.addListener(widgetSync)
        mediaSession?.player = createSessionPlayer(newPlayer)

        if (wasPlaying) {
            newPlayer.prepare()
            newPlayer.play()
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val playing = player?.playWhenReady == true && player?.playbackState != Player.STATE_IDLE
        if (!playing) {
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }


    override fun onDestroy() {
        prefsListener?.let {
            getSharedPreferences("settings", MODE_PRIVATE)
                .unregisterOnSharedPreferenceChangeListener(it)
        }
        prefsListener = null
        bufferTracker.reset()
        ChatRepository.isPlaybackActive = false
        ChatRepository.stopTtsSpeech()
        ChatRepository.release(this)
        trackJob?.cancel()
        serviceScope.cancel()

        // The service scope is cancelled, so use the app context on a separate scope.
        val appContext = applicationContext
        CoroutineScope(Dispatchers.Default).launch {
            RadioWidget.setPlaying(appContext, false)
        }

        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        player = null

        super.onDestroy()
    }
}

data class BufferProgress(
    val bytesTransferred: Long,
    val bufferedMs: Long,
    val targetBufferMs: Long,
)

@OptIn(UnstableApi::class)
internal class BufferProgressTracker(
    private val clockMs: () -> Long = SystemClock::elapsedRealtime,
    private val onProgressChanged: (BufferProgress?) -> Unit,
) {
    private val stateLock = Any()
    private val isBuffering = AtomicBoolean(false)
    private val bytesTransferred = AtomicLong(0L)
    private val bufferedMs = AtomicLong(0L)
    private val targetBufferMs = AtomicLong(DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS.toLong())
    private val lastEmitMs = AtomicLong(0L)

    @Volatile
    private var initialBufferMs: Long = DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS.toLong()

    @Volatile
    private var rebufferMs: Long = DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS.toLong()

    @Volatile
    private var hadReachedReady: Boolean = false

    val transferListener: TransferListener = object : TransferListener {
        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

        override fun onBytesTransferred(
            source: DataSource,
            dataSpec: DataSpec,
            isNetwork: Boolean,
            bytesTransferred: Int
        ) {
            if (bytesTransferred > 0) {
                onBytesReceived(bytesTransferred.toLong())
            }
        }
    }

    fun updateBufferThresholds(initialBufferMs: Long, rebufferMs: Long) {
        this.initialBufferMs = initialBufferMs.coerceAtLeast(1L)
        this.rebufferMs = rebufferMs.coerceAtLeast(1L)
    }

    fun wrapLoadControl(delegate: LoadControl): LoadControl = object : LoadControl {
        override fun onPrepared(playerId: PlayerId) = delegate.onPrepared(playerId)

        override fun onTracksSelected(
            parameters: LoadControl.Parameters,
            trackGroups: TrackGroupArray,
            trackSelections: Array<out ExoTrackSelection?>
        ) = delegate.onTracksSelected(parameters, trackGroups, trackSelections)

        override fun onStopped(playerId: PlayerId) = delegate.onStopped(playerId)

        override fun onReleased(playerId: PlayerId) = delegate.onReleased(playerId)

        override fun getAllocator(playerId: PlayerId): Allocator = delegate.getAllocator(playerId)

        override fun getBackBufferDurationUs(playerId: PlayerId): Long =
            delegate.getBackBufferDurationUs(playerId)

        override fun retainBackBufferFromKeyframe(playerId: PlayerId): Boolean =
            delegate.retainBackBufferFromKeyframe(playerId)

        override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
            onLoadControlSample(
                bufferedDurationUs = parameters.bufferedDurationUs,
                rebuffering = null
            )
            return delegate.shouldContinueLoading(parameters)
        }

        override fun shouldContinuePreloading(
            playerId: PlayerId,
            timeline: Timeline,
            mediaPeriodId: MediaSource.MediaPeriodId,
            bufferedDurationUs: Long
        ): Boolean = delegate.shouldContinuePreloading(
            playerId,
            timeline,
            mediaPeriodId,
            bufferedDurationUs
        )

        override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
            onLoadControlSample(
                bufferedDurationUs = parameters.bufferedDurationUs,
                rebuffering = parameters.rebuffering
            )
            return delegate.shouldStartPlayback(parameters)
        }
    }

    fun onPlaybackStateChanged(playbackState: Int, playWhenReady: Boolean) {
        synchronized(stateLock) {
            when {
                playWhenReady && playbackState == Player.STATE_BUFFERING -> {
                    if (!isBuffering.get()) {
                        bytesTransferred.set(0L)
                        bufferedMs.set(0L)
                        targetBufferMs.set(if (hadReachedReady) rebufferMs else initialBufferMs)
                        isBuffering.set(true)
                        emitLocked(force = true)
                    }
                }
                playbackState == Player.STATE_READY -> {
                    hadReachedReady = true
                    if (isBuffering.getAndSet(false)) {
                        onProgressChanged(null)
                    }
                }
                playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED -> {
                    hadReachedReady = false
                    if (isBuffering.getAndSet(false)) {
                        onProgressChanged(null)
                    }
                }
                else -> {
                    if (isBuffering.getAndSet(false)) {
                        onProgressChanged(null)
                    }
                }
            }
        }
    }

    internal fun onBytesReceived(bytes: Long) {
        if (!isBuffering.get()) return
        bytesTransferred.addAndGet(bytes)
        emitIfDue()
    }

    internal fun onLoadControlSample(bufferedDurationUs: Long, rebuffering: Boolean?) {
        if (!isBuffering.get()) return
        val ms = (bufferedDurationUs / 1_000L).coerceAtLeast(0L)
        bufferedMs.set(ms)
        if (rebuffering != null) {
            targetBufferMs.set(if (rebuffering) rebufferMs else initialBufferMs)
        }
        emitIfDue()
    }

    fun reset() {
        synchronized(stateLock) {
            hadReachedReady = false
            isBuffering.set(false)
            bytesTransferred.set(0L)
            bufferedMs.set(0L)
            onProgressChanged(null)
        }
    }

    private fun emitIfDue() {
        val now = clockMs()
        if ((now - lastEmitMs.get()) < EMIT_INTERVAL_MS) return
        synchronized(stateLock) {
            if (!isBuffering.get()) return
            emitLocked(force = false)
        }
    }

    private fun emitLocked(force: Boolean) {
        val now = clockMs()
        if (!force && (now - lastEmitMs.get()) < EMIT_INTERVAL_MS) return
        lastEmitMs.set(now)
        onProgressChanged(
            BufferProgress(
                bytesTransferred = bytesTransferred.get(),
                bufferedMs = bufferedMs.get(),
                targetBufferMs = targetBufferMs.get()
            )
        )
    }

    private companion object {
        const val EMIT_INTERVAL_MS = 100L
    }
}

internal data class SelectedTrackMetadata(
    val title: String,
    val artist: String,
    val mainId: Int?,
    val mainLastPlayEpoch: Long?,
    val otherTitles: List<String>,
    val otherArtists: List<String>,
    val album: String? = null,
    val mainType: String? = null
)

internal fun selectTrackMetadata(
    tracks: List<NowPlaying>,
    unknownTrack: String,
    unknownArtist: String
): SelectedTrackMetadata? {
    val mainTrack = tracks.firstOrNull { it.type in PlaybackService.MAIN_TYPES } ?: return null
    val otherTracks = tracks.filter { it.type in PlaybackService.OTHER_TYPES }
    return SelectedTrackMetadata(
        title = mainTrack.title ?: unknownTrack,
        artist = mainTrack.artist ?: unknownArtist,
        mainId = mainTrack.id,
        mainLastPlayEpoch = mainTrack.lastPlayEpoch,
        otherTitles = otherTracks.map { it.title ?: unknownTrack },
        otherArtists = otherTracks.map { it.artist ?: unknownArtist },
        album = mainTrack.album,
        mainType = mainTrack.type
    )
}