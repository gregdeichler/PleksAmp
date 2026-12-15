package com.amptv.plex.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.amptv.plex.BuildConfig
import com.amptv.plex.data.local.AuthStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

@Serializable
data class GitHubReleaseAsset(
    val name: String = "",
    @SerialName("browser_download_url")
    val downloadUrl: String = "",
    val size: Long = 0L,
)

@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name")
    val tagName: String = "",
    val name: String? = null,
    val body: String? = null,
    val prerelease: Boolean = false,
    val draft: Boolean = false,
    @SerialName("html_url")
    val htmlUrl: String? = null,
    val assets: List<GitHubReleaseAsset> = emptyList(),
)

data class AvailableRelease(
    val versionTag: String,
    val version: SemVer,
    val title: String,
    val releaseNotes: String,
    val assetName: String,
    val downloadUrl: String,
    val assetSizeBytes: Long,
    val htmlUrl: String,
)

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data object UpToDate : UpdateUiState
    data class UpdateAvailable(val release: AvailableRelease) : UpdateUiState
    data class Downloading(val release: AvailableRelease, val bytesRead: Long, val totalBytes: Long, val percent: Int) : UpdateUiState
    data class NeedsInstallPermission(val release: AvailableRelease, val apkFile: File) : UpdateUiState
    data class ReadyToInstall(val release: AvailableRelease, val apkFile: File) : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

