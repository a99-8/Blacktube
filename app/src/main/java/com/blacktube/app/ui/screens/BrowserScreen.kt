package com.blacktube.app.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.blacktube.app.R
import com.blacktube.app.container
import com.blacktube.app.download.DownloadScheduler
import com.blacktube.app.download.PlaylistEntryMeta
import com.blacktube.app.download.PlaylistMeta
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class DownloadRequest(
    val url: String,
    val audioOnly: Boolean,
    val name: String = "",
    val playlist: Boolean = false,
    val ids: List<String>? = null,
    val playlistTitle: String = "",
    val titles: Map<String, String> = emptyMap(),
    val saveAsPlaylist: Boolean = false,
    val limit: Int = 0,
)

private const val AD_STATS_JS =
    "(function(){var s=window.__btAdStats;if(!s)return 0;var n=(s.blocked|0)+(s.pruned|0)+(s.ssapSkipped|0);s.blocked=0;s.pruned=0;s.ssapSkipped=0;return n})()"

/** Collects the videos currently rendered on a playlist page (YouTube lazy-loads them as you scroll) as `[[id, title], ...]`. */
private val SCRAPE_JS = """
(function () {
  var listId = (location.search.match(/[?&]list=([\w-]+)/) || [])[1];
  var order = [], titles = {};
  var anchors = document.querySelectorAll('a[href*="/watch?v="], a[href*="/shorts/"]');
  for (var i = 0; i < anchors.length; i++) {
    var a = anchors[i], h = a.getAttribute('href') || '';
    if (listId && h.indexOf('/shorts/') < 0 && h.indexOf('list=' + listId) < 0) continue;
    var m = h.match(/[?&]v=([\w-]{11})/) || h.match(/\/shorts\/([\w-]{11})/);
    if (!m) continue;
    var id = m[1];
    var item = a.closest('ytd-playlist-video-renderer,ytm-playlist-video-renderer,yt-lockup-view-model,ytm-lockup-view-model,ytm-video-with-context-renderer') || a;
    var t = item.querySelector('#video-title,h3,.media-item-headline,.yt-lockup-metadata-view-model-wiz__title');
    var title = ((t && t.textContent) || a.getAttribute('title') || '').replace(/\s+/g, ' ').trim();
    if (!(id in titles)) { order.push(id); titles[id] = title; } else if (!titles[id] && title) titles[id] = title;
  }
  return JSON.stringify(order.map(function (id) { return [id, titles[id]]; }));
})()
""".trimIndent()

/** Mini player above the comments, picture-in-picture layout and Shorts auto-advance. */
val FEATURES_JS = """
(function () {
  if (window.__btFeat) return; window.__btFeat = true;
  var st = document.createElement('style');
  st.textContent =
    '@media (orientation:portrait){' +
    'body[engagement-panel-open]:not(.page-shorts) .player-container{position:fixed!important;top:48px!important;left:0!important;right:0!important;z-index:2100!important}' +
    'body[engagement-panel-open]:not(.page-shorts) ytm-engagement-panel{top:calc(48px + 56.25vw)!important;max-height:calc(100% - 48px - 56.25vw)!important}}' +
    'html.__btpip .player-container{position:fixed!important;top:0!important;left:0!important;right:0!important;bottom:0!important;width:100%!important;height:100%!important;z-index:2147483647!important;background:#000!important}' +
    'html.__btpip .player-size{height:100%!important;padding-bottom:0!important}' +
    'html.__btpip .__bthide{display:none!important}' +
    'html.__btpip .__btkeep{position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;max-height:none!important;margin:0!important;padding:0!important;transform:none!important;z-index:2147483646!important;background:#000!important}' +
    'html.__btpip video.__btkeep{object-fit:contain!important}';
  window.__btPip = function (on) {
    document.querySelectorAll('.__bthide,.__btkeep').forEach(function (e) { e.classList.remove('__bthide', '__btkeep'); });
    if (!on || location.pathname.indexOf('/shorts/') !== 0) return;
    var v = currentVideo();
    if (!v) return;
    for (var n = v; n && n !== document.body; n = n.parentElement) {
      n.classList.add('__btkeep');
      if (n.parentElement) for (var i = 0; i < n.parentElement.children.length; i++) {
        var c = n.parentElement.children[i];
        if (c !== n && !/^(SCRIPT|STYLE|LINK)$/.test(c.tagName)) c.classList.add('__bthide');
      }
    }
  };
  (document.head || document.documentElement).appendChild(st);

  function scroller() {
    var el = document.elementFromPoint(innerWidth / 2, innerHeight / 2);
    while (el && el !== document.documentElement) {
      var o = getComputedStyle(el).overflowY;
      if (el.scrollHeight > el.clientHeight + 4 && (o === 'auto' || o === 'scroll')) return el;
      el = el.parentElement;
    }
    return document.scrollingElement;
  }
  function nextShort() {
    var b = document.querySelector('#navigation-button-down button, .navigation-button-down button, button[aria-label="Next video"]');
    if (b) { b.click(); return; }
    var s = scroller();
    if (s) s.scrollBy({ top: s.clientHeight || innerHeight, behavior: 'smooth' });
    ['keydown', 'keyup'].forEach(function (t) {
      document.dispatchEvent(new KeyboardEvent(t, { key: 'ArrowDown', code: 'ArrowDown', keyCode: 40, which: 40, bubbles: true }));
    });
  }
  function currentVideo() {
    var vs = document.querySelectorAll('video');
    for (var i = 0; i < vs.length; i++) {
      var r = vs[i].getBoundingClientRect();
      if (r.width > 0 && r.top < innerHeight * 0.75 && r.bottom > innerHeight * 0.25) return vs[i];
    }
    return null;
  }
  setInterval(function () {
    if (!window.__btShortsAuto || location.pathname.indexOf('/shorts/') !== 0) return;
    var v = currentVideo();
    if (!v || !(v.duration > 1)) return;
    if (v.currentTime < 1) { v.__btAdv = false; return; }
    if (!v.__btAdv && !v.paused && v.currentTime >= v.duration - 0.3) { v.__btAdv = true; nextShort(); }
  }, 150);
})();
""".trimIndent()

