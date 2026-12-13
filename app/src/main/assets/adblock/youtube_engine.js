/*
 * BlackTube YouTube ad engine.
 * Techniques adapted from YoutubeAdblock by Matthew Parker (SysAdminDoc), MIT License.
 * https://github.com/SysAdminDoc/YoutubeAdblock - see NOTICE-YoutubeAdblock.txt.
 *
 * Layers: payload pruning (JSON.parse / fetch / XHR / initial page data), outbound no-ad flag,
 * anti-detection (abnormality + 17s stall timer), server-stitched-ad skip, in-player ad fast-forward
 * and Shorts ad skipping. Runs at document start.
 */
(function () {
  'use strict';
  if (window.__btAdEngine) return;
  window.__btAdEngine = true;

  var stats = window.__btAdStats = { blocked: 0, pruned: 0, ssapSkipped: 0 };

  /* ---------------------------------------------------------------- native masking */
  var maskMap = new WeakMap();
  var origToString = Function.prototype.toString;
  var toStringProxy = new Proxy(origToString, {
    apply: function (target, thisArg, args) {
      if (typeof thisArg === 'function' && maskMap.has(thisArg)) return Reflect.apply(target, maskMap.get(thisArg), args);
      return Reflect.apply(target, thisArg, args);
    }
  });
  maskMap.set(toStringProxy, origToString);
  try { Function.prototype.toString = toStringProxy; } catch (e) {}

  function mask(fake, original) { try { maskMap.set(fake, original); } catch (e) {} return fake; }
  function override(obj, prop, value) {
    try { obj[prop] = value; if (obj[prop] === value) return true; } catch (e) {}
    try { Object.defineProperty(obj, prop, { value: value, writable: true, configurable: true, enumerable: true }); return true; } catch (e) {}
    return false;
  }
  var origParse = JSON.parse;

  /* ---------------------------------------------------------------- payload pruning */
  var PRUNE_PATHS = [
    'adPlacements', 'adSlots', 'playerAds', 'adBreakHeartbeatParams',
    'playerResponse.adPlacements', 'playerResponse.adSlots', 'playerResponse.playerAds', 'playerResponse.adBreakHeartbeatParams',
    'responseContext.adSignalsInfo',
    'playerResponse.auxiliaryUi.messageRenderers.upsellDialogRenderer', 'auxiliaryUi.messageRenderers.upsellDialogRenderer'
  ];
  var AD_KEYS = [
    'adSlotRenderer', 'promotedSparklesWebRenderer', 'promotedSparklesTextSearchRenderer', 'displayAdRenderer',
    'inFeedAdLayoutRenderer', 'inlineAdLayoutRenderer', 'linkedInstreamAdRenderer', 'bannerPromoRenderer',
    'statementBannerRenderer', 'compactPromotedVideoRenderer', 'compactPromotedItemRenderer', 'promotedVideoRenderer',
    'backgroundPromoRenderer', 'actionCompanionAdRenderer', 'companionSlotRenderer', 'brandVideoSingletonRenderer',
    'brandVideoShelfRenderer', 'playerLegacyDesktopWatchAdsRenderer', 'adBreakServiceRenderer', 'shoppingCarouselRenderer',
    'merchandiseShelfRenderer'
  ];
  var AD_HINTS = ['"adPlacements"', '"adSlots"', '"playerAds"', 'adSlotRenderer', 'adClientParams', '"adBreakHeartbeatParams"',
    'promotedSparkles', 'promotedVideoRenderer', 'compactPromotedVideoRenderer', 'statementBannerRenderer', 'brandVideo',
    'inlineAdLayoutRenderer', 'inFeedAdLayoutRenderer', 'linkedInstreamAdRenderer', 'upsellDialogRenderer', 'displayAdRenderer',
    'bannerPromoRenderer', 'adBreakServiceRenderer', 'shoppingCarouselRenderer', 'merchandiseShelfRenderer', 'adSignalsInfo'];

  function mightContainAds(text) {
    if (typeof text !== 'string' || text.length < 20) return false;
    for (var i = 0; i < AD_HINTS.length; i++) if (text.indexOf(AD_HINTS[i]) !== -1) return true;
    return false;
  }
  function deleteNested(obj, path) {
    var keys = path.split('.'), cur = obj, i;
    for (i = 0; i < keys.length - 1; i++) {
      if (cur == null || typeof cur !== 'object') return false;
      cur = cur[keys[i]];
    }
    if (cur != null && typeof cur === 'object' && keys[keys.length - 1] in cur) { try { delete cur[keys[keys.length - 1]]; return true; } catch (e) {} }
    return false;
  }
  function isAdNode(x) {
    if (!x || typeof x !== 'object') return false;
    var i;
    for (i = 0; i < AD_KEYS.length; i++) if (AD_KEYS[i] in x) return true;
    var c = x.richItemRenderer && x.richItemRenderer.content;
    if (c) for (i = 0; i < AD_KEYS.length; i++) if (AD_KEYS[i] in c) return true;
    var w = (x.command && x.command.reelWatchEndpoint) || x.reelWatchEndpoint;
    return !!(w && w.adClientParams && w.adClientParams.isAd !== false);
  }
  function deepPrune(o, depth) {
    if (!o || typeof o !== 'object' || depth > 40) return false;
    var changed = false, i;
    if (Array.isArray(o)) {
      for (i = o.length - 1; i >= 0; i--) {
        if (isAdNode(o[i])) { o.splice(i, 1); changed = true; }
        else if (deepPrune(o[i], depth + 1)) changed = true;
      }
      return changed;
    }
    for (var k in o) {
      if (PRUNE_PATHS.indexOf(k) !== -1 || AD_KEYS.indexOf(k) !== -1) { try { delete o[k]; changed = true; } catch (e) {} continue; }
      if (deepPrune(o[k], depth + 1)) changed = true;
    }
    return changed;
  }
  function pruneObject(obj) {
    if (!obj || typeof obj !== 'object') return false;
    var changed = false;
    try {
      for (var i = 0; i < PRUNE_PATHS.length; i++) if (deleteNested(obj, PRUNE_PATHS[i])) changed = true;
      if (deepPrune(obj, 0)) changed = true;
    } catch (e) {}
    if (changed) stats.pruned++;
    return changed;
  }
  function replaceAdKeys(text) {
    return text.replace(/"adPlacements"/g, '"no_ads"').replace(/"adSlots"/g, '"no_ads"').replace(/"playerAds"/g, '"no_ads"');
  }

  /* JSON.parse */
  (function () {
    var proxy = new Proxy(origParse, {
      apply: function (target, thisArg, args) {
        var result = Reflect.apply(target, thisArg, args);
        try { if (result && typeof result === 'object' && mightContainAds(args[0])) pruneObject(result); } catch (e) {}
        return result;
      }
    });
    override(JSON, 'parse', mask(proxy, origParse));
  })();

  /* ---------------------------------------------------------------- request classification */
  var INTERCEPT_RE = /\/youtubei\/v1\/(?:player|get_watch|tenx_player|browse|search|next|guide|reel_watch_sequence|get_survey)|\/watch\?|\/playlist\?list=|\/reel_watch_sequence/;
  var PLAYER_RE = /\/youtubei\/v1\/(?:player|get_watch|tenx_player)(?:\?|$)/;
  var AD_PATH_RE = /^(?:\/pagead\/|\/api\/stats\/(?:ads|atr)(?:\/|$)|\/pcs\/activeview(?:\/|$)|\/get_midroll_info(?:\/|$)|\/ptracking(?:\/|$)|\/youtubei\/v1\/player\/ad_break(?:\?|$))/i;

  function isAdRequest(value) {
    if (!value) return false;
    try {
      var u = new URL(String(value), location.href), h = u.hostname.toLowerCase();
      if (/(^|\.)(doubleclick\.net|googlesyndication\.com|googleadservices\.com)$/.test(h)) return true;
      if ((h === 'google.com' || h === 'www.google.com') && u.pathname.indexOf('/pagead/') === 0) return true;
      return /(^|\.)(youtube\.com|youtube-nocookie\.com|youtubekids\.com)$/.test(h) && AD_PATH_RE.test(u.pathname);
    } catch (e) { return false; }
  }

  /* outbound "no ad" flag on player requests */
  function injectNoAdFlag(obj) {
    try {
      if (!obj || typeof obj !== 'object') return false;
      var ctx = (obj.playbackContext && obj.playbackContext.contentPlaybackContext) || obj.contentPlaybackContext;
      if (ctx && typeof ctx === 'object' && ctx.isInlinePlaybackNoAd !== true) { ctx.isInlinePlaybackNoAd = true; return true; }
    } catch (e) {}
    return false;
  }
  function rewriteBody(text) {
    if (typeof text !== 'string' || text.indexOf('contentPlaybackContext') === -1) return null;
    try { var body = origParse.call(JSON, text); if (injectNoAdFlag(body)) return JSON.stringify(body); } catch (e) {}
    return null;
  }

  function rewriteText(text) {
    var modified = replaceAdKeys(text);
    var obj = origParse.call(JSON, modified);
    var pruned = pruneObject(obj);
    return (!pruned && modified === text) ? null : JSON.stringify(obj);
  }

  /* fetch */
  (function () {
    var origFetch = window.fetch;
    if (typeof origFetch !== 'function') return;
    var proxy = new Proxy(origFetch, {
      apply: function (target, thisArg, args) {
        var req = args[0], url = typeof req === 'string' ? req : (req && typeof req.url === 'string' ? req.url : (req && req.href) || '');
        if (isAdRequest(url)) {
          stats.blocked++;
          return Promise.resolve(new Response('{}', { status: 200, statusText: 'OK', headers: { 'content-type': 'application/json' } }));
        }
        if (PLAYER_RE.test(url)) {
          try {
            var init = args[1];
            if (init && typeof init.body === 'string') { var rb = rewriteBody(init.body); if (rb !== null) args[1] = Object.assign({}, init, { body: rb }); }
          } catch (e) {}
        }
        if (!INTERCEPT_RE.test(url)) return Reflect.apply(target, thisArg, args);
        return Reflect.apply(target, thisArg, args).then(function (response) {
          try {
            if (!response || !response.ok) return response;
            var ct = (response.headers && response.headers.get && response.headers.get('content-type')) || '';
            if (ct && !/json|javascript|text\/plain/i.test(ct)) return response;
            return response.clone().text().then(function (text) {
              if (!mightContainAds(text)) return response;
              try {
                var out = rewriteText(text);
                if (out === null) return response;
                var headers = new Headers(response.headers); headers.delete('content-length');
                stats.blocked++;
                return new Response(out, { status: response.status, statusText: response.statusText, headers: headers });
              } catch (e) { return response; }
            }, function () { return response; });
          } catch (e) { return response; }
        });
      }
    });
    override(window, 'fetch', mask(proxy, origFetch));
  })();

  /* XMLHttpRequest */
  (function () {
    var proto = window.XMLHttpRequest && XMLHttpRequest.prototype;
    if (!proto) return;
    var origOpen = proto.open, origSend = proto.send;
    var open = function (method, url) {
      var args = Array.prototype.slice.call(arguments);
      this.__btUrl = url != null ? String(url) : '';
      this.__btBlocked = isAdRequest(this.__btUrl);
      if (this.__btBlocked) args[1] = 'data:application/json,%7B%7D';
      return origOpen.apply(this, args);
    };
    var send = function (body) {
      if (this.__btBlocked) { stats.blocked++; return origSend.call(this, null); }
      if (typeof body === 'string' && PLAYER_RE.test(this.__btUrl || '')) { var rb = rewriteBody(body); if (rb !== null) body = rb; }
      if (!INTERCEPT_RE.test(this.__btUrl || '')) return origSend.call(this, body);
      var xhr = this;
      function handle() {
        if (xhr.readyState !== 4) return;
        try { xhr.removeEventListener('readystatechange', handle, true); } catch (e) {}
        try {
          var rt = xhr.responseType, text;
          if (rt === '' || rt === 'text') text = xhr.responseText || '';
          else if (rt === 'json') { if (!xhr.response || typeof xhr.response !== 'object') return; text = JSON.stringify(xhr.response); }
          else return;
          if (!mightContainAds(text)) return;
          var out = rewriteText(text);
          if (out === null) return;
          stats.blocked++;
          if (rt === 'json') Object.defineProperty(xhr, 'response', { value: origParse.call(JSON, out), writable: false, configurable: true });
          else {
            Object.defineProperty(xhr, 'responseText', { value: out, writable: false, configurable: true });
            Object.defineProperty(xhr, 'response', { value: out, writable: false, configurable: true });
          }
        } catch (e) {}
      }
      xhr.addEventListener('readystatechange', handle, { capture: true });
      return origSend.call(this, body);
    };
    override(proto, 'open', mask(open, origOpen));
    override(proto, 'send', mask(send, origSend));
  })();

  /* Object.assign: lands the no-ad flag even if fetch/XHR proxies are locked out */
  (function () {
    var orig = Object.assign;
    var proxy = new Proxy(orig, {
      apply: function (target, thisArg, args) {
        var r = Reflect.apply(target, thisArg, args);
        if (r && typeof r === 'object' && ('playbackContext' in r || 'contentPlaybackContext' in r)) injectNoAdFlag(r);
        return r;
      }
    });
    override(Object, 'assign', mask(proxy, orig));
  })();

  /* initial page data */
  var TRAPS = {
    ytInitialPlayerResponse: ['playerAds', 'adPlacements', 'adSlots', 'adBreakHeartbeatParams', 'auxiliaryUi.messageRenderers.upsellDialogRenderer'],
    playerResponse: ['adPlacements', 'adSlots', 'playerAds'],
    ytInitialData: []
  };
  Object.keys(TRAPS).forEach(function (root) {
    function clean(v) {
      if (!v || typeof v !== 'object') return v;
      try {
        var any = false;
        TRAPS[root].forEach(function (p) { if (deleteNested(v, p)) any = true; });
        if (deepPrune(v, 0)) any = true;
        if (any) stats.pruned++;
      } catch (e) {}
      return v;
    }
    try {
      var value = window[root];
      if (value) clean(value);
      Object.defineProperty(window, root, { configurable: true, enumerable: true, get: function () { return value; }, set: function (v) { value = clean(v); } });
    } catch (e) {}
  });

  /* ---------------------------------------------------------------- anti-detection */
  /* abnormality detection callbacks */
  (function () {
    var orig = Promise.prototype.then, checked = new WeakSet(), bad = new WeakSet(), noop = function () {};
    var proxy = new Proxy(orig, {
      apply: function (target, thisArg, args) {
        var f = args[0];
        if (typeof f === 'function') {
          if (bad.has(f)) { args[0] = noop; stats.blocked++; }
          else if (!checked.has(f)) {
            checked.add(f);
            try {
              var s = origToString.call(f);
              if (s.length < 4096 && s.indexOf('onAbnormalityDetected') !== -1) { bad.add(f); args[0] = noop; stats.blocked++; }
            } catch (e) {}
          }
        }
        return Reflect.apply(target, thisArg, args);
      }
    });
    override(Promise.prototype, 'then', mask(proxy, orig));
  })();

  /* ~17s playback stall timer */
  (function () {
    var orig = window.setTimeout, killed = new WeakSet(), inspected = new WeakSet();
    var proxy = new Proxy(orig, {
      apply: function (target, thisArg, args) {
        var fn = args[0], delay = args[1];
        if (typeof fn !== 'function' || typeof delay !== 'number' || delay < 16000 || delay > 18000) return Reflect.apply(target, thisArg, args);
        if (killed.has(fn)) args[1] = 1;
        else if (!inspected.has(fn)) {
          inspected.add(fn);
          try {
            var s = origToString.call(fn), native = s.indexOf('[native code]') !== -1;
            if (/onAbnormal|adBlock|adblock|abnormalityDetected/.test(s)) { killed.add(fn); args[1] = 1; }
            else if (native && delay === 17000) { killed.add(fn); args[1] = 8 + Math.floor(Math.random() * 38); }
          } catch (e) {}
        }
        return Reflect.apply(target, thisArg, args);
      }
    });
    override(window, 'setTimeout', mask(proxy, orig));
  })();

  /* service workers sit in front of our network hooks */
  try {
    var sw = navigator.serviceWorker;
    if (sw) {
      var origReg = sw.register, origGet = sw.getRegistration, origGetAll = sw.getRegistrations;
      if (origReg) Object.defineProperty(sw, 'register', { value: mask(function () { return Promise.resolve(undefined); }, origReg), writable: true, configurable: true });
      if (origGet) Object.defineProperty(sw, 'getRegistration', { value: mask(function () { return Promise.resolve(undefined); }, origGet), writable: true, configurable: true });
      if (origGetAll) Object.defineProperty(sw, 'getRegistrations', { value: mask(function () { return Promise.resolve([]); }, origGetAll), writable: true, configurable: true });
    }
  } catch (e) {}

  /* same-origin iframes must not hand out pristine fetch / JSON.parse */
  try {
    var desc = Object.getOwnPropertyDescriptor(HTMLIFrameElement.prototype, 'contentWindow');
    if (desc && desc.get) {
      Object.defineProperty(HTMLIFrameElement.prototype, 'contentWindow', {
        configurable: true, enumerable: desc.enumerable,
        get: function () {
          var w = desc.get.call(this);
          try {
            if (w && !w.__btBridged) {
              void w.document;
              w.fetch = window.fetch; w.Request = window.Request; w.Response = window.Response;
              w.XMLHttpRequest = window.XMLHttpRequest;
              if (w.JSON) w.JSON.parse = JSON.parse;
              Object.defineProperty(w, '__btBridged', { value: true, configurable: true });
            }
          } catch (e) {}
          return w;
        }
      });
    }
  } catch (e) {}

  /* ---------------------------------------------------------------- playback fallbacks */
  var adActive = false, weMuted = false;
  function playbackTick() {
    if (document.hidden) return;
    var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
    var v = p && p.querySelector('video');
    if (p && v) {
      var showing = p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting');
      if (showing) {
        adActive = true;
        try {
          if (!v.muted) { v.muted = true; weMuted = true; }
          if (v.playbackRate < 16) v.playbackRate = 16;
          if (isFinite(v.duration) && v.duration > 0 && v.currentTime < v.duration - 0.1) v.currentTime = v.duration - 0.05;
        } catch (e) {}
      } else if (adActive) {
        adActive = false;
        try { if (weMuted) v.muted = false; v.playbackRate = 1; } catch (e) {}
        weMuted = false;
      }
    }
    var b = document.querySelector('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, button.ytp-ad-skip-button-container, .ytp-ad-skip-button-slot button');
    if (b) b.click();
    var c = document.querySelector('.ytp-ad-overlay-close-button');
    if (c) c.click();
  }

  /* server-stitched ads cannot be pruned: jump to the end of the ad segment */
  function ssapTick() {
    if (document.hidden) return;
    var p = document.getElementById('movie_player');
    if (!p || typeof p.getStatsForNerds !== 'function') return;
    try {
      var info = (p.getStatsForNerds() || {}).debug_info || '';
      if (info.indexOf('SSAP, AD') === 0 || info.indexOf('SSAP,AD') === 0) {
        var prog = p.getProgressState && p.getProgressState();
        if (prog && prog.duration > 0 && (prog.loaded < prog.duration || prog.duration - prog.current > 1)) {
          p.seekTo && p.seekTo(prog.duration);
          stats.ssapSkipped++;
        }
      }
    } catch (e) {}
  }

  var SHORT_AD = 'ytd-ad-slot-renderer, ad-slot-renderer, ytm-ad-slot-renderer, .ytwReelsAdBadge, .reel-ad-badge, [is-ad], .ytp-ad-player-overlay-layout';
  var lastShortSkip = 0;
  function shortsTick() {
    if (location.pathname.indexOf('/shorts') !== 0) return;
    var active = document.querySelector('ytd-reel-video-renderer[is-active], ytm-reel-video-renderer[is-active], ytm-shorts-lockup-view-model[is-active]');
    if (!active || !active.querySelector(SHORT_AD) || Date.now() - lastShortSkip < 800) return;
    lastShortSkip = Date.now();
    var v = active.querySelector('video'); if (v) { v.muted = true; v.pause(); }
    var next = document.querySelector('#navigation-button-down button, button[aria-label="Next video"], button[aria-label="Next"]');
    if (next) next.click();
    else { var c = active.parentElement; if (c) c.scrollBy({ top: active.getBoundingClientRect().height, behavior: 'smooth' }); }
  }

  setInterval(playbackTick, 250);
  setInterval(ssapTick, 1000);
  setInterval(shortsTick, 300);
})();