class GitHubUpdateManager(
    private val context: Context,
    private val authStore: AuthStore,
    private val httpClient: OkHttpClient,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    @Volatile
    private var lastAutoStarted = false

    fun scheduleStartupCheckIfDue() {
        if (lastAutoStarted) return
        lastAutoStarted = true
        scope.launch {
            delay(5_000L)
            val session = authStore.sessionFlow.first()
            if (!session.updateCheckOnLaunch) return@launch
            val elapsed = System.currentTimeMillis() - session.lastUpdateCheckMs
            if (elapsed < AUTO_CHECK_INTERVAL_MS) return@launch
            checkForUpdates(manual = false)
        }
    }

    fun checkForUpdates(manual: Boolean = true) {
        scope.launch {
            if (_state.value is UpdateUiState.Downloading) return@launch
            if (manual) _state.value = UpdateUiState.Checking
            val result = withContext(Dispatchers.IO) { fetchLatestRelease() }
            result.onSuccess { release ->
                authStore.setLastUpdateCheckMs(System.currentTimeMillis())
                val currentVer = SemVer.parseOrNull(BuildConfig.VERSION_NAME) ?: SemVer(3, 2, 0)
                if (release != null && release.version > currentVer) {
                    val session = authStore.sessionFlow.first()
                    if (!manual && session.dismissedUpdateVersion == release.versionTag) {
                        return@onSuccess
                    }
                    _state.value = UpdateUiState.UpdateAvailable(release)
                } else if (manual) {
                    _state.value = UpdateUiState.UpToDate
                }
            }.onFailure { err ->
                if (manual) {
                    _state.value = UpdateUiState.Error(err.message ?: "Unable to check GitHub Releases")
                }
            }
        }
    }

    fun dismissBannerForVersion(versionTag: String) {
        scope.launch {
            authStore.setDismissedUpdateVersion(versionTag)
            if (_state.value is UpdateUiState.UpdateAvailable) {
                _state.value = UpdateUiState.Idle
            }
        }
    }

    fun downloadAndInstall(release: AvailableRelease) {
        scope.launch {
            _state.value = UpdateUiState.Downloading(release, 0L, release.assetSizeBytes, 0)
            val downloaded = withContext(Dispatchers.IO) { downloadApk(release) }
            downloaded.onSuccess { apkFile ->
                proceedToInstall(release, apkFile)
            }.onFailure { err ->
                _state.value = UpdateUiState.Error(err.message ?: "APK download failed")
            }
        }
    }

    fun onHostResumed() {
        val current = _state.value
        if (current is UpdateUiState.NeedsInstallPermission && current.apkFile.exists()) {
            if (canInstallPackages()) {
                launchApkInstaller(current.release, current.apkFile)
            }
        }
    }

    fun openInstallUnknownAppsSettings(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun triggerPendingInstall() {
        val current = _state.value
        val (release, apk) = when (current) {
            is UpdateUiState.ReadyToInstall -> current.release to current.apkFile
            is UpdateUiState.NeedsInstallPermission -> current.release to current.apkFile
            else -> return
        }
        proceedToInstall(release, apk)
    }

    private fun proceedToInstall(release: AvailableRelease, apkFile: File) {
        if (!canInstallPackages()) {
            _state.value = UpdateUiState.NeedsInstallPermission(release, apkFile)
            return
        }
        launchApkInstaller(release, apkFile)
    }

    private fun canInstallPackages(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else true
    }

    private fun launchApkInstaller(release: AvailableRelease, apkFile: File) {
        _state.value = UpdateUiState.ReadyToInstall(release, apkFile)
        runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${BuildConfig.APPLICATION_ID}.fileprovider",
                apkFile,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
        }.onFailure { err ->
            _state.value = UpdateUiState.Error(
                "Could not launch package installer (${err.javaClass.simpleName}). Check Settings → Apps → Special app access → Install unknown apps → PleksAmp."
            )
        }
    }

    private fun fetchLatestRelease(): Result<AvailableRelease?> {
        return runCatching {
            val req = Request.Builder()
                .url(LATEST_RELEASE_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "PleksAmp-AndroidTV/${BuildConfig.VERSION_NAME}")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    if (resp.code == 403 || resp.code == 429) {
                        error("GitHub API rate limit reached — try again later (HTTP ${resp.code})")
                    }
                    error("GitHub returned HTTP ${resp.code}")
                }
                val bodyStr = resp.body?.string().orEmpty()
                parseReleaseJson(bodyStr)
            }
        }
    }

    private fun downloadApk(release: AvailableRelease): Result<File> {
        return runCatching {
            val dir = File(context.cacheDir, "updates")
            if (dir.exists()) {
                dir.listFiles()?.forEach { runCatching { it.delete() } }
            } else {
                dir.mkdirs()
            }
            val safeTag = release.versionTag.replace(Regex("[^0-9A-Za-z._-]"), "_")
            val tmpFile = File(dir, "pleksamp-$safeTag.apk.tmp")
            val finalFile = File(dir, "pleksamp-$safeTag.apk")

            val req = Request.Builder()
                .url(release.downloadUrl)
                .header("User-Agent", "PleksAmp-AndroidTV/${BuildConfig.VERSION_NAME}")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Download HTTP ${resp.code}")
                val body = resp.body ?: error("Empty response body")
                val total = body.contentLength().takeIf { it > 0L } ?: release.assetSizeBytes
                var readTotal = 0L
                var lastPublishedBytes = 0L
                val buf = ByteArray(16 * 1024)
                body.byteStream().use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            readTotal += n
                            if (readTotal - lastPublishedBytes >= 131_072L) {
                                lastPublishedBytes = readTotal
                                val pct = if (total > 0L) ((readTotal * 100L) / total).toInt().coerceIn(0, 99) else 0
                                _state.value = UpdateUiState.Downloading(release, readTotal, total, pct)
                            }
                        }
                    }
                }
                if (readTotal < 1_000_000L) {
                    tmpFile.delete()
                    error("Downloaded APK is unexpectedly small ($readTotal bytes)")
                }
                if (total > 0L && readTotal != total) {
                    tmpFile.delete()
                    error("Incomplete download ($readTotal / $total bytes)")
                }
                if (finalFile.exists()) finalFile.delete()
                if (!tmpFile.renameTo(finalFile)) {
                    tmpFile.copyTo(finalFile, overwrite = true)
                    tmpFile.delete()
                }
                finalFile
            }
        }
    }

    companion object {
        const val LATEST_RELEASE_URL = "https://api.github.com/repos/gregdeichler/PleksAmp/releases/latest"
        private const val AUTO_CHECK_INTERVAL_MS = 12L * 3600L * 1000L

        private val releaseJson = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }

        fun parseReleaseJson(rawJson: String): AvailableRelease? {
            if (rawJson.isBlank()) return null
            val dto = releaseJson.decodeFromString<GitHubReleaseDto>(rawJson)
            if (dto.draft) return null
            val parsed = SemVer.parseOrNull(dto.tagName) ?: return null
            val apkAsset = selectApkAsset(dto.assets) ?: return null
            val cleanTitle = dto.name.orEmpty().ifBlank { dto.tagName }
            return AvailableRelease(
                versionTag = dto.tagName,
                version = parsed,
                title = cleanTitle,
                releaseNotes = dto.body.orEmpty(),
                assetName = apkAsset.name,
                downloadUrl = apkAsset.downloadUrl,
                assetSizeBytes = apkAsset.size,
                htmlUrl = dto.htmlUrl.orEmpty(),
            )
        }

        fun selectApkAsset(assets: List<GitHubReleaseAsset>): GitHubReleaseAsset? {
            val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) && it.downloadUrl.isNotBlank() }
            if (apks.isEmpty()) return null
            return apks.firstOrNull { !it.name.contains("unsigned", ignoreCase = true) && it.name.contains("release", ignoreCase = true) }
                ?: apks.firstOrNull { !it.name.contains("unsigned", ignoreCase = true) }
                ?: apks.first()
        }
    }
}
