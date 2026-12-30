package app.lawnchair.chairlift

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.android.launcher3.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class ChairliftRelease(
    val buildNumber: Int,
    val tagName: String,
    val title: String,
    val notes: String,
    val apkUrl: String,
    val sizeBytes: Long,
)

object ChairliftUpdater {
    private const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/cmdzero-julian/chairlift/releases/latest"

    suspend fun fetchLatestRelease(): Result<ChairliftRelease?> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(LATEST_RELEASE_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Chairlift-Updater")
            }
            val code = conn.responseCode
            if (code == 404) {
                conn.disconnect()
                return@runCatching null
            }
            if (code !in 200..299) {
                conn.disconnect()
                error("GitHub API returned HTTP $code")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val json = JSONObject(body)
            val tag = json.optString("tag_name", "")
            val title = json.optString("name", tag)
            val notes = json.optString("body", "").trim()
            val buildNum = Regex("""(\d+)""").find(tag)?.groupValues?.get(1)?.toIntOrNull() ?: 0

            val assets = json.optJSONArray("assets")
            var apkUrl = ""
            var sizeBytes = 0L
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url", "")
                        sizeBytes = asset.optLong("size", 0L)
                        break
                    }
                }
            }
            if (apkUrl.isEmpty() || buildNum <= 0) return@runCatching null
            ChairliftRelease(
                buildNumber = buildNum,
                tagName = tag,
                title = title.ifBlank { "Chairlift Build #$buildNum" },
                notes = notes,
                apkUrl = apkUrl,
                sizeBytes = sizeBytes,
            )
        }
    }

    suspend fun downloadApk(
        context: Context,
        release: ChairliftRelease,
        onProgress: (Float) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { file ->
                if (file.name.startsWith("Chairlift-build-") && file.name.endsWith(".apk")) {
                    file.delete()
                }
            }
            val outFile = File(updatesDir, "Chairlift-build-${release.buildNumber}.apk")
            val conn = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "Chairlift-Updater")
            }
            if (conn.responseCode !in 200..299) {
                val code = conn.responseCode
                conn.disconnect()
                error("Download failed (HTTP $code)")
            }
            val total = conn.contentLengthLong.takeIf { it > 0L } ?: release.sizeBytes
            conn.inputStream.use { input ->
                FileOutputStream(outFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var downloaded = 0L
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (total > 0L) {
                            onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            conn.disconnect()
            if (!outFile.exists() || outFile.length() < 1024 * 1024) {
                error("Downloaded APK appears incomplete")
            }
            outFile
        }
    }

    fun launchInstaller(context: Context, apkFile: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(permIntent)
            return false
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return true
    }
}

@Composable
fun ChairliftUpdaterCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentBuild = BuildConfig.CHAIRLIFT_BUILD_NUMBER

    var checking by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var latestRelease by remember { mutableStateOf<ChairliftRelease?>(null) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var downloadedFile by remember { mutableStateOf<File?>(null) }

    fun checkNow() {
        if (checking || downloading) return
        checking = true
        statusText = null
        scope.launch {
            val res = ChairliftUpdater.fetchLatestRelease()
            checking = false
            res.onSuccess { rel ->
                latestRelease = rel
                statusText = when {
                    rel == null -> "No releases published yet"
                    rel.buildNumber > currentBuild -> null
                    else -> "Up to date (Build #$currentBuild)"
                }
            }.onFailure { err ->
                statusText = "Check failed: ${err.message ?: "network error"}"
            }
        }
    }

    LaunchedEffect(Unit) {
        checkNow()
    }

    val rel = latestRelease
    val hasUpdate = rel != null && rel.buildNumber > currentBuild

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (hasUpdate) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (hasUpdate && rel != null) {
                            "Update available · Build #${rel.buildNumber}"
                        } else {
                            "Chairlift Updates"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = when {
                            downloading -> "Downloading APK… ${(progress * 100).toInt()}%"
                            checking -> "Checking GitHub Releases…"
                            hasUpdate && rel != null -> rel.notes.ifBlank { "Current: Build #$currentBuild" }
                            statusText != null -> statusText!!
                            else -> "Installed: Build #$currentBuild"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (hasUpdate && rel != null) {
                    Button(
                        enabled = !downloading,
                        onClick = {
                            val existing = downloadedFile
                            if (existing != null && existing.exists()) {
                                val launched = ChairliftUpdater.launchInstaller(context, existing)
                                if (!launched) {
                                    statusText = "Allow 'Install unknown apps', then tap Install again"
                                }
                                return@Button
                            }
                            downloading = true
                            progress = 0f
                            statusText = null
                            scope.launch {
                                val dl = ChairliftUpdater.downloadApk(context, rel) { p ->
                                    progress = p
                                }
                                downloading = false
                                dl.onSuccess { apk ->
                                    downloadedFile = apk
                                    val launched = ChairliftUpdater.launchInstaller(context, apk)
                                    if (!launched) {
                                        statusText = "Allow 'Install unknown apps', then tap Install again"
                                    }
                                }.onFailure { err ->
                                    statusText = "Download failed: ${err.message ?: "error"}"
                                }
                            }
                        },
                    ) {
                        Text(if (downloadedFile != null) "Install" else "Update")
                    }
                } else {
                    OutlinedButton(
                        enabled = !checking && !downloading,
                        onClick = { checkNow() },
                    ) {
                        Text("Check")
                    }
                }
            }
            if (downloading) {
                Spacer(modifier = Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
