// traintimes.ca/ride (TT-290, D158): one shared train, live. The link is /ride/?t=<trip id>&d=<yyyymmdd>&f=<stop>&to=<stop>
// (the app's Share button, TT-291); the page asks the alert server's GET /v1/ride (server/src/ride.ts) and draws the
// Share my train canvas's boards 8 to 17. It asks again every 30 s while the page is in view, and between answers the
// clock moves the train along the stops (still under Reduce Motion). Nothing about the person who shared it is in the
// link or the page. Analytics (site.js's `ttTrack`): web_ride_opened, web_ride_cta_clicked (docs/ANALYTICS.md).
(function () {
  'use strict';
  var root = document.documentElement;
  var device = root.getAttribute('data-device') || 'desktop';
  var reduce = matchMedia('(prefers-reduced-motion: reduce)').matches;
  var API = 'https://alerts.traintimes.ca/v1/ride';
  var REFRESH = 30000;
  var TICK = 5000;
  /** The clock alone calls a train arrived this long after its expected time; until then it is "Arriving now". */
  var ARRIVAL_GRACE = 120000;
  var MINUTE = 60000;

  function $(id) { return document.getElementById(id); }
  function track(name, props) { if (window.ttTrack) window.ttTrack(name, props); }
  function esc(s) {
    return String(s).replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; });
  }

  // ---- Times in Toronto, as the app writes them: "5:13 PM", "1 h 20 min" (D123).
  var tf = new Intl.DateTimeFormat('en-US', { hour: 'numeric', minute: '2-digit', timeZone: 'America/Toronto' });
  var df = new Intl.DateTimeFormat('en-CA', { year: 'numeric', month: '2-digit', day: '2-digit', timeZone: 'America/Toronto' });
  var wf = new Intl.DateTimeFormat('en-US', { weekday: 'short', month: 'short', day: 'numeric', timeZone: 'America/Toronto' });
  function parts(ms) {
    var t = '', p = '';
    tf.formatToParts(ms).forEach(function (x) {
      if (x.type === 'dayPeriod') p = x.value;
      else if (x.type !== 'literal' || x.value === ':') t += x.value;
    });
    return { t: t, p: p };
  }
  function time(ms) { var x = parts(ms); return x.t + (x.p ? ' ' + x.p : ''); }
  function duration(min) {
    if (min < 60) return min + ' min';
    if (min < 1440) return Math.floor(min / 60) + ' h' + (min % 60 ? ' ' + (min % 60) + ' min' : '');
    var h = Math.floor((min % 1440) / 60);
    return Math.floor(min / 1440) + ' d' + (h ? ' ' + h + ' h' : '');
  }

  // ---- The link
  var q = new URLSearchParams(location.search);
  var link = { trip: q.get('t') || '', date: q.get('d') || '', from: q.get('f') || '', to: q.get('to') || '' };
  var valid = /^[A-Za-z0-9_.:-]{1,80}$/.test(link.trip) && /^\d{8}$/.test(link.date) &&
    /^[A-Za-z0-9]{1,8}$/.test(link.from) && /^[A-Za-z0-9]{1,8}$/.test(link.to);

  var data = null;      // the answer on screen (it keeps the live times it saw while the feed is quiet)
  var done = false;     // arrived, cancelled or gone: no more asking
  var opened = false;   // web_ride_opened sent
  var lastTry = 0;
  var timer = null;
  var train = null;

  function opens(state, line) {
    if (opened) return;
    opened = true;
    track('web_ride_opened', line ? { state: state, line: line } : { state: state });
  }

  /** The state and stops left now: the answer's, moved on by the clock between answers. */
  function view(d, now) {
    var n = d.stops.length, state = d.state, passed = d.passed;
    if (state === 'scheduled' || state === 'on_the_way') {
      while (passed < n - 1 && now >= d.stops[passed].expected) passed++;
      if (now >= d.arrival.expected + ARRIVAL_GRACE) state = 'arrived';
      else state = passed > 0 ? 'on_the_way' : 'scheduled';
    }
    if (state === 'arrived') passed = n;
    return { state: state, passed: passed };
  }

  /** Where the train is along the stops, in rows from the origin: between the stop it left last and the next one. */
  function place(d, v, now) {
    if (v.passed === 0) return 0;
    var i = v.passed - 1, a = d.stops[i].expected, b = d.stops[i + 1].expected;
    var f = b > a ? (now - a) / (b - a) : 1;
    return i + Math.max(0.08, Math.min(0.92, f));
  }

  function rightText(d, v, now) {
    if (v.state === 'scheduled') {
      var leaves = d.departure.expected, from = 'Leaves ' + esc(d.from);
      if (df.format(leaves) !== df.format(now)) {
        return from + (df.format(now + 86400000) === df.format(leaves) ? ' tomorrow' : ' on ' + wf.format(leaves));
      }
      var m = Math.floor((leaves - now) / MINUTE);
      if (m < 0) return 'Departing';
      return from + (m === 0 ? ' now' : ' in ' + duration(m));
    }
    var left = Math.floor((d.arrival.expected - now) / MINUTE);
    return left <= 0 ? 'Arriving now' : 'in ' + duration(left);
  }

  function mainHTML(d, v, now) {
    if (v.state === 'cancelled') {
      return '<p class="rd-kick"><s>Arrives at ' + esc(d.to) + ' ' + time(d.arrival.scheduled) + '</s></p>' +
        '<p class="rd-big gone">Cancelled</p>' +
        '<div class="rd-row"><p class="rd-status plain">This train isn’t running today.</p></div>';
    }
    var arrived = v.state === 'arrived', x = parts(d.arrival.expected), status;
    if (d.minutesLate >= 1) {
      status = '<p class="rd-status late"><i></i>' + duration(d.minutesLate) + ' late <s>' + time(d.arrival.scheduled) + '</s></p>';
    } else if (arrived) {
      status = '<p class="rd-status done"><svg aria-hidden="true"><use href="#check"/></svg>On time</p>';
    } else {
      status = '<p class="rd-status"><i></i>On time</p>';
    }
    var right = arrived ? '' : '<span class="rd-right">' + rightText(d, v, now) + '</span>';
    return '<p class="rd-kick">' + (arrived ? 'Arrived at ' : 'Arrives at ') + esc(d.to) + '</p>' +
      '<p class="rd-big' + (arrived ? ' done' : '') + '">' + x.t + (x.p ? '<small>' + x.p + '</small>' : '') + '</p>' +
      '<div class="rd-row">' + status + right + '</div>';
  }

  function rowsHTML(d, v) {
    var last = d.stops.length - 1;
    return d.stops.map(function (s, i) {
      var dest = i === last, passed = i < v.passed, t;
      if (s.skipped) t = '<span class="rd-t skip">Skipped</span>';
      else if (passed && !dest && v.state !== 'arrived') t = '';
      else if (v.state === 'cancelled') t = '<span class="rd-t">' + time(s.scheduled) + '</span>';
      else if (!passed && time(s.expected) !== time(s.scheduled) && s.expected > s.scheduled) {
        t = '<span class="rd-t late">' + time(s.expected) + '<small><s>' + time(s.scheduled) + '</s></small></span>';
      } else t = '<span class="rd-t">' + time(s.expected) + '</span>';
      return '<div class="rd-stop' + (passed ? ' passed' : '') + (dest ? ' dest' : '') + '">' +
        '<span class="rd-dot">' + (dest ? '<svg aria-hidden="true"><use href="#pin"/></svg>' : '<b></b>') + '</span>' +
        '<span class="rd-name">' + esc(s.name) + '</span>' + t + '</div>';
    }).join('');
  }

  function updatedText(d, v, now) {
    if (v.state === 'arrived' || v.state === 'cancelled') return '';
    if (d.updated == null) return 'Times from the timetable · refreshes by itself';
    var ago = Math.floor((now - d.updated) / MINUTE);
    return (ago < 1 ? 'Updated just now' : 'Updated ' + duration(ago) + ' ago') + ' · refreshes by itself';
  }

  /** Replaces a part only when its markup changed (the browser rewrites innerHTML, so the last string is kept). */
  function set(el, html) { if (el.ttHTML !== html) { el.ttHTML = html; el.innerHTML = html; } }

  /** Draws the answer at `now`; `jump` puts the train in place without gliding (the first answer, Reduce Motion). */
  function draw(jump) {
    var d = data, now = Date.now(), v = view(d, now);
    $('head').hidden = false;
    $('rail').hidden = false;
    var tile = $('tile');
    tile.textContent = d.line.id;
    tile.style.background = d.line.color || '';
    $('lineName').textContent = d.line.name;
    var chip = $('chip');
    chip.className = 'rd-chip' + (v.state === 'arrived' || v.state === 'cancelled' ? ' off' : '');
    $('chipText').textContent = v.state === 'arrived' ? 'Trip finished' : v.state === 'cancelled' ? 'Cancelled' : 'Live';
    var title = time(d.departure.scheduled) + ' from ' + d.from;
    $('title').textContent = title;
    document.title = title + ' · Train Times';

    var main = $('main');
    main.className = 'rd-card rd-main';
    set(main, mainHTML(d, v, now));
    $('rail').className = 'rd-card rd-rail' + (v.state === 'cancelled' ? ' gone' : '');
    set($('rows'), rowsHTML(d, v));
    $('updated').textContent = updatedText(d, v, now);

    var moving = v.state === 'scheduled' || v.state === 'on_the_way';
    train.hidden = !moving;
    if (moving && (jump || !reduce)) {
      var y = 19 + 50 * place(d, v, now);
      if (jump) train.style.transition = 'none';
      train.style.transform = 'translateY(' + y.toFixed(1) + 'px)';
      if (jump) { void train.offsetWidth; train.style.transition = ''; }
    }
  }

  /** One card in place of the train: an old or unknown link, or no answer yet from the server. */
  function alone(title, line) {
    $('head').hidden = true;
    $('rail').hidden = true;
    var main = $('main');
    main.className = 'rd-card rd-main alone';
    set(main, '<span class="rd-gone"><svg aria-hidden="true"><use href="#mark"/></svg></span><h1 class="rd-msg">' + title + '</h1><p>' + line + '</p>');
  }

  function finished() {
    done = true;
    clearTimeout(timer);
    if (data) return; // a train on screen stays as it is
    alone('This train has finished its trip.', 'A shared link follows one train on the day it runs.');
    opens('finished');
  }

  function accept(answer) {
    // GO's feed lets a train go once it reaches its last stop, and can go quiet: keep the live times already seen.
    var keep = data && data.live && !answer.live && answer.state !== 'cancelled';
    var first = !data;
    if (!keep) data = answer;
    draw(first || reduce);
    var v = view(data, Date.now());
    if (data.state === 'arrived' || data.state === 'cancelled' || v.state === 'arrived') { done = true; clearTimeout(timer); }
    opens(data.state, data.line.id);
  }

  function load() {
    clearTimeout(timer);
    if (done || document.hidden) return; // visibilitychange asks again
    lastTry = Date.now();
    var query = new URLSearchParams({ trip: link.trip, date: link.date, from: link.from, to: link.to });
    fetch(API + '?' + query).then(function (response) {
      if (response.status === 404 || response.status === 400) return null;
      if (!response.ok) throw new Error(String(response.status));
      return response.json();
    }).then(function (answer) {
      if (answer) accept(answer); else finished();
    }).catch(function () {
      if (data) return; // the updated line ages; the next answer catches up
      alone('Can’t reach the train right now.', 'This page tries again by itself.');
      opens('unavailable');
    }).then(function () {
      if (!done) timer = setTimeout(load, REFRESH);
    });
  }

  document.querySelectorAll('[data-ride-cta]').forEach(function (el) {
    el.addEventListener('click', function () { track('web_ride_cta_clicked', { place: el.getAttribute('data-ride-cta'), device: device }); });
  });

  var stops = $('stops');
  stops.innerHTML = '<div id="rows"></div><div class="rd-train" id="train" hidden><span><svg aria-hidden="true"><use href="#mark"/></svg></span></div>';
  train = $('train');

  if (!valid) { finished(); return; }
  load();
  document.addEventListener('visibilitychange', function () {
    if (!document.hidden && !done && Date.now() - lastTry >= REFRESH) load();
  });
  setInterval(function () {
    if (!data || document.hidden) return;
    draw(false);
    if (!done && view(data, Date.now()).state === 'arrived') { done = true; clearTimeout(timer); }
  }, TICK);
})();
