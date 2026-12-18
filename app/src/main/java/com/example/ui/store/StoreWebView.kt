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
private const val TAG = "HiralyWeb"

/**
 * Early non-destructive script: blocks PWA install prompts, reports standalone app mode,
 * hides scrollbars/tap flashes, and prevents WebView backdrop-filter clipping on overlays.
 */
private const val HIRALY_EARLY_JS = """
(function() {
  if (window.__hiralyEarlyReady === 3) return;
  window.__hiralyEarlyReady = 3;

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

  var styleId = 'hiraly-native-style-v3';
  if (!document.getElementById(styleId)) {
    ['hiraly-native-style', 'hiraly-native-style-v2'].forEach(function(id) {
      var old = document.getElementById(id);
      if (old && old.parentNode) old.parentNode.removeChild(old);
    });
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
      '}' +
      '[class*="modal"], [class*="popup"], [class*="dialog"], [role="dialog"], [aria-modal="true"] {' +
      '  backdrop-filter: none !important; -webkit-backdrop-filter: none !important;' +
      '}';
    (document.head || document.documentElement).appendChild(style);
  }
})();
"""

/**
 * Full DOM enhancement script:
 * 1) Surgically hides browser-only PWA "Install App" banners (strictly protects header/nav/menus/modals).
 * 2) Fixes clipped fixed modals/popups (login form, product server selector) against WebView bugs.
 * 3) Reliably rescues the header mobile dropdown menu whenever the hamburger button toggles to X
 *    and Android WebView leaves the menu panel hidden, collapsed, clipped, or painted behind content.
 *    Leaves the menu untouched if the site already displayed it properly.
 */