/** Tap an image in a community post to open it in a pinch-to-zoom viewer. */
private val ZOOM_JS = """
(function () {
  if (window.__btZoom) return; window.__btZoom = true;
  function isPost() { return /^\/(post\/|channel\/[^\/]+\/community|@[^\/]+\/community)/.test(location.pathname); }
  function big(src) { return src.replace(/=(s|w)\d[^?]*$/, '=s0'); }
  var POST_SEL = 'ytm-backstage-post-thread-renderer,ytm-backstage-post-renderer,ytm-backstage-image-renderer,ytd-backstage-post-renderer,ytd-backstage-image-renderer,ytm-post-renderer';
  function okImg(im) {
    var s = im.currentSrc || im.src;
    return s && !/^data:/.test(s) && !/\/ytc\/|\/a\/|ytimg\.com/.test(s) && (im.naturalWidth > 150 || im.width > 150 || !im.complete);
  }
  function scroller(el, stop) {
    for (var n = el.parentElement; n && n !== stop && n !== document.documentElement; n = n.parentElement)
      if (n.scrollWidth > n.clientWidth + 20 && /auto|scroll/.test(getComputedStyle(n).overflowX)) return n;
    return null;
  }
  function warm(img, root) {
    Array.prototype.forEach.call(root.querySelectorAll('img[loading="lazy"]'), function (im) { im.loading = 'eager'; });
    var sc = scroller(img, root === document.body ? null : root.parentElement);
    if (!sc) return Promise.resolve();
    var x0 = sc.scrollLeft, snap = sc.style.scrollSnapType, beh = sc.style.scrollBehavior;
    var dir = getComputedStyle(sc).direction === 'rtl' ? -1 : 1, x = 0;
    sc.style.scrollSnapType = 'none'; sc.style.scrollBehavior = 'auto';
    return new Promise(function (res) {
      (function step() {
        sc.scrollLeft = dir * x;
        if (x >= sc.scrollWidth - sc.clientWidth) {
          setTimeout(function () { sc.scrollLeft = x0; sc.style.scrollSnapType = snap; sc.style.scrollBehavior = beh; res(); }, 200);
          return;
        }
        x += sc.clientWidth; setTimeout(step, 90);
      })();
    });
  }
  function collect(img, onPost) {
    var root = img.closest('ytm-backstage-post-thread-renderer,ytm-backstage-post-renderer,ytd-backstage-post-renderer,ytm-post-renderer') || (onPost ? document.body : img.parentElement);
    var list = [], seen = {}, idx = 0, key0 = big(img.currentSrc || img.src);
    Array.prototype.forEach.call(root.querySelectorAll('img'), function (im) {
      if (!okImg(im)) return;
      var s = im.currentSrc || im.src, k = big(s);
      if (seen[k]) return; seen[k] = 1;
      if (k === key0) idx = list.length;
      list.push(s);
    });
    if (!list.length) list.push(img.currentSrc || img.src);
    return { list: list, idx: idx };
  }
  function base0(u) { return String(u).split('=')[0]; }
  function fromData(img) {
    var m = img.closest('ytm-post-multi-image-renderer'), imgs = m && m.data && m.data.images;
    if (!imgs || !imgs.length) return null;
    var list = [], idx = 0, key0 = base0(img.currentSrc || img.src);
    imgs.forEach(function (it) {
      var r = it.backstageImageRenderer, t = r && r.image && r.image.thumbnails;
      if (!t || !t.length) return;
      var u = t[t.length - 1].url;
      if (base0(u) === key0) idx = list.length;
      list.push(u);
    });
    return list.length ? { list: list, idx: idx } : null;
  }
  var cache = {};
  function dec(t) {
    return t.replace(/\\(x([0-9a-fA-F]{2})|u([0-9a-fA-F]{4})|([\s\S]))/g, function (m, g, h, u, c) {
      return h ? String.fromCharCode(parseInt(h, 16)) : u ? String.fromCharCode(parseInt(u, 16)) : c;
    });
  }
  function fetchPost(href) {
    if (cache[href]) return cache[href];
    return cache[href] = fetch(href, { credentials: 'include' }).then(function (r) { return r.text(); }).then(function (t) {
      var i = t.indexOf('postMultiImageRenderer');
      if (i < 0) return [];
      var seg = dec(t.slice(i, i + 60000)), j = seg.indexOf('"images":['), out = [], seen = {};
      if (j < 0) return [];
      var d = 0, k = j + 9, e = k;
      for (; e < seg.length; e++) { var ch = seg.charAt(e); if (ch === '[') d++; else if (ch === ']' && --d === 0) break; }
      var body = seg.slice(k, e + 1), re = /"thumbnails":\[([^\]]*)\]/g, m;
      while ((m = re.exec(body))) {
        var us = m[1].match(/"url":"([^"]+)"/g);
        if (!us) continue;
        var u = us[us.length - 1].slice(7, -1);
        if (!seen[base0(u)]) { seen[base0(u)] = 1; out.push(u); }
      }
      return out;
    });
  }
  function open(list, start) {
    var cur = start;
    var o = document.createElement('div');
    o.style.cssText = 'position:fixed;inset:0;background:#000;z-index:2147483647;overflow:hidden;touch-action:none';
    var im = document.createElement('img');
    im.style.cssText = 'position:absolute;inset:0;margin:auto;max-width:100%;max-height:100%;object-fit:contain;transform-origin:50% 50%;user-select:none;-webkit-user-drag:none;will-change:transform';
    var btn = 'position:absolute;width:40px;height:40px;border-radius:20px;background:rgba(255,255,255,.2);color:#fff;font:22px/40px sans-serif;text-align:center;z-index:2;';
    var x = document.createElement('div');
    x.textContent = '\u2715';
    x.style.cssText = btn + 'top:16px;right:16px';
    var cnt = document.createElement('div');
    cnt.style.cssText = 'position:absolute;top:22px;left:50%;transform:translateX(-50%);color:#fff;font:15px sans-serif;background:rgba(0,0,0,.5);padding:2px 10px;border-radius:12px;z-index:2';
    var pv = document.createElement('div'), nx = document.createElement('div');
    pv.textContent = '\u2039'; nx.textContent = '\u203A';
    pv.style.cssText = btn + 'top:50%;left:8px;margin-top:-20px;font-size:30px';
    nx.style.cssText = btn + 'top:50%;right:8px;margin-top:-20px;font-size:30px';
    o.appendChild(im); o.appendChild(x);
    if (list.length > 1) { o.appendChild(cnt); o.appendChild(pv); o.appendChild(nx); }
    document.body.appendChild(o);
    var sc = 1, tx = 0, ty = 0, base = null, mode = '', last = 0, sx = 0, sy = 0, st = 0, multi = false, anims = [], ghost = null;
    var EASE = 'cubic-bezier(.2,.8,.2,1)';
    function tf(s, x, y) { return 'translate(' + x + 'px,' + y + 'px) scale(' + s + ')'; }
    function apply() { im.style.transform = tf(sc, tx, ty); }
    function dist(t) { return Math.hypot(t[0].clientX - t[1].clientX, t[0].clientY - t[1].clientY); }
    function stop() { var a = anims; anims = []; a.forEach(function (n) { n.finish(); }); }
    function animTo(s, nx2, ny2, d) {
      stop();
      var from = tf(sc, tx, ty);
      sc = s; tx = nx2; ty = ny2; apply();
      if (im.animate) anims.push(im.animate([{ transform: from }, { transform: tf(s, nx2, ny2) }], { duration: d || 220, easing: EASE }));
    }
    function setSrc(i) { im.onerror = function () { im.onerror = null; im.src = list[i]; }; im.src = list[i]; }
    function show(i, dir) {
      stop();
      if (ghost) { ghost.remove(); ghost = null; }
      var W = o.clientWidth + 24, from = tf(sc, tx, ty), ox = tx;
      cur = (i + list.length) % list.length;
      cnt.textContent = (cur + 1) + ' / ' + list.length;
      if (!dir || !im.animate) { setSrc(cur); sc = 1; tx = 0; ty = 0; apply(); return; }
      var old = ghost = im.cloneNode();
      old.onerror = null; old.style.transform = from;
      o.insertBefore(old, im);
      setSrc(cur); sc = 1; tx = 0; ty = 0;
      im.style.transform = tf(1, dir * W + ox, 0);
      var ready = im.decode ? im.decode().catch(function () {}) : Promise.resolve();
      Promise.race([ready, new Promise(function (r) { setTimeout(r, 150); })]).then(function () {
        if (ghost !== old) return;
        apply();
        var d = Math.max(160, 300 * (1 - Math.abs(ox) / W));
        var a = old.animate([{ transform: from }, { transform: tf(1, -dir * W, 0) }], { duration: d, easing: EASE });
        var b = im.animate([{ transform: tf(1, dir * W + ox, 0) }, { transform: tf(1, 0, 0) }], { duration: d, easing: EASE });
        a.onfinish = function () { old.remove(); if (ghost === old) ghost = null; };
        anims.push(a, b);
      });
    }
    show(cur);
    x.addEventListener('click', function (e) { e.stopPropagation(); o.remove(); });
    pv.addEventListener('click', function (e) { e.stopPropagation(); show(cur - 1, -1); });
    nx.addEventListener('click', function (e) { e.stopPropagation(); show(cur + 1, 1); });
    o.addEventListener('touchstart', function (e) {
      var t = e.touches;
      stop();
      if (t.length === 2) { mode = 'pinch'; multi = true; base = { d: dist(t), s: sc }; }
      else if (t.length === 1) {
        mode = 'pan'; base = { x: t[0].clientX - tx, y: t[0].clientY - ty };
        sx = t[0].clientX; sy = t[0].clientY; st = Date.now(); multi = false;
        var n = Date.now();
        if (n - last < 300) { mode = ''; sc > 1 ? animTo(1, 0, 0) : animTo(2.5, 0, 0); }
        last = n;
      }
    }, { passive: true });
    o.addEventListener('touchmove', function (e) {
      var t = e.touches;
      if (mode === 'pinch' && t.length === 2) { sc = Math.min(8, Math.max(1, base.s * dist(t) / base.d)); apply(); }
      else if (mode === 'pan' && t.length === 1) {
        if (sc > 1) { tx = t[0].clientX - base.x; ty = t[0].clientY - base.y; }
        else if (list.length > 1 && !multi) { tx = t[0].clientX - sx; ty = 0; }
        apply();
      }
      e.preventDefault();
    }, { passive: false });
    o.addEventListener('touchend', function (e) {
      if (e.touches.length !== 0) return;
      var c = e.changedTouches[0], dx = c.clientX - sx, dy = c.clientY - sy, v = Math.abs(dx) / Math.max(1, Date.now() - st);
      var swipe = mode === 'pan' && !multi && sc <= 1 && list.length > 1 && Math.abs(dx) > Math.abs(dy) &&
        (Math.abs(dx) > o.clientWidth * 0.25 || (Math.abs(dx) > 30 && v > 0.35));
      mode = '';
      if (swipe) { o.__swiped = Date.now(); show(dx < 0 ? cur + 1 : cur - 1, dx < 0 ? 1 : -1); return; }
      if (sc <= 1 && (tx || ty)) animTo(1, 0, 0, 200);
    });
    o.addEventListener('click', function (e) { if (e.target === o && sc <= 1 && Date.now() - (o.__swiped || 0) > 400) o.remove(); });
  }
  document.addEventListener('click', function (e) {
    if (document.querySelector('body > div[style*="2147483647"]')) return;
    var onPost = isPost();
    var els = document.elementsFromPoint(e.clientX, e.clientY), img = null;
    for (var i = 0; i < els.length; i++) {
      if (els[i].tagName === 'IMG' && (onPost || els[i].closest(POST_SEL)) && (els[i].currentSrc || els[i].src) && els[i].naturalWidth > 150 && !/\/ytc\/|\/a\//.test(els[i].src)) { img = els[i]; break; }
    }
    if (!img) return;
    e.preventDefault(); e.stopPropagation();
    var c = fromData(img);
    var ld = document.createElement('div');
    ld.style.cssText = 'position:fixed;inset:0;background:rgba(0,0,0,.85);z-index:2147483647;display:flex;align-items:center;justify-content:center;color:#fff;font:16px sans-serif';
    ld.textContent = '\u2026';
    document.body.appendChild(ld);
    var done = false, res = [], left = 0;
    function go() { if (done) return; done = true; ld.remove(); open(res.length ? res : c.list, c.idx); }
    function preload() {
      res = c.list.slice(); left = res.length;
      res.forEach(function (u, k) {
        var p = new Image();
        p.onload = function () { res[k] = p.src; if (k === c.idx || --left === 0) go(); };
        p.onerror = function () { if (--left === 0) go(); };
        p.src = big(u);
      });
    }
    var root = img.closest(POST_SEL);
    var a = root && root.querySelector('a[href*="/post/"]');
    var href = onPost && /^\/post\//.test(location.pathname) ? location.href : (a ? a.href : (onPost ? location.href : null));
    var key0 = base0(img.currentSrc || img.src);
    if (c) { setTimeout(go, 8000); preload(); return; }
    var posts = href ? fetchPost(href) : null;
    warm(img, img.closest('ytm-backstage-post-thread-renderer,ytm-backstage-post-renderer,ytd-backstage-post-renderer,ytm-post-renderer') || (onPost ? document.body : img.parentElement)).then(function () {
      c = collect(img, onPost);
      setTimeout(go, 8000);
      if (!posts) { preload(); return; }
      posts.then(function (urls) {
        if (done) return;
        if (urls && urls.length > c.list.length) {
          var k = urls.map(base0).indexOf(key0);
          c = { list: urls, idx: k < 0 ? 0 : k };
        }
        preload();
      }, function () { if (!done) preload(); });
    });
  }, true);
})();
""".trimIndent()

