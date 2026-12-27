package mk.ry.redollars.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mk.ry.redollars.SessionInfo
import mk.ry.redollars.net.AppJson
import mk.ry.redollars.net.Config

private const val EXTRACT_JS = """
(function(){
  try {
    var fh = document.querySelector('input[name=formhash]');
    return JSON.stringify({
      uid: (typeof CHOBITS_UID !== 'undefined' && CHOBITS_UID != null) ? String(CHOBITS_UID) : null,
      guest: !!document.querySelector('a[href="/login"], form[action="/login"]'),
      formhash: fh ? fh.value : null,
      name: (typeof CHOBITS_USERNAME !== 'undefined') ? CHOBITS_USERNAME : null
    });
  } catch (e) { return null; }
})();
"""

/** Bangumi renders its ignore list into logged-in pages as the `data_ignore_users`
 *  global (mixed usernames and uids) — the same source user.ts reads on the web. */
private const val IGNORE_JS = """
(function(){
  try {
    if (typeof data_ignore_users === 'undefined' || !data_ignore_users) return null;
    return JSON.stringify(Array.prototype.map.call(data_ignore_users, String));
  } catch (e) { return null; }
})();
"""

/**
 * Installed on auth.ry.mk pages. rymk-auth's popup callback returns the JWT by calling
 * `window.opener.postMessage(...)`, and it guards that with `window.opener && ...`. A
 * top-level WebView load has no opener, so unless we plant one *before* the page's own
 * script runs, that guard short-circuits and the token is silently dropped. So this must
 * land at document-start; the getter (not a bare assignment) also survives the
 * `window.opener = null` a security-minded page may run first. window.name is set to the
 * popup name the web flow uses, and the shim carries no-op close/focus in case the page
 * calls them.
 */
private const val OPENER_SHIM_JS = """
(function(){
  try { if (window.name !== 'rymk-auth') window.name = 'rymk-auth'; } catch (e) {}
  if (window.__rdAuthHook) return;
  window.__rdAuthHook = true;
  function forward(data){
    try {
      var s = (typeof data === 'string') ? data : JSON.stringify(data);
      if (window.AndroidAuth && AndroidAuth.postMessage) AndroidAuth.postMessage(s);
    } catch (e) {  }
  }
  var shim = {
    postMessage: function(data, targetOrigin){ forward(data); },
    close: function(){}, focus: function(){}, blur: function(){}
  };
  try {
    Object.defineProperty(window, 'opener', {
      configurable: true,
      get: function(){ return shim; },
      set: function(){}
    });
  } catch (e) {
    try { window.opener = shim; } catch (e2) {  }
  }
})();
"""

private const val AUTH_ORIGIN = "https://auth.ry.mk"

/** Hosts this WebView may navigate to: the Bangumi mirrors (login, posting, the OAuth
 *  chain) and the rymk-auth server. Everything else leaves for the real browser, so a
 *  foreign page never runs with the AndroidPost/AndroidAuth bridges or the logged-in
 *  Bangumi cookie jar attached. */
private val ALLOWED_NAV_HOSTS = setOf("bgm.tv", "bangumi.tv", "chii.in", "auth.ry.mk")

private fun isAllowedNavigation(uri: Uri): Boolean {
    if (uri.scheme != "https" || uri.port !in listOf(-1, 443)) return false
    val host = uri.host?.lowercase() ?: return false
    return host in ALLOWED_NAV_HOSTS || ALLOWED_NAV_HOSTS.any { host.endsWith(".$it") }
}

internal data class ParsedSession(val uid: Long?, val name: String?, val formhash: String?)

