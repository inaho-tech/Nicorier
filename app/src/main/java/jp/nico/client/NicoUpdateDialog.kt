package jp.nico.client

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun NicoUpdatePrompt(requests: Int, visible: Boolean) {
    val context = LocalContext.current
    var release by remember { mutableStateOf<NicoUpdates.Release?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    LaunchedEffect(requests) {
        val manual = requests > 0
        if (manual) checking = true
        try {
            release = NicoUpdates.check(context)
            if (manual && release == null) message = "利用できる公開アップデートはありません"
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            if (manual) message = "更新を確認できませんでした"
        } finally {
            checking = false
        }
    }
    if (!visible) return
    val update = release
    when {
        update != null -> NicoUpdateDialog(update) { release = null }
        checking || message != null -> AlertDialog(
            onDismissRequest = { message = null },
            title = { Text("アップデート") },
            text = {
                if (checking) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("更新を確認中")
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else Text(message.orEmpty())
            },
            confirmButton = { TextButton({ message = null }, enabled = !checking) { Text("閉じる") } },
        )
    }
}

@Composable
private fun NicoUpdateDialog(update: NicoUpdates.Release, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var message by rememberSaveable(update.version) { mutableStateOf<String?>(null) }
    var savedPath by rememberSaveable(update.version) { mutableStateOf<String?>(null) }
    fun openInstaller() {
        val file = savedPath?.let(::File)?.takeIf(File::isFile)
        if (file == null || runCatching { context.startActivity(NicoUpdates.installIntent(context, file)) }.isFailure) {
            message = "インストーラーを開けませんでした"
            return
        }
        close()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (context.packageManager.canRequestPackageInstalls()) openInstaller()
        else message = "更新するには、この提供元からのインストールを許可してください"
    }
    fun install() {
        if (context.packageManager.canRequestPackageInstalls()) openInstaller()
        else if (runCatching { permission.launch(NicoUpdates.permissionIntent(context)) }.isFailure) {
            message = "インストール許可の設定を開けませんでした"
        }
    }
    AlertDialog(
        onDismissRequest = { if (!downloading) close() },
        title = { Text("Nicorier ${update.version} が利用できます") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (downloading) {
                    Text("アップデートをダウンロード中")
                    val fraction = progress
                    if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                } else Text(message ?: if (update.apk == null) "GitHub でリリースを確認できます"
                    else "ダウンロード後に Android のインストール画面が開きます")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when {
                    update.apk == null -> {
                        if (runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(NicoUpdates.releases))) }.isFailure) {
                            message = "リリースページを開けませんでした"
                        }
                    }
                    savedPath?.let(::File)?.isFile == true -> install()
                    else -> {
                        downloading = true
                        progress = null
                        message = null
                        scope.launch {
                            try {
                                savedPath = NicoUpdates.download(context, update) { fraction ->
                                    withContext(Dispatchers.Main) { progress = fraction }
                                }.path
                                install()
                            } catch (error: CancellationException) {
                                throw error
                            } catch (_: Exception) {
                                message = "更新APKを準備できませんでした"
                            } finally {
                                downloading = false
                            }
                        }
                    }
                }
            }, enabled = !downloading) {
                Text(if (update.apk == null) "GitHub を開く" else if (savedPath != null) "インストール" else "ダウンロード")
            }
        },
        dismissButton = { TextButton(close, enabled = !downloading) { Text("あとで") } },
    )
}