/** Makes the page believe it is always visible while `window.__btBg` is true, so media does not pause in the background. */
val BACKGROUND_JS = """
(function () {
  if (window.__btVis) return; window.__btVis = true;
  var proto = Document.prototype;
  var hid = Object.getOwnPropertyDescriptor(proto, 'hidden').get, vis = Object.getOwnPropertyDescriptor(proto, 'visibilityState').get;
  Object.defineProperty(document, 'hidden', { configurable: true, get: function () { return window.__btBg ? false : hid.call(document); } });
  Object.defineProperty(document, 'visibilityState', { configurable: true, get: function () { return window.__btBg ? 'visible' : vis.call(document); } });
  ['visibilitychange', 'webkitvisibilitychange'].forEach(function (n) {
    var h = function (e) { if (window.__btBg) e.stopImmediatePropagation(); };
    window.addEventListener(n, h, true); document.addEventListener(n, h, true);
  });
})();
""".trimIndent()

private val QUALITY_JS = """
(function () {
  if (window.__btQi) return;
  var names = {144: 'tiny', 240: 'small', 360: 'medium', 480: 'large', 720: 'hd720', 1080: 'hd1080'};
  var lastKey = null;
  window.__btQi = setInterval(function () {
    var q = window.__btQ; if (!q) return;
    var shorts = location.pathname.indexOf('/shorts/') === 0;
    var h = shorts ? q.s : q.r;
    var key = location.pathname + location.search + '|' + h;
    if (!h || key === lastKey) return;
    var p = document.querySelector('#movie_player, #shorts-player, .html5-video-player');
    if (!p || !p.setPlaybackQualityRange || !document.querySelector('video')) return;
    var n = names[h]; if (!n) return;
    try { p.setPlaybackQualityRange(n, n); p.setPlaybackQuality && p.setPlaybackQuality(n); lastKey = key; } catch (e) {}
  }, 1000);
})();
""".trimIndent()

