package net.tspigot.radio.ui.activities

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.tspigot.radio.AppSettings
import net.tspigot.radio.ui.screens.PlayerScreen
import net.tspigot.radio.ui.theme.TSpigotRadioTheme
import net.tspigot.radio.ui.viewmodel.ChatViewModel
import net.tspigot.radio.ui.viewmodel.PlayerViewModel

class MainActivity : ComponentActivity() {

    private val playerViewModel: PlayerViewModel by viewModels()
    private val chatViewModel: ChatViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Playback proceeds regardless of grant status. */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        setContent {
            val playerState by playerViewModel.uiState.collectAsStateWithLifecycle()
            val chatState by chatViewModel.uiState.collectAsStateWithLifecycle()
            TSpigotRadioTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    PlayerScreen(
                        state = playerState,
                        chatState = chatState,
                        onTogglePlayback = {
                            if (!playerState.userWantsPlaying) {
                                requestNotificationPermissionIfNeeded()
                            }
                            playerViewModel.togglePlayback()
                        },
                        onLike = { playerViewModel.likeCurrentTrack(chatViewModel::sendLike) },
                        onChatInputChange = chatViewModel::updateInput,
                        onSendChat = chatViewModel::sendInput,
                        onReconnectChat = chatViewModel::reconnect,
                        onToggleChatTts = chatViewModel::toggleTts
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        playerViewModel.startRefreshing()
    }

    override fun onStop() {
        playerViewModel.stopRefreshing()
        super.onStop()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (AppSettings.getNotificationPermissionAsked(this)) return
        AppSettings.setNotificationPermissionAsked(this, true)
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
