package com.example.ui.store

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Message
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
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

/**
 * Lightweight native-app bridge script injected safely into the WebView:
 * 1) Suppresses browser-only PWA "Install App" / "Add to Home Screen" prompts & banners
 *    by reporting standalone app mode and intercepting beforeinstallprompt.
 * 2) Fixes Android Chromium WebView clipping on fixed-position modals/popups (such as
 *    login forms and product server selectors) caused by backdrop-filter + overflow layers.
 * 3) Keeps scrollbars & tap-highlight flashes hidden without altering html/body layout.
 * 4) Reports open modal state to native pull-to-refresh so scrolling inside popups never
 *    accidentally reloads the page.
 */
private const val HIRALY_NATIVE_BRIDGE_JS = """
(function() {
  if (!window.__hiralyCoreReady) {
    window.__hiralyCoreReady = true;

    // 1. Block browser PWA install prompts before site scripts can show them
    try {
      window.addEventListener('beforeinstallprompt', function(e) {
        e.preventDefault();
        e.stopImmediatePropagation();
        return false;
      }, true);
    } catch (_) {}

    // 2. Report standalone native-app display mode so PWA plugins stay hidden automatically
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

    // 3. Minimal non-destructive native CSS (do NOT set overscroll-behavior on html/body!)
    var styleId = 'hiraly-native-style';
    if (!document.getElementById(styleId)) {
      var style = document.createElement('style');
      style.id = styleId;
      style.textContent =
        '* { -webkit-tap-highlight-color: transparent !important; }' +
        '::-webkit-scrollbar { display: none !important; width: 0 !important; height: 0 !important; }' +
        '.superpwa-sticky-banner, #superpwa-sticky-banner,' +
        '.pwaforwp-add-via-class, .pwaforwp-sticky-banner, #pwaforwp-add-to-home-click,' +
        '.pwa-install-btn, #pwa-install-btn, .pwa-install-banner, #pwa-install-banner,' +
        '.pwa-install-popup, #pwa-install-popup, .pwa-banner, #pwa-banner,' +
        '.pwa-prompt, #pwa-prompt, .pwa-floating-btn, #pwa-floating-btn,' +
        '.a2hs-prompt, #a2hs-prompt, .add-to-homescreen, #add-to-homescreen,' +
        '.ath-container, #pwahub-prompt, [data-pwa-install], [data-install-pwa],' +
        '.install-app-banner, #install-app-banner, .install-app-prompt, #install-app-prompt,' +
        '.app-install-banner, #app-install-banner, .hiraly-pwa-banner {' +
        '  display: none !important; visibility: hidden !important; pointer-events: none !important;' +
        '}';
      (document.head || document.documentElement).appendChild(style);
    }
  }

  var safeSkipRe = /(login|log in|sign\s*in|register|sign\s*up|server|product|checkout|cart|order|payment|recharge|top\s*up|diamond|uid|price)/i;
  var pwaAttrRe = /(^|[-_\s])(pwa|a2hs|homescreen|home-screen|install-app|app-install|installapp|add-to-home|superpwa|pwaforwp|install-prompt|install-banner|install-btn)([-_\s]|$)/i;
  var pwaTextRe = /^(install(\s+the)?\s+(app|hiraly|pwa)|add\s+to\s+home\s*screen|get\s+the\s+app|download\s+app|অ্যাপ\s+ইনস্টল(\s+করুন)?|ইনস্টল\s+অ্যাপ|হোম\s*স্ক্রিনে\s*যুক্ত\s*করুন)$/i;

  function hideElement(el) {
    if (!el || el.dataset.hiralyHidden === '1') return;
    el.dataset.hiralyHidden = '1';
    el.style.setProperty('display', 'none', 'important');
    el.style.setProperty('visibility', 'hidden', 'important');
    el.style.setProperty('pointer-events', 'none', 'important');
  }

  function sweepPwaElements() {
    var nodes = document.querySelectorAll('div, section, aside, button, a, footer');
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (!el || el.dataset.hiralyHidden === '1') continue;
      if (el.tagName === 'BODY' || el.tagName === 'HTML') continue;

      var idCls = ((el.id || '') + ' ' + (typeof el.className === 'string' ? el.className : '')).toLowerCase();
      var txt = (el.textContent || '').replace(/\s+/g, ' ').trim();
      var rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;

      // Never hide full-screen content or anything related to login/products/servers
      if (rect && rect.height > 260 && (el.tagName === 'DIV' || el.tagName === 'SECTION')) {
        if (!pwaAttrRe.test(idCls)) continue;
      }

      if (pwaAttrRe.test(idCls) && !safeSkipRe.test(idCls)) {
        // Also double check it isn't a huge wrapper containing products or login
        if (txt.length < 220 && !safeSkipRe.test(txt)) {
          hideElement(el);
          continue;
        }
      }

      // Match small floating PWA install banners/buttons by exact text
      if (txt.length > 0 && txt.length <= 48 && pwaTextRe.test(txt)) {
        hideElement(el);
        continue;
      }

      // Match compact install-prompt containers with an install button/label inside
      if (rect && rect.height > 0 && rect.height <= 140 && txt.length > 0 && txt.length <= 160) {
        if (/(install\s+(this\s+)?app|add\s+to\s+home\s*screen|অ্যাপ\s+ইনস্টল|হোম\s*স্ক্রিনে)/i.test(txt) && !safeSkipRe.test(txt)) {
          var cs = window.getComputedStyle(el);
          if (cs.position === 'fixed' || cs.position === 'sticky' || pwaAttrRe.test(idCls)) {
            hideElement(el);
          }
        }
      }
    }
  }

  function fixOpenModals() {
    var vh = window.innerHeight || document.documentElement.clientHeight || 700;
    var vw = window.innerWidth || document.documentElement.clientWidth || 360;
    var modalOpen = false;

    var candidates = document.querySelectorAll('div, section, form, aside, [role="dialog"], [aria-modal="true"]');
    for (var i = 0; i < candidates.length; i++) {
      var el = candidates[i];
      if (!el || el.dataset.hiralyHidden === '1') continue;
      var cs = window.getComputedStyle(el);
      if (cs.display === 'none' || cs.visibility === 'hidden' || parseFloat(cs.opacity || '1') === 0) continue;

      var isFixedOverlay = (cs.position === 'fixed');
      var rect = el.getBoundingClientRect();

      if (isFixedOverlay && rect.width >= vw * 0.7 && rect.height >= vh * 0.5) {
        var z = parseInt(cs.zIndex || '0', 10);
        var hasBackdrop = (cs.backdropFilter && cs.backdropFilter !== 'none') ||
                          (cs.webkitBackdropFilter && cs.webkitBackdropFilter !== 'none');
        var roleOrCls = ((el.getAttribute('role') || '') + ' ' + (el.id || '') + ' ' + (typeof el.className === 'string' ? el.className : '')).toLowerCase();
        var looksLikeModal = el.getAttribute('role') === 'dialog' ||
                             el.getAttribute('aria-modal') === 'true' ||
                             /(modal|popup|dialog|sheet|lightbox|overlay|drawer|login|auth|server)/i.test(roleOrCls);

        if ((looksLikeModal || hasBackdrop) && z >= 10) {
          modalOpen = true;

          // Replace backdrop-filter with crisp dark scrim to avoid Chromium WebView modal clipping bug
          if (hasBackdrop) {
            el.style.setProperty('backdrop-filter', 'none', 'important');
            el.style.setProperty('-webkit-backdrop-filter', 'none', 'important');
            var bg = cs.backgroundColor || '';
            if (!bg || bg === 'transparent' || bg === 'rgba(0, 0, 0, 0)') {
              el.style.setProperty('background-color', 'rgba(8, 2, 18, 0.88)', 'important');
            } else {
              var alphaMatch = bg.match(/rgba\([^,]+,[^,]+,[^,]+,\s*([\d.]+)\)/);
              if (alphaMatch && parseFloat(alphaMatch[1]) < 0.75) {
                el.style.setProperty('background-color', 'rgba(8, 2, 18, 0.88)', 'important');
              }
            }
          }

          // Allow tall modals to scroll cleanly and never clip below header
          if (cs.overflowY === 'hidden') {
            el.style.setProperty('overflow-y', 'auto', 'important');
            el.style.setProperty('-webkit-overflow-scrolling', 'touch', 'important');
          }

          // Fix inner modal cards that get vertically clipped by flex/overflow/backdrop bugs
          var children = el.children;
          for (var c = 0; c < children.length; c++) {
            var child = children[c];
            var ccs = window.getComputedStyle(child);
            if (ccs.display === 'none' || ccs.visibility === 'hidden') continue;
            var crect = child.getBoundingClientRect();
            var cHasBackdrop = (ccs.backdropFilter && ccs.backdropFilter !== 'none') ||
                               (ccs.webkitBackdropFilter && ccs.webkitBackdropFilter !== 'none');
            if (cHasBackdrop) {
              child.style.setProperty('backdrop-filter', 'none', 'important');
              child.style.setProperty('-webkit-backdrop-filter', 'none', 'important');
            }
            if (child.scrollHeight > crect.height + 24 && crect.height > 0 && crect.height < vh * 0.75) {
              child.style.setProperty('height', 'auto', 'important');
              child.style.setProperty('max-height', Math.floor(vh * 0.88) + 'px', 'important');
              child.style.setProperty('overflow-y', 'auto', 'important');
              child.style.setProperty('flex-shrink', '0', 'important');
            }
            // Also check one level deeper (common WordPress popup wrapper -> content card)
            if (child.children && child.children.length > 0 && child.children.length <= 4) {
              for (var g = 0; g < child.children.length; g++) {
                var gc = child.children[g];
                var gccs = window.getComputedStyle(gc);
                var gcrect = gc.getBoundingClientRect();
                if (gc.scrollHeight > gcrect.height + 24 && gcrect.height > 0 && gcrect.height < vh * 0.75) {
                  gc.style.setProperty('height', 'auto', 'important');
                  gc.style.setProperty('max-height', Math.floor(vh * 0.85) + 'px', 'important');
                  gc.style.setProperty('overflow-y', 'auto', 'important');
                  gc.style.setProperty('flex-shrink', '0', 'important');
                }
                if ((gccs.backdropFilter && gccs.backdropFilter !== 'none') ||
                    (gccs.webkitBackdropFilter && gccs.webkitBackdropFilter !== 'none')) {
                  gc.style.setProperty('backdrop-filter', 'none', 'important');
                  gc.style.setProperty('-webkit-backdrop-filter', 'none', 'important');
                }
              }
            }
          }
        }
      }
    }

    // Standalone centered fixed modal dialog box (without full-screen backdrop wrapper)
    if (!modalOpen) {
      for (var j = 0; j < candidates.length; j++) {
        var box = candidates[j];
        if (!box || box.dataset.hiralyHidden === '1') continue;
        var bcs = window.getComputedStyle(box);
        if (bcs.position !== 'fixed' || bcs.display === 'none' || bcs.visibility === 'hidden') continue;
        var brole = ((box.getAttribute('role') || '') + ' ' + (box.id || '') + ' ' + (typeof box.className === 'string' ? box.className : '')).toLowerCase();
        if (box.getAttribute('role') === 'dialog' || box.getAttribute('aria-modal') === 'true' || /(modal|popup|dialog|login|auth|server)/i.test(brole)) {
          var brect = box.getBoundingClientRect();
          if (brect.width > 120 && brect.height > 20) {
            modalOpen = true;
            if ((bcs.backdropFilter && bcs.backdropFilter !== 'none') ||
                (bcs.webkitBackdropFilter && bcs.webkitBackdropFilter !== 'none')) {
              box.style.setProperty('backdrop-filter', 'none', 'important');
              box.style.setProperty('-webkit-backdrop-filter', 'none', 'important');
            }
            if (box.scrollHeight > brect.height + 24 && brect.height < vh * 0.78) {
              box.style.setProperty('height', 'auto', 'important');
              box.style.setProperty('max-height', Math.floor(vh * 0.88) + 'px', 'important');
              box.style.setProperty('overflow-y', 'auto', 'important');
            }
          }
        }
      }
    }

    window.__hiralyModalOpen = modalOpen;
    try {
      if (window.HiralyBridge && window.HiralyBridge.setModalOpen) {
        window.HiralyBridge.setModalOpen(modalOpen);
      }
    } catch (_) {}
  }

  function runSweep() {
    try { sweepPwaElements(); } catch (_) {}
    try { fixOpenModals(); } catch (_) {}
  }

  runSweep();
  setTimeout(runSweep, 450);
  setTimeout(runSweep, 1400);

  if (!window.__hiralyObserverAttached && window.MutationObserver && document.documentElement) {
    window.__hiralyObserverAttached = true;
    var scheduled = false;
    var observer = new MutationObserver(function() {
      if (scheduled) return;
      scheduled = true;
      setTimeout(function() {
        scheduled = false;
        runSweep();
      }, 90);
    });
    observer.observe(document.documentElement, {
      childList: true,
      subtree: true,
      attributes: true,
      attributeFilter: ['class', 'style', 'open', 'aria-hidden']
    });
  }
})();
"""