/** WebView that can pretend its window stays visible, because Chromium pauses playing media once the window is hidden. */
class BackgroundWebView(context: Context) : WebView(context) {
    var keepVisible = true
    override fun onWindowVisibilityChanged(visibility: Int) = super.onWindowVisibilityChanged(if (keepVisible) View.VISIBLE else visibility)
}

/**
 * WebView for `window.open` popups such as OAuth sign-in. Shares the app's cookie store, closes itself
 * on `window.close`, and hands the URL back via [onReturn] once it lands on the owning site again —
 * but only after it has visited another domain, so a popup that starts on the site isn't closed at once.
 */
@SuppressLint("SetJavaScriptEnabled")
fun createAuthPopup(context: Context, returnsTo: (String) -> Boolean, onReturn: (String) -> Unit, onClose: () -> Unit): BackgroundWebView =
    BackgroundWebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        settings.userAgentString = settings.userAgentString.replace("; wv", "").replace(" Version/4.0", "")
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.setSupportMultipleWindows(true)
        settings.javaScriptCanOpenWindowsAutomatically = true
        var leftSite = false
        var done = false
        fun arrived(url: String?) {
            if (done || url.isNullOrBlank()) return
            if (returnsTo(url)) { if (leftSite) { done = true; post { onReturn(url) } } } else leftSite = true
        }
        webChromeClient = object : WebChromeClient() {
            override fun onCloseWindow(window: WebView) { window.post { onClose() } }
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean {
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                transport.webView = view
                resultMsg.sendToTarget()
                return true
            }
        }
        webViewClient = object : WebViewClient() {
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) = arrived(url)
            override fun onPageFinished(view: WebView, url: String) = arrived(view.url ?: url)
        }
    }

