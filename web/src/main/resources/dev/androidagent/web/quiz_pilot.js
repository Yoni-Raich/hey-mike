// Jev page watcher: finds what the page asks and the elements to choose from,
// and points at one. It never calls out of the page and holds no key: the app
// reads what this returns, asks Jev itself, and taps natively.
// Installed by the app before every call, so a reload only costs one install.
//
// cfg (all optional): selector - CSS for the candidates (default: buttons whose
// label starts with a letter, the quiz preset); min/max candidates (default
// 2/8; min 0 watches without candidates); stateSelector - CSS whose text is the
// state; stateFn - a function returning the state (string or object);
// ignore - a regex removed from text before it counts (a countdown);
// sig - both | candidates | state.
(() => {
  if (window.__mikePilot) return;
  const LETTER = /^\s*([א-דA-Da-d1-4])\s*[.):\-–]?\s+(\S[\s\S]*)$/;
  const CLICKABLE = 'button,[role=button],[onclick],a[href],label,input[type=button],input[type=submit]';
  const clean = (s) => (s || '').replace(/\s+/g, ' ').trim();
  const text = (el) => clean(el.innerText || el.value || el.textContent);
  const visible = (el) => {
    const r = el.getBoundingClientRect();
    if (r.width < 4 || r.height < 4) return false;
    const s = getComputedStyle(el);
    return s.visibility !== 'hidden' && s.display !== 'none' && Number(s.opacity) > 0.05;
  };
  const disabled = (el) => el.disabled || el.getAttribute('aria-disabled') === 'true' ||
    getComputedStyle(el).pointerEvents === 'none';
  const strip = (cfg, s) => {
    if (!cfg.ignore) return s;
    try { return clean(s.replace(new RegExp(cfg.ignore, 'gi'), '')); } catch (e) { return s; }
  };

  /** The candidates now on screen, or [] when there are none in range. */
  function options(cfg) {
    const min = cfg.min == null ? 2 : cfg.min;
    const max = cfg.max == null ? 8 : cfg.max;
    let found = [...document.querySelectorAll(cfg.selector || CLICKABLE)]
      .filter((el) => visible(el) && !disabled(el))
      .map((el) => ({ el, label: text(el) }))
      .filter((o) => o.label.length > 0 && o.label.length <= 200);
    if (!cfg.selector) found = found.filter((o) => LETTER.test(o.label));
    // A button inside another matching button is the same answer once.
    found = found.filter((o) => !found.some((p) => p !== o && p.el.contains(o.el)));
    if (found.length < Math.max(min, 1) || found.length > max) return [];
    return found.map((o) => {
      const m = cfg.selector ? null : o.label.match(LETTER);
      return { el: o.el, label: o.label, text: m ? clean(m[2]) : o.label };
    });
  }

  /** The text the question is in: the nearest line above the first answer, preferring one with a question mark. */
  function question(first, answers) {
    const inAnswer = (el) => answers.some((a) => a.el.contains(el));
    const lines = [];
    const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
    for (let node = walker.nextNode(); node; node = walker.nextNode()) {
      const el = node.parentElement;
      if (!el || inAnswer(el) || ['SCRIPT', 'STYLE', 'NOSCRIPT'].includes(el.tagName)) continue;
      if (first && !(first.compareDocumentPosition(node) & Node.DOCUMENT_POSITION_PRECEDING)) continue;
      const line = clean(node.textContent);
      if (line.length < 2 || !visible(el)) continue;
      if (lines.length && lines[lines.length - 1].el === el) lines[lines.length - 1].text += ' ' + line;
      else lines.push({ el, text: line });
    }
    const asked = [...lines].reverse().find((l) => /[?؟]/.test(l.text) && l.text.length >= 6);
    const nearest = [...lines].reverse().find((l) => l.text.length >= 8);
    const chosen = asked || nearest;
    const context = lines.slice(-8).map((l) => l.text).join(' | ').slice(-600);
    return { question: chosen ? chosen.text.slice(0, 400) : '', context };
  }

  /** What Jev reads: the page's own function, a selector's text, or the quiz heuristic. */
  function stateOf(cfg, answers) {
    if (cfg.stateFn) {
      const v = cfg.stateFn();
      return typeof v === 'string' ? { text: v.slice(0, 4000) } : (v || {});
    }
    if (cfg.stateSelector) {
      const t = [...document.querySelectorAll(cfg.stateSelector)].filter(visible).map(text).filter(Boolean).join(' | ');
      return { text: t.slice(0, 4000) };
    }
    return question(answers.length ? answers[0].el : null, answers);
  }

  let current = null;

  function scan(cfg) {
    const answers = options(cfg);
    const min = cfg.min == null ? 2 : cfg.min;
    if (!answers.length && min > 0) { current = null; return null; }
    const state = stateOf(cfg, answers);
    const stateKey = strip(cfg, String(state.question != null ? state.question : JSON.stringify(state)));
    const labels = answers.map((a) => strip(cfg, a.label)).join('\u0001');
    const sig = cfg.sig === 'candidates' ? labels : cfg.sig === 'state' ? stateKey : stateKey + '\u0002' + labels;
    if (!sig.replace(/[\u0001\u0002]/g, '').trim()) { current = null; return null; }
    current = { sig, answers };
    return { sig, state, options: answers.map((a) => ({ label: a.label, text: a.text })) };
  }

  /** The next screen that is not [last], waiting up to [waitMs] for one. */
  function next(last, waitMs, cfg) {
    return new Promise((resolve) => {
      const until = Date.now() + waitMs;
      const look = () => {
        const seen = scan(cfg);
        if (seen && seen.sig !== last) return resolve(seen);
        if (Date.now() >= until) return resolve(null);
        setTimeout(look, 40);
      };
      look();
    });
  }

  /** Wait [ms]; false the moment the screen stops matching [sig]. */
  function hold(sig, ms, cfg) {
    return new Promise((resolve) => {
      const until = Date.now() + ms;
      const look = () => {
        const seen = scan(cfg);
        if (!seen || seen.sig !== sig) return resolve(false);
        if (Date.now() >= until) return resolve(true);
        setTimeout(look, 50);
      };
      look();
    });
  }

  let badge = null;
  function show(message) {
    if (!badge) {
      badge = document.createElement('div');
      badge.style.cssText = 'position:fixed;top:8px;left:8px;z-index:2147483647;padding:6px 10px;border-radius:10px;' +
        'background:rgba(20,20,30,.85);color:#9ff;font:600 14px system-ui;pointer-events:none;direction:rtl';
      document.documentElement.appendChild(badge);
    }
    badge.textContent = message;
  }

  /** Where to tap candidate [index] of screen [sig], or null when it moved on. Marks it on screen. */
  function point(sig, index, note, cfg) {
    scan(cfg);
    if (!current || (sig != null && current.sig !== sig)) return null;
    const answer = current.answers[index];
    if (!answer || disabled(answer.el)) return null;
    answer.el.scrollIntoView({ block: 'nearest', inline: 'nearest' });
    const r = answer.el.getBoundingClientRect();
    const before = answer.el.style.outline;
    answer.el.style.outline = '4px solid #4ff';
    setTimeout(() => { answer.el.style.outline = before; }, 1500);
    if (note) show(note);
    return { x: r.left + r.width / 2, y: r.top + r.height / 2 };
  }

  /** The current signature, or null. */
  function sigNow(cfg) { const s = scan(cfg); return s ? s.sig : null; }

  window.__mikePilot = { next, hold, point, show, sigNow };
})();
