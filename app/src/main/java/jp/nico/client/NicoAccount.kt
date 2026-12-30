package jp.nico.client

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.pm.PackageInfoCompat
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import kotlin.coroutines.resume

data class NicoViewer(val id: String, val name: String, val image: String)

internal object NicoAccountSession {
    const val LoginUrl = "https://account.nicovideo.jp/login?site=niconico&next_url=https%3A%2F%2Fwww.nicovideo.jp%2Fmy"
    const val SettingsUrl = "https://account.nicovideo.jp/my/account"
    private val sessionNames = setOf("user_session", "user_session_secure")
    private val apiHosts = setOf("www.nicovideo.jp", "sp.nicovideo.jp", "nvapi.nicovideo.jp")
    private val webHosts = setOf("account.nicovideo.jp", "www.nicovideo.jp", "sp.nicovideo.jp")

    fun allowedLoginLocation(uri: Uri): Boolean =
        uri.scheme == "https" && (uri.port == -1 || uri.port == 443) && uri.host in webHosts && uri.userInfo == null

    fun isLoginLanding(uri: Uri): Boolean =
        allowedLoginLocation(uri) && uri.host != "account.nicovideo.jp" && uri.pathSegments.firstOrNull() == "my"

    fun sessionCookies(): Set<String> =
        (stored("https://www.nicovideo.jp/") + stored("https://nvapi.nicovideo.jp/v1/users/me")).toSet()

    fun hasSession(): Boolean = sessionCookies().isNotEmpty()

    fun requestCookies(url: HttpUrl, previous: List<String>): List<String> {
        val other = previous.flatMap(::splitCookies).filterNot { nameOf(it) in sessionNames }
        return if (url.isHttps && url.port == 443 && url.host in apiHosts)
            other + stored(url.toString()) else other
    }

    fun isSessionCookie(cookie: String) = nameOf(cookie) in sessionNames

    fun acceptSessionCookies(url: HttpUrl, cookies: List<String>) {
        if (!url.isHttps || url.port != 443 || url.host !in apiHosts) return
        val updates = cookies.filter(::isSessionCookie)
        if (updates.isEmpty()) return
        val manager = CookieManager.getInstance()
        updates.forEach { manager.setCookie(url.toString(), it) }
        manager.flush()
    }

    suspend fun clear() {
        val manager = CookieManager.getInstance()
        suspendCancellableCoroutine { continuation ->
            manager.removeAllCookies { if (continuation.isActive) continuation.resume(Unit) }
        }
        withContext(Dispatchers.IO) { manager.flush() }
    }

    suspend fun flush() = withContext(Dispatchers.IO) { CookieManager.getInstance().flush() }

    private fun stored(url: String): List<String> =
        splitCookies(runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull().orEmpty()).filter {
            nameOf(it) in sessionNames && it.substringAfter('=', "").isNotBlank()
        }

    private fun nameOf(cookie: String) = cookie.substringBefore('=').trim()

    private fun splitCookies(value: String): List<String> = value.split(';').map(String::trim).filter {
        it.contains('=') && it.all { character -> character.code in 0x20..0x7e }
    }
}

@Composable
internal fun AccountScreen(
    model: NicoViewModel, rail: Boolean, openLibraryPage: (LibraryPage) -> Unit,
    openSettings: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var confirmLogout by rememberSaveable { mutableStateOf(false) }
    if (confirmLogout && (model.account as? Load.Ready)?.value != null) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("ログアウトしますか？") },
            text = { Text("ログインが必要な動画の視聴には、再度ログインが必要になります。") },
            dismissButton = { TextButton({ confirmLogout = false }) { Text("キャンセル") } },
            confirmButton = {
                TextButton(
                    onClick = { confirmLogout = false; model.signOut() },
                    colors = ButtonDefaults.textButtonColors(contentColor = scheme.error),
                ) { Text("ログアウト") }
            },
        )
    }
    Column(
        Modifier.widthIn(max = 660.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(
            start = 20.dp, end = 20.dp, top = 16.dp,
            bottom = (if (rail) 24.dp else 92.dp) + LocalMiniPlayerInset.current,
        ),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        AccountCard(model, openSettings) { confirmLogout = true }
        MyPageLibrary(model, openLibraryPage)
        AppInformation()
    }
}