/** Full-screen overlay showing an auth [popup] WebView above the page, with a way to dismiss it. */
@Composable
fun AuthPopupOverlay(popup: WebView, onClose: () -> Unit) {
    BackHandler { onClose() }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AndroidView(factory = { popup.also { (it.parent as? ViewGroup)?.removeView(it) } }, modifier = Modifier.fillMaxSize())
        androidx.compose.material3.FilledIconButton(
            onClose,
            Modifier.align(Alignment.TopEnd).padding(8.dp),
        ) { Icon(androidx.compose.material.icons.Icons.Default.Close, stringResource(R.string.back)) }
    }
}

/** Keeps a single WebView alive across tab switches so the YouTube session isn't reloaded. */
enum class PageError { Offline, Failed }

class BrowserHolder(context: Context) {
    private val _url = MutableStateFlow("")
    val url: StateFlow<String> = _url
    private val _canGoBack = MutableStateFlow(false)
    val canGoBack: StateFlow<Boolean> = _canGoBack
    private val _error = MutableStateFlow<PageError?>(null)
    /** Non-null while the main page failed to load (offline or otherwise). */
    val error: StateFlow<PageError?> = _error
    private val _customView = MutableStateFlow<View?>(null)
    /** Non-null while the page shows a fullscreen video. */
    val customView: StateFlow<View?> = _customView
    private var customCallback: WebChromeClient.CustomViewCallback? = null
    private val _popup = MutableStateFlow<WebView?>(null)
    /** Non-null while a `window.open` popup (e.g. sign-in) is shown. */
    val popup: StateFlow<WebView?> = _popup
    private val prefs = context.applicationContext.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val _background = MutableStateFlow(prefs.getBoolean("background_listen", true))
    /** When true YouTube keeps playing with the app in the background; when false (locked) it is paused as soon as the app leaves the screen. */
    val background: StateFlow<Boolean> = _background

    fun setBackground(on: Boolean) {
        _background.value = on
        prefs.edit().putBoolean("background_listen", on).apply()
        webView.keepVisible = on
        applyBackground()
    }

    private var shortsAuto = true
    private val _pip = MutableStateFlow(false)
    /** True while the activity is in picture-in-picture mode. */
    val pip: StateFlow<Boolean> = _pip

    fun setShortsAutoplay(on: Boolean) { shortsAuto = on; applyFeatures() }
    fun setPip(on: Boolean) { _pip.value = on; applyFeatures() }
    private fun applyFeatures() { webView.evaluateJavascript("window.__btShortsAuto=$shortsAuto;document.documentElement.classList.toggle('__btpip',${_pip.value});window.__btPip&&window.__btPip(${_pip.value})", null) }

    private fun applyBackground() { webView.evaluateJavascript("window.__btBg=${_background.value}", null) }

