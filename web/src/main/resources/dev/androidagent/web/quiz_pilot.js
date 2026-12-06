// Quiz pilot: finds a multiple-choice question on the page and points at an
// answer. It never calls out of the page and holds no key: the app reads what
// this returns, asks the model itself, and taps the answer natively.
// Installed by the app before every read, so a reload only costs one install.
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

  /** The answer buttons now on screen, or [] when there is no question. */
  function options(selector) {
    let found = [...document.querySelectorAll(selector || CLICKABLE)]
      .filter((el) => visible(el) && !disabled(el))
      .map((el) => ({ el, label: text(el) }))
      .filter((o) => o.label.length > 0 && o.label.length <= 120);
    if (!selector) found = found.filter((o) => LETTER.test(o.label));
    // A button inside another matching button is the same answer once.
    found = found.filter((o) => !found.some((p) => p !== o && p.el.contains(o.el)));
    if (found.length < 2 || found.length > 8) return [];
    return found.map((o) => {
      const m = o.label.match(LETTER);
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
      if (!(first.compareDocumentPosition(node) & Node.DOCUMENT_POSITION_PRECEDING)) continue;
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

  let current = null;

  function scan(selector) {
    const answers = options(selector);
    if (!answers.length) { current = null; return null; }
    const q = question(answers[0].el, answers);
    const sig = q.question + '\u0001' + answers.map((a) => a.label).join('\u0001');
    current = { sig, answers };
    return { sig, question: q.question, context: q.context, options: answers.map((a) => ({ label: a.label, text: a.text })) };
  }

  /** The next question that is not [last], waiting up to [waitMs] for one. */
  function next(last, waitMs, selector) {
    return new Promise((resolve) => {
      const until = Date.now() + waitMs;
      const look = () => {
        const seen = scan(selector);
        if (seen && seen.sig !== last) return resolve(seen);
        if (Date.now() >= until) return resolve(null);
        setTimeout(look, 40);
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

  /** Where to tap answer [index] of question [sig], or null when the question moved on. Marks it on screen. */
  function point(sig, index, note, selector) {
    scan(selector);
    if (!current || current.sig !== sig) return null;
    const answer = current.answers[index];
    if (!answer || disabled(answer.el)) return null;
    answer.el.scrollIntoView({ block: 'nearest', inline: 'nearest' });
    const r = answer.el.getBoundingClientRect();
    const before = answer.el.style.outline;
    answer.el.style.outline = '4px solid #4ff';
    setTimeout(() => { answer.el.style.outline = before; }, 1500);
    show(note);
    return { x: r.left + r.width / 2, y: r.top + r.height / 2 };
  }

  window.__mikePilot = { next, point, show };
})();