/**
 * Custom full-screen WebView container with pull-to-refresh guarded so scrolling inside
 * open modals/popups never triggers a page reload.
 */
@SuppressLint("ViewConstructor")
class StoreWebView(
    context: Context,
    private val onPullDistanceChanged: (Float) -> Unit,
    private val onPullTriggered: () -> Unit,
) : WebView(context) {

    @Volatile
    var isModalOpen: Boolean = false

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
                if (isModalOpen) {
                    if (isPulling) {
                        isPulling = false
                        currentPull = 0f
                        onPullDistanceChanged(0f)
                    }
                    return super.onTouchEvent(event)
                }
                val dy = event.rawY - startY
                val dx = event.rawX - startX
                if (!isPulling && scrollY == 0 && !canScrollVertically(-1) && dy > touchSlop * 2.5f && abs(dy) > abs(dx) * 1.8f) {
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
                    if (currentPull >= refreshTriggerPx && !isModalOpen) {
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

private class HiralyJsBridge(private val webView: StoreWebView) {
    @JavascriptInterface
    fun setModalOpen(open: Boolean) {
        webView.isModalOpen = open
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
    webView.addJavascriptInterface(HiralyJsBridge(webView), "HiralyBridge")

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
    if (!settings.userAgentString.contains("HiralyApp")) {
        settings.userAgentString = "${settings.userAgentString} HiralyApp/1.0"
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
            webView.isModalOpen = false
            view?.evaluateJavascript(HIRALY_NATIVE_BRIDGE_JS, null)
            url?.let(onPageStarted)
        }

        override fun onPageCommitVisible(view: WebView?, url: String?) {
            super.onPageCommitVisible(view, url)
            view?.evaluateJavascript(HIRALY_NATIVE_BRIDGE_JS, null)
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            view?.evaluateJavascript(HIRALY_NATIVE_BRIDGE_JS, null)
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
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            super.onProgressChanged(view, newProgress)
            if (newProgress >= 35) {
                view?.evaluateJavascript(HIRALY_NATIVE_BRIDGE_JS, null)
            }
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