    /** Called when the app leaves/returns to the screen. */
    fun onAppStopped() {
        if (_background.value) return
        webView.evaluateJavascript("document.querySelectorAll('video,audio').forEach(function(v){v.pause()})", null)
        webView.onPause()
    }

    fun onAppStarted() { webView.onResume() }

    @SuppressLint("SetJavaScriptEnabled")
    val webView = BackgroundWebView(context.applicationContext).apply {
        keepVisible = _background.value
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        settings.userAgentString = settings.userAgentString.replace("; wv", "").replace(" Version/4.0", "")
        settings.javaScriptEnabled = true
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.setSupportMultipleWindows(true)
        settings.javaScriptCanOpenWindowsAutomatically = true
        val night = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        setBackgroundColor(if (night) android.graphics.Color.parseColor("#0F0F0F") else android.graphics.Color.WHITE)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            androidx.webkit.WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, true)
        }
        CookieManager.getInstance().setCookie("https://www.youtube.com", "PREF=f6=${if (night) 400 else 80000}; domain=.youtube.com; path=/; secure")
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                customCallback?.onCustomViewHidden()
                customCallback = callback
                _customView.value = view
            }

            override fun onHideCustomView() = exitFullscreen()

            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean {
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                closePopup()
                _popup.value = createAuthPopup(view.context, { it.contains("youtube.com") || it.contains("youtu.be") }, { u -> closePopup(); view.loadUrl(u) }, ::closePopup)
                transport.webView = _popup.value
                resultMsg.sendToTarget()
                return true
            }
        }
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                AdBlocker.intercept(request)
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                if (request.isForMainFrame) _error.value = if (isOnline()) PageError.Failed else PageError.Offline
            }
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) { _error.value = null; sync(view); applyBackground(); view.evaluateJavascript(FEATURES_JS, null); applyFeatures(); view.evaluateJavascript(AdBlocker.script, null); applyQuality() }
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) = sync(view)
            override fun onPageFinished(view: WebView, url: String) { view.evaluateJavascript(FEATURES_JS, null); applyFeatures(); view.evaluateJavascript(ZOOM_JS, null); sync(view); view.evaluateJavascript(AdBlocker.script, null); applyQuality(); pollAdStats() }
        }
        AdBlocker.init(context)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(this, AdBlocker.coreScript, setOf("https://*.youtube.com", "https://youtube.com"))
            WebViewCompat.addDocumentStartJavaScript(this, ZOOM_JS, setOf("https://*.youtube.com", "https://youtube.com"))
            WebViewCompat.addDocumentStartJavaScript(this, FEATURES_JS, setOf("https://*.youtube.com", "https://youtube.com"))
            WebViewCompat.addDocumentStartJavaScript(this, BACKGROUND_JS, setOf("https://*.youtube.com", "https://youtube.com"))
        }
        loadUrl("https://www.youtube.com")
    }

    private val appContext = context.applicationContext
    private var playHeights = IntArray(4)

    private val statsPoll = object : Runnable {
        override fun run() { pollAdStats(); webView.postDelayed(this, 10_000) }
    }

    init { webView.postDelayed(statsPoll, 10_000) }

    /** Moves the in-page engine's counters (reset on read) into [AdBlocker]'s persisted total. */
    fun pollAdStats() {
        webView.evaluateJavascript(AD_STATS_JS) { v ->
            v?.trim('"')?.toLongOrNull()?.let(AdBlocker::addPageBlocked)
            AdBlocker.flushStats(appContext)
        }
    }

    /** [heights] order: regular wifi, regular mobile, shorts wifi, shorts mobile (0 = auto). */
    fun setPlaybackHeights(heights: IntArray) { playHeights = heights; applyQuality() }

    fun applyQuality() {
        val mobile = appContext.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered == true
        val r = playHeights[if (mobile) 1 else 0]
        val s = playHeights[if (mobile) 3 else 2]
        webView.evaluateJavascript("window.__btQ={r:$r,s:$s};$QUALITY_JS", null)
    }

    private fun sync(view: WebView) { _url.value = view.url.orEmpty(); _canGoBack.value = view.canGoBack() }

    private fun isOnline(): Boolean {
        val cm = appContext.getSystemService(android.net.ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** Retries the page that failed (or the home page when nothing was loaded yet). */
    fun retry() {
        _error.value = null
        val current = webView.url?.takeIf { it.startsWith("http") }
        if (current != null) webView.reload() else webView.loadUrl("https://www.youtube.com")
    }

    /** Videos currently rendered on the page, read from the DOM (so what you see is what gets downloaded). Call on the main thread. */
    suspend fun scrapeVideos(): List<PlaylistEntryMeta> = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        webView.evaluateJavascript(SCRAPE_JS) { raw ->
            val list = runCatching {
                val arr = org.json.JSONArray(org.json.JSONTokener(raw).nextValue() as String)
                (0 until arr.length()).map { arr.getJSONArray(it).let { r -> PlaylistEntryMeta(r.getString(0), r.getString(1).ifBlank { r.getString(0) }) } }
            }.getOrDefault(emptyList())
            cont.resumeWith(Result.success(list))
        }
    }

    fun goBack() = webView.goBack()
    fun load(url: String) = webView.loadUrl(url)

    fun exitFullscreen() {
        _customView.value = null
        customCallback?.onCustomViewHidden()
        customCallback = null
    }

    fun closePopup() {
        _popup.value?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        _popup.value = null
    }

    fun destroy() { webView.removeCallbacks(statsPoll); AdBlocker.flushStats(appContext); exitFullscreen(); closePopup(); (webView.parent as? ViewGroup)?.removeView(webView); webView.destroy() }
}

