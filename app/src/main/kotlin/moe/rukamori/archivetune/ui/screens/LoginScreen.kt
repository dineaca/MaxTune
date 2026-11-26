/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens

import android.accounts.AccountManager
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AccountEmailKey
import moe.rukamori.archivetune.innertube.utils.hasCompleteYouTubeLoginCookies
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.AppToast
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.get
import moe.rukamori.archivetune.utils.resetAuthWebViewSession
import moe.rukamori.archivetune.viewmodels.LoginScreenState
import moe.rukamori.archivetune.viewmodels.LoginViewModel

const val LOGIN_ROUTE = "login"
const val LOGIN_URL_ARGUMENT = "url"

fun buildLoginRoute(startUrl: String? = null): String {
    val resolvedUrl = startUrl?.trim().takeUnless { it.isNullOrBlank() } ?: return LOGIN_ROUTE
    return "$LOGIN_ROUTE?$LOGIN_URL_ARGUMENT=${Uri.encode(resolvedUrl)}"
}

private const val DEFAULT_LOGIN_URL = "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com"
private const val LOGIN_SIGN_IN_URL = "https://accounts.google.com/ServiceLogin"
private const val DEFAULT_LOGIN_CONTINUE_URL = "https://music.youtube.com"
private const val LOGIN_CONTINUE_PARAMETER = "continue"
private const val LOGIN_EMAIL_HINT_PARAMETER = "Email"

// Account types whose accounts are Google accounts: Google Play services (or microG under the
// same package) and MicroG RE, which registers its own type so it can sit next to Play services.
private val DEVICE_GOOGLE_ACCOUNT_TYPES = setOf("com.google", "app.revanced")
private const val YOUTUBE_MUSIC_PACKAGE_NAME = "com.google.android.apps.youtube.music"
private const val LOGIN_CONTEXT_RETRY_DELAY_MS = 1_000L
private const val LOGIN_CONTEXT_EXTRACTION_ATTEMPTS = 10

private const val LOGIN_CONTEXT_SCRIPT =
    "(function(){try{var c=window.ytcfg;var y=window.yt&&window.yt.config_;var s=document.querySelectorAll('script');var v=c&&c.get&&c.get('VISITOR_DATA')||y&&y.VISITOR_DATA;var d=c&&c.get&&c.get('DATASYNC_ID')||y&&y.DATASYNC_ID;for(var i=0;i<s.length&&(!v||!d);i++){var x=s[i].textContent;if(!v){var vm=x.match(/[\"']VISITOR_DATA[\"']\\s*:\\s*[\"']([^\"']+)[\"']/);if(vm)v=vm[1]}if(!d){var dm=x.match(/[\"'](?:DATASYNC_ID|dataSyncId)[\"']\\s*:\\s*[\"']([^\"']+)[\"']/);if(dm)d=dm[1]}}if(v)Android.onRetrieveVisitorData(v);if(d)Android.onRetrieveDataSyncId(d)}catch(e){}})();"

