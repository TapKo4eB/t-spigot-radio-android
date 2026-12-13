package net.tspigot.radio.update

import android.content.Context
import android.os.SystemClock
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.tspigot.radio.BuildConfig

sealed interface UpdateCheckStatus {
    data object Idle : UpdateCheckStatus
    data object Checking : UpdateCheckStatus
    data object UpToDate : UpdateCheckStatus
    data class Available(val release: ReleaseInfo) : UpdateCheckStatus
    data object Error : UpdateCheckStatus
}

sealed interface UpdateDownloadStatus {
    data object Idle : UpdateDownloadStatus
    data class Downloading(
        val progressPercent: Int?,
        val bytesRead: Long = 0L,
        val totalBytes: Long = -1L,
    ) : UpdateDownloadStatus
    data class ReadyToInstall(val apkFile: File) : UpdateDownloadStatus
    data object Failed : UpdateDownloadStatus
}

data class UpdateState(
    val checkStatus: UpdateCheckStatus = UpdateCheckStatus.Idle,
    val downloadStatus: UpdateDownloadStatus = UpdateDownloadStatus.Idle,
) {
    val availableRelease: ReleaseInfo?
        get() = (checkStatus as? UpdateCheckStatus.Available)?.release

    val isUpdateAvailable: Boolean
        get() = availableRelease != null
}

object UpdateRepository {
    private const val PROGRESS_NOTIFY_INTERVAL_MS = 400L
    private const val PROGRESS_STATE_INTERVAL_MS = 100L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    @Volatile
    private var hasAutoChecked = false
    private var checkJob: Job? = null
    private var downloadJob: Job? = null

    fun checkForUpdates(context: Context, manual: Boolean) {
        if (!BuildConfig.ENABLE_SELF_UPDATE) return
        if (!manual && hasAutoChecked) return
        if (checkJob?.isActive == true || downloadJob?.isActive == true) return

        val appContext = context.applicationContext
        hasAutoChecked = true

        checkJob = scope.launch {
            if (manual) {
                _state.update { it.copy(checkStatus = UpdateCheckStatus.Checking) }
            }

            val result = UpdateChecker.fetchLatestRelease()
            result.onSuccess { release ->
                if (release != null && isNewerVersion(release.version, BuildConfig.VERSION_NAME)) {
                    val cachedApk = UpdateDownloader.apkFileForRelease(appContext, release)
                    val isCachedValid = cachedApk.exists() && cachedApk.length() > 0L &&
                        (release.apkSizeBytes == null || cachedApk.length() == release.apkSizeBytes)
                    _state.value = UpdateState(
                        checkStatus = UpdateCheckStatus.Available(release),
                        downloadStatus = if (isCachedValid) {
                            UpdateDownloadStatus.ReadyToInstall(cachedApk)
                        } else {
                            UpdateDownloadStatus.Idle
                        }
                    )
                } else {
                    UpdateDownloader.cleanupStaleApks(appContext)
                    _state.value = UpdateState(
                        checkStatus = if (manual) UpdateCheckStatus.UpToDate else UpdateCheckStatus.Idle,
                        downloadStatus = UpdateDownloadStatus.Idle
                    )
                }
            }.onFailure {
                if (manual) {
                    _state.update { it.copy(checkStatus = UpdateCheckStatus.Error) }
                } else {
                    hasAutoChecked = false
                }
            }
        }
    }

    fun downloadOrInstallUpdate(context: Context) {
        if (!BuildConfig.ENABLE_SELF_UPDATE) return
        val current = _state.value
        val release = current.availableRelease ?: return
        if (downloadJob?.isActive == true) return

        val readyStatus = current.downloadStatus as? UpdateDownloadStatus.ReadyToInstall
        if (readyStatus != null && readyStatus.apkFile.exists() && readyStatus.apkFile.length() > 0L) {
            UpdateInstaller.launchInstaller(context, readyStatus.apkFile)
            return
        }

        val appContext = context.applicationContext
        downloadJob = scope.launch {
            _state.update {
                it.copy(
                    downloadStatus = UpdateDownloadStatus.Downloading(
                        progressPercent = null,
                        bytesRead = 0L,
                        totalBytes = release.apkSizeBytes ?: -1L
                    )
                )
            }
            UpdateNotifier.showDownloadProgress(appContext, release.version, percent = null)

            var lastNotifyMs = SystemClock.elapsedRealtime()
            var lastNotifyPercent = -1
            var lastStateMs = lastNotifyMs
            var lastStatePercent = -1

            val result = UpdateDownloader.downloadApk(
                context = appContext,
                release = release,
                onProgress = { bytesRead, totalBytes, percent ->
                    val now = SystemClock.elapsedRealtime()
                    val shouldUpdateState = (percent != null && percent != lastStatePercent) ||
                        (now - lastStateMs >= PROGRESS_STATE_INTERVAL_MS)
                    if (shouldUpdateState) {
                        lastStateMs = now
                        lastStatePercent = percent ?: -1
                        _state.update {
                            it.copy(
                                downloadStatus = UpdateDownloadStatus.Downloading(
                                    progressPercent = percent,
                                    bytesRead = bytesRead,
                                    totalBytes = totalBytes
                                )
                            )
                        }
                    }

                    val shouldNotify = percent != lastNotifyPercent &&
                        (now - lastNotifyMs >= PROGRESS_NOTIFY_INTERVAL_MS || percent == 100)
                    if (shouldNotify) {
                        lastNotifyMs = now
                        lastNotifyPercent = percent ?: -1
                        UpdateNotifier.showDownloadProgress(appContext, release.version, percent)
                    }
                }
            )

            result.onSuccess { apkFile ->
                _state.update {
                    it.copy(downloadStatus = UpdateDownloadStatus.ReadyToInstall(apkFile))
                }
                UpdateNotifier.showUpdateReady(appContext, release, apkFile)
                withContext(Dispatchers.Main) {
                    UpdateInstaller.launchInstaller(appContext, apkFile)
                }
            }.onFailure {
                UpdateNotifier.cancelProgress(appContext)
                _state.update { it.copy(downloadStatus = UpdateDownloadStatus.Failed) }
            }
        }
    }
}