fun isPlaylistPage(url: String) = url.contains("youtube.com/playlist") && DownloadScheduler.playlistId(url) != null

fun isVideoUrl(url: String) =
    url.contains("youtube.com") && (url.contains("/watch") && url.contains("v=") || url.contains("/shorts/")) ||
        url.contains("youtu.be/")

@Composable
fun BrowserScreen(
    holder: BrowserHolder,
    floatingHidden: Boolean,
    onToggleFloating: () -> Unit,
    onDownload: (DownloadRequest) -> Unit,
) {
    val ctx = LocalContext.current
    val url by holder.url.collectAsState()
    val canGoBack by holder.canGoBack.collectAsState()
    val pageError by holder.error.collectAsState()
    var chooser by remember { mutableStateOf(false) }
    val background by holder.background.collectAsState()
    val popup by holder.popup.collectAsState()
    val pip by holder.pip.collectAsState()

    BackHandler(enabled = canGoBack) { holder.goBack() }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { holder.webView.also { (it.parent as? ViewGroup)?.removeView(it) } },
            onRelease = { (it.parent as? ViewGroup)?.removeView(it) },
            modifier = Modifier.fillMaxSize(),
        )
        pageError?.let { err ->
            Column(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                com.blacktube.app.ui.components.EmptyState(
                    if (err == PageError.Offline) Icons.Default.WifiOff else Icons.Default.ErrorOutline,
                    stringResource(if (err == PageError.Offline) R.string.browser_offline_title else R.string.browser_error_title) + "\n" + stringResource(R.string.browser_offline_hint),
                )
                androidx.compose.material3.Button(holder::retry) {
                    Icon(Icons.Default.Refresh, null, Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.retry))
                }
            }
        }
        if (!pip) androidx.compose.material3.SmallFloatingActionButton(
            onClick = onToggleFloating,
            modifier = Modifier.align(Alignment.BottomStart).padding(16.dp).alpha(if (floatingHidden) 0.3f else 1f),
            containerColor = if (floatingHidden) androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.colorScheme.secondaryContainer,
            elevation = androidx.compose.material3.FloatingActionButtonDefaults.elevation(if (floatingHidden) 0.dp else 6.dp, 0.dp, 0.dp, 0.dp),
        ) {
            Icon(
                if (floatingHidden) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                stringResource(if (floatingHidden) R.string.show_floating else R.string.hide_floating),
            )
        }
        if (!floatingHidden && !pip) Column(Modifier.align(Alignment.BottomEnd).padding(16.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ExtendedFloatingActionButton(
                onClick = { holder.setBackground(!background) },
                containerColor = if (background) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                icon = { Icon(if (background) Icons.Default.Headphones else Icons.Default.Lock, null) },
                text = { Text(stringResource(if (background) R.string.listen else R.string.listen_locked)) },
            )
            if (isVideoUrl(url) || isPlaylistPage(url)) ExtendedFloatingActionButton(
                onClick = { chooser = true },
                icon = { Icon(Icons.Default.Download, null) },
                text = { Text(stringResource(R.string.download)) },
            )
        }
        popup?.let { AuthPopupOverlay(it, holder::closePopup) }
    }

    if (chooser) DownloadDialog(url, holder.webView.title, holder::scrapeVideos, { chooser = false }, onDownload)
}

private enum class Mode { Single, Whole, Pick, Page }