private const val HIRALY_DOM_FIX_JS = """
(function() {
  var neverHideTagRe = /^(BODY|HTML|HEADER|NAV|MAIN|FORM|UL|OL|LI)$/;
  var neverHideAttrRe = /(menu|drawer|dropdown|navbar|nav-|navigation|sidebar|header|masthead|modal|popup|dialog|login|log-in|signin|sign-in|register|signup|server|product|checkout|cart|order|payment|recharge|topup|top-up|diamond|uid|price|slider|banner-carousel|hero|recently|arrival|hot-item)/i;
  var pwaAttrRe = /(^|[-_\s])(pwa|a2hs|homescreen|home-screen|install-app|app-install|installapp|add-to-home|superpwa|pwaforwp|install-prompt|install-banner|install-btn)([-_\s]|$)/i;
  var pwaTextRe = /^(install(\s+the)?\s+(app|hiraly|pwa)|add\s+to\s+home\s*screen|get\s+the\s+app|download\s+app|অ্যাপ\s+ইনস্টল(\s+করুন)?|ইনস্টল\s+অ্যাপ|হোম\s*স্ক্রিনে\s*যুক্ত\s*করুন)$/i;

  function isTransparentOrWeakBg(bg) {
    if (!bg || bg === 'transparent' || bg === 'rgba(0, 0, 0, 0)') return true;
    var m = bg.match(/rgba\([^,]+,[^,]+,[^,]+,\s*([\d.]+)\)/);
    return m ? parseFloat(m[1]) < 0.78 : false;
  }

  function hasProtectedAncestor(el) {
    var cur = el;
    var depth = 0;
    while (cur && depth < 6) {
      if (cur.tagName === 'HEADER' || cur.tagName === 'NAV') return true;
      var role = (cur.getAttribute && cur.getAttribute('role')) || '';
      if (role === 'menu' || role === 'navigation' || role === 'dialog') return true;
      var info = ((cur.id || '') + ' ' + (typeof cur.className === 'string' ? cur.className : '')).toLowerCase();
      if (/(mobile-menu|nav-menu|menu-drawer|dropdown|site-header|masthead)/.test(info)) return true;
      cur = cur.parentElement;
      depth++;
    }
    return false;
  }

  function hidePwaElement(el) {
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
      if (neverHideTagRe.test(el.tagName)) continue;
      if (hasProtectedAncestor(el)) continue;

      var idCls = ((el.id || '') + ' ' + (typeof el.className === 'string' ? el.className : '')).toLowerCase();
      var txt = (el.textContent || '').replace(/\s+/g, ' ').trim();
      if (neverHideAttrRe.test(idCls) && !pwaAttrRe.test(idCls)) continue;

      var rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
      if (rect && rect.height > 200 && (el.tagName === 'DIV' || el.tagName === 'SECTION')) continue;

      if (pwaAttrRe.test(idCls)) {
        if (txt.length < 220 && !/(top\s*up|login|sign\s*in|gift\s*card|subscriptions|faqs|shop)/i.test(txt)) {
          hidePwaElement(el);
          continue;
        }
      }

      if (txt.length > 0 && txt.length <= 44 && pwaTextRe.test(txt)) {
        hidePwaElement(el);
        continue;
      }

      if (rect && rect.height > 0 && rect.height <= 145 && txt.length > 0 && txt.length <= 155) {
        if (/(install\s+(this\s+)?app|add\s+to\s+home\s*screen|for\s+a\s+faster\s+experience|অ্যাপ\s+ইনস্টল|হোম\s*স্ক্রিনে)/i.test(txt) &&
            !/(top\s*up|shop|gift\s*card|login|sign\s*in|server|product|checkout)/i.test(txt)) {
          var cs = window.getComputedStyle(el);
          if (cs.position === 'fixed' || cs.position === 'sticky' || pwaAttrRe.test(idCls)) {
            hidePwaElement(el);
          }
        }
      }
    }
  }

  function findHeaderElement() {
    var h = document.querySelector('header, [role="banner"], .site-header, #masthead');
    if (h) return h;
    // Fallback: locate top-most bar containing the HIRALY logo or login button
    var all = document.querySelectorAll('div, nav');
    for (var i = 0; i < all.length; i++) {
      var r = all[i].getBoundingClientRect();
      if (r.top <= 4 && r.height >= 44 && r.height <= 96 && r.width >= window.innerWidth * 0.85) {
        return all[i];
      }
    }
    return null;
  }

  function findMobileMenuContainer() {
    // 1. Direct semantic / attribute candidates containing multiple nav links
    var preferred = document.querySelectorAll(
      'nav, [role="menu"], [class*="mobile-menu"], [class*="nav-menu"], [class*="menu-drawer"], ' +
      '[class*="dropdown-menu"], [class*="offcanvas"], [id*="mobile-menu"], [id*="mobileMenu"], ' +
      '[id*="nav-menu"], [id*="dropdown"], ul.menu, .menu-wrapper, div, ul'
    );

    var best = null;
    var bestScore = -1;
    var navKeywords = ['home', 'shop', 'top up', 'gift card', 'subscription', 'blog', 'faq'];

    for (var i = 0; i < preferred.length; i++) {
      var el = preferred[i];
      if (!el || el.tagName === 'BODY' || el.tagName === 'HTML' || el.tagName === 'MAIN') continue;
      if (el.tagName === 'HEADER') continue;

      var links = el.querySelectorAll('a');
      if (links.length < 3 || links.length > 24) continue;

      var text = (el.textContent || '').toLowerCase();
      if (text.length > 420) continue;

      var matches = 0;
      for (var k = 0; k < navKeywords.length; k++) {
        if (text.indexOf(navKeywords[k]) !== -1) matches++;
      }
      if (matches < 3) continue;

      // Prefer the tightest container that wraps the navigation items (not giant page wrappers)
      var score = matches * 100 - el.querySelectorAll('*').length;
      if (el.tagName === 'NAV' || el.tagName === 'UL') score += 30;
      var cls = ((el.id || '') + ' ' + (typeof el.className === 'string' ? el.className : '')).toLowerCase();
      if (/(mobile|drawer|dropdown|menu|nav)/.test(cls)) score += 40;

      if (score > bestScore) {
        bestScore = score;
        best = el;
      }
    }
    return best;
  }

  function closeHiralyMenuPanel(alsoToggleSiteBtn) {
    var panel = document.getElementById('hiraly-menu-panel');
    if (panel && panel.parentNode) panel.parentNode.removeChild(panel);
    var scrim = document.getElementById('hiraly-menu-scrim');
    if (scrim && scrim.parentNode) scrim.parentNode.removeChild(scrim);
    window.__hiralyMenuPanelOpen = false;
    updateModalState(false);

    if (alsoToggleSiteBtn && window.__hiralyLastMenuBtn && window.__hiralyLastMenuBtn.click) {
      window.__hiralyIgnoreClick = true;
      try { window.__hiralyLastMenuBtn.click(); } catch (_) {}
      setTimeout(function() { window.__hiralyIgnoreClick = false; }, 120);
    }
  }

  function extractMenuLinks(menuEl) {
    var items = [];
    var seen = {};
    if (!menuEl) return items;

    var anchors = menuEl.querySelectorAll('a[href]');
    for (var i = 0; i < anchors.length; i++) {
      var a = anchors[i];
      var label = (a.textContent || '').replace(/\s+/g, ' ').trim();
      var href = a.getAttribute('href') || '';
      if (!label || !href || label.length > 48) continue;
      if (/(install\s+app|add\s+to\s+home|pwa)/i.test(label)) continue;

      var key = label.toLowerCase() + '|' + href;
      if (seen[key]) continue;
      seen[key] = true;
      items.push({ label: label, href: a.href || href });
    }
    return items;
  }

  function openHiralyMenuPanel(menuEl, headerEl) {
    var links = extractMenuLinks(menuEl);
    if (!links || links.length === 0) {
      closeHiralyMenuPanel(false);
      return;
    }

    // Remove any previous instance cleanly before rebuilding
    closeHiralyMenuPanel(false);

    var headerBottom = 60;
    if (headerEl) {
      var hr = headerEl.getBoundingClientRect();
      if (hr.bottom >= 40 && hr.bottom <= 120) headerBottom = Math.round(hr.bottom);
    }

    var scrim = document.createElement('div');
    scrim.id = 'hiraly-menu-scrim';
    scrim.style.cssText =
      'position:fixed;top:' + headerBottom + 'px;left:0;right:0;bottom:0;' +
      'background:rgba(5,1,12,0.62);z-index:2147483640;margin:0;padding:0;border:0;';
    scrim.addEventListener('click', function() {
      window.__hiralyMenuWantOpen = false;
      closeHiralyMenuPanel(true);
    });

    var panel = document.createElement('div');
    panel.id = 'hiraly-menu-panel';
    panel.setAttribute('role', 'menu');
    panel.style.cssText =
      'position:fixed;top:' + headerBottom + 'px;left:0;right:0;' +
      'max-height:calc(100vh - ' + headerBottom + 'px - 24px);overflow-y:auto;' +
      'background:#0F0622;border-top:1px solid rgba(217,70,239,0.22);' +
      'border-bottom:1px solid rgba(168,85,247,0.38);' +
      'box-shadow:0 20px 44px rgba(0,0,0,0.72);' +
      'z-index:2147483647;padding:6px 0 8px 0;margin:0;' +
      'display:flex;flex-direction:column;font-family:system-ui,-apple-system,sans-serif;' +
      'opacity:1;visibility:visible;pointer-events:auto;';

    var currentPath = (window.location.pathname || '/').replace(/\/+$/, '') || '/';

    for (var i = 0; i < links.length; i++) {
      (function(item, idx) {
        var link = document.createElement('a');
        link.href = item.href;
        link.textContent = item.label;

        var itemPath = '/';
        try {
          var u = new URL(item.href, window.location.href);
          itemPath = (u.pathname || '/').replace(/\/+$/, '') || '/';
        } catch (_) {}
        var isActive = (itemPath === currentPath);

        link.style.cssText =
          'display:flex;align-items:center;min-height:48px;padding:12px 22px;' +
          'text-decoration:none;font-size:16px;font-weight:' + (isActive ? '600' : '500') + ';' +
          'color:' + (isActive ? '#C084FC' : '#F8F5FF') + ';' +
          'background:' + (isActive ? 'rgba(168,85,247,0.08)' : 'transparent') + ';' +
          'border-bottom:' + (idx < links.length - 1 ? '1px solid rgba(255,255,255,0.06)' : 'none') + ';' +
          '-webkit-tap-highlight-color:transparent;box-sizing:border-box;width:100%;';

        link.addEventListener('click', function() {
          window.__hiralyMenuWantOpen = false;
          closeHiralyMenuPanel(false);
        });
        panel.appendChild(link);
      })(links[i], i);
    }

    document.body.appendChild(scrim);
    document.body.appendChild(panel);
    window.__hiralyMenuPanelOpen = true;
    updateModalState(true);
  }

  function isMenuActuallyOnTop(menuEl, headerBottom) {
    if (!menuEl) return false;
    var cs = window.getComputedStyle(menuEl);
    var r = menuEl.getBoundingClientRect();
    if (cs.display === 'none' || cs.visibility === 'hidden' || parseFloat(cs.opacity || '1') <= 0.6) {
      return false;
    }
    if (r.height < 120 || r.bottom <= headerBottom + 60 || r.top >= window.innerHeight) {
      return false;
    }
    // Verify the menu is actually painted on top and not trapped behind page content
    var probeX = Math.max(20, Math.min(window.innerWidth - 20, Math.round(r.left + r.width * 0.5)));
    var probeY = Math.max(headerBottom + 12, Math.min(window.innerHeight - 20, Math.round(r.top + 48)));
    var topEl = document.elementFromPoint(probeX, probeY);
    if (!topEl) return false;
    return menuEl.contains(topEl) || topEl === menuEl;
  }

  function checkAndFixMenuAfterToggle() {
    if (!window.__hiralyMenuWantOpen) {
      closeHiralyMenuPanel(false);
      return;
    }

    var menuEl = findMobileMenuContainer();
    var headerEl = findHeaderElement();
    var headerBottom = 60;
    if (headerEl) {
      var hr = headerEl.getBoundingClientRect();
      if (hr.bottom >= 40 && hr.bottom <= 120) headerBottom = Math.round(hr.bottom);
    }

    if (!menuEl) {
      // Fallback: never leave a blank scrim if no nav menu exists
      closeHiralyMenuPanel(false);
      return;
    }

    // If the site's native menu rendered cleanly on top, leave it untouched!
    if (isMenuActuallyOnTop(menuEl, headerBottom)) {
      closeHiralyMenuPanel(false);
      updateModalState(true);
      return;
    }

    // Otherwise render the real site links cleanly directly on document.body above everything
    openHiralyMenuPanel(menuEl, headerEl);
  }

  function fixOpenModals() {
    var vh = window.innerHeight || document.documentElement.clientHeight || 700;
    var vw = window.innerWidth || document.documentElement.clientWidth || 360;
    var modalOpen = !!window.__hiralyMenuPanelOpen;

    var candidates = document.querySelectorAll('div, section, form, aside, [role="dialog"], [aria-modal="true"]');
    for (var i = 0; i < candidates.length; i++) {
      var el = candidates[i];
      if (!el || el.dataset.hiralyHidden === '1') continue;
      if (el.id === 'hiraly-menu-scrim' || el.id === 'hiraly-menu-panel') {
        modalOpen = true;
        continue;
      }

      var cs = window.getComputedStyle(el);
      if (cs.display === 'none' || cs.visibility === 'hidden' || parseFloat(cs.opacity || '1') === 0) continue;
      if (cs.position !== 'fixed') continue;

      var rect = el.getBoundingClientRect();
      var z = parseInt(cs.zIndex || '0', 10);
      var hasBackdrop = (cs.backdropFilter && cs.backdropFilter !== 'none') ||
                        (cs.webkitBackdropFilter && cs.webkitBackdropFilter !== 'none');
      var info = ((el.getAttribute('role') || '') + ' ' + (el.id || '') + ' ' + (typeof el.className === 'string' ? el.className : '')).toLowerCase();
      var isModal = el.getAttribute('role') === 'dialog' ||
                    el.getAttribute('aria-modal') === 'true' ||
                    /(modal|popup|dialog|sheet|lightbox|overlay|login|auth|server)/i.test(info);

      if (rect.width >= vw * 0.7 && rect.height >= vh * 0.5 && (isModal || hasBackdrop) && z >= 10) {
        modalOpen = true;
        if (hasBackdrop) {
          el.style.setProperty('backdrop-filter', 'none', 'important');
          el.style.setProperty('-webkit-backdrop-filter', 'none', 'important');
          if (isTransparentOrWeakBg(cs.backgroundColor)) {
            el.style.setProperty('background-color', 'rgba(8, 2, 18, 0.88)', 'important');
          }
        }
        if (cs.overflowY === 'hidden') {
          el.style.setProperty('overflow-y', 'auto', 'important');
          el.style.setProperty('-webkit-overflow-scrolling', 'touch', 'important');
        }

        var walk = [];
        for (var c = 0; c < el.children.length; c++) {
          var ch = el.children[c];
          walk.push(ch);
          if (ch.children && ch.children.length > 0 && ch.children.length <= 4) {
            for (var g = 0; g < ch.children.length; g++) {
              walk.push(ch.children[g]);
            }
          }
        }
        for (var k = 0; k < walk.length; k++) {
          var node = walk[k];
          var ncs = window.getComputedStyle(node);
          if (ncs.display === 'none' || ncs.visibility === 'hidden') continue;
          if ((ncs.backdropFilter && ncs.backdropFilter !== 'none') ||
              (ncs.webkitBackdropFilter && ncs.webkitBackdropFilter !== 'none')) {
            node.style.setProperty('backdrop-filter', 'none', 'important');
            node.style.setProperty('-webkit-backdrop-filter', 'none', 'important');
            if (isTransparentOrWeakBg(ncs.backgroundColor)) {
              node.style.setProperty('background-color', 'rgba(18, 7, 36, 0.97)', 'important');
            }
          }
          var nrect = node.getBoundingClientRect();
          if (node.scrollHeight > nrect.height + 24 && nrect.height > 0 && nrect.height < vh * 0.78) {
            node.style.setProperty('height', 'auto', 'important');
            node.style.setProperty('max-height', Math.floor(vh * 0.88) + 'px', 'important');
            node.style.setProperty('overflow-y', 'auto', 'important');
            node.style.setProperty('flex-shrink', '0', 'important');
          }
        }
      }
    }

    updateModalState(modalOpen);
  }

  function updateModalState(open) {
    window.__hiralyModalOpen = open;
    try {
      if (window.HiralyBridge && window.HiralyBridge.setModalOpen) {
        window.HiralyBridge.setModalOpen(open);
      }
    } catch (_) {}
  }

  function runBackgroundSweep() {
    try { sweepPwaElements(); } catch (_) {}
    try { fixOpenModals(); } catch (_) {}
  }

  runBackgroundSweep();
  setTimeout(runBackgroundSweep, 450);
  setTimeout(runBackgroundSweep, 1400);

  if (!window.__hiralyListenersReadyV4) {
    window.__hiralyListenersReadyV4 = true;
    window.__hiralyMenuWantOpen = false;
    window.__hiralyMenuPanelOpen = false;
    window.__hiralyIgnoreClick = false;

    document.addEventListener('click', function(e) {
      if (window.__hiralyIgnoreClick) return;
      var target = e.target;
      if (!target || !target.closest) return;

      // Ignore taps inside our own menu panel (its link/scrim handlers manage closing)
      if (target.closest('#hiraly-menu-panel') || target.closest('#hiraly-menu-scrim')) {
        return;
      }

      // Detect tap on the top-left header hamburger / close toggle button
      var btn = target.closest('button, [role="button"], svg');
      if (btn) {
        var r = btn.getBoundingClientRect();
        var isTopLeftMenuBtn = r.top >= -4 && r.top <= 92 && r.left >= -4 && r.left <= 96 &&
                               r.width >= 16 && r.width <= 80 && r.height >= 16 && r.height <= 80;
        if (isTopLeftMenuBtn) {
          window.__hiralyLastMenuBtn = btn.closest('button, [role="button"]') || btn;
          var expanded = window.__hiralyLastMenuBtn.getAttribute('aria-expanded');
          if (window.__hiralyMenuPanelOpen) {
            window.__hiralyMenuWantOpen = false;
          } else if (expanded === 'true') {
            window.__hiralyMenuWantOpen = false;
          } else if (expanded === 'false') {
            window.__hiralyMenuWantOpen = true;
          } else {
            window.__hiralyMenuWantOpen = !window.__hiralyMenuWantOpen;
          }

          if (!window.__hiralyMenuWantOpen) {
            closeHiralyMenuPanel(false);
          } else {
            setTimeout(function() {
              try { checkAndFixMenuAfterToggle(); } catch (_) {}
            }, 220);
          }
          return;
        }
      }

      setTimeout(runBackgroundSweep, 300);
    }, true);

    if (window.MutationObserver && document.documentElement) {
      var scheduled = false;
      var observer = new MutationObserver(function() {
        if (scheduled) return;
        scheduled = true;
        setTimeout(function() {
          scheduled = false;
          runBackgroundSweep();
        }, 300);
      });
      observer.observe(document.documentElement, {
        childList: true,
        subtree: true,
        attributes: true,
        attributeFilter: ['class', 'open', 'aria-hidden', 'aria-expanded']
      });
    }
  }
})();
"""

/**
 * Custom full-screen WebView container with pull-to-refresh guarded so scrolling inside
 * open dropdown menus or modals never triggers a page reload.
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
            view?.evaluateJavascript(HIRALY_EARLY_JS, null)
            url?.let(onPageStarted)
        }

        override fun onPageCommitVisible(view: WebView?, url: String?) {
            super.onPageCommitVisible(view, url)
            view?.evaluateJavascript(HIRALY_EARLY_JS, null)
            view?.evaluateJavascript(HIRALY_DOM_FIX_JS, null)
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            view?.evaluateJavascript(HIRALY_EARLY_JS, null)
            view?.evaluateJavascript(HIRALY_DOM_FIX_JS, null)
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
            if (consoleMessage != null && consoleMessage.message().startsWith("HiralyMenu")) {
                Log.d(TAG, consoleMessage.message())
            }
            return super.onConsoleMessage(consoleMessage)
        }

        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            super.onProgressChanged(view, newProgress)
            if (newProgress >= 30) {
                view?.evaluateJavascript(HIRALY_EARLY_JS, null)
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