/** A missing page script (e.g. a gateway error) is not evidence of a signed-out user. */
internal fun parseSession(raw: String): ParsedSession? {
    val el = runCatching { AppJson.parseToJsonElement(raw) }.getOrNull() ?: return null
    val inner = (el as? JsonPrimitive)?.contentOrNull ?: return null
    if (inner == "null" || inner.isBlank()) return null
    val obj = runCatching { AppJson.parseToJsonElement(inner).jsonObject }.getOrNull() ?: return null
    val uid = (obj["uid"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
    if (uid == null && (obj["guest"] as? JsonPrimitive)?.booleanOrNull != true) return null
    val formhash = (obj["formhash"] as? JsonPrimitive)?.contentOrNull
        ?.takeIf { it.isNotBlank() && it != "null" }
    val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it != "null" }
    return ParsedSession(uid, name, formhash)
}

/** Unwraps the double-encoded IGNORE_JS result into the raw ignore-list entries.
 *  null (not empty) when the global is absent, so a logged-out page is a no-op. */
private fun parseIgnoreList(raw: String): List<String>? {
    val el = runCatching { AppJson.parseToJsonElement(raw) }.getOrNull() ?: return null
    val inner = (el as? JsonPrimitive)?.contentOrNull ?: return null
    if (inner == "null" || inner.isBlank()) return null
    return runCatching {
        AppJson.parseToJsonElement(inner).jsonArray.map { it.jsonPrimitive.content }
    }.getOrNull()
}

private data class AuthMessage(val ok: Boolean, val token: String?, val state: String?)

/** Parses a rymk-auth postMessage payload: `{type:'rymk_auth', ok, token, state}`. */
private fun parseAuthMessage(raw: String): AuthMessage? {
    val obj = runCatching { AppJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
    if (obj["type"]?.jsonPrimitive?.contentOrNull != "rymk_auth") return null
    return AuthMessage(
        ok = obj["ok"]?.jsonPrimitive?.booleanOrNull ?: false,
        token = obj["token"]?.jsonPrimitive?.contentOrNull,
        state = obj["state"]?.jsonPrimitive?.contentOrNull,
    )
}

/** Each navigation phase gets its own WebView. Only interactive pages are attached. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BangumiWebView(
    visible: Boolean,
    startUrl: String,
    onGuest: () -> Unit,
    onError: () -> Unit,
    onResult: (SessionInfo, WebView) -> Unit,
    onLog: (String) -> Unit,
    onPostResult: ((String) -> Unit)? = null,
    onAuthToken: (String?, String?) -> Unit = { _, _ -> },
    onIgnoreList: (List<String>) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // Background probes and posts must never attach a browser surface to the chat.
    // Login and posting use separate documents. Only the latter has a post bridge.
    val ctx = LocalContext.current
    val browser = remember {
        WebView(ctx).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(this, true)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            val authorizing = startUrl.startsWith("$AUTH_ORIGIN/")
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return@apply
            if (authorizing) {
                WebViewCompat.addWebMessageListener(this, "AndroidAuth", setOf(AUTH_ORIGIN)) {
                    _, message, _, mainFrame, _ ->
                    if (mainFrame) {
                        val msg = runCatching { parseAuthMessage(message.data.orEmpty()) }.getOrNull()
                        if (msg != null) onAuthToken(msg.token.takeIf { msg.ok }, msg.state)
                    }
                }
            } else if (onPostResult != null) {
                WebViewCompat.addWebMessageListener(this, "AndroidPost", setOf(Config.BGM_HOST)) {
                    _, message, _, mainFrame, _ ->
                    if (mainFrame) message.data?.let(onPostResult)
                }
            }

            // Preferred: inject the opener shim at document-start, scoped to
            // auth.ry.mk, so it is in place before the callback page's own script
            // reads window.opener. Without this the postMessage silently no-ops.
            // onPageStarted/onPageFinished re-inject as a backstop (guarded).
            if (authorizing && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                runCatching {
                    WebViewCompat.addDocumentStartJavaScript(this, OPENER_SHIM_JS, setOf(AUTH_ORIGIN))
                }
                    .onSuccess { onLog("rymk-auth: document-start shim registered") }
                    .onFailure { onLog("rymk-auth: document-start registration failed (${it.message}); using onPage fallback") }
            } else if (authorizing) {
                onLog("rymk-auth: DOCUMENT_START_SCRIPT unsupported; using onPage fallback")
            }

            webViewClient = object : WebViewClient() {
                private var done = false

                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest,
                ): Boolean {
                    val uri = request.url
                    if (isAllowedNavigation(uri)) return false
                    // Foreign http(s) links open in the browser; other schemes
                    // (intent:, tel:, custom app links) are dropped outright.
                    if (uri.scheme == "http" || uri.scheme == "https") {
                        runCatching {
                            view.context.startActivity(
                                Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }
                    return true
                }

                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                    // Backstop for WebView builds without DOCUMENT_START_SCRIPT: plant
                    // the opener shim as early as we can on auth.ry.mk pages. The
                    // __rdAuthHook guard makes a double install a no-op.
                    if (authorizing && url != null && url.startsWith("$AUTH_ORIGIN/")) {
                        view.evaluateJavascript(OPENER_SHIM_JS, null)
                    }
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    // Last-chance shim install for auth.ry.mk pages that postMessage
                    // late (on load rather than during parse). Runs before the done
                    // gate so it isn't skipped once the session is already captured.
                    if (authorizing && url != null && url.startsWith("$AUTH_ORIGIN/")) {
                        view.evaluateJavascript(OPENER_SHIM_JS, null)
                    }
                    if (done || authorizing || url == null ||
                        view.url != url || !url.startsWith("${Config.BGM_HOST}/")) return
                    val path = Uri.parse(url).path
                    if (path != "/" && path != "/login") return
                    view.evaluateJavascript(EXTRACT_JS) { raw ->
                        if (done || view.url != url) return@evaluateJavascript
                        val parsed = parseSession(raw)
                        if (parsed == null && path == "/") return@evaluateJavascript onError()
                        val uid = parsed?.uid
                        if (uid == null || uid <= 0) {
                            onGuest()
                            return@evaluateJavascript
                        }
                        if (path != "/") {
                            view.loadUrl(Config.BGM_HOST)
                            return@evaluateJavascript
                        }
                        if (parsed.formhash == null) return@evaluateJavascript onError()
                        done = true
                        val info = SessionInfo(uid, parsed.name ?: uid.toString())
                        if (onPostResult != null) {
                            onResult(info, view)
                        } else view.evaluateJavascript(IGNORE_JS) { data ->
                            if (view.url == url) {
                                parseIgnoreList(data)?.let(onIgnoreList)
                                onResult(info, view)
                            }
                        }
                    }
                }

                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest,
                    response: android.webkit.WebResourceResponse) {
                    if (request.isForMainFrame && !done && !visible &&
                        (response.statusCode == 429 || response.statusCode >= 500)) {
                        done = true
                        onError()
                    }
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest,
                    error: android.webkit.WebResourceError) {
                    if (request.isForMainFrame && !done) onError()
                }
            }
        }
    }
    DisposableEffect(browser) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            browser.loadUrl(startUrl)
        } else onError()
        onDispose {
            browser.stopLoading()
            browser.destroy()
        }
    }
    if (visible) AndroidView(factory = { browser }, modifier = modifier.fillMaxSize())
}