@Composable
fun DownloadDialog(url: String, pageTitle: String?, scrape: suspend () -> List<PlaylistEntryMeta>, onDismiss: () -> Unit, onDownload: (DownloadRequest) -> Unit, allowPage: Boolean = true) {
    val container = LocalContext.current.container
    var name by remember { mutableStateOf(cleanPageTitle(pageTitle)) }
    var edited by remember { mutableStateOf(false) }
    val hasPlaylist = DownloadScheduler.playlistId(url) != null || isSoundCloudPlaylist(url)
    val pageIsPlaylist = allowPage && isPlaylistPage(url)
    val scSet = isSoundCloudPlaylist(url)
    var mode by remember { mutableStateOf(if (pageIsPlaylist || scSet) Mode.Whole else Mode.Single) }
    var loading by remember { mutableStateOf(!pageIsPlaylist && !scSet) }
    var existing by remember { mutableStateOf<List<String>>(emptyList()) }
    var pickAudio by remember { mutableStateOf<Boolean?>(null) }
    var saveAsPlaylist by remember { mutableStateOf(false) }
    var limitText by remember { mutableStateOf("200") }
    val limit = limitText.toIntOrNull()?.coerceIn(1, 200) ?: 200

    LaunchedEffect(url) {
        if (!pageIsPlaylist && !scSet) runCatching { container.ytDlp.fetchMeta(url) }.onSuccess {
            if (!edited) name = it.title
            existing = container.repository.existingFormats(it.id)
        }
        loading = false
    }
    val start = { audio: Boolean ->
        when (mode) {
            Mode.Pick, Mode.Page -> pickAudio = audio
            else -> { onDownload(DownloadRequest(url, audio, name.trim(), mode == Mode.Whole, saveAsPlaylist = saveAsPlaylist, limit = if (mode == Mode.Whole) limit else 0)); onDismiss() }
        }
    }
    val canStart = mode != Mode.Single || name.isNotBlank()

    pickAudio?.let { audio ->
        val load: suspend () -> PlaylistMeta = if (mode == Mode.Page) {
            { PlaylistMeta(cleanPageTitle(pageTitle).ifBlank { "YouTube playlist" }, scrape().also { check(it.isNotEmpty()) { container.app.getString(R.string.page_no_videos) } }) }
        } else {
            { container.ytDlp.fetchPlaylist(DownloadScheduler.playlistUrl(url)) }
        }
        PickVideosDialog(load, { pickAudio = null }) { ids, title, titles ->
            onDownload(DownloadRequest(url, audio, playlist = true, ids = ids, playlistTitle = title, titles = titles, saveAsPlaylist = saveAsPlaylist)); onDismiss()
        }
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.download_title)) },
        text = {
            Column {
                if (hasPlaylist) {
                    val options = buildList {
                        if (!pageIsPlaylist && !scSet) add(Mode.Single to R.string.download_single)
                        add(Mode.Whole to R.string.download_playlist)
                        add(Mode.Pick to R.string.choose_videos)
                        if (pageIsPlaylist) add(Mode.Page to R.string.choose_from_page)
                    }
                    options.forEach { (m, label) ->
                        Row(Modifier.fillMaxWidth().selectable(mode == m, onClick = { mode = m }, role = Role.RadioButton), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(mode == m, null, Modifier.padding(end = 12.dp, top = 8.dp, bottom = 8.dp))
                            Text(stringResource(label))
                        }
                    }
                }
                if (mode != Mode.Single) Row(Modifier.fillMaxWidth().selectable(saveAsPlaylist, onClick = { saveAsPlaylist = !saveAsPlaylist }, role = Role.Checkbox), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(saveAsPlaylist, null, Modifier.padding(end = 12.dp, top = 8.dp, bottom = 8.dp))
                    Text(stringResource(R.string.save_as_playlist))
                }
                when (mode) {
                    Mode.Whole -> Column {
                        Text(stringResource(R.string.download_playlist_hint), Modifier.padding(top = 8.dp))
                        OutlinedTextField(
                            limitText, { v -> limitText = v.filter { it.isDigit() }.take(3) },
                            label = { Text(stringResource(R.string.playlist_limit)) },
                            supportingText = { Text(stringResource(R.string.playlist_limit_hint)) },
                            singleLine = true,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                    }
                    Mode.Pick -> Unit
                    Mode.Page -> Text(stringResource(R.string.choose_from_page_hint), Modifier.padding(top = 8.dp))
                    Mode.Single -> {
                        OutlinedTextField(
                            name, { name = it; edited = true },
                            label = { Text(stringResource(R.string.file_name)) },
                            supportingText = { Text(stringResource(if (loading) R.string.fetching_title else R.string.file_name_hint)) },
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        )
                        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                        if (existing.isNotEmpty()) Text(stringResource(R.string.already_downloaded, existing.joinToString { it.uppercase() }), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { TextButton({ start(false) }, enabled = canStart) { Text(stringResource(R.string.mp4_video)) } },
        dismissButton = {
            Row {
                TextButton(onDismiss) { Text(stringResource(R.string.cancel)) }
                TextButton({ start(true) }, enabled = canStart) { Text(stringResource(R.string.mp3_audio)) }
            }
        },
    )
}

@Composable
internal fun PickVideosDialog(load: suspend () -> PlaylistMeta, onDismiss: () -> Unit, onConfirm: (ids: List<String>, title: String, titles: Map<String, String>) -> Unit) {
    var playlist by remember { mutableStateOf<PlaylistMeta?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val selected = remember { mutableStateListOf<String>() }

    LaunchedEffect(Unit) {
        runCatching { load() }
            .onSuccess { p -> playlist = p; selected.addAll(p.entries.map { it.id }) }
            .onFailure { error = it.message ?: "?" }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.choose_videos_title)) },
        text = {
            val p = playlist
            when {
                error != null -> Text(error!!)
                p == null -> Column { Text(stringResource(R.string.loading_playlist)); LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp)) }
                else -> Column {
                    Row(Modifier.fillMaxWidth().selectable(selected.size == p.entries.size, onClick = {
                        if (selected.size == p.entries.size) selected.clear() else { selected.clear(); selected.addAll(p.entries.map { it.id }) }
                    }), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(selected.size == p.entries.size, null)
                        Text(stringResource(R.string.select_all), Modifier.padding(start = 12.dp))
                    }
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(p.entries, key = { it.id }) { e ->
                            Row(Modifier.fillMaxWidth().selectable(e.id in selected, onClick = { if (e.id in selected) selected.remove(e.id) else selected.add(e.id) }).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(e.id in selected, null)
                                Text(e.title, Modifier.padding(start = 12.dp), maxLines = 2)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton({ playlist?.let { p -> onConfirm(p.entries.map { it.id }.filter { it in selected }, p.title, p.entries.associate { it.id to it.title }) } }, enabled = selected.isNotEmpty()) {
                Text(stringResource(R.string.download_selected, selected.size))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
