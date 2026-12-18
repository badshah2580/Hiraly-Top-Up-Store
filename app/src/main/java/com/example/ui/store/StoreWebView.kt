package com.example.ui.store

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Message
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JsResult
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.util.ExternalLinkHandler
import kotlin.math.abs

private const val HIRALY_OBSIDIAN_INT = 0xFF0A0217.toInt()
private const val TAG = "HiralyWeb"

/**
 * Tailored native-app polish matching the site's exact JS/CSS:
 * - Suppresses the site's PWA install banner (.install) via sessionStorage('ia'), CSS, and standalone flags.
 * - Sets topupNativeScroll = true so touch scrolling stays strictly native.
 * - Disables background contain/will-change/translateZ compositor hints and pauses infinite animations
 *   while overlays are open to fix the Android WebView horizontal clipping/layer-order bug seen on
 *   #dropnav, .sp, .lgn, and .sheet.
 * - Promotes .site-header, #dropnav.is-open, .sp, .lgn, and .sheet onto clean isolated GPU layers.
 */
private const val HIRALY_CLEAN_APP_JS = """
(function() {
  try { window.topupNativeScroll = true; } catch (_) {}
  try { sessionStorage.setItem('ia', '1'); } catch (_) {}

  if (!window.__hiralyCleanInit) {
    window.__hiralyCleanInit = true;

    try {
      window.addEventListener('beforeinstallprompt', function(e) {
        e.preventDefault();
        e.stopImmediatePropagation();
        return false;
      }, true);
    } catch (_) {}

    try {
      Object.defineProperty(window.navigator, 'standalone', {
        get: function() { return true; },
        configurable: true
      });
    } catch (_) {}

    try {
      var origMatchMedia = window.matchMedia ? window.matchMedia.bind(window) : null;
      if (origMatchMedia) {
        window.matchMedia = function(query) {
          var mql = origMatchMedia(query);
          if (typeof query === 'string' && /display-mode\s*:\s*(standalone|fullscreen|minimal-ui)/i.test(query)) {
            return {
              matches: true,
              media: query,
              onchange: null,
              addListener: function() {},
              removeListener: function() {},
              addEventListener: function() {},
              removeEventListener: function() {},
              dispatchEvent: function() { return false; }
            };
          }
          return mql;
        };
      }
    } catch (_) {}
  }

  if (!document.getElementById('hiraly-clean-style')) {
    var style = document.createElement('style');
    style.id = 'hiraly-clean-style';
    style.textContent =
      '* { -webkit-tap-highlight-color: transparent; }' +
      '::-webkit-scrollbar { display: none; width: 0; height: 0; }' +

      /* Permanently hide PWA install banner (.install) inside the native app */
      '.install, .superpwa-sticky-banner, #superpwa-sticky-banner,' +
      '.pwaforwp-sticky-banner, #pwaforwp-add-to-home-click,' +
      '.pwa-install-banner, #pwa-install-banner,' +
      '.install-app-banner, #install-app-banner,' +
      '.a2hs-prompt, #a2hs-prompt {' +
      '  display: none !important;' +
      '  visibility: hidden !important;' +
      '  pointer-events: none !important;' +
      '}' +

      /* Prevent background GPU-layer conflicts that clip fixed/absolute overlays on Android WebView */
      'body::before, .hero__glow {' +
      '  transform: none !important;' +
      '  -webkit-transform: none !important;' +
      '  will-change: auto !important;' +
      '  contain: none !important;' +
      '}' +
      '.hero { isolation: auto !important; }' +
      'html.sp-lock .pills, body.no-scroll .pills {' +
      '  overflow: hidden !important;' +
      '}' +
      'html.sp-lock .slider, html.sp-lock .announce__track, html.sp-lock .arrows .js-clear,' +
      'body.no-scroll .slider, body.no-scroll .announce__track, body.no-scroll .arrows .js-clear {' +
      '  animation-play-state: paused !important;' +
      '}' +

      /* Dropdown menu (#dropnav.is-open): isolated GPU layer, no negative clip-path or slow transition */
      '.site-header {' +
      '  position: sticky !important;' +
      '  top: 0 !important;' +
      '  z-index: 9000 !important;' +
      '  overflow: visible !important;' +
      '  isolation: isolate !important;' +
      '  transform: translate3d(0, 0, 0) !important;' +
      '  -webkit-transform: translate3d(0, 0, 0) !important;' +
      '}' +
      '.dropnav {' +
      '  clip-path: none !important;' +
      '  -webkit-clip-path: none !important;' +
      '  transition: none !important;' +
      '}' +
      '.dropnav:not(.is-open) {' +
      '  display: none !important;' +
      '  visibility: hidden !important;' +
      '  pointer-events: none !important;' +
      '}' +
      '.dropnav.is-open {' +
      '  display: block !important;' +
      '  position: absolute !important;' +
      '  left: 0 !important;' +
      '  right: 0 !important;' +
      '  top: 100% !important;' +
      '  width: 100% !important;' +
      '  z-index: 9001 !important;' +
      '  visibility: visible !important;' +
      '  opacity: 1 !important;' +
      '  pointer-events: auto !important;' +
      '  clip-path: none !important;' +
      '  -webkit-clip-path: none !important;' +
      '  transform: translate3d(0, 0, 0) !important;' +
      '  -webkit-transform: translate3d(0, 0, 0) !important;' +
      '  background: #0a0714 !important;' +
      '  border-bottom: 1px solid #2b2048 !important;' +
      '  box-shadow: none !important;' +
      '  max-height: calc(100vh - 64px) !important;' +
      '  max-height: calc(100dvh - 64px) !important;' +
      '  overflow-y: auto !important;' +
      '  -webkit-overflow-scrolling: touch !important;' +
      '}' +
      '.dropnav.is-open ul { display: block !important; list-style: none !important; margin: 0 !important; padding: 0 !important; visibility: visible !important; opacity: 1 !important; }' +
      '.dropnav.is-open li { display: block !important; border-bottom: 1px solid #2b2048 !important; visibility: visible !important; opacity: 1 !important; }' +
      '.dropnav.is-open li:last-child { border-bottom: none !important; }' +
      '.dropnav.is-open a { display: block !important; padding: 13px 18px !important; font-size: 15px !important; font-weight: 700 !important; color: #fff !important; visibility: visible !important; opacity: 1 !important; }' +
      '.dropnav.is-open .current-menu-item > a { color: #c084fc !important; background: rgba(139, 41, 251, 0.14) !important; }' +

      /* Server/country popup (.sp): dedicated isolated top layer with solid card surface */
      '.sp {' +
      '  position: fixed !important;' +
      '  top: 0 !important; left: 0 !important; right: 0 !important; bottom: 0 !important;' +
      '  inset: 0 !important;' +
      '  z-index: 2147483000 !important;' +
      '  display: flex !important;' +
      '  align-items: center !important;' +
      '  justify-content: center !important;' +
      '  padding: 12px !important;' +
      '  background: rgba(2, 8, 18, 0.88) !important;' +
      '  -webkit-backdrop-filter: none !important;' +
      '  backdrop-filter: none !important;' +
      '  isolation: isolate !important;' +
      '  transform: translate3d(0, 0, 0) !important;' +
      '  -webkit-transform: translate3d(0, 0, 0) !important;' +
      '  -webkit-backface-visibility: hidden !important;' +
      '  backface-visibility: hidden !important;' +
      '  overflow-y: auto !important;' +
      '  transition: none !important;' +
      '}' +
      '.sp.is-on { opacity: 1 !important; visibility: visible !important; }' +
      '.sp__box {' +
      '  position: relative !important;' +
      '  z-index: 2147483001 !important;' +
      '  flex: 0 1 auto !important;' +
      '  width: 100% !important;' +
      '  min-height: 0 !important;' +
      '  max-width: 560px !important;' +
      '  max-height: 82vh !important;' +
      '  max-height: 82dvh !important;' +
      '  overflow-y: auto !important;' +
      '  background: #102030 !important;' +
      '  border: 1px solid #3a2d63 !important;' +
      '  border-radius: 20px !important;' +
      '  padding: 14px !important;' +
      '  box-shadow: none !important;' +
      '  opacity: 1 !important;' +
      '  visibility: visible !important;' +
      '  transform: translate3d(0, 0, 0) !important;' +
      '  -webkit-transform: translate3d(0, 0, 0) !important;' +
      '  -webkit-backface-visibility: hidden !important;' +
      '  backface-visibility: hidden !important;' +
      '  transition: none !important;' +
      '}' +
      '.sp__grid { overflow: visible !important; opacity: 1 !important; visibility: visible !important; }' +

      /* Login popup (.lgn) & account bottom sheet (.sheet): clean isolated layers, no blur */
      '.lgn-bg {' +
      '  z-index: 2147482000 !important;' +
      '  -webkit-backdrop-filter: none !important;' +
      '  backdrop-filter: none !important;' +
      '  background: rgba(2, 6, 16, 0.86) !important;' +
      '  transform: translate3d(0, 0, 0) !important;' +
      '  transition: none !important;' +
      '}' +
      '.lgn {' +
      '  z-index: 2147482001 !important;' +
      '  max-height: calc(100vh - 28px) !important;' +
      '  max-height: calc(100dvh - 28px) !important;' +
      '  overflow-y: auto !important;' +
      '  background: #18191d !important;' +
      '  box-shadow: none !important;' +
      '  transition: none !important;' +
      '}' +
      '.lgn.is-open {' +
      '  opacity: 1 !important;' +
      '  visibility: visible !important;' +
      '  transform: translate3d(-50%, -50%, 0) !important;' +
      '  -webkit-transform: translate3d(-50%, -50%, 0) !important;' +
      '}' +
      '.sheet-bg {' +
      '  z-index: 2147482000 !important;' +
      '  -webkit-backdrop-filter: none !important;' +
      '  backdrop-filter: none !important;' +
      '  background: rgba(2, 8, 14, 0.86) !important;' +
      '  transform: translate3d(0, 0, 0) !important;' +
      '  transition: none !important;' +
      '}' +
      '.sheet {' +
      '  z-index: 2147482001 !important;' +
      '  box-shadow: none !important;' +
      '  transition: none !important;' +
      '}' +
      '.sheet.is-open {' +
      '  opacity: 1 !important;' +
      '  visibility: visible !important;' +
      '  transform: translate3d(-50%, 0, 0) !important;' +
      '  -webkit-transform: translate3d(-50%, 0, 0) !important;' +
      '}';
    (document.head || document.documentElement).appendChild(style);
  }
})();
"""

/**
 * Clean full-screen WebView with subtle pull-to-refresh at the very top of the page.
 */
@SuppressLint("ViewConstructor")
class StoreWebView(
    context: Context,
    private val onPullDistanceChanged: (Float) -> Unit,
    private val onPullTriggered: () -> Unit,
) : WebView(context) {

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val refreshTriggerPx = 180f * resources.displayMetrics.density / 2.5f
    private var startY = 0f
    private var startX = 0f
    private var isPulling = false
    private var currentPull = 0f

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startY = event.rawY
                startX = event.rawX
                isPulling = false
                currentPull = 0f
            }

            MotionEvent.ACTION_MOVE -> {
                val dy = event.rawY - startY
                val dx = event.rawX - startX
                if (!isPulling && scrollY == 0 && !canScrollVertically(-1) && dy > touchSlop * 3f && abs(dy) > abs(dx) * 2f) {
                    isPulling = true
                }
                if (isPulling) {
                    if (dy <= 0f || scrollY > 0) {
                        isPulling = false
                        currentPull = 0f
                        onPullDistanceChanged(0f)
                    } else {
                        currentPull = (dy * 0.45f).coerceIn(0f, refreshTriggerPx * 1.35f)
                        onPullDistanceChanged((currentPull / refreshTriggerPx).coerceIn(0f, 1.2f))
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isPulling) {
                    if (currentPull >= refreshTriggerPx) {
                        onPullTriggered()
                    }
                    isPulling = false
                    currentPull = 0f
                    onPullDistanceChanged(0f)
                }
            }
        }
        return super.onTouchEvent(event)
    }
}

@SuppressLint("SetJavaScriptEnabled")
fun configureStoreWebView(
    webView: StoreWebView,
    context: Context,
    onPageStarted: (String) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onPageFinished: (String) -> Unit,
    onMainFrameError: () -> Unit,
    onSecurityError: () -> Unit,
    onFileChooserRequested: (ValueCallback<Array<Uri>>, Array<String>) -> Unit,
) {
    webView.setBackgroundColor(HIRALY_OBSIDIAN_INT)
    webView.isVerticalScrollBarEnabled = false
    webView.isHorizontalScrollBarEnabled = false
    webView.overScrollMode = View.OVER_SCROLL_NEVER

    val settings = webView.settings
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.databaseEnabled = true
    settings.useWideViewPort = true
    settings.loadWithOverviewMode = true
    settings.setSupportZoom(false)
    settings.builtInZoomControls = false
    settings.displayZoomControls = false
    settings.textZoom = 100
    settings.cacheMode = WebSettings.LOAD_DEFAULT
    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
    settings.mediaPlaybackRequiresUserGesture = false
    settings.setSupportMultipleWindows(true)
    settings.javaScriptCanOpenWindowsAutomatically = true
    settings.allowFileAccess = false
    settings.allowContentAccess = true

    // Match standard mobile Chrome rendering behavior (remove WebView '; wv' token)
    val defaultUa = settings.userAgentString
    if (defaultUa.contains("; wv")) {
        settings.userAgentString = defaultUa.replace("; wv", "")
    }

    val cookieManager = CookieManager.getInstance()
    cookieManager.setAcceptCookie(true)
    cookieManager.setAcceptThirdPartyCookies(webView, true)

    webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
        ExternalLinkHandler.enqueueDownload(context, url, userAgent, contentDisposition, mimeType)
    }

    webView.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?,
        ): Boolean {
            val uri = request?.url ?: return false
            return if (ExternalLinkHandler.shouldOpenExternally(uri)) {
                ExternalLinkHandler.openExternalUri(context, uri)
                true
            } else {
                false
            }
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            url?.let(onPageStarted)
        }

        override fun onPageCommitVisible(view: WebView?, url: String?) {
            super.onPageCommitVisible(view, url)
            view?.evaluateJavascript(HIRALY_CLEAN_APP_JS, null)
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            view?.evaluateJavascript(HIRALY_CLEAN_APP_JS, null)
            CookieManager.getInstance().flush()
            onPageFinished(url.orEmpty())
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?,
        ) {
            super.onReceivedError(view, request, error)
            if (request?.isForMainFrame == true) {
                val code = error?.errorCode ?: -1
                val desc = error?.description?.toString().orEmpty()
                if (code != ERROR_UNKNOWN && desc != "net::ERR_ABORTED") {
                    onMainFrameError()
                }
            }
        }

        override fun onReceivedSslError(
            view: WebView?,
            handler: SslErrorHandler?,
            error: SslError?,
        ) {
            handler?.cancel()
            onSecurityError()
        }
    }

    webView.webChromeClient = object : WebChromeClient() {
        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
            if (consoleMessage != null && consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                Log.w(TAG, "${consoleMessage.message()} (${consoleMessage.sourceId()}:${consoleMessage.lineNumber()})")
            }
            return super.onConsoleMessage(consoleMessage)
        }

        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            super.onProgressChanged(view, newProgress)
            onProgressChanged(newProgress)
        }

        override fun onCreateWindow(
            view: WebView?,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message?,
        ): Boolean {
            val targetUrl = view?.hitTestResult?.extra
            if (!targetUrl.isNullOrBlank()) {
                val uri = runCatching { Uri.parse(targetUrl) }.getOrNull()
                if (uri != null && ExternalLinkHandler.shouldOpenExternally(uri)) {
                    ExternalLinkHandler.openExternalUri(context, uri)
                } else {
                    view.loadUrl(targetUrl)
                }
                return false
            }

            val tempWebView = WebView(context)
            tempWebView.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    temp: WebView?,
                    request: WebResourceRequest?,
                ): Boolean {
                    val uri = request?.url ?: return true
                    if (ExternalLinkHandler.shouldOpenExternally(uri)) {
                        ExternalLinkHandler.openExternalUri(context, uri)
                    } else {
                        view?.loadUrl(uri.toString())
                    }
                    temp?.destroy()
                    return true
                }
            }
            val transport = resultMsg?.obj as? WebView.WebViewTransport
            transport?.webView = tempWebView
            resultMsg?.sendToTarget()
            return true
        }

        override fun onShowFileChooser(
            webView: WebView?,
            filePathCallback: ValueCallback<Array<Uri>>?,
            fileChooserParams: FileChooserParams?,
        ): Boolean {
            val callback = filePathCallback ?: return false
            val acceptTypes = fileChooserParams?.acceptTypes
                ?.filter { it.isNotBlank() }
                ?.flatMap { it.split(",") }
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?.toTypedArray()
                ?.ifEmpty { arrayOf("image/*", "application/pdf") }
                ?: arrayOf("image/*", "application/pdf")

            onFileChooserRequested(callback, acceptTypes)
            return true
        }

        override fun onJsAlert(
            view: WebView?,
            url: String?,
            message: String?,
            result: JsResult?,
        ): Boolean {
            AlertDialog.Builder(context)
                .setMessage(message.orEmpty())
                .setPositiveButton(android.R.string.ok) { _, _ -> result?.confirm() }
                .setOnCancelListener { result?.cancel() }
                .show()
            return true
        }

        override fun onJsConfirm(
            view: WebView?,
            url: String?,
            message: String?,
            result: JsResult?,
        ): Boolean {
            AlertDialog.Builder(context)
                .setMessage(message.orEmpty())
                .setPositiveButton(android.R.string.ok) { _, _ -> result?.confirm() }
                .setNegativeButton(android.R.string.cancel) { _, _ -> result?.cancel() }
                .setOnCancelListener { result?.cancel() }
                .show()
            return true
        }
    }
}