private val YOUTUBE_COOKIE_URLS =
    listOf(
        "https://music.youtube.com",
        "https://www.youtube.com",
        "https://youtube.com",
    )

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    navController: NavController,
    startUrl: String? = null,
    onLoginComplete: (() -> Unit)? = null,
    onNavigateBack: (() -> Unit)? = null,
    viewModel: LoginViewModel = hiltViewModel(),
) {
    val context = LocalContext.current

    val screenState by viewModel.screenState.collectAsStateWithLifecycle()
    val loginSuccessMessage = stringResource(R.string.login_success)
    var webView: WebView? = null

    // The sign-in page opens right away. The Google accounts already on the device are offered from
    // the top bar, so the chosen address can be filled in on the sign-in page. The chooser opens
    // only when the user asks for it: with no account to list, Android goes straight to adding one
    // to the device, which must not happen just because this screen was opened.
    // A start URL comes from a link any app can send, so only Google and YouTube pages are opened.
    val requestedStartUrl = startUrl?.takeIf { it.isAllowedLoginStartUrl() }
    val deviceAccountTypes = remember(context) { context.deviceGoogleAccountTypes() }
    val offerDeviceAccounts = deviceAccountTypes.isNotEmpty()
    val useDeviceAccountLabel = stringResource(R.string.login_use_device_account)
    var loginUrl by rememberSaveable {
        mutableStateOf(
            if (requestedStartUrl == null) {
                DEFAULT_LOGIN_URL
            } else {
                // Signing in again for playback: the address of the current account is filled in.
                buildLoginUrl(requestedStartUrl, context.dataStore.get(AccountEmailKey, ""))
            },
        )
    }
    // Counts the requested page loads, so choosing the same account again reloads the page.
    var loginLoadCount by rememberSaveable { mutableIntStateOf(0) }
    var webSessionReady by remember { mutableStateOf(false) }

    val deviceAccountChooser =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            // A dismissed chooser leaves the page as it is.
            result.data
                ?.takeIf { result.resultCode == Activity.RESULT_OK }
                ?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
                ?.let { accountName ->
                    loginUrl = buildLoginUrl(requestedStartUrl, accountName)
                    loginLoadCount++
                }
        }

    LaunchedEffect(screenState, loginSuccessMessage) {
        if (screenState is LoginScreenState.Success) {
            AppToast.show(context, loginSuccessMessage, Toast.LENGTH_SHORT)
            if (onLoginComplete != null) {
                onLoginComplete()
            } else {
                navController.navigateUp()
            }
        }
    }

    AndroidView(
        modifier =
            Modifier
                .windowInsetsPadding(LocalPlayerAwareWindowInsets.current)
                .fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                val cookieManager = CookieManager.getInstance()
                webViewClient =
                    YouTubeLoginWebViewClient(
                        cookieManager = cookieManager,
                        onCookiesCaptured = viewModel::onCookiesCaptured,
                    )
                settings.apply {
                    javaScriptEnabled = true
                    setSupportZoom(true)
                    builtInZoomControls = true
                    displayZoomControls = false
                }
                val loginWebView = this
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onRetrieveVisitorData(newVisitorData: String?) {
                            loginWebView.post {
                                viewModel.onVisitorDataExtracted(newVisitorData)
                            }
                        }

                        @JavascriptInterface
                        fun onRetrieveDataSyncId(newDataSyncId: String?) {
                            loginWebView.post {
                                viewModel.onDataSyncIdExtracted(newDataSyncId)
                            }
                        }

                    },
                    "Android",
                )
                webView = this
                resetAuthWebViewSession(context, this, clearCookies = true) {
                    webSessionReady = true
                }
            }
        },
        update = { loginWebView ->
            // Loads the sign-in page once the session is reset, and again when a device account
            // is chosen. The tag records what this WebView instance loaded, so recomposition
            // does not reload it.
            val targetUrl = loginUrl
            val loadRequest = "$loginLoadCount:$targetUrl"
            if (webSessionReady && loginWebView.tag != loadRequest) {
                loginWebView.tag = loadRequest
                loginWebView.loadUrl(targetUrl)
            }
        },
        onRelease = { releasedWebView ->
            (releasedWebView.webViewClient as? YouTubeLoginWebViewClient)?.release(releasedWebView)
            releasedWebView.removeJavascriptInterface("Android")
            releasedWebView.stopLoading()
            releasedWebView.destroy()
            if (webView === releasedWebView) {
                webView = null
            }
        },
    )

    TopAppBar(
        title = { Text(stringResource(R.string.login)) },
        navigationIcon = {
            IconButton(
                onClick = {
                    if (onNavigateBack != null) {
                        onNavigateBack()
                    } else {
                        navController.navigateUp()
                    }
                },
                onLongClick = {
                    if (onNavigateBack != null) {
                        onNavigateBack()
                    } else {
                        navController.backToMain()
                    }
                },
            ) {
                Icon(
                    painterResource(R.drawable.arrow_back),
                    contentDescription = null,
                )
            }
        },
        actions = {
            if (offerDeviceAccounts) {
                IconButton(
                    onClick = {
                        runCatching { deviceAccountChooser.launch(deviceAccountChooserIntent(deviceAccountTypes)) }
                    },
                    // The button has no text; a long press says what it does.
                    onLongClick = { AppToast.show(context, useDeviceAccountLabel, Toast.LENGTH_SHORT) },
                ) {
                    Icon(
                        painterResource(R.drawable.account),
                        contentDescription = useDeviceAccountLabel,
                    )
                }
            }
        },
    )

    BackHandler(enabled = onNavigateBack != null || webView?.canGoBack() == true) {
        if (webView?.canGoBack() == true) {
            webView?.goBack()
        } else {
            onNavigateBack?.invoke()
        }
    }
}

private fun Context.deviceGoogleAccountTypes(): Array<String> =
    runCatching {
        AccountManager
            .get(this)
            .authenticatorTypes
            .map { it.type }
            .filter { it in DEVICE_GOOGLE_ACCOUNT_TYPES }
            .distinct()
            .toTypedArray()
    }.getOrDefault(emptyArray())

// The system account chooser. The app sees no account until the user picks one in it. With no
// account to list, Android skips the list and starts adding an account to the device.
private fun deviceAccountChooserIntent(accountTypes: Array<String>): Intent =
    AccountManager.newChooseAccountIntent(null, null, accountTypes, null, null, null, null)

/**
 * The page to open for signing in: Google's sign-in page with [accountName] filled in, continuing
 * to [startUrl] when that is a YouTube page and to YouTube Music otherwise. Without an address to
 * fill in, or with a start URL that is not a YouTube page, the start URL is opened as it is.
 */
private fun buildLoginUrl(
    startUrl: String?,
    accountName: String?,
): String {
    val unchanged = startUrl ?: DEFAULT_LOGIN_URL
    val emailHint = accountName?.trim()?.takeIf { '@' in it } ?: return unchanged
    if (startUrl != null && !startUrl.isYouTubeUrl()) return unchanged
    return Uri
        .parse(LOGIN_SIGN_IN_URL)
        .buildUpon()
        .appendQueryParameter(LOGIN_CONTINUE_PARAMETER, startUrl ?: DEFAULT_LOGIN_CONTINUE_URL)
        .appendQueryParameter(LOGIN_EMAIL_HINT_PARAMETER, emailHint)
        .build()
        .toString()
}

private fun String.httpsHost(): String? =
    runCatching { Uri.parse(this) }
        .getOrNull()
        ?.takeIf { it.scheme.equals("https", ignoreCase = true) }
        ?.host
        ?.lowercase()

private fun String.isHostOrSubdomainOf(domain: String): Boolean = this == domain || endsWith(".$domain")

private fun String.isAllowedLoginStartUrl(): Boolean {
    val host = httpsHost() ?: return false
    return host.isHostOrSubdomainOf("youtube.com") || host.isHostOrSubdomainOf("google.com")
}

private class YouTubeLoginWebViewClient(
    private val cookieManager: CookieManager,
    private val onCookiesCaptured: (String) -> Unit,
) : WebViewClient() {
    private var extractionRunnable: Runnable? = null
    private var lastCapturedCookie: String? = null

    override fun shouldOverrideUrlLoading(
        view: WebView,
        request: WebResourceRequest,
    ): Boolean {
        val targetUrl = request.url.toString()
        if (!request.isForMainFrame && !targetUrl.isWebViewLoadableUrl()) return true
        return handleUrlLoading(view, targetUrl)
    }

    @Deprecated("Deprecated in Java")
    override fun shouldOverrideUrlLoading(
        view: WebView,
        url: String?,
    ): Boolean = handleUrlLoading(view, url)

    override fun onPageFinished(
        view: WebView,
        url: String?,
    ) {
        super.onPageFinished(view, url)
        scheduleLoginContextExtraction(view, url)
    }

    override fun doUpdateVisitedHistory(
        view: WebView,
        url: String?,
        isReload: Boolean,
    ) {
        super.doUpdateVisitedHistory(view, url, isReload)
        scheduleLoginContextExtraction(view, url)
    }

    fun release(view: WebView) {
        extractionRunnable?.let(view::removeCallbacks)
        extractionRunnable = null
    }

    private fun scheduleLoginContextExtraction(
        view: WebView,
        url: String?,
    ) {
        extractionRunnable?.let(view::removeCallbacks)
        extractionRunnable = null

        if (!url.isYouTubeUrl()) return

        var remainingAttempts = LOGIN_CONTEXT_EXTRACTION_ATTEMPTS
        val runnable =
            object : Runnable {
                override fun run() {
                    if (!view.url.isYouTubeUrl()) return

                    view.evaluateJavascript(LOGIN_CONTEXT_SCRIPT, null)
                    captureCookies(view.url)

                    remainingAttempts -= 1
                    if (remainingAttempts > 0) {
                        view.postDelayed(this, LOGIN_CONTEXT_RETRY_DELAY_MS)
                    }
                }
            }
        extractionRunnable = runnable
        view.post(runnable)
    }

    private fun captureCookies(currentUrl: String?) {
        val mergedCookie = mergeYouTubeCookies(cookieManager, currentUrl) ?: return
        if (!hasCompleteYouTubeLoginCookies(mergedCookie) || mergedCookie == lastCapturedCookie) return

        lastCapturedCookie = mergedCookie
        onCookiesCaptured(mergedCookie)
    }

    private fun handleUrlLoading(
        view: WebView,
        url: String?,
    ): Boolean {
        val targetUrl = url?.takeIf(String::isNotBlank) ?: return false
        if (targetUrl.isYouTubeMusicStoreListingUrl()) return true
        if (targetUrl.isWebViewLoadableUrl()) return false

        targetUrl.intentWebViewUrl()?.let(view::loadUrl)
        return true
    }
}

private fun String.isWebViewLoadableUrl(): Boolean {
    val scheme = runCatching { Uri.parse(this).scheme?.lowercase() }.getOrNull()
    return scheme == "http" ||
        scheme == "https" ||
        scheme == "javascript" ||
        scheme == "data" ||
        scheme == "blob"
}

private fun String.intentWebViewUrl(): String? {
    val parsedIntent =
        runCatching { Intent.parseUri(this, Intent.URI_INTENT_SCHEME) }.getOrNull()
    return sequenceOf(
        parsedIntent?.dataString,
        intentUriAsHttpsUrl(),
        parsedIntent
            ?.getStringExtra("browser_fallback_url")
            ?.takeUnless(String::isYouTubeMusicStoreListingUrl),
    ).firstOrNull { it?.isHttpUrl() == true }
}

private fun String.intentUriAsHttpsUrl(): String? {
    val intentUri = runCatching { Uri.parse(this) }.getOrNull() ?: return null
    if (!intentUri.scheme.equals("intent", ignoreCase = true)) return null

    val authority = intentUri.encodedAuthority ?: return null
    val path = intentUri.encodedPath.orEmpty()
    val query = intentUri.encodedQuery?.let { "?$it" }.orEmpty()
    return "https://$authority$path$query"
}

private fun String.isHttpUrl(): Boolean {
    val scheme = runCatching { Uri.parse(this).scheme?.lowercase() }.getOrNull()
    return scheme == "http" || scheme == "https"
}

private fun String.isYouTubeMusicStoreListingUrl(): Boolean {
    val uri = runCatching { Uri.parse(this) }.getOrNull() ?: return false
    return uri.host.equals("play.google.com", ignoreCase = true) &&
        uri.path.equals("/store/apps/details", ignoreCase = true) &&
        uri.getQueryParameter("id") == YOUTUBE_MUSIC_PACKAGE_NAME
}

private fun String?.isYouTubeUrl(): Boolean {
    val host = this?.let(Uri::parse)?.host?.lowercase() ?: return false
    return host == "youtube.com" || host.endsWith(".youtube.com")
}

private fun mergeYouTubeCookies(
    cookieManager: CookieManager,
    currentUrl: String? = null,
): String? {
    val cookieParts = linkedMapOf<String, String>()
    val candidateUrls = linkedSetOf<String>()

    currentUrl.toYouTubeCookieOrigin()?.let(candidateUrls::add)
    candidateUrls.addAll(YOUTUBE_COOKIE_URLS)

    cookieManager.flush()

    candidateUrls.forEach { url ->
        cookieManager
            .getCookie(url)
            ?.split(";")
            ?.map(String::trim)
            ?.filter(String::isNotBlank)
            ?.forEach { part ->
                val separatorIndex = part.indexOf('=')
                if (separatorIndex <= 0) return@forEach

                val key = part.substring(0, separatorIndex).trim()
                val value = part.substring(separatorIndex + 1).trim()
                if (key.isNotEmpty() && value.isNotEmpty()) {
                    cookieParts.putIfAbsent(key, value)
                }
            }
    }

    return cookieParts
        .takeIf { it.isNotEmpty() }
        ?.entries
        ?.joinToString(separator = "; ") { (key, value) -> "$key=$value" }
}

private fun String?.toYouTubeCookieOrigin(): String? {
    val parsed = this?.let(Uri::parse) ?: return null
    val host = parsed.host?.lowercase() ?: return null
    if (host != "youtube.com" && !host.endsWith(".youtube.com")) return null

    val scheme =
        parsed.scheme
            ?.takeIf { it.equals("https", ignoreCase = true) || it.equals("http", ignoreCase = true) }
            ?: "https"

    return "$scheme://$host"
}
