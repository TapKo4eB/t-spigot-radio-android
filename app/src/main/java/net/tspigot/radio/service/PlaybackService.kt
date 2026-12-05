package net.tspigot.radio.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import net.tspigot.radio.AppSettings
import net.tspigot.radio.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.tspigot.radio.AppConfig
import net.tspigot.radio.data.ChatRepository
import net.tspigot.radio.data.NetworkClient
import net.tspigot.radio.data.NowPlaying
import net.tspigot.radio.data.NowPlayingResponse
import net.tspigot.radio.ui.activities.MainActivity
import net.tspigot.radio.widget.RadioWidget
import okhttp3.Request
import org.json.JSONArray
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

    companion object {
        private const val ACTION_TOGGLE_TTS = "net.tspigot.radio.action.TOGGLE_TTS"
        private val MAIN_TYPES = setOf("FULL_TRACK", "AMBIENCE", "BED", "COMMERCIAL", "BUMP")
        private val OTHER_TYPES = setOf("VOICE", "ENV", "RHYTHM")
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()

        ChatRepository.start(this)

        audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(AppConfig.userAgent)

        mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(httpDataSourceFactory)

        val isLargeBuffer = AppSettings.getLargeBuffer(this)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                if (isLargeBuffer) 30_000 else DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
                if (isLargeBuffer) 120_000 else DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
                if (isLargeBuffer) 15_000 else DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                if (isLargeBuffer) 15_000 else DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
            )
            .build()

        val exo = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player = exo

        initialItem = MediaItem.Builder()
            .setUri("https://radio.tspigot.net/radio/radio.mp3")
            .setMediaId("station_1")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("t spigot radio")
                    .setArtist("only real music")
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .build()
            )
            .build()

        exo.setMediaItem(initialItem)
        exo.prepare()

        widgetSync = object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = sync()
            override fun onPlaybackStateChanged(playbackState: Int) = sync()

            private fun sync() {
                val playing = exo.playWhenReady && exo.playbackState != Player.STATE_IDLE
                ChatRepository.isPlaybackActive = playing
                if (!playing) {
                    ChatRepository.stopTtsSpeech()
                }
                serviceScope.launch { RadioWidget.setPlaying(this@PlaybackService, playing) }
            }
        }
        exo.addListener(widgetSync)

        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "large_buffer") {
                recreatePlayerWithNewLoadControl()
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

        mediaSession = MediaSession.Builder(this, exo)
            .setSessionActivity(pendingIntent)
            .setCallback(sessionCallback)
            .build()

        updateNotificationCustomLayout()

        serviceScope.launch {
            ChatRepository.isTtsEnabled.collect {
                updateNotificationCustomLayout()
            }
        }

        trackJob = serviceScope.launch {
            while (isActive) {
                val response = fetchCurrentTracks()
                if (response.tracks.isNotEmpty()) {
                    updateMetadata(response)
                }
                delay(10.seconds)
            }
        }
    }

    override fun onGetSession(
        controllerInfo: MediaSession.ControllerInfo
    ): MediaSession? = mediaSession

    private fun updateNotificationCustomLayout() {
        val ttsEnabled = AppSettings.getTtsEnabled(this)
        val toggleTtsCommand = SessionCommand(ACTION_TOGGLE_TTS, Bundle.EMPTY)
        val ttsButton = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setDisplayName(if (ttsEnabled) "TTS On" else "TTS Off")
            .setIconResId(if (ttsEnabled) R.drawable.text_to_speech else R.drawable.text_to_speech_off)
            .setSessionCommand(toggleTtsCommand)
            .build()

        mediaSession?.setCustomLayout(listOf(ttsButton))
    }

    private fun updateMetadata(response: NowPlayingResponse) {
        val player = player ?: return
        val currentItem = player.currentMediaItem ?: return

        // Only the first MAIN track is ever shown, per spec.
        val mainTrack = response.tracks.firstOrNull { it.type in MAIN_TYPES } ?: return

        // Every OTHER track is shown, in order, after the main track.
        val otherTracks = response.tracks.filter { it.type in OTHER_TYPES }

        val title = mainTrack.title ?: "Unknown track"
        val artist = mainTrack.artist ?: "Unknown artist"

        val description = if (otherTracks.isNotEmpty()) {
            "MULTI:" + otherTracks.joinToString(";;") { track ->
                val otherTitle = track.title ?: "Unknown track"
                val otherArtist = track.artist ?: "Unknown artist"
                "$otherTitle|$otherArtist"
            }
        } else {
            ""
        }

        val updatedItem = currentItem.buildUpon()
            .setMediaMetadata(
                currentItem.mediaMetadata.buildUpon()
                    .setTitle(title)
                    .setArtist(artist)
                    .setDescription(description)
                    .build()
            )
            .build()

        player.replaceMediaItem(0, updatedItem)
    }

    private suspend fun fetchCurrentTracks(): NowPlayingResponse = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("https://radio.tspigot.net/api/nowPlaying")
                .header("User-Agent", AppConfig.userAgent)
                .build()

            NetworkClient.okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext NowPlayingResponse()

                val responseBodyText = response.body.string()
                if (responseBodyText.isBlank()) return@withContext NowPlayingResponse()

                val jsonArray = JSONArray(responseBodyText)
                if (jsonArray.length() == 0) return@withContext NowPlayingResponse()

                val tracks = mutableListOf<NowPlaying>()
                for (i in 0 until jsonArray.length()) {
                    val trackJson = jsonArray.getJSONObject(i)
                    tracks.add(
                        NowPlaying(
                            title = trackJson.optString("title", "Unknown track"),
                            artist = trackJson.optString("artist", "Unknown artist"),
                            type = trackJson.optString("type").takeIf { it.isNotBlank() }
                        )
                    )
                }

                NowPlayingResponse(tracks = tracks)
            }
        } catch (_: Exception) {
            NowPlayingResponse()
        }
    }

    @OptIn(UnstableApi::class)
    private fun recreatePlayerWithNewLoadControl() {
        val oldPlayer = player ?: return
        val wasPlayWhenReady = oldPlayer.playWhenReady
        val wasPlaying = oldPlayer.playbackState != Player.STATE_IDLE && wasPlayWhenReady

        val isLargeBuffer = AppSettings.getLargeBuffer(this)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                if (isLargeBuffer) 30_000 else DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
                if (isLargeBuffer) 120_000 else DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
                if (isLargeBuffer) 15_000 else DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                if (isLargeBuffer) 15_000 else DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
            )
            .build()

        val newPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        newPlayer.setMediaItem(initialItem)
        newPlayer.addListener(widgetSync)

        oldPlayer.removeListener(widgetSync)
        oldPlayer.stop()
        oldPlayer.release()

        player = newPlayer
        mediaSession?.player = newPlayer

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
        ChatRepository.isPlaybackActive = false
        ChatRepository.stop()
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