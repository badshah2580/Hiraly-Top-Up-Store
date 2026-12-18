package com.example.ui.store

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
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
 * Tailored native-app polish matched directly to the full topup-store theme source:
 * - Suppresses both PWA prompts from inc/pwa.php & assets/js/main.js (#pwa-install and .install)
 *   via sessionStorage('ia'), CSS, beforeinstallprompt block, and standalone flags.
 * - Sets topupNativeScroll = true (matching inc/extras.php) so touch scrolling stays native.
 * - Hides the web progress bar (.tp-bar) since the native Compose loader already handles it.
 * - Neutralizes body::before / .hero__glow contain, will-change, translateZ, and heavy blur layers,
 *   and pauses infinite animations & .pills scrolling while any overlay is open, eliminating the
 *   Android WebView horizontal slicing / GPU layer-order artifacts.
 * - Fixes mobile (#dropnav.is-open) inside @media (max-width: 899px) without affecting desktop nav.
 * - Flattens all theme popups/dialogs (.sp, .lgn, .sheet, .dlg, .tp-dlg) using non-flex, non-3D,
 *   blur-free layers with a single scroll container so popups can never collapse or slice.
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

      /* Hide PWA install button (#pwa-install from inc/pwa.php) & banner (.install from main.js/pwa.php) */
      '#pwa-install, .install, .superpwa-sticky-banner, #superpwa-sticky-banner,' +
      '.pwaforwp-sticky-banner, #pwaforwp-add-to-home-click,' +
      '.pwa-install-banner, #pwa-install-banner,' +
      '.install-app-banner, #install-app-banner,' +
      '.a2hs-prompt, #a2hs-prompt {' +
      '  display: none !important;' +
      '  visibility: hidden !important;' +
      '  pointer-events: none !important;' +
      '  opacity: 0 !important;' +
      '}' +

      /* Avoid duplicate loading bar (native Compose top loader is already rendered) */
      '.tp-bar { display: none !important; }' +

      /* Neutralize background compositor layers (main.css: body::before, .hero__glow, .hero) that clip overlays in WebView */
      'body::before, .hero__glow {' +
      '  transform: none !important;' +
      '  -webkit-transform: none !important;' +
      '  will-change: auto !important;' +
      '  contain: none !important;' +
      '  -webkit-mask-image: none !important;' +
      '  mask-image: none !important;' +
      '}' +
      /* Hide .hero__glow completely (stops unblurred banner text bleeding behind hero card & removes extra full-width layer) */
      '.hero__glow, .hero__glow i, .hero__glow i.on {' +
      '  display: none !important;' +
      '  opacity: 0 !important;' +
      '  filter: none !important;' +
      '  -webkit-filter: none !important;' +
      '  will-change: auto !important;' +
      '}' +
      '.hero { isolation: auto !important; }' +

      /* Pause background scroll/animations while any modal/sheet is open */
      'html.sp-lock .pills, body.no-scroll .pills {' +
      '  overflow: hidden !important;' +
      '  pointer-events: none !important;' +
      '}' +
      'html.sp-lock .slider, html.sp-lock .announce__track, html.sp-lock .arrows .js-clear, html.sp-lock .peek.is-peek .more,' +
      'body.no-scroll .slider, body.no-scroll .announce__track, body.no-scroll .arrows .js-clear, body.no-scroll .peek.is-peek .more {' +
      '  animation-play-state: paused !important;' +
      '}' +

      /* Header & root container: zero filter/backdrop/contain/transform so nothing traps or clips overlays */
      '#topup-root {' +
      '  transform: none !important;' +
      '  -webkit-transform: none !important;' +
      '  filter: none !important;' +
      '  contain: none !important;' +
      '}' +
      '.site-header {' +
      '  position: sticky !important;' +
      '  top: 0 !important;' +
      '  z-index: 12000 !important;' +
      '  overflow: visible !important;' +
      '  isolation: auto !important;' +
      '  transition: none !important;' +
      '  transform: none !important;' +
      '  -webkit-transform: none !important;' +
      '  filter: none !important;' +
      '  -webkit-backdrop-filter: none !important;' +
      '  backdrop-filter: none !important;' +
      '  contain: none !important;' +
      '  will-change: auto !important;' +
      '}' +

      /* Mobile dropdown menu (#dropnav): scoped to <900px for closed state; active class bypasses @media quirks */
      '@media (max-width: 899px) {' +
      '  #dropnav:not(.is-open):not(.hiraly-dropnav-open), .dropnav:not(.is-open):not(.hiraly-dropnav-open) {' +
      '    display: none !important;' +
      '    visibility: hidden !important;' +
      '    pointer-events: none !important;' +
      '  }' +
      '}' +
      '#dropnav.hiraly-dropnav-open {' +
      '  display: block !important;' +
      '  position: fixed !important;' +
      '  left: 0 !important;' +
      '  right: 0 !important;' +
      '  bottom: auto !important;' +
      '  width: 100% !important;' +
      '  height: auto !important;' +
      '  z-index: 19999 !important;' +
      '  visibility: visible !important;' +
      '  opacity: 1 !important;' +
      '  pointer-events: auto !important;' +
      '  clip-path: none !important;' +
      '  -webkit-clip-path: none !important;' +
      '  -webkit-mask-image: none !important;' +
      '  mask-image: none !important;' +
      '  transform: none !important;' +
      '  -webkit-transform: none !important;' +
      '  filter: none !important;' +
      '  background: #0a0714 !important;' +
      '  border-top: 1px solid #2b2048 !important;' +
      '  border-bottom: 1px solid #2b2048 !important;' +
      '  box-shadow: none !important;' +
      '  transition: none !important;' +
      '  animation: none !important;' +
      '  overflow-y: auto !important;' +
      '  overflow-x: hidden !important;' +
      '  -webkit-overflow-scrolling: touch !important;' +
      '}' +
      '#dropnav.hiraly-dropnav-open ul { display: block !important; list-style: none !important; margin: 0 !important; padding: 0 !important; visibility: visible !important; opacity: 1 !important; height: auto !important; }' +
      '#dropnav.hiraly-dropnav-open li { display: block !important; border-bottom: 1px solid #2b2048 !important; visibility: visible !important; opacity: 1 !important; margin: 0 !important; padding: 0 !important; }' +
      '#dropnav.hiraly-dropnav-open li:last-child { border-bottom: none !important; }' +
      '#dropnav.hiraly-dropnav-open a { display: block !important; padding: 13px 18px !important; font-size: 15px !important; font-weight: 700 !important; line-height: 1.35 !important; color: #ffffff !important; text-decoration: none !important; visibility: visible !important; opacity: 1 !important; }' +
      '#dropnav.hiraly-dropnav-open .current-menu-item > a { color: #c084fc !important; background: rgba(139, 41, 251, 0.14) !important; }' +

      /* Server/country popup (.sp & .sp__box from main.js/main.css): single scroll container, zero flex/transform/clip */
      '.sp {' +
      '  position: fixed !important;' +
      '  top: 0 !important; left: 0 !important; right: 0 !important; bottom: 0 !important;' +
      '  width: 100% !important;' +
      '  height: 100% !important;' +
      '  z-index: 30000 !important;' +
      '  display: block !important;' +
      '  margin: 0 !important;' +
      '  padding: 20px 12px 48px !important;' +
      '  box-sizing: border-box !important;' +
      '  background: rgba(2, 8, 18, 0.90) !important;' +
      '  -webkit-backdrop-filter: none !important;' +
      '  backdrop-filter: none !important;' +
      '  filter: none !important;' +
      '  isolation: auto !important;' +
      '  transform: none !important;' +
      '  -webkit-transform: none !important;' +
      '  overflow-y: auto !important;' +
      '  overflow-x: hidden !important;' +
      '  -webkit-overflow-scrolling: touch !important;' +
      '  opacity: 1 !important;' +
      '  visibility: visible !important;' +
      '  transition: none !important;' +
      '  animation: none !important;' +
      '}' +
      '.sp__box {' +
      '  position: relative !important;' +
      '  z-index: 30001 !important;' +
      '  display: block !important;' +
      '  width: 100% !important;' +
      '  max-width: 560px !important;' +
      '  height: auto !important;' +
      '  min-height: 0 !important;' +
      '  max-height: none !important;' +
      '  margin: 6vh auto 32px auto !important;' +
      '  padding: 14px !important;' +
      '  box-sizing: border-box !important;' +
      '  overflow: visible !important;' +
      '  background: #102030 !important;' +
      '  border: 1px solid #3a2d63 !important;' +
      '  border-radius: 20px !important;' +
      '  box-shadow: none !important;' +
      '  opacity: 1 !important;' +
      '  visibility: visible !important;' +
      '  transform: none !important;' +
      '  -webkit-transform: none !important;' +
      '  filter: none !important;' +
      '  transition: none !important;' +
      '  animation: none !important;' +
      '}' +
      '@media (min-width: 900px) { .sp__box { max-width: 760px !important; padding: 20px !important; margin: 8vh auto 40px auto !important; } }' +
      '.sp__hd, .sp__t, .sp__grid {' +
      '  position: static !important;' +
      '  height: auto !important;' +
      '  max-height: none !important;' +
      '  opacity: 1 !important;' +
      '  visibility: visible !important;' +
      '  overflow: visible !important;' +
      '  transform: none !important;' +
      '  -webkit-transform: none !important;' +
      '}' +
      '.sp__grid .pcard { opacity: 1 !important; visibility: visible !important; transform: none !important; }' +

      /* Visitor login popup (#lgn inside #lgn-bg) & account bottom sheet (#acc-sheet inside .sheet-bg):
         exact same single-scroll-container pattern as .sp/.sp__box so height:auto never clips */
      '#lgn-bg, .lgn-bg, .sheet-bg {' +
      '  position: fixed !important;' +
      '  top: 0 !important; left: 0 !important; right: 0 !important; bottom: 0 !important;' +
      '  width: 100% !important; height: 100% !important;' +
      '  margin: 0 !important;' +
      '  padding: 20px 14px 48px !important;' +
      '  box-sizing: border-box !important;' +
      '  overflow-y: auto !important;' +
      '  overflow-x: hidden !important;' +
      '  -webkit-overflow-scrolling: touch !important;' +
      '  z-index: 20000 !important;' +
      '  -webkit-backdrop-filter: none !important;' +
      '  backdrop-filter: none !important;' +
      '  filter: none !important;' +
      '  isolation: auto !important;' +
      '  background: rgba(2, 6, 16, 0.90) !important;' +
      '  transform: none !important;' +
      '  -webkit-transform: none !important;' +
      '  transition: none !important;' +
      '  animation: none !important;' +
      '}' +
      '.sheet-bg { padding: 48px 0 0 !important; }' +
      '#lgn[hidden], #lgn-bg[hidden], #lgn-bg:not(.is-open), #lgn:not(.is-open),' +
      '.sheet[hidden], .sheet-bg[hidden], .sheet-bg:not(.is-open), .sheet:not(.is-open) {' +
      '  display: none !important;' +
      '  visibility: hidden !important;' +
      '}' +
      '#lgn-bg:not([hidden]).is-open, .sheet-bg:not([hidden]).is-open {' +
      '  display: block !important;' +
      '  opacity: 1 !important;' +
      '  visibility: visible !important;' +
      '}' +
      '#lgn, .lgn {' +
      '  position: relative !important;' +
      '  left: auto !important;' +
      '  right: auto !important;' +
      '  top: auto !important;' +
      '  bottom: auto !important;' +
      '  display: block !important;' +
      '  width: 100% !important;' +
      '  max-width: 440px !important;' +
      '  height: auto !important;' +
      '  min-height: 0 !important;' +
      '  max-height: none !important;' +
      '  margin: 6vh auto 32px auto !important;' +
      '  padding: 34px 24px 22px !important;' +
      '  box-sizing: border-box !important;' +
      '  overflow: visible !important;' +
      '  z-index: 20001 !important;' +
      '  background: #18191d !important;' +
      '  border: 1px solid #34353b !important;' +
      '  border-radius: 24px !important;' +
      '  box-shadow: none !important;' +
      '  filter: none !important;' +
      '  isolation: auto !important;' +
      '  transform: none !important;' +
      '  -webkit-transform: none !important;' +
      '  transition: none !important;' +
      '  animation: none !important;' +
      '}' +
      '@media (min-width: 900px) { #lgn, .lgn { max-width: 460px !important; padding: 44px 38px 30px !important; margin: 10vh auto 40px auto !important; } }' +
      '#lgn:not([hidden]).is-open, .lgn:not([hidden]).is-open {' +
      '  display: block !important;' +
      '  opacity: 1 !important;' +
      '  visibility: visible !important;' +
      '  transform: none !important;' +
      '  -webkit-transform: none !important;' +
      '}' +
      '.sheet {' +
      '  position: relative !important;' +
      '  left: auto !important;' +
      '  right: auto !important;' +
      '  bottom: auto !important;' +
      '  top: auto !important;' +
      '  display: block !important;' +
      '  width: 100% !important;' +
      '  max-width: 560px !important;' +
      '  height: auto !important;' +
      '  min-height: 0 !important;' +
      '  max-height: none !important;' +
      '  margin: 12vh auto 0 auto !important;' +
      '  box-sizing: border-box !important;' +
      '  overflow: visible !important;' +
      '  z-index: 20001 !important;' +
      '  box-shadow: none !important;' +
      '  transform: none !important;' +
      '  -webkit-transform: none !important;' +
      '  transition: none !important;' +
      '  animation: none !important;' +
      '}' +
      '.sheet:not([hidden]).is-open {' +
      '  display: block !important;' +
      '  opacity: 1 !important;' +
      '  visibility: visible !important;' +
      '  transform: none !important;' +
      '  -webkit-transform: none !important;' +
      '}' +

      /* 2FA setup dialog (.dlg-bg / .dlg from account-pages.css) */
      '.dlg-bg {' +
      '  display: block !important;' +
      '  position: fixed !important;' +
      '  top: 0 !important; left: 0 !important; right: 0 !important; bottom: 0 !important;' +
      '  width: 100% !important; height: 100% !important;' +
      '  padding: 20px 14px 48px !important;' +
      '  box-sizing: border-box !important;' +
      '  overflow-y: auto !important;' +
      '  overflow-x: hidden !important;' +
      '  -webkit-overflow-scrolling: touch !important;' +
      '  z-index: 40000 !important;' +
      '  -webkit-backdrop-filter: none !important;' +
      '  backdrop-filter: none !important;' +
      '  background: rgba(2, 8, 14, 0.88) !important;' +
      '  transform: none !important;' +
      '  -webkit-transform: none !important;' +
      '  animation: none !important;' +
      '}' +
      '.dlg-bg[hidden] { display: none !important; }' +
      '.dlg {' +
      '  position: relative !important;' +
      '  display: block !important;' +
      '  width: 100% !important;' +
      '  max-width: 440px !important;' +
      '  height: auto !important;' +
      '  max-height: none !important;' +
      '  margin: 8vh auto 32px auto !important;' +
      '  box-sizing: border-box !important;' +
      '  overflow: visible !important;' +
      '  z-index: 40001 !important;' +
      '  box-shadow: none !important;' +
      '  transform: none !important;' +
      '  -webkit-transform: none !important;' +
      '  animation: none !important;' +
      '}' +

      /* Confirm/success popup (.tp-dlg-bg / .tp-dlg from polish.css) & toasts */
      '.tp-dlg-bg {' +
      '  position: fixed !important;' +
      '  top: 0 !important; left: 0 !important; right: 0 !important; bottom: 0 !important;' +
      '  width: 100% !important; height: 100% !important;' +
      '  z-index: 100000 !important;' +
      '  -webkit-backdrop-filter: none !important;' +
      '  backdrop-filter: none !important;' +
      '  background: rgba(2, 10, 15, 0.88) !important;' +
      '  transform: none !important;' +
      '  -webkit-transform: none !important;' +
      '  transition: none !important;' +
      '  animation: none !important;' +
      '}' +
      '.tp-dlg {' +
      '  position: fixed !important;' +
      '  left: 18px !important;' +
      '  right: 18px !important;' +
      '  top: 22vh !important;' +
      '  bottom: auto !important;' +
      '  width: auto !important;' +
      '  max-width: 340px !important;' +
      '  height: auto !important;' +
      '  max-height: none !important;' +
      '  margin: 0 auto !important;' +
      '  box-sizing: border-box !important;' +
      '  overflow: visible !important;' +
      '  z-index: 100001 !important;' +
      '  box-shadow: none !important;' +
      '  transform: none !important;' +
      '  -webkit-transform: none !important;' +
      '  transition: none !important;' +
      '  animation: none !important;' +
      '}' +
      '@media (min-width: 900px) { .tp-dlg { max-width: 420px !important; } }' +
      '.tp-dlg.is-open {' +
      '  display: block !important;' +
      '  opacity: 1 !important;' +
      '  visibility: visible !important;' +
      '  transform: none !important;' +
      '  -webkit-transform: none !important;' +
      '}' +
      '.tp-toasts { z-index: 100010 !important; }';
    (document.head || document.documentElement).appendChild(style);
  }

  /* Guarantee #dropnav opens cleanly on mobile: portal directly under document.body as position:fixed pinned to header bottom (no scrim, mirrors working .sp popup) */
  if (!window.__hiralyMenuInit) {
    window.__hiralyMenuInit = true;
    var navPlaceholder = null;
    var movedNav = null;
    var isNavOpen = false;

    function restoreNav(nav) {
      isNavOpen = false;
      if (!nav) return;
      nav.classList.remove('hiraly-dropnav-open');
      nav.style.removeProperty('position');
      nav.style.removeProperty('top');
      nav.style.removeProperty('left');
      nav.style.removeProperty('right');
      nav.style.removeProperty('bottom');
      nav.style.removeProperty('width');
      nav.style.removeProperty('height');
      nav.style.removeProperty('max-height');
      nav.style.removeProperty('display');
      nav.style.removeProperty('visibility');
      nav.style.removeProperty('opacity');
      nav.style.removeProperty('pointer-events');
      nav.style.removeProperty('overflow-y');
      nav.style.removeProperty('overflow-x');
      nav.style.removeProperty('clip-path');
      nav.style.removeProperty('-webkit-clip-path');
      nav.style.removeProperty('mask-image');
      nav.style.removeProperty('-webkit-mask-image');
      nav.style.removeProperty('transform');
      nav.style.removeProperty('-webkit-transform');
      nav.style.removeProperty('background');
      nav.style.removeProperty('border-top');
      nav.style.removeProperty('border-bottom');
      nav.style.removeProperty('margin');
      nav.style.removeProperty('padding');
      nav.style.removeProperty('z-index');
      if (navPlaceholder && navPlaceholder.parentNode && nav.parentNode === document.body) {
        navPlaceholder.parentNode.insertBefore(nav, navPlaceholder);
        navPlaceholder.parentNode.removeChild(navPlaceholder);
        navPlaceholder = null;
      }
      movedNav = null;
    }

    function positionNav(nav) {
      var hdr = document.querySelector('.site-header');
      var topPx = hdr ? Math.max(0, Math.round(hdr.getBoundingClientRect().bottom)) : 60;
      var vh = window.innerHeight || document.documentElement.clientHeight || 640;
      var maxH = Math.max(160, vh - topPx - 12);
      nav.style.setProperty('top', topPx + 'px', 'important');
      nav.style.setProperty('max-height', maxH + 'px', 'important');
    }

    function syncDropnav() {
      var btn = document.querySelector('.js-menu');
      var nav = document.getElementById('dropnav') || movedNav || document.querySelector('.dropnav');
      if (!btn || !nav) return;

      var isOpen = btn.classList.contains('is-open') ||
        nav.classList.contains('is-open') ||
        btn.getAttribute('aria-expanded') === 'true';

      var btnVisible = false;
      try {
        btnVisible = window.getComputedStyle(btn).display !== 'none';
      } catch (_) {
        btnVisible = (window.innerWidth || 0) < 900;
      }

      if (isOpen && btnVisible) {
        isNavOpen = true;
        nav.removeAttribute('hidden');
        nav.classList.add('is-open');
        nav.classList.add('hiraly-dropnav-open');
        if (nav.parentNode && nav.parentNode !== document.body && document.body) {
          navPlaceholder = document.createComment('hiraly-dropnav-slot');
          nav.parentNode.insertBefore(navPlaceholder, nav);
          document.body.appendChild(nav);
          movedNav = nav;
        }
        nav.style.setProperty('position', 'fixed', 'important');
        nav.style.setProperty('left', '0', 'important');
        nav.style.setProperty('right', '0', 'important');
        nav.style.setProperty('bottom', 'auto', 'important');
        nav.style.setProperty('width', '100%', 'important');
        nav.style.setProperty('height', 'auto', 'important');
        nav.style.setProperty('display', 'block', 'important');
        nav.style.setProperty('visibility', 'visible', 'important');
        nav.style.setProperty('opacity', '1', 'important');
        nav.style.setProperty('pointer-events', 'auto', 'important');
        nav.style.setProperty('overflow-y', 'auto', 'important');
        nav.style.setProperty('overflow-x', 'hidden', 'important');
        nav.style.setProperty('clip-path', 'none', 'important');
        nav.style.setProperty('-webkit-clip-path', 'none', 'important');
        nav.style.setProperty('mask-image', 'none', 'important');
        nav.style.setProperty('-webkit-mask-image', 'none', 'important');
        nav.style.setProperty('transform', 'none', 'important');
        nav.style.setProperty('-webkit-transform', 'none', 'important');
        nav.style.setProperty('background', '#0a0714', 'important');
        nav.style.setProperty('border-top', '1px solid #2b2048', 'important');
        nav.style.setProperty('border-bottom', '1px solid #2b2048', 'important');
        nav.style.setProperty('margin', '0', 'important');
        nav.style.setProperty('padding', '0', 'important');
        nav.style.setProperty('z-index', '19999', 'important');
        positionNav(nav);
      } else {
        restoreNav(nav);
      }
    }

    document.addEventListener('click', function(e) {
      var target = e.target;
      var btn = target && target.closest ? target.closest('.js-menu') : null;
      if (btn) {
        setTimeout(syncDropnav, 0);
        setTimeout(syncDropnav, 60);
        return;
      }
      var curBtn = document.querySelector('.js-menu');
      var curNav = document.getElementById('dropnav') || movedNav || document.querySelector('.dropnav');
      if (curBtn && curNav && curNav.classList.contains('hiraly-dropnav-open')) {
        if (!curNav.contains(target)) {
          curBtn.classList.remove('is-open');
          curBtn.setAttribute('aria-expanded', 'false');
          curNav.classList.remove('is-open');
          restoreNav(curNav);
        }
      }
    }, false);

    window.addEventListener('scroll', function() {
      if (!isNavOpen || !movedNav) return;
      positionNav(movedNav);
    }, { passive: true });

    window.addEventListener('resize', syncDropnav, { passive: true });
    document.addEventListener('keydown', function(e) {
      if (e.key === 'Escape') {
        setTimeout(syncDropnav, 0);
      }
    });
  }

  /* Portal theme modals directly to document.body and nest #lgn inside #lgn-bg / #acc-sheet inside .sheet-bg
     (matching the exact .sp / .sp__box structure that renders without clipping) */
  try {
    if (document.body) {
      var lgnBg = document.getElementById('lgn-bg');
      var lgnBox = document.getElementById('lgn');
      if (lgnBg && lgnBg.parentNode !== document.body) {
        document.body.appendChild(lgnBg);
      }
      if (lgnBg && lgnBox && lgnBox.parentNode !== lgnBg) {
        lgnBg.appendChild(lgnBox);
        if (!lgnBox.__hiralyStopBound) {
          lgnBox.__hiralyStopBound = true;
          lgnBox.addEventListener('click', function(e) { e.stopPropagation(); }, false);
        }
      }

      var shBg = document.querySelector('.sheet-bg');
      var shBox = document.getElementById('acc-sheet');
      if (shBg && shBg.parentNode !== document.body) {
        document.body.appendChild(shBg);
      }
      if (shBg && shBox && shBox.parentNode !== shBg) {
        shBg.appendChild(shBox);
        if (!shBox.__hiralyStopBound) {
          shBox.__hiralyStopBound = true;
          shBox.addEventListener('click', function(e) { e.stopPropagation(); }, false);
        }
      }

      var tvDlg = document.getElementById('tv-dlg');
      if (tvDlg && tvDlg.parentNode && tvDlg.parentNode !== document.body) {
        document.body.appendChild(tvDlg);
      }
    }
  } catch (_) {}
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
    val isEmulator = Build.HARDWARE.contains("ranchu", ignoreCase = true) ||
        Build.HARDWARE.contains("goldfish", ignoreCase = true) ||
        Build.FINGERPRINT.startsWith("generic", ignoreCase = true) ||
        Build.FINGERPRINT.contains("emu", ignoreCase = true) ||
        Build.MODEL.contains("sdk_gphone", ignoreCase = true) ||
        Build.MODEL.contains("Emulator", ignoreCase = true) ||
        Build.PRODUCT.contains("sdk_gphone", ignoreCase = true)
    if (isEmulator) {
        // Software rendering prevents SwiftShader compositor slicing on fixed overlays inside emulator previews.
        webView.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
    } else {
        // Real phones use full GPU hardware acceleration for smooth 60/120fps scrolling.
        webView.setLayerType(View.LAYER_TYPE_NONE, null)
    }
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