@Composable
private fun AccountCard(model: NicoViewModel, openSettings: () -> Unit, confirmLogout: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val state = model.account
    val viewer = (state as? Load.Ready)?.value
    val waiting = state == Load.Idle || state == Load.Loading
    Surface(
        Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
        color = scheme.surfaceContainer, contentColor = scheme.onSurface,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(Modifier.size(52.dp), color = scheme.surface, shape = CircleShape) {
                    if (viewer?.image.isNullOrBlank()) {
                        Box(contentAlignment = Alignment.Center) { AppIcon(R.drawable.ic_genre_avatar) }
                    } else {
                        AsyncImage(viewer.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(viewer?.name?.ifBlank { "ニコニコアカウント" } ?: "ニコニコアカウント",
                        Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val status = when {
                        waiting -> "確認中"
                        viewer != null -> "ログイン済み"
                        state == Load.Failed -> "ログイン状態を確認できませんでした"
                        else -> null
                    }
                    if (status != null) Text(status, style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalIconButton(
                    onClick = openSettings,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer,
                    ),
                ) { AppIcon(R.drawable.ic_settings, "設定") }
            }
            HorizontalDivider(color = scheme.outlineVariant)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("ログインは、閲覧制限のある動画の視聴、過去のコメント取得、いいねの操作・履歴表示に使います。",
                    style = MaterialTheme.typography.bodySmall)
                Text("プレイリストとフォロー中のチャンネルは、この端末内だけで管理します。",
                    style = MaterialTheme.typography.bodySmall)
            }
            when {
                waiting -> LinearProgressIndicator(Modifier.fillMaxWidth())
                viewer != null -> TextButton(confirmLogout, modifier = Modifier.align(Alignment.End)) { Text("ログアウト") }
                state == Load.Failed -> OutlinedButton(model::refreshAccount, modifier = Modifier.align(Alignment.End)) {
                    Text("再確認")
                }
                else -> Button({ model.openLogin() }, modifier = Modifier.align(Alignment.End)) {
                    Text("ログイン")
                }
            }
        }
    }
}

@Composable
private fun AppInformation() {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    fun openProjectLink(url: String) {
        if (!context.openInBrowser(url)) {
            Toast.makeText(context, "リンクをブラウザで開けませんでした", Toast.LENGTH_SHORT).show()
        }
    }
    val version = remember(context) {
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        "${info.versionName}（ビルド ${PackageInfoCompat.getLongVersionCode(info)}）"
    }
    var showLicense by rememberSaveable { mutableStateOf(false) }
    SettingsGroup("アプリ情報") {
        ListItem(
            headlineContent = { Text("バージョン") },
            supportingContent = { Text(version) },
            leadingContent = { AppIcon(R.drawable.ic_nico, tint = Color.Unspecified) },
            colors = ListItemDefaults.colors(containerColor = scheme.surfaceContainerLow),
        )
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsLink("ライセンス", R.drawable.ic_genre_news, "") { showLicense = true }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsLink("リポジトリ", R.drawable.ic_link, "inaho-tech/Nicorier") {
            openProjectLink("https://github.com/inaho-tech/Nicorier")
        }
        ListItem(
            headlineContent = { Text(stringResource(R.string.developer_name)) },
            supportingContent = { Text("開発者 · GitHub") },
            leadingContent = {
                Image(painterResource(R.drawable.inaho_tech_logo), contentDescription = null,
                    modifier = Modifier.size(40.dp).clip(CircleShape))
            },
            trailingContent = { SettingsChevron() },
            modifier = Modifier.clickable(role = Role.Button, onClickLabel = "開発者の GitHub を開く") {
                openProjectLink("https://github.com/inaho-tech")
            },
            colors = ListItemDefaults.colors(containerColor = scheme.surfaceContainerLow),
        )
        SettingsLink("X", R.drawable.ic_link, "@inaho_tech") {
            openProjectLink("https://x.com/inaho_tech")
        }
    }
    if (showLicense) LicenseNoticesDialog { showLicense = false }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun AccountLogin(close: () -> Unit, confirm: () -> Unit, checking: Boolean, error: String?) {
    var starting by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf<String?>(null) }
    var externalLogin by remember { mutableStateOf(false) }
    var browserUnavailable by remember { mutableStateOf(false) }
    var browser by remember { mutableStateOf<WebView?>(null) }
    val verify by rememberUpdatedState(confirm)
    val context = LocalContext.current
    val openOfficialSettings = { browserUnavailable = !context.openInBrowser(NicoAccountSession.SettingsUrl) }

    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(close) { AppIcon(R.drawable.ic_back, "閉じる") }
                    Column(Modifier.weight(1f)) {
                        Text("ニコニコにログイン", style = MaterialTheme.typography.titleMedium)
                        Text("account.nicovideo.jp", style = MaterialTheme.typography.labelMedium)
                    }
                    if (!starting && failure == null && !externalLogin) {
                        TextButton(onClick = confirm, enabled = !checking) { Text("確認") }
                    }
                }
                if ((!externalLogin && starting) || checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error != null && !externalLogin) {
                    Text(error, Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    if (!externalLogin) AndroidView(
                        modifier = Modifier.matchParentSize(),
                        factory = { context ->
                            WebView(context).apply {
                                CookieManager.getInstance().setAcceptCookie(true)
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                webViewClient = object : WebViewClient() {
                                    private val initialSession = NicoAccountSession.sessionCookies()
                                    private var checkedSession: Set<String>? = null

                                    private fun verifySession(url: String?) {
                                        if (url == null || externalLogin || failure != null) return
                                        val location = Uri.parse(url)
                                        if (!NicoAccountSession.allowedLoginLocation(location)) return
                                        val cookies = NicoAccountSession.sessionCookies()
                                        if (cookies.isNotEmpty() && cookies != checkedSession &&
                                            (cookies != initialSession || NicoAccountSession.isLoginLanding(location))) {
                                            checkedSession = cookies
                                            verify()
                                        }
                                    }

                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                        if (!request.isForMainFrame || NicoAccountSession.allowedLoginLocation(request.url)) return false
                                        starting = false
                                        externalLogin = true
                                        return true
                                    }

                                    override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                                        if (!NicoAccountSession.allowedLoginLocation(Uri.parse(url))) {
                                            view.stopLoading()
                                            externalLogin = true
                                        } else failure = null
                                        starting = failure == null && !externalLogin
                                    }

                                    override fun onPageFinished(view: WebView, url: String) {
                                        starting = false
                                        verifySession(url)
                                    }

                                    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                                        verifySession(url)
                                    }

                                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                        if (request.isForMainFrame) {
                                            starting = false
                                            failure = "ログイン画面を読み込めませんでした"
                                        }
                                    }

                                    override fun onReceivedHttpError(
                                        view: WebView, request: WebResourceRequest, response: WebResourceResponse,
                                    ) {
                                        if (request.isForMainFrame) {
                                            starting = false
                                            failure = "ログイン画面を読み込めませんでした"
                                        }
                                    }
                                }
                                browser = this
                                loadUrl(NicoAccountSession.LoginUrl)
                            }
                        },
                        onRelease = { view -> view.stopLoading(); view.destroy() },
                    )
                    if (failure != null || externalLogin) {
                        Surface(Modifier.matchParentSize(), color = MaterialTheme.colorScheme.surface) {
                            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(if (externalLogin) "外部サービスでのログイン" else failure.orEmpty(),
                                    Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                                if (externalLogin) {
                                    Text("ブラウザでログインしても、このアプリには反映されません。アプリでは、ニコニコに登録したメールアドレスまたは電話番号とパスワードでログインしてください。",
                                        style = MaterialTheme.typography.bodyMedium)
                                    Button(onClick = {
                                        failure = null
                                        browserUnavailable = false
                                        starting = true
                                        externalLogin = false
                                    }) { Text("アプリのログイン画面に戻る") }
                                    TextButton(onClick = openOfficialSettings) {
                                        Text("公式アカウント設定を開く")
                                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                                        AppIcon(R.drawable.ic_open_external, modifier = Modifier.size(ButtonDefaults.IconSize))
                                    }
                                    if (browserUnavailable) {
                                        Text("ブラウザを開けませんでした", style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.error)
                                    }
                                } else {
                                    TextButton(onClick = {
                                        failure = null
                                        starting = true
                                        browser?.loadUrl(NicoAccountSession.LoginUrl)
                                    }) { Text("再試行") }
                                }
                            }
                        }
                    }
                }
                if (failure == null && !externalLogin) {
                    TextButton(onClick = {
                        starting = false
                        externalLogin = true
                    }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text("外部サービスをお使いの場合")
                    }
                }
            }
        }
    }
}

