package com.anobis.tv

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.*
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import org.json.JSONArray
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp

class MainActivity : Activity() {

    companion object {
        const val SITE_URL = "https://www.anobis.site/"
        const val SKIN_REDIRECT_URL =
            "https://www.anobis.site/index.php?action_skin_change=yes&skin_name=smart"
        const val TV_UA =
            "Mozilla/5.0 (SMART-TV; Linux; Tizen 6.0) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/4.0 Chrome/76.0.3809.146 TV Safari/537.36"
        const val SEEK_SECONDS = 5

        // اگر لوگو را با پس‌زمینهٔ شفاف آپلود کردید، false کنید
        const val LOGO_HAS_WHITE_BG = true



        private const val PREFS = "anobis"
        private const val KEY_SKIN_OK = "skin_cookie_ok"

        // OSD کنترل پخش چقدر روی تصویر بماند
        private const val OSD_VISIBLE_MS = 4000L
        // بررسی عنصر فول‌اسکرین: قبلاً فقط ۶ بار (حدود ۲٫۷ ثانیه) چک می‌شد و اگر
        // ست‌شدن fullscreenElement دیر می‌کرد، fsTopVideo برای همیشه false می‌ماند
        // و کنترل‌های خودِ سایت روی تصویر جا می‌ماندند. حالا تا ۳۰ ثانیه ادامه دارد.
        private const val FS_PROBE_TRIES = 60
        private const val FS_PROBE_INTERVAL_MS = 500L

        private val TV_JS = """
(function(){
  if (window.__tv) return; window.__tv = 1;

  // زومِ واقعیِ صفحه این‌جاست، نه در setInitialScale: متای viewport‏ِ
  // سایت `width=device-width, initial-scale=1.0` است و initial-scale‏ِ
  // متا روی setInitialScale‏ِ Kotlin سوار می‌شود؛ برای همین کد ۹ هم
  // هیچ تغییری نکرد. متا را به عرضِ ۱۲۸۰ و مقیاسِ ۰٫۷۵ عوض می‌کنیم تا
  // viewport‏ای ۱۲۸۰×۷۲۰ داشته باشیم و منو و ردیف‌ها جا بشوند.
  // (با loadWithOverviewMode، خودِ WebView به‌اندازهٔ لازم زوم‌اوت می‌کند.)
  function fixViewport(){
    var m = document.querySelector('meta[name="viewport"]');
    if (m) m.setAttribute('content', 'width=1280, initial-scale=0.75, minimum-scale=0.75, maximum-scale=0.75, user-scalable=no');
  }
  fixViewport();
  setTimeout(fixViewport, 500);

  // زومِ CSS روی ریشهٔ سند: مطمئن‌ترین اهرم. متای viewport بعد از لود
  // لزوماً چیدمان را از نو نمی‌سازد (برای همین کد ۱۰ هم فرقی نکرد)، ولی
  // zoom بلافاصله کلِ صفحه را کوچک می‌کند تا viewport‏ای حدود ۱۲۸۰
  // پیکسلِ CSS جا بشود — همان اندازه‌ای که در مرورگرِ تلویزیون درست
  // دیده می‌شود. روی تلویزیونِ کاربر: innerWidth‏=۹۶۰ پس zoom‏=۰٫۷۵.
  (function(){
    var zw = window.innerWidth || 960;
    var z = Math.min(1, zw / 1280);
    if (z < 1) document.documentElement.style.zoom = z;
  })();

  var userMoved = false;
  window.addEventListener('keydown', function(){ userMoved = true; }, true);

  function bridge(name, arg){
    try { if (window.AnobisBridge && window.AnobisBridge[name]) window.AnobisBridge[name](arg || ''); }
    catch (e) {}
  }
  function busyOn(){ bridge('loading'); }
  function busyOff(){ bridge('ready'); }

  var st = document.createElement('style');
  st.textContent = ':focus:not(body):not(html),.tv-focused{outline:6px solid #FFD580 !important;outline-offset:2px;border-radius:6px;box-shadow:0 0 0 3px rgba(255,213,128,0.45),0 0 28px rgba(255,213,128,0.75) !important}';
  (document.head || document.documentElement).appendChild(st);
  // کادرِ فوکوس فقط به :focus تکیه نکند: بعضی المان‌ها (مثلاً «پخش آنلاین»
  // که autoFocus رویش می‌نشیند) outline را نشان نمی‌دادند. با focusin یک
  // کلاسِ صریح روی المانِ فوکوس‌شده می‌گذاریم تا کادرِ طلایی همیشه دیده شود.
  // فوکوس روی body یعنی هیچ عنصر واقعی فوکوس ندارد (بعد از requestFocus
  // وب‌ویو یا حذفِ عنصرِ فوکوس‌شده توسط JS خودِ سایت) — قاب را روی body
  // نگذار: outline-offsetِ ۴ پیکسل قاب را کاملاً بیرونِ صفحه می‌اندازد و
  // دیده نمی‌شود. در عوض فوکوسِ قبلی را برگردان.
  var lastFocus = null;
  document.addEventListener('focusin', function(ev){
    var t = ev.target;
    if (!t || !t.classList) return;
    if (t === document.body || t === document.documentElement) {
      var p = document.querySelector('.tv-focused');
      if (p) p.classList.remove('tv-focused');
      if (lastFocus && document.contains(lastFocus)) {
        try { lastFocus.focus({ preventScroll: true }); } catch (err) {}
      } else {
        // عنصرِ فوکوس‌شده از DOM حذف شده (مثلاً سایت آن را بازسازی
        // کرده)؛ فوکوس خودکار را از اول شروع کن.
        tries = 0;
        setTimeout(autoFocus, 300);
      }
      return;
    }
    var p = document.querySelector('.tv-focused');
    if (p && p !== t) p.classList.remove('tv-focused');
    t.classList.add('tv-focused');
    lastFocus = t;
  });

  function area(e){ var r = e.getBoundingClientRect(); return r.width * r.height; }
  function rootOf(el){
    var r = null, p = el;
    while (p && p.getAttribute) { if (p.hasAttribute('data-tvplayer')) r = p; p = p.parentElement; }
    return r;
  }

  function markPlayer(el){
    var a = area(el); if (a < 1) return;
    var root = el, p = el.parentElement;
    while (p && p !== document.body && area(p) <= a * 1.6) { root = p; p = p.parentElement; }
    if (root === el && el.tagName === 'IFRAME') root = el.parentElement;
    if (!root) return;
    root.setAttribute('data-tvplayer', '1');
    if (root.tabIndex < 0) root.setAttribute('tabindex', '0');
  }
  function mark(){
    [].forEach.call(document.querySelectorAll('video'), function(v){
      if (!(v.loop && v.muted)) markPlayer(v);
    });
    [].forEach.call(document.querySelectorAll('iframe'), function(f){
      var r = f.getBoundingClientRect();
      if (r.width > 300 && r.height > 150) markPlayer(f);
    });
    // بافرِ بیشتر برای اینترنتِ کند: preload=auto تا مرورگر از همان اول
    // جلوتر بافر کند و پخش کمتر قطع شود. load() صدا نمی‌زنیم تا ویدیوی
    // در حال پخش از اول شروع نشود. mark() با هر تغییرِ DOM و هر ۵ ثانیه
    // دوباره می‌دود، پس ویدیوهای تازه‌اضافه‌شده هم می‌گیرند.
    [].forEach.call(document.querySelectorAll('video'), function(v){
      try { if (v.preload !== 'auto') v.preload = 'auto'; } catch (err) {}
    });
    // پخش‌کننده‌ها معمولاً آی‌فریمِ هاستِ ویدیو هستند و DOM داخلشان
    // cross-origin است؛ preloadشان را نمی‌توانیم عوض کنیم، ولی به
    // هاستشان preconnect می‌زنیم تا بافرِ اول زودتر شروع شود.
    [].forEach.call(document.querySelectorAll('iframe'), function(f){
      try {
        var r = f.getBoundingClientRect();
        if (r.width < 300 || r.height < 150) return;
        var u = new URL(f.src || '', location.href);
        if (u.origin === location.origin) return;
        if (document.querySelector('link[rel="preconnect"][href="' + u.origin + '"]')) return;
        var l = document.createElement('link');
        l.rel = 'preconnect'; l.href = u.origin;
        (document.head || document.documentElement).appendChild(l);
      } catch (err) {}
    });
    [].forEach.call(document.querySelectorAll('[onclick],[role="button"]'), function(e){
      if (!e.hasAttribute('tabindex')) e.setAttribute('tabindex', '0');
    });
    // قسمت‌ها: روی این سایت لیست قسمت‌ها معمولاً <div>/<li>/<span> است، نه
    // <a> یا <button>؛ بدون tabindex نه فوکوسِ نیتیو می‌گیرند و نه در
    // items() می‌آیند، پس جهتِ پایین هیچ‌وقت روی‌شان نمی‌نشیند.
    // فقط برگ‌هایی که متن‌شان «قسمت» دارد (یا کلاس episode/part دارند)
    // را فوکوس‌پذیر می‌کنیم تا ناوبری به المان‌های متنیِ بزرگ نپرد.
    [].forEach.call(document.querySelectorAll('div,li,span'), function(e){
      if (e.hasAttribute('tabindex')) return;
      // داخل <a> یا <button> باشد خودش فوکوس‌پذیر است؛ tabindexِ اضافه
      // فقط یک توقفِ تکراری در ناوبری می‌سازد.
      if (e.closest('a,button,[role="button"]')) return;
      var t = (e.textContent || '').trim();
      var c = (e.className || '').toString();
      // «قسمت» به‌تنهایی کافی نیست («تعداد کل قسمت ها:12» هم دارد)؛
      // شماره یا ترتیبِ قسمت را بخواه: «قسمت ۱»، «قسمت اول» و...
      if ((/قسمت\s*([0-9۰-۹]+|اول|دوم|سوم|چهارم|پنجم|ششم|هفتم|هشتم|نهم|دهم|یازدهم|دوازدهم)/.test(t) && t.length < 80 && e.children.length <= 2) ||
          /episode|dl-link|download/i.test(c)) e.setAttribute('tabindex', '0');
    });
  }
  var mt = null;
  mark();
  new MutationObserver(function(){ clearTimeout(mt); mt = setTimeout(mark, 300); })
    .observe(document.documentElement, {childList: true, subtree: true});
  setInterval(function(){
    mark();
    // اگر فوکوس روی body افتاده و کاربر هنوز کلیدی نزده، فوکوس
    // خودکار را از سر بگیر (گریدِ قسمت‌ها دیر لود شده یا DOM بازسازی شده).
    if (!userMoved && document.activeElement === document.body) { tries = 0; autoFocus(); }
  }, 5000);

  // معیارهای صفحه برای عیب‌یابیِ زوم: از طریق پلِ AnobisBridge به logcat
  // می‌رود؛ با `adb logcat -d | grep AnobisTV` خوانده می‌شود.
  function logMetrics(){
    bridge('log', 'metrics inner=' + innerWidth + 'x' + innerHeight +
      ' scrollW=' + (document.documentElement.scrollWidth || 0) +
      ' dpr=' + (window.devicePixelRatio || 1));
  }
  setTimeout(logMetrics, 1500);

  var SEL = 'a[href],button,input,select,textarea,[data-tvplayer],[onclick],[role="button"],[tabindex]:not([tabindex="-1"]),[class*="episode"],[class*="part"],[data-episode]';
  function visible(e){
    var r = e.getBoundingClientRect();
    if (r.width < 2 || r.height < 2) return false;
    var s = getComputedStyle(e);
    return s.visibility !== 'hidden' && s.display !== 'none' && s.opacity !== '0' && !e.disabled;
  }
  function items(){
    return [].filter.call(document.querySelectorAll(SEL), function(e){
      if (!visible(e)) return false;
      var r = rootOf(e); return !r || r === e;
    });
  }

  // فوکوس خودکار روی دکمهٔ «پخش آنلاین»
  function norm(s){
    return (s || '').replace(/ي/g, 'ی').replace(/‌/g, ' ').replace(/\s+/g, ' ').trim();
  }
  function findPlayBtn(){
    var all = document.querySelectorAll('a,button,[onclick],[role="button"],[tabindex],span,div,li');
    var best = null;
    for (var i = 0; i < all.length; i++) {
      var e = all[i], t = norm(e.textContent);
      if (t.length > 40 || !/پخش ?آنلاین/.test(t)) continue;
      if (!visible(e)) continue;
      if (!best || best.contains(e)) best = e;
    }
    if (!best) return null;
    var c = best.closest('a,button,[onclick],[role="button"],[tabindex]:not([tabindex="-1"])');
    if (c && norm(c.textContent).length <= 60) best = c;
    if (best.tabIndex < 0) best.setAttribute('tabindex', '0');
    return best;
  }
  // صفحهٔ سریال دکمهٔ «پخش آنلاین» ندارد؛ فوکوس خودکار باید روی
  // اولین کاشیِ قسمت بنشیند تا قابِ طلایی همان اول دیده شود.
  function findFirstEpisode(){
    // کاشی‌ها div.poster با tabindex=0 هستند و <a> داخلشان است
    // (نه برعکس)؛ خودِ div.poster عنصرِ فوکوس‌پذیر است.
    var posters = document.querySelectorAll('div.poster, .poster');
    for (var i = 0; i < posters.length; i++) {
      if (/قسمت/.test(norm(posters[i].textContent)) && visible(posters[i])) {
        return posters[i];
      }
    }
    var all = document.querySelectorAll('[tabindex="0"],a[href],button');
    for (var j = 0; j < all.length; j++) {
      var tx = norm(all[j].textContent);
      if (/قسمت\s*([0-9۰-۹]+|اول|دوم|سوم|چهارم|پنجم)/.test(tx) && visible(all[j])) return all[j];
    }
    return null;
  }
  var tries = 0;
  function autoFocus(){
    if (userMoved) return;
    var b = findPlayBtn() || findFirstEpisode();
    // بدون اسکرول: scrollIntoView با block:'center' صفحهٔ جزئیات را
    // آن‌قدر جابه‌جا می‌کرد که عنوان و بالای پوستر از بالای صفحه بیرون
    // می‌رفت. دکمهٔ «پخش آنلاین» نزدیکِ بالای صفحه است و نیازی به اسکرول ندارد.
    if (b) { b.focus({ preventScroll: true }); return; }
    if (++tries < 12) setTimeout(autoFocus, 500);
  }
  autoFocus();

  function isFs(){ return document.fullscreenElement || document.webkitFullscreenElement; }
  function fsVideo(){
    var f = isFs(); if (!f) return null;
    if (f.tagName === 'VIDEO') return f;
    // آی‌فریم: ویدیو داخل داکیومنتِ جداست و querySelector روی خودِ <iframe>
    // هیچ‌وقت پیداش نمی‌کند؛ پس null برگردان تا pick() سراغ lastVideo برود.
    // (تشخیص «فول‌اسکرینِ پلیر» بودنِ آی‌فریم سمت Kotlin انجام می‌شود.)
    return f.querySelector('video');
  }
  // مخفی‌کردن کنترل‌های خودِ سایت در فول‌اسکرین، تا فقط OSD برنامه بماند.
  // کنترل‌های نیتیو را خاموش می‌کند و نوار کنترل پلیرهای رایجِ هم‌داکیومنت
  // را با یک <style> موقت محو می‌کند؛ با خروج از فول‌اسکرین برمی‌گردند.
  window.__tvHideSiteControls = function(){
    try {
      [].forEach.call(document.querySelectorAll('video'), function(v){
        v.controls = false; v.removeAttribute('controls');
      });
      if (!document.getElementById('tv-hide-controls')) {
        var s = document.createElement('style');
        s.id = 'tv-hide-controls';
        s.textContent = 'html.tv-hide-site-controls .plyr__controls,' +
          'html.tv-hide-site-controls .jw-controlbar,' +
          'html.tv-hide-site-controls .vjs-control-bar,' +
          'html.tv-hide-site-controls .mejs__controls,' +
          'html.tv-hide-site-controls video::-webkit-media-controls {' +
          'opacity:0 !important;pointer-events:none !important;}';
        (document.head || document.documentElement).appendChild(s);
      }
      document.documentElement.classList.add('tv-hide-site-controls');
    } catch (e) {}
  };
  window.__tvShowSiteControls = function(){
    try {
      document.documentElement.classList.remove('tv-hide-site-controls');
      var s = document.getElementById('tv-hide-controls');
      if (s) s.remove();
    } catch (e) {}
  };
  var lastVideo = null, lastRoot = null;
  function pick(){
    var v = fsVideo(); if (v) return v;
    if (lastVideo && document.contains(lastVideo)) return lastVideo;
    var vs = [].slice.call(document.querySelectorAll('video'));
    return vs.filter(function(x){ return !x.paused; })[0] || vs[0] || null;
  }
  function goFull(el){
    var f = el.requestFullscreen || el.webkitRequestFullscreen || el.webkitEnterFullscreen;
    if (!f) return;
    try { var p = f.call(el); if (p && p.catch) p.catch(function(){}); } catch (e) {}
  }
  function ctl(v, cmd, s){
    if (cmd === 'toggle') { if (v.paused) v.play(); else v.pause(); }
    else if (cmd === 'play') v.play();
    else if (cmd === 'pause') v.pause();
    else if (cmd === 'seek') {
      var d = isFinite(v.duration) ? v.duration : 1e9;
      v.currentTime = Math.max(0, Math.min(d, v.currentTime + s));
    }
  }
  window.__tvVideo = function(cmd, s){ var v = pick(); if (v) ctl(v, cmd, s); };
  window.__tvState = function(){
    var v = pick(); if (!v) return null;
    return [v.currentTime || 0, isFinite(v.duration) ? v.duration : 0, v.paused];
  };
  window.__tvAfterExit = function(){
    if (window.__tvShowSiteControls) window.__tvShowSiteControls();
    if (lastVideo && !lastVideo.paused) lastVideo.pause();
    if (document.activeElement && document.activeElement.tagName === 'IFRAME') document.activeElement.blur();
    var r = lastRoot || (lastVideo && rootOf(lastVideo));
    if (r) { r.focus(); r.scrollIntoView({block: 'center'}); }
  };

  document.addEventListener('play', function(ev){
    var v = ev.target;
    if (!v || v.tagName !== 'VIDEO' || (v.loop && v.muted)) return;
    lastVideo = v; lastRoot = rootOf(v) || v;
    busyOff();
    if (!isFs()) goFull(v);
  }, true);

  function openPlayer(root){
    lastRoot = root;
    busyOn();
    var v = root.tagName === 'VIDEO' ? root : root.querySelector('video');
    if (v) {
      lastVideo = v;
      var p = v.play(); if (p && p.catch) p.catch(function(){});
      goFull(v);
      return;
    }
    var f = root.tagName === 'IFRAME' ? root : root.querySelector('iframe');
    if (f) { goFull(f); try { f.contentWindow.focus(); } catch (e) {} return; }
    root.click();
  }

  function nav(d){
    var cur = document.activeElement, list = items();
    if (cur) { var pr = rootOf(cur); if (pr) cur = pr; }
    if (!cur || cur === document.body || !visible(cur)) {
      var first = list.filter(function(e){
        var r = e.getBoundingClientRect(); return r.top >= 0 && r.top < innerHeight;
      })[0] || list[0];
      if (first) { first.focus(); first.scrollIntoView({block: 'center'}); }
      return;
    }
    var a = cur.getBoundingClientRect(), ax = a.left + a.width/2, ay = a.top + a.height/2;
    var best = null, bs = 1e9;
    list.forEach(function(e){
      if (e === cur) return;
      var r = e.getBoundingClientRect();
      var dx = r.left + r.width/2 - ax, dy = r.top + r.height/2 - ay;
      var main = dx*d[0] + dy*d[1];
      if (main <= 1) return;
      var side = Math.abs(dx*d[1]) + Math.abs(dy*d[0]);
      var s = main + side*2;
      if (s < bs) { bs = s; best = e; }
    });
    if (best) {
      best.focus();
      best.scrollIntoView({block: 'center', inline: 'center', behavior: 'smooth'});
    } else if (d[1] !== 0) {
      window.scrollBy({top: d[1] * innerHeight * 0.6, behavior: 'smooth'});
    }
  }

  var DIRS = {ArrowUp: [0,-1], ArrowDown: [0,1], ArrowLeft: [-1,0], ArrowRight: [1,0]};

  // نقطهٔ ورود ناوبری برای Kotlin: کلیدهای جهت‌دار را WebView گاهی برای
  // ناوبریِ نیتیوِ خودش مصرف می‌کند و keydown به صفحه نمی‌رسد، پس جهتِ
  // پایین روی صفحهٔ سریال هیچ اتفاقی نمی‌انداخت. Kotlin مستقیم nav را
  // صدا می‌زند؛ لیسنرهای keydownِ بالا فقط پشتیبان‌اند.
  window.__tvNav = function(key){
    var d = DIRS[key]; if (!d) return false;
    var cur = document.activeElement, tag = cur ? cur.tagName : '';
    if ((tag === 'INPUT' || tag === 'TEXTAREA') && d[1] === 0) return false;
    nav(d); return true;
  };

  window.addEventListener('keydown', function(ev){
    if (isFs()) return;
    var cur = document.activeElement, r = cur && rootOf(cur);
    if (!r) return;
    if (ev.key === 'Enter' || ev.key === ' ') openPlayer(r);
    else if (DIRS[ev.key]) nav(DIRS[ev.key]);
    else return;
    ev.preventDefault(); ev.stopImmediatePropagation();
  }, true);

  document.addEventListener('keydown', function(ev){
    if (ev.defaultPrevented || isFs()) return;
    var k = ev.key, cur = document.activeElement, tag = cur ? cur.tagName : '';
    if (k === 'Enter' && cur && cur !== document.body) {
      if (!/^(A|BUTTON|INPUT|SELECT|TEXTAREA)$/.test(tag)) { cur.click(); ev.preventDefault(); }
      return;
    }
    var d = DIRS[k]; if (!d) return;
    if ((tag === 'INPUT' || tag === 'TEXTAREA') && d[1] === 0) return;
    nav(d); ev.preventDefault();
  }, false);

  // بازخورد لودینگ هنگام کلیک روی لینک‌های ناوبری و کنترل‌های سایت
  document.addEventListener('click', function(ev){
    var t = ev.target;
    if (!t || !t.closest) return;
    var a = t.closest('a[href]');
    if (a) {
      if (a.target || (a.getAttribute('href') || '') === '#') return;
      if (/^javascript:/i.test(a.getAttribute('href') || '')) return;
      busyOn();
      return;
    }
    var c = t.closest('[onclick],[role="button"]');
    if (c && !c.closest('[data-tvplayer]')) busyOn();
  }, true);

  window.addEventListener('load', busyOff);
})();
""".trimIndent()
    }

    private lateinit var webView: WebView
    private lateinit var fullscreenContainer: FrameLayout
    private lateinit var splash: View
    private lateinit var splashLogo: ImageView
    private lateinit var splashBar: ProgressBar
    private lateinit var splashPercent: TextView
    private lateinit var busy: View
    private lateinit var busyCard: View

    private lateinit var osd: View
    private lateinit var osdState: TextView
    private lateinit var osdTime: TextView
    private lateinit var osdDuration: TextView
    private lateinit var osdProgress: ProgressBar

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var showingError = false
    private var fsTopVideo = false
    private var fsProbing = false
    private var splashHidden = false
    private val handler = Handler(Looper.getMainLooper())

    // --- وضعیت لودینگ ---
    private var realProgress = 0
    private var shownProgress = 0f
    private var loadStartedAt = 0L
    private var contentReady = false
    private var pageCommitted = false
    private var navigationStarted = false
    private var busySeq = 0
    private var tickerRunning = false
    private var logoPulse: ObjectAnimator? = null

    private var osdShownAt = 0L
    private val hideOsdTask = Runnable { hideOsdNow() }
    private val pollOsdTask = object : Runnable {
        override fun run() {
            if (osd.visibility != View.VISIBLE) return
            // نگهبان: اگر تایمر پنهان‌سازی به هر دلیلی از دست برود، OSD بیش از این نمی‌ماند
            if (SystemClock.elapsedRealtime() - osdShownAt > OSD_VISIBLE_MS + 400) {
                hideOsdNow()
                return
            }
            updateOsd()
            handler.postDelayed(this, 500)
        }
    }

    private val progressTicker = object : Runnable {
        override fun run() {
            if (splashHidden) { tickerRunning = false; return }
            val elapsed = (SystemClock.elapsedRealtime() - loadStartedAt) / 1000f
            // تخمین نرم تا رسیدن درصد واقعی؛ سقف ۹۰٪ تا وقتی صفحه تحویل نشده
            val creep = ((1.0 - exp(-elapsed / 5.0)) * 88.0).toFloat()
            val target = when {
                contentReady -> 100f
                realProgress > 0 -> maxOf(realProgress.toFloat(), creep * 0.6f).coerceAtMost(99f)
                else -> creep.coerceAtMost(88f)
            }

            if (target > shownProgress) {
                // وقتی محتوا آماده است، سریع به ۱۰۰٪ می‌رسیم تا کاربر معطل نماند
                val ease = if (contentReady) 0.42f else 0.16f
                shownProgress += (target - shownProgress) * ease
                if (abs(target - shownProgress) < 0.6f) shownProgress = target
            }

            val pct = shownProgress.toInt().coerceIn(0, 100)
            splashBar.progress = pct
            splashPercent.text = "$pct٪"

            if (contentReady && shownProgress >= 99f) { finishSplash(); return }
            handler.postDelayed(this, 70)
        }
    }

    private val busyGuard = Runnable { hideBusyNow() }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        // KEEP_SCREEN_ON فقط موقع پخش فول‌اسکرین روشن می‌شود (updateKeepScreenOn)
        // نه همیشه؛ قبلاً حتی روی صفحهٔ اصلی هم صفحه خاموش نمی‌شد.

        // دیباگِ WebView برای عیب‌یابیِ زنده از روی مک (Chrome DevTools از
        // طریق adb forward). فقط بیلدِ دیباگ است؛ در بیلدِ release باید خاموش شود.
        WebView.setWebContentsDebuggingEnabled(true)

        webView = findViewById(R.id.webview)
        fullscreenContainer = findViewById(R.id.fullscreen_container)
        splash = findViewById(R.id.splash)
        splashLogo = findViewById(R.id.splash_logo)
        splashBar = findViewById(R.id.splash_bar)
        splashPercent = findViewById(R.id.splash_percent)
        busy = findViewById(R.id.busy)
        busyCard = findViewById(R.id.busy_card)
        osd = findViewById(R.id.osd)
        osdState = findViewById(R.id.osd_state)
        osdTime = findViewById(R.id.osd_time)
        osdDuration = findViewById(R.id.osd_duration)
        osdProgress = findViewById(R.id.osd_progress)

        // حذف پس‌زمینهٔ سفید لوگو روی صفحهٔ شروع
        if (LOGO_HAS_WHITE_BG) {
            splashLogo.colorFilter = ColorMatrixColorFilter(
                ColorMatrix(floatArrayOf(
                    1f, 0f, 0f, 0f, 0f,
                    0f, 1f, 0f, 0f, 0f,
                    0f, 0f, 1f, 0f, 0f,
                    0f, 0f, -2.2f, 0f, 561f
                ))
            )
        }

        startSplashAnimations()

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            // با wide viewport + overview mode، محتوای عریض‌تر از viewport
            // برای «جا شدن» کوچک می‌شود — دقیقاً همان چیزی که می‌خواهیم.
            loadWithOverviewMode = true
            // مقیاس متنی سیستم را روی وب اعمال نکن (باعث بزرگ‌شدن فونت می‌شود)
            textZoom = 100
            builtInZoomControls = false
            displayZoomControls = false
            // COMPATIBILITY_MODE: محتوای httpِ مدیا/تصویر را می‌گذراند ولی
            // اسکریپتِ http را نه؛ ALWAYS_ALLOW همه‌چیز را می‌گذراند.
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = TV_UA
        }
        // زومِ واقعی: چیدمانِ سایت سیّال (۱۰۰٪ عرض، 100vh) است، پس
        // «فیت به عرض» با overview mode هیچ‌کاری نمی‌کند — setInitialScale(0)
        // در کد ۸ هم چیزی را درست نکرد. مشکل این است که viewport‏ِ CSS
        // تلویزیون فقط ۹۶۰×۵۴۰ است (تراکم 320dpi یعنی مقیاسِ ۲×): منوی
        // ۹تایی دقیقاً ۵۴۰ پیکسل می‌شود و ردیفِ دومِ پوسترها زیرِ تا
        // می‌ماند. پس زوم را طوری می‌گذاریم که viewport‏ای حدود ۱۲۸۰×۷۲۰
        // پیکسلِ CSS داشته باشیم: این تلویزیون ۷۵٪، تلویزیونِ با تراکمِ
        // کمتر خودش ۱۰۰٪ می‌ماند.
        val dm = resources.displayMetrics
        val cssWidth = dm.widthPixels / dm.density
        val initialScale = (cssWidth / 1280f * 100).toInt().coerceIn(50, 100)
        webView.setInitialScale(initialScale)
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        if (Build.VERSION.SDK_INT >= 26) webView.defaultFocusHighlightEnabled = false

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
            listOf("https://www.anobis.site", "https://anobis.site", "https://tv.anobis.site").forEach {
                setCookie(it, "dle_skin=smart; path=/; max-age=31536000")
            }
            flush()
        }

        webView.addJavascriptInterface(BusyBridge(), "AnobisBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = false

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (splashHidden) {
                    navigationStarted = true
                    pageCommitted = false
                    armBusy()
                } else if (!isBootstrap(url)) {
                    // هر صفحهٔ واقعی جدید، درصد را از صفر دنبال می‌کند
                    realProgress = 0
                }
            }

            // اولین نقاشی صفحه: زودترین لحظه‌ای که کاربر محتوا را می‌بیند.
            // TV_JS را همین‌جا تزریق می‌کنیم تا متا پیش از بیشترِ نقاشی‌ها
            // اصلاح شود و صفحه اصلاً با زومِ اشتباه دیده نشود. نگهبان
            // __tv در TV_JS تزریقِ دوباره در onPageFinished را بی‌اثر می‌کند.
            override fun onPageCommitVisible(view: WebView, url: String) {
                navigationStarted = false
                pageCommitted = true
                if (!isBootstrap(url)) {
                    contentReady = true
                    view.evaluateJavascript(TV_JS) { hideBusyAfterReflow() }
                }
                startTicker()
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (isBootstrap(url)) {
                    // اسکین یک‌بار ست شد؛ دفعهٔ بعد مستقیم آدرس اصلی باز می‌شود
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putBoolean(KEY_SKIN_OK, true).apply()
                } else {
                    view.evaluateJavascript(TV_JS) { hideBusyAfterReflow() }
                    contentReady = true
                }
                navigationStarted = false
                pageCommitted = true
                startTicker()
                if (customView == null) view.requestFocus()
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame && !splashHidden && response.statusCode >= 400) {
                    // سرور پاسخ خطا داد؛ صفحهٔ شروع را نبندیم تا کاربر منتظر نماند
                    finishSplash()
                }
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    showingError = true
                    navigationStarted = false
                    pageCommitted = true
                    hideBusyNow()
                    finishSplash()
                    view.loadDataWithBaseURL(null,
                        "<html dir='rtl'><body style='background:#141824;color:#fff;font-family:sans-serif;" +
                        "font-size:34px;text-align:center;padding-top:18%'>اتصال برقرار نشد" +
                        "<br><br><span style='font-size:24px;color:#aaa'>دکمهٔ OK را برای تلاش دوباره بزنید</span>" +
                        "</body></html>", "text/html", "UTF-8", null)
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (!isBootstrap(view.url)) {
                    realProgress = newProgress
                    if (newProgress >= 100) contentReady = true
                }
                startTicker()
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (customView != null) { callback.onCustomViewHidden(); return }
                hideBusyNow()
                customView = view
                customViewCallback = callback
                fullscreenContainer.addView(view, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                fullscreenContainer.visibility = View.VISIBLE
                view.requestFocus()
                fsTopVideo = false
                fsProbing = false
                updateKeepScreenOn()
                handler.postDelayed({ probeFsVideo() }, 300)
            }

            override fun onHideCustomView() = exitFullscreen()

            override fun getDefaultVideoPoster(): Bitmap =
                Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        }

        loadStartedAt = SystemClock.elapsedRealtime()
        startTicker()

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState)
            // بعد از restore، onPageFinished ممکن است دوباره صدا نشود؛
            // TV_JS را صریحاً دوباره تزریق کن تا ناوبری و پلیر خراب نمانند.
            webView.evaluateJavascript(TV_JS, null)
            finishSplash()
        } else {
            webView.loadUrl(startUrl())
        }
        webView.requestFocus()

        // سقف ایمنی: صفحهٔ شروع هرگز بیش از ۱۲ ثانیه بسته نماند
        handler.postDelayed({ finishSplash() }, 12000)
    }

    /**
     * لینک تغییر اسکین فقط یک‌بار (اولین اجرا) لازم است؛ بعد از آن کوکی روی دیسک
     * ذخیره شده و بارگذاری آدرس اصلی یک رفت‌وبرگشت کامل شبکه را حذف می‌کند.
     */
    private fun startUrl(): String {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        return if (prefs.getBoolean(KEY_SKIN_OK, false)) SITE_URL else SKIN_REDIRECT_URL
    }

    private fun startSplashAnimations() {
        // نبض ملایم لوگو
        logoPulse = ObjectAnimator.ofPropertyValuesHolder(
            splashLogo,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.05f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.05f)
        ).apply {
            duration = 1500
            repeatCount = ObjectAnimator.INFINITE
            repeatMode = ObjectAnimator.REVERSE
            start()
        }
    }

    /** صفحهٔ تغییر اسکین یک ریدایرکت واسط است؛ نباید لودینگ اصلی را تمام کند. */
    private fun isBootstrap(url: String?): Boolean =
        url != null && url.contains("action_skin_change")


    private fun startTicker() {
        if (splashHidden || tickerRunning) return
        tickerRunning = true
        handler.post(progressTicker)
    }

    private fun finishSplash() {
        if (splashHidden) return
        splashHidden = true
        tickerRunning = false
        handler.removeCallbacks(progressTicker)
        splashBar.progress = 100
        splashPercent.text = "100٪"
        splash.animate().alpha(0f).setDuration(280)
            .withEndAction {
                splash.visibility = View.GONE
                logoPulse?.cancel()
                if (customView == null) webView.requestFocus()
            }.start()
    }

    // ---------- لودینگ داخل برنامه ----------

    private fun armBusy() {
        if (!splashHidden || customView != null) return
        pageCommitted = false
        busySeq++
        showBusyNow()
    }

    private fun showBusyNow() {
        if (!splashHidden || customView != null) return
        busy.animate().cancel()
        busy.visibility = View.VISIBLE
        busy.alpha = 0f
        busy.animate().alpha(1f).setDuration(140).start()
        handler.removeCallbacks(busyGuard)
        handler.postDelayed(busyGuard, 8000)
    }

    private fun hideBusyNow() {
        busySeq++
        handler.removeCallbacks(busyGuard)
        if (busy.visibility != View.VISIBLE) return
        busy.animate().cancel()
        busy.animate().alpha(0f).setDuration(120)
            .withEndAction {
                busy.visibility = View.GONE
                // بعد از رفتنِ لودینگ، فوکوس باید برگردد روی WebView؛
                // وگرنه کلیدهای جهت‌دار به صفحه نمی‌رسند و «پایین» هیچ‌کاری نمی‌کند.
                if (customView == null) webView.requestFocus()
            }.start()
    }

    // اسپینر را فقط وقتی بردار که JS اجرا شده و چیدمانِ دوباره پس از
    // اصلاح متا نشسته باشد؛ وگرنه صفحه چند ثانیه با زومِ اشتباه دیده
    // می‌شود و بعد درست می‌شود.
    private fun hideBusyAfterReflow() {
        handler.postDelayed({ hideBusyNow() }, 450)
    }

    /**
     * پل جاوااسکریپت: فقط نمایش/پنهان‌سازی لودینگ.
     * اگر کلیک منجر به ناوبری نشود، لودینگ خودش جمع می‌شود.
     */
    inner class BusyBridge {
        // فقط برای لاگِ عیب‌یابی از JS (مثلاً معیارهای صفحه در logMetrics).
        @JavascriptInterface
        fun log(msg: String) {
            android.util.Log.d("AnobisTV", msg)
        }

        @JavascriptInterface
        fun loading() {
            runOnUiThread {
                if (!splashHidden || customView != null) return@runOnUiThread
                val seq = ++busySeq
                showBusyNow()
                // اگر تا ۱.۲ ثانیه ناوبری واقعی شروع نشد، کلیک کار دیگری می‌کرد
                handler.postDelayed({
                    if (seq == busySeq && !navigationStarted && !pageCommitted) hideBusyNow()
                }, 1200)
            }
        }

        @JavascriptInterface
        fun ready() {
            runOnUiThread { hideBusyNow() }
        }
    }

    // ---------- پخش ----------

    /** صفحه فقط موقع پخش فول‌اسکرین روشن می‌ماند. */
    private fun updateKeepScreenOn() {
        if (customView != null) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun exitFullscreen() {
        val v = customView ?: return
        webView.evaluateJavascript("window.__tvShowSiteControls && window.__tvShowSiteControls()", null)
        hideOsdNow()
        fullscreenContainer.removeView(v)
        fullscreenContainer.visibility = View.GONE
        customView = null
        fsTopVideo = false
        fsProbing = false
        updateKeepScreenOn()
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
        webView.requestFocus()
        webView.evaluateJavascript("window.__tvAfterExit && window.__tvAfterExit()", null)
    }

    private fun video(cmd: String) =
        webView.evaluateJavascript("window.__tvVideo && window.__tvVideo($cmd)", null)

    /**
     * آیا عنصری که تمام‌صفحه شده خودِ ویدیو است؟ ممکن است صفحه عنصر فول‌اسکرین را
     * کمی دیرتر از باز شدن نمای سفارشی ست کند، پس چند بار می‌پرسیم؛ وگرنه
     * fsTopVideo گاهی اشتباه false می‌ماند و کنترل‌ها به‌جای OSD برنامه به
     * خودِ نمای ویدیو می‌روند و همان‌جا روی تصویر جا می‌مانند.
     *
     * فیکس: آی‌فریم هم پلیر حساب می‌شود (قبلاً querySelector('video') روی
     * <iframe> همیشه null بود، پس همهٔ پخش‌های آی‌فریمی false می‌ماندند)،
     * و پروب تا ۳۰ ثانیه ادامه دارد، نه فقط ۲٫۷ ثانیهٔ اول.
     */
    private fun probeFsVideo(attempt: Int = 0) {
        if (customView == null) { fsProbing = false; return }
        if (attempt == 0) {
            if (fsProbing) return
            fsProbing = true
        }
        webView.evaluateJavascript(
            "(function(){var f=document.fullscreenElement||document.webkitFullscreenElement;" +
            "return !!(f&&(f.tagName==='VIDEO'||f.tagName==='IFRAME'||f.querySelector('video')));})()"
        ) { r ->
            if (customView == null) { fsProbing = false; return@evaluateJavascript }
            fsTopVideo = r == "true"
            if (fsTopVideo) {
                fsProbing = false
                // کنترل‌های خودِ سایت را خاموش کن تا فقط OSD برنامه بماند
                webView.evaluateJavascript("window.__tvHideSiteControls && window.__tvHideSiteControls()", null)
                showOsd()
            } else if (attempt < FS_PROBE_TRIES) handler.postDelayed({ probeFsVideo(attempt + 1) }, FS_PROBE_INTERVAL_MS)
            else fsProbing = false
        }
    }

    private fun showOsd() {
        if (customView == null || !fsTopVideo) return
        osdShownAt = SystemClock.elapsedRealtime()
        osd.visibility = View.VISIBLE
        handler.removeCallbacks(pollOsdTask); handler.post(pollOsdTask)
        handler.removeCallbacks(hideOsdTask); handler.postDelayed(hideOsdTask, OSD_VISIBLE_MS)
    }

    private fun hideOsdNow() {
        handler.removeCallbacks(hideOsdTask)
        handler.removeCallbacks(pollOsdTask)
        osd.visibility = View.GONE
    }

    private fun updateOsd() {
        webView.evaluateJavascript("window.__tvState ? window.__tvState() : null") { r ->
            try {
                val a = JSONArray(r)
                val cur = a.getDouble(0)
                val dur = a.getDouble(1)
                val paused = a.getBoolean(2)
                osdState.text = if (paused) "❚❚" else "▶"
                osdTime.text = fmt(cur)
                osdDuration.text = fmt(dur)
                osdProgress.progress = if (dur > 0) (cur / dur * 1000).toInt() else 0
            } catch (_: Exception) { }
        }
    }

    private fun fmt(sec: Double): String {
        val s = sec.toLong().coerceAtLeast(0)
        val h = s / 3600; val m = (s % 3600) / 60; val ss = s % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, ss)
        else String.format(Locale.US, "%02d:%02d", m, ss)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val code = event.keyCode

        val mediaCmd = when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "'toggle',0"
            KeyEvent.KEYCODE_MEDIA_PLAY -> "'play',0"
            KeyEvent.KEYCODE_MEDIA_PAUSE -> "'pause',0"
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "'seek',$SEEK_SECONDS"
            KeyEvent.KEYCODE_MEDIA_REWIND -> "'seek',-$SEEK_SECONDS"
            else -> null
        }
        // دکمه‌های مدیا فقط موقع پخش فول‌اسکرین مالِ ما هستند؛ بیرون از آن
        // نباید خورده شوند تا سایت/لانچر خودشان واکنش نشان دهند.
        // seek با نگه‌داشتن دکمه هم فقط یک‌بار اجرا می‌شود (repeatCount).
        if (mediaCmd != null) {
            if (customView == null) return super.dispatchKeyEvent(event)
            if (down && event.repeatCount == 0) { video(mediaCmd); showOsd() }
            return true
        }

        if (code == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) {
                when {
                    customView != null -> exitFullscreen()
                    webView.canGoBack() && !showingError -> {
                        armBusy()
                        webView.goBack()
                    }
                    else -> finish()
                }
            }
            return true
        }

        if (customView != null) {
            // اگر پروبِ اول هنوز به نتیجه نرسیده بود (فول‌اسکرین دیر ست شد)،
            // اولین دکمه‌ای که کاربر می‌زند دوباره چک کن؛ وگرنه تا آخرِ ویدیو
            // در حالت fsTopVideo=false می‌مانیم و کنترل‌های سایت مخفی نمی‌شوند.
            if (!fsTopVideo && down) probeFsVideo()
            if (fsTopVideo) {
                when (code) {
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (down && event.repeatCount == 0) { video("'toggle',0"); showOsd() }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (down && event.repeatCount == 0) { video("'seek',-$SEEK_SECONDS"); showOsd() }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (down && event.repeatCount == 0) { video("'seek',$SEEK_SECONDS"); showOsd() }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (down) showOsd()
                        return true
                    }
                }
            } else if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
                return super.dispatchKeyEvent(KeyEvent(event.downTime, event.eventTime,
                    event.action, KeyEvent.KEYCODE_SPACE, event.repeatCount))
            }
            return super.dispatchKeyEvent(event)
        }

        // توجه: در کد ۶ همین‌جا کلیدهای جهت‌دار را از Kotlin می‌گرفتیم و
        // __tvNav را صدا می‌زدیم، ولی نتیجه این شد که جهت‌ها کلاً از کار
        // افتادند؛ پس این مسیر برگردانده شد و جهت‌ها مثل قبل از راه
        // super.dispatchKeyEvent به WebView و لیسنرهای keydown صفحه می‌رسند.
        // __tvNav در JS می‌ماند ولی Kotlin صدایش نمی‌زند.
        when (code) {
            KeyEvent.KEYCODE_MENU -> {
                if (down) { armBusy(); webView.reload() }
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (showingError) {
                if (down) {
                    showingError = false
                    splashHidden = true
                    armBusy()
                    webView.loadUrl(startUrl())
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onResume() { super.onResume(); webView.onResume(); updateKeepScreenOn() }
    override fun onPause() {
        // رفتن به Home / قفل صفحه: ویدیو را صریحاً pause کن تا صدا ادامه پیدا نکند.
        // WebView.onPause به‌تنهایی تضمین نمی‌کند صدا قطع شود.
        if (customView != null) video("'pause',0")
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        webView.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        logoPulse?.cancel()
        try {
            webView.stopLoading()
            (webView.parent as? android.view.ViewGroup)?.removeView(webView)
            webView.removeAllViews()
            webView.destroy()
        } catch (_: Exception) {
            try { webView.destroy() } catch (_: Exception) { }
        }
        super.onDestroy()
    }
}
