package net.tspigot.radio.widget

import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.size
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.tspigot.radio.R
import net.tspigot.radio.service.PlaybackService
import java.util.concurrent.ExecutionException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.Duration.Companion.seconds

class RadioWidget : GlanceAppWidget() {

    override val stateDefinition = PreferencesGlanceStateDefinition

    companion object {
        private val PLAYING_KEY = booleanPreferencesKey("is_playing")

        /** Call from anywhere (e.g. the service) to change the icon. */
        suspend fun setPlaying(context: Context, playing: Boolean) {
            val widget = RadioWidget()
            GlanceAppWidgetManager(context)
                .getGlanceIds(RadioWidget::class.java)
                .forEach { id ->
                    updateAppWidgetState(context, id) { prefs ->
                        prefs[PLAYING_KEY] = playing
                    }
                    widget.update(context, id)
                }
        }
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val isPlaying = currentState(key = PLAYING_KEY) ?: false

            Box(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(Color(0xFF282C34)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    provider = ImageProvider(R.drawable.trees),
                    contentDescription = null,
                    modifier = GlanceModifier.fillMaxSize()
                )
                Box(
                    modifier = GlanceModifier
                        .size(56.dp)
                        .cornerRadius(8.dp)
                        .clickable(actionRunCallback<PlayStopAction>()),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        provider = ImageProvider(
                            if (isPlaying) R.drawable.pause else R.drawable.play
                        ),
                        contentDescription = context.getString(
                            if (isPlaying) R.string.action_stop else R.string.action_play
                        ),
                        modifier = GlanceModifier
                            .size(40.dp)
                    )
                }
            }
        }
    }
}

class PlayStopAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        // The receiver context can't bind to services; the application context can.
        val appContext = context.applicationContext

        withContext(Dispatchers.Main) {
            val token = SessionToken(
                appContext,
                ComponentName(appContext, PlaybackService::class.java)
            )
            val controllerFuture = MediaController.Builder(appContext, token).buildAsync()
            var controller: MediaController? = null
            try {
                controller = withTimeoutOrNull(5.seconds) {
                    controllerFuture.awaitResult(appContext)
                }
                if (controller == null) {
                    controllerFuture.cancel(false)
                    Log.w("RadioWidget", "Timed out connecting to PlaybackService")
                    return@withContext
                }
                if (controller.playWhenReady && controller.playbackState != Player.STATE_IDLE) {
                    controller.pause()
                } else {
                    // Reconnect to the live stream instead of resuming stale buffered audio.
                    controller.stop()
                    controller.prepare()
                    controller.play()
                }
            } catch (e: CancellationException) {
                controllerFuture.cancel(false)
                throw e
            } catch (e: Exception) {
                Log.w("RadioWidget", "Failed to toggle playback from widget", e)
            } finally {
                controller?.release()
            }
        }
    }
}

private suspend fun <T> ListenableFuture<T>.awaitResult(context: Context): T =
    suspendCancellableCoroutine { cont ->
        addListener(
            {
                try {
                    cont.resume(Futures.getDone(this))
                } catch (e: ExecutionException) {
                    cont.resumeWithException(e.cause ?: e)
                } catch (e: Exception) {
                    cont.resumeWithException(e)
                }
            },
            ContextCompat.getMainExecutor(context)
        )
        cont.invokeOnCancellation { cancel(false) }
    }