// traintimes.ca (TT-280, D148): analytics on every page, and the home page's button by device, rail, film and
// "Say hello" form. No framework and no build step. The head's inline script has already set `html.js` and
// `data-device` (ios, android or desktop); `data-live` on <html> is the launch-day switch.
(function () {
  'use strict';
  var root = document.documentElement;
  var device = root.getAttribute('data-device') || 'desktop';
  var live = root.getAttribute('data-live') === '1';
  var reduce = matchMedia('(prefers-reduced-motion: reduce)').matches;

  // ---- Analytics: PostHog project 737150, cookieless (memory persistence: nothing is stored in the browser, so no
  // banner). Loaded after the page is idle so it never slows the first paint; events before that wait in a queue.
  // Only traintimes.ca sends, never a local copy. Event names and properties: docs/ANALYTICS.md § Website.
  var queue = [];
  var ph = null;
  function track(name, props) {
    if (ph) ph.capture(name, props); else queue.push([name, props]);
  }
  window.ttTrack = track;
  // A shared train's page (traintimes.ca/ride, TT-290, D158) keeps its link out of PostHog: the link names a train, a day
  // and two stations, so any address an event carries loses that query (on any page: the next page's referrer), and
  // that page is never recorded or heat-mapped.
  var shared = /^\/ride(\/|$)/.test(location.pathname);
  function scrub(v) {
    if (typeof v === 'string') return /\/ride\/?\?/.test(v) ? v.split('?')[0] : v;
    if (v && typeof v === 'object') { for (var k in v) if (Object.prototype.hasOwnProperty.call(v, k)) v[k] = scrub(v[k]); }
    return v;
  }
  function startAnalytics(onLoaded) {
    if (!/(^|\.)traintimes\.ca$/.test(location.hostname)) return false;
    /* PostHog's snippet (array.js from us-assets.i.posthog.com) */
    !function(t,e){var o,n,p,r;e.__SV||(window.posthog&&window.posthog.__loaded)||(window.posthog=e,e._i=[],e.init=function(i,s,a){function g(t,e){var o=e.split(".");2==o.length&&(t=t[o[0]],e=o[1]),t[e]=function(){t.push([e].concat(Array.prototype.slice.call(arguments,0)))}}(p=t.createElement("script")).type="text/javascript",p.crossOrigin="anonymous",p.async=!0,p.src=s.api_host.replace(".i.posthog.com","-assets.i.posthog.com")+"/static/array.js",(r=t.getElementsByTagName("script")[0]).parentNode.insertBefore(p,r);var u=e;for(void 0!==a?u=e[a]=[]:a="posthog",u.people=u.people||[],u.toString=function(t){var e="posthog";return"posthog"!==a&&(e+="."+a),t||(e+=" (stub)"),e},u.people.toString=function(){return u.toString(1)+".people (stub)"},o="init capture register register_once unregister opt_out_capturing has_opted_out_capturing opt_in_capturing reset".split(" "),n=0;n<o.length;n++)g(u,o[n]);e._i.push([i,s,a])},e.__SV=1)}(document,window.posthog||[]);
    window.posthog.init('phc_CwspZcrujNbhdBLiYwYmnbUycc9zepAD3gFNLBgr8XsU', {
      api_host: 'https://us.i.posthog.com',
      persistence: 'memory',
      person_profiles: 'never',
      autocapture: false,
      capture_pageview: true,
      capture_pageleave: true,
      capture_heatmaps: !shared,
      capture_performance: { web_vitals: !shared },
      capture_exceptions: true,
      disable_session_recording: shared,
      /* on every page: the home page's $referrer can be a shared train's address */
      before_send: function (e) { return e ? scrub(e) : e; },
      session_recording: { maskAllInputs: true, maskTextSelector: '.talk form' },
      /* before the first $pageview, so every event carries them */
      loaded: function (p) {
        p.register({ device: device, site: 'web' });
        if (onLoaded) onLoaded(p);
      },
    });
    ph = window.posthog;
    queue.splice(0).forEach(function (e) { ph.capture(e[0], e[1]); });
    return true;
  }
  function whenIdle(fn) {
    var go = function () { (window.requestIdleCallback || function (f) { setTimeout(f, 1200); })(fn, { timeout: 4000 }); };
    if (document.readyState === 'complete') go(); else addEventListener('load', go);
  }

  // ---- traintimes.ca/refund (TT-289, D155): the app's "Claim on GO’s site" opens this page, which goes on to GO's
  // claim page (its address is the page's data-forward, so the app's link stays the same if GO moves its page). Counted
  // as web_refund_opened: analytics starts at once here, and the page moves on once the event has gone, 1.5 s at most.
  var forward = root.getAttribute('data-forward');
  if (forward) {
    var gone = false;
    var go = function () { if (!gone) { gone = true; location.replace(forward); } };
    setTimeout(go, 1500);
    var counts = startAnalytics(function (p) {
      p.capture('web_refund_opened', {}, { transport: 'sendBeacon', send_instantly: true });
      setTimeout(go, 150);
    });
    if (!counts) go();
    return;
  }

  whenIdle(function () { startAnalytics(); });

  var hero = document.getElementById('hero');
  if (!hero) return;

  // ---- The button by device. While data-live is "0" the badge does not lead to a missing App Store page: a tap
  // says "Coming soon" again instead. Every tap is counted with where it was and whether the app was out.
  document.querySelectorAll('[data-cta]').forEach(function (el) {
    el.addEventListener('click', function (e) {
      var place = el.getAttribute('data-cta');
      track('web_cta_clicked', { device: device, place: place, live: live });
      if (el.classList.contains('store') && !live) {
        e.preventDefault();
        var note = el.parentNode.querySelector('.note[data-when=soon]');
        if (note) { note.classList.remove('nudge'); void note.offsetWidth; note.classList.add('nudge'); }
      }
      if (el.classList.contains('pill') || el.classList.contains('later')) {
        // Android's pill and the launch-day line take the visitor to the form with its "Email me when …" box ticked.
        var tick = document.querySelector('#talkForm [name=news]');
        if (tick && !tick.checked) { tick.checked = true; tick.dispatchEvent(new Event('change')); }
        setTimeout(function () { var em = document.querySelector('#talkForm [name=email]'); if (em) em.focus({ preventScroll: true }); }, reduce ? 0 : 600);
      }
    });
  });

  // ---- Staged hero
  requestAnimationFrame(function () { requestAnimationFrame(function () { hero.classList.add('go'); }); });

  // ---- The phones (TT-282, D150): each loops an animated WebP, so no video player or play button ever shows (Safari
  // draws one over a muted video in Low Power Mode). A phone shows its still first; its animation is put in once the
  // page has loaded and the phone is near the screen, so it never slows the first paint. Under Reduce Motion the stills stay.
  if (!reduce) {
    var anims = [].slice.call(document.querySelectorAll('picture[data-anim]'));
    var animate = function (pic) {
      var n = pic.getAttribute('data-anim'); pic.removeAttribute('data-anim');
      pic.querySelector('source').srcset = '/media/' + n + '-dark.webp';
      pic.querySelector('img').src = '/media/' + n + '.webp';
    };
    var startAnims = function () {
      if (!('IntersectionObserver' in window)) { anims.forEach(animate); return; }
      var ao = new IntersectionObserver(function (es) {
        es.forEach(function (e) { if (e.isIntersecting) { ao.unobserve(e.target); animate(e.target); } });
      }, { rootMargin: '400px 0px' });
      anims.forEach(function (a) { ao.observe(a); });
    };
    if (document.readyState === 'complete') setTimeout(startAnims, 800);
    else addEventListener('load', function () { setTimeout(startAnims, 800); });
  }

  // ---- Sections arrive; each stop is counted once when it comes into view.
  var seen = new IntersectionObserver(function (es) {
    es.forEach(function (e) { if (e.isIntersecting) { e.target.classList.add('seen'); seen.unobserve(e.target); } });
  }, { threshold: 0.3 });
  document.querySelectorAll('.stop .txt,.stop .shot,.arrive').forEach(function (s) { seen.observe(s); });
  var reached = new IntersectionObserver(function (es) {
    es.forEach(function (e) {
      if (!e.isIntersecting) return;
      reached.unobserve(e.target);
      track('web_stop_viewed', { stop: e.target.getAttribute('data-stop') });
    });
  }, { threshold: 0.4 });
  document.querySelectorAll('[data-stop]').forEach(function (s) { reached.observe(s); });
  var qrs = [].slice.call(document.querySelectorAll('.qr'));
  if (device === 'desktop' && qrs.length) {
    var qo = new IntersectionObserver(function (es) {
      if (es.some(function (e) { return e.isIntersecting; })) { track('web_qr_shown', {}); qo.disconnect(); }
    }, { threshold: 0.6 });
    qrs.forEach(function (q) { qo.observe(q); });
  }

  // ---- The film: plays on a tap, pauses when it leaves the screen.
  var fp = document.getElementById('filmPhone'), fv = fp.querySelector('video'), played = false;
  fv.controls = reduce;
  function toggle() { if (fv.paused) { var p = fv.play(); if (p && p.catch) p.catch(function () {}); } else fv.pause(); }
  fp.querySelector('.play').addEventListener('click', toggle);
  fv.addEventListener('click', function () { if (!fv.controls) toggle(); });
  fv.addEventListener('play', function () {
    fp.classList.add('playing');
    if (!played) { played = true; track('web_film_played', {}); }
  });
  fv.addEventListener('pause', function () { fp.classList.remove('playing'); });
  fv.addEventListener('ended', function () { fp.classList.remove('playing'); track('web_film_finished', {}); played = false; });
  new IntersectionObserver(function (es) { if (!es[0].isIntersecting && !fv.paused) fv.pause(); }, { threshold: 0.2 }).observe(fv);

  // ---- The rail: the train rides down the page with the scroll, and each stop fills as it passes.
  var ride = document.getElementById('ride'), fill = document.getElementById('fill'), train = document.getElementById('train'),
      stops = [].slice.call(ride.querySelectorAll('.stop')), bar = document.getElementById('bar'),
      stage = hero.querySelector('.stage'), offs = [], tick = false;
  function measure() {
    var r = ride.getBoundingClientRect();
    offs = stops.map(function (s) { return s.querySelector('.dot').getBoundingClientRect().top - r.top; });
    ask();
  }
  function frame() {
    tick = false;
    var vh = innerHeight, r = ride.getBoundingClientRect();
    var y = Math.max(0, Math.min(r.height - 6, vh * 0.5 - r.top - 6));
    fill.style.transform = 'scaleY(' + (y / r.height) + ')';
    train.style.transform = 'translateY(' + y + 'px)';
    stops.forEach(function (s, i) { s.classList.toggle('passed', y >= offs[i] - 6); });
    bar.classList.toggle('show', scrollY > vh * 0.55);
    if (!reduce && scrollY < vh) { var p = scrollY / vh; stage.style.transform = 'translateY(' + (p * -16) + 'px) scale(' + (1 - p * 0.02) + ')'; }
  }
  function ask() { if (!tick) { tick = true; requestAnimationFrame(frame); } }
  addEventListener('scroll', ask, { passive: true });
  addEventListener('resize', measure);
  addEventListener('load', measure);
  measure();

  // ---- Say hello: posts to the alert server's /v1/feedback (D148). The message is needed unless the visitor only
  // ticks the box, which needs an email. The box asks for Android news, or, on an iPhone or a computer while the app
  // is not out yet, for a note on launch day (kind 'launch', TT-281, D149).
  var talk = document.getElementById('talk'), form = document.getElementById('talkForm');
  var news = device === 'android' || live ? 'android' : 'launch';
  var msg = form.elements.message, email = form.elements.email, android = form.elements.news, send = form.querySelector('.notify');
  function rules() { email.required = android.checked; msg.required = !android.checked; email.placeholder = android.checked ? 'Email' : 'Email (optional)'; }
  android.addEventListener('change', rules);
  rules();
  form.addEventListener('submit', function (e) {
    e.preventDefault();
    talk.classList.remove('failed');
    msg.value = msg.value.trim(); email.value = email.value.trim();
    if (!form.reportValidity()) return;
    if (form.elements.website.value) { talk.classList.add('done'); return; }
    var body = {
      kind: android.checked ? news : 'feedback',
      message: msg.value,
      appVersion: 'web',
      device: device,
      osVersion: 'web',
    };
    if (email.value) body.email = email.value;
    send.disabled = true;
    fetch('https://alerts.traintimes.ca/v1/feedback', {
      method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(body),
    }).then(function (res) {
      if (!res.ok) throw new Error(res.status);
      talk.classList.add('done');
      track('web_feedback_sent', { has_email: !!email.value, android_news: android.checked && news === 'android', launch_news: android.checked && news === 'launch' });
    }).catch(function () {
      talk.classList.add('failed');
    }).then(function () { send.disabled = false; });
  });
})();
