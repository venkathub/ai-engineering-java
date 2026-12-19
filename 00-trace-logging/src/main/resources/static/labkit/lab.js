/* Lab kit. WHAT: shared building blocks for the redesigned module pages (course map, predict card, inspector).
   WHY: every page shows the same story (journey, timeline, x-ray) so you learn to read it once.
   WHEN: loaded by a module's index.html. WHERE: served from /labkit/lab.js by the 00-trace-logging library.
   HOW: plain JavaScript, no build step. Everything that comes from the server is escaped before it touches the page. */
const Lab = (() => {
  'use strict';
  const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  const fmt = n => n >= 1000 ? (n / 1000).toFixed(2) + ' s' : Math.round(n) + ' ms';
  const sleep = t => new Promise(r => setTimeout(r, t));
  const num = v => { const n = parseInt(v, 10); return Number.isFinite(n) ? n : 0; };

  // ---------------------------------------------------------------- stages
  const ICON = {
    request: '<path d="M4 12h12M12 6l6 6-6 6"/>',
    guard: '<path d="M12 3l7 3v6c0 4-3 7-7 9-4-2-7-5-7-9V6z"/>',
    memory: '<path d="M5 7h14M5 12h14M5 17h9"/>',
    embed: '<circle cx="6" cy="7" r="1.6"/><circle cx="12" cy="12" r="1.6"/><circle cx="18" cy="7" r="1.6"/><circle cx="8" cy="17" r="1.6"/><circle cx="17" cy="17" r="1.6"/>',
    vector: '<path d="M5 6c0-1.7 3.1-3 7-3s7 1.3 7 3-3.1 3-7 3-7-1.3-7-3zM5 6v12c0 1.7 3.1 3 7 3s7-1.3 7-3V6M5 12c0 1.7 3.1 3 7 3s7-1.3 7-3"/>',
    llm: '<path d="M12 3l2 6 6 2-6 2-2 6-2-6-6-2 6-2z"/>',
    tool: '<path d="M14 6a4 4 0 0 0 4 4l-9 9a2 2 0 0 1-3-3l9-9a4 4 0 0 0-1-1z"/>',
    answer: '<path d="M5 12l5 5 9-10"/>'
  };
  const STAGES = {
    request: ['Request', 'Your HTTP request reaches the controller. A trace id is created here.'],
    guard: ['Guard', 'A safety advisor checks the message before anything is sent to a model.'],
    memory: ['Memory', 'Earlier messages of this conversation are loaded and added to the prompt.'],
    embed: ['Embed', 'Text becomes a vector of numbers so it can be compared by meaning. This is a call to the embedding model.'],
    vector: ['Search', 'The vector database returns the stored chunks closest in meaning to the question.'],
    llm: ['Model', 'The language model reads the whole prompt and writes the reply. This is usually the slowest and most expensive step.'],
    tool: ['Tool', 'The model asked for one of YOUR Java methods. Spring AI ran it and sent the result back.'],
    answer: ['Answer', 'The reply goes back to the caller.']
  };
  const ORDER = ['request', 'guard', 'memory', 'embed', 'vector', 'llm', 'tool', 'answer'];
  const provider = a => ({anthropic: 'Claude', openai: 'OpenAI'})[a['gen_ai.system']] || a['gen_ai.system'] || 'model';

  // ---------------------------------------------------------------- trace helpers
  async function call(url, opts) {
    const t0 = performance.now();
    const res = await fetch(url, opts);
    const text = await res.text();
    let json = null; try { json = JSON.parse(text); } catch (e) { /* plain text answer */ }
    return {res, ok: res.ok, status: res.status, text, json, ms: Math.round(performance.now() - t0), traceId: res.headers.get('X-Trace-Id')};
  }
  async function loadTrace(id) {
    if (!id) return null;
    let last = null;
    for (let i = 0; i < 8; i++) {
      try {
        const r = await fetch('/trace/' + encodeURIComponent(id));
        if (r.ok) { last = await r.json(); if (last.finished) return last; }
      } catch (e) { /* retry */ }
      await sleep(250);
    }
    return last;
  }
  function rowsOf(trace) {
    const out = [];
    for (const s of trace.spans) {
      const a = s.attrs || {};
      let st = null;
      if (s.name === 'gen_ai.client.operation') st = a['gen_ai.operation.name'] === 'embedding' ? 'embed' : 'llm';
      else if (s.name === 'db.vector.client.operation') st = 'vector';
      else if (s.name === 'spring.ai.tool') st = 'tool';
      if (!st) continue;
      out.push({span: s, stage: st, start: s.startMs, dur: Math.max(s.durationMs, 0)});
    }
    for (const r of out) {
      if (r.stage !== 'vector') continue;
      const kid = out.find(k => k.stage === 'embed' && k.span.parent === r.span.id);
      if (kid) { r.start = r.span.startMs + kid.dur; r.dur = Math.max(r.span.durationMs - kid.dur, 0); }
    }
    out.sort((x, y) => x.start - y.start);
    out.forEach((r, i) => {
      const a = r.span.attrs || {};
      r.n = i + 1;
      r.label = r.stage === 'embed' ? 'Embed text, ' + provider(a)
        : r.stage === 'vector' ? 'Vector search, pgvector'
        : r.stage === 'tool' ? 'Tool ' + (a['spring.ai.tool.definition.name'] || '')
        : provider(a) + ' (' + (a['gen_ai.request.model'] || 'model') + ')';
    });
    return out;
  }
  const hasAdvisor = (trace, re) => trace.spans.some(s => re.test((s.attrs || {})['spring.ai.advisor.name'] || ''));
  function sumAttr(rs, stage, key) { return rs.filter(r => r.stage === stage).reduce((n, r) => n + num((r.span.attrs || {})[key]), 0); }

  // ---------------------------------------------------------------- inspector
  function inspector(root) {
    root.classList.add('insp');
    const state = {trace: null, rows: [], k: 0, fw: false, round: 0, sel: null, timer: null};
    const empty = (msg) => { root.innerHTML = '<div class="insp-empty">' + esc(msg || 'Send a request and its journey appears here: stages, timing, and what the model really received.') + '</div>'; };
    empty();

    function totalOf(t, rs) { return Math.max(t.totalMs, ...rs.map(r => r.start + r.dur), ...t.spans.map(x => x.startMs + Math.max(x.durationMs, 0))); }
    function stagesPresent(trace, rs) {
      const set = new Set(['request', 'answer']);
      if (hasAdvisor(trace, /guard/i)) set.add('guard');
      if (hasAdvisor(trace, /memory/i)) set.add('memory');
      rs.forEach(r => set.add(r.stage));
      return ORDER.filter(s => set.has(s));
    }
    function lit(k, rs) {
      if (k >= rs.length) return new Set(ORDER);
      const s = new Set(['request']);
      if (k >= 1) { s.add('guard'); s.add('memory'); rs.slice(0, k).forEach(r => s.add(r.stage)); }
      return s;
    }
    function show(trace) {
      root.classList.remove('busy');
      state.trace = trace; state.rows = rowsOf(trace); state.k = state.rows.length; state.round = Math.max(0, (trace.prompts || []).length - 1); state.sel = null;
      if (!state.rows.length && !(trace.prompts || []).length) { empty('This request made no model, search or tool calls, so there is no journey to draw. ' + (trace.totalMs >= 0 ? 'It took ' + fmt(trace.totalMs) + '.' : '')); return; }
      build();
    }
    function build() {
      const t = state.trace, rs = state.rows, total = Math.max(totalOf(t, rs), 1), late = total > t.totalMs * 1.5 + 100;
      const chat = rs.filter(r => r.stage === 'llm'), embs = rs.filter(r => r.stage === 'embed');
      const tin = sumAttr(rs, 'llm', 'gen_ai.usage.input_tokens'), tout = sumAttr(rs, 'llm', 'gen_ai.usage.output_tokens');
      const by = {}; rs.forEach(r => { by[r.stage] = (by[r.stage] || 0) + r.dur; });
      const slow = Object.keys(by).sort((a, b) => by[b] - by[a])[0];
      const present = stagesPresent(t, rs);
      const j = present.map((s, i) => {
        const rr = rs.filter(r => r.stage === s), time = rr.reduce((n, r) => n + r.dur, 0);
        const sub = s === 'request' ? fmt(t.totalMs) : rr.length ? (rr.length > 1 ? '×' + rr.length + ' · ' : '') + fmt(time) : (s === 'answer' ? 'HTTP ' + t.status : 'ran');
        return (i ? '<div class="jsep"></div>' : '') + '<div class="jn" data-s="' + s + '" title="' + esc(STAGES[s][1]) + '"><div class="jdot" style="--c:var(--st-' + s + ')"><svg viewBox="0 0 24 24">' + ICON[s] + '</svg></div><div class="jl">' + STAGES[s][0] + '</div><div class="jt">' + esc(sub) + '</div></div>';
      }).join('');
      const trows = rs.map(r => '<div class="trow" data-i="' + r.n + '"><span class="nm" title="' + esc(r.label) + '">' + r.n + ' ' + esc(r.label) + '</span><div class="track"><div class="bar" style="background:var(--st-' + r.stage + ');left:' + Math.min(r.start / total * 100, 99) + '%;width:' + Math.max(r.dur / total * 100, .5) + '%"></div></div><span class="tm">' + fmt(r.dur) + '</span></div>').join('');
      root.innerHTML =
        '<div class="metrics">' +
          '<div class="metric"><div class="k">Total time</div><div class="v">' + fmt(total) + '</div><div class="s">HTTP ' + t.status + (late ? ', opened after ' + fmt(t.totalMs) + ', work continued' : '') + '</div></div>' +
          '<div class="metric"><div class="k">Model calls</div><div class="v">' + (chat.length + embs.length) + '</div><div class="s">' + chat.length + ' chat, ' + embs.length + ' embedding</div></div>' +
          '<div class="metric"><div class="k">Tokens in / out</div><div class="v">' + tin + ' / ' + tout + '</div><div class="s">chat calls, from provider</div></div>' +
          '<div class="metric"><div class="k">Slowest stage</div><div class="v">' + esc(slow ? STAGES[slow][0] : 'none') + '</div><div class="s">' + (slow ? Math.round(by[slow] / total * 100) + '% of total time' : '') + '</div></div>' +
        '</div>' +
        '<div class="sec"><h2>Journey of this request</h2><div class="why">Each circle is one stage. Hover for what it does.</div><div class="journey" id="lj">' + j + '</div></div>' +
        '<div class="sec"><h2>Replay</h2><div class="replay"><button class="btn sm" id="lp" type="button">Play</button><input id="ls" type="range" min="0" max="' + rs.length + '" value="' + rs.length + '" aria-label="Replay step"></div><div class="rl" id="lr"></div></div>' +
        '<div class="sec"><h2>Timeline <label class="fw small"><input type="checkbox" id="lf"> show framework spans</label></h2><div class="why">Bar position is when the step started; bar width is how long it took.</div><div id="lt">' + trows + '</div></div>' +
        '<div class="sec" id="lx"></div>';
      root.querySelector('#ls').addEventListener('input', e => { stop(); state.k = +e.target.value; paint(); });
      root.querySelector('#lp').addEventListener('click', play);
      root.querySelector('#lf').addEventListener('change', e => { state.fw = e.target.checked; timeline(); paint(); });
      xray(); paint();
    }
    function timeline() {
      const t = state.trace, total = Math.max(totalOf(t, state.rows), 1), box = root.querySelector('#lt');
      if (!state.fw) {
        box.innerHTML = state.rows.map(r => '<div class="trow" data-i="' + r.n + '"><span class="nm" title="' + esc(r.label) + '">' + r.n + ' ' + esc(r.label) + '</span><div class="track"><div class="bar" style="background:var(--st-' + r.stage + ');left:' + Math.min(r.start / total * 100, 99) + '%;width:' + Math.max(r.dur / total * 100, .5) + '%"></div></div><span class="tm">' + fmt(r.dur) + '</span></div>').join('');
        return;
      }
      box.innerHTML = t.spans.map(s => {
        const a = s.attrs || {}, nm = a['spring.ai.advisor.name'] || s.name;
        return '<div class="trow"><span class="nm" style="padding-left:' + Math.min(s.depth, 8) * 8 + 'px" title="' + esc(s.name) + '">' + esc(nm) + '</span><div class="track"><div class="bar" style="background:var(--line2);left:' + Math.min(s.startMs / total * 100, 99) + '%;width:' + Math.max(Math.max(s.durationMs, 0) / total * 100, .5) + '%"></div></div><span class="tm">' + fmt(Math.max(s.durationMs, 0)) + '</span></div>';
      }).join('');
    }
    function paint() {
      const rs = state.rows, k = state.k, L = lit(k, rs);
      root.querySelectorAll('.jn').forEach(n => n.classList.toggle('dim', !L.has(n.dataset.s)));
      if (!state.fw) root.querySelectorAll('.trow').forEach(n => n.classList.toggle('dim', +n.dataset.i > k));
      const lab = root.querySelector('#lr');
      if (k === 0) lab.textContent = 'Before step 1: the request has just arrived.';
      else { const r = rs[k - 1]; lab.textContent = 'Step ' + k + ' of ' + rs.length + ': ' + r.label + ' took ' + fmt(r.dur) + '. ' + STAGES[r.stage][1]; }
      root.querySelector('#ls').value = k;
    }
    function stop() { if (state.timer) { clearInterval(state.timer); state.timer = null; root.querySelector('#lp').textContent = 'Play'; } }
    function play() {
      if (state.timer) { stop(); return; }
      const reduce = matchMedia('(prefers-reduced-motion: reduce)').matches;
      if (reduce) { state.k = state.rows.length; paint(); return; }
      state.k = 0; paint(); root.querySelector('#lp').textContent = 'Pause';
      state.timer = setInterval(() => { state.k++; paint(); if (state.k >= state.rows.length) stop(); }, 700);
    }
    function xray() {
      const box = root.querySelector('#lx'), ps = state.trace.prompts || [];
      if (!ps.length) { box.innerHTML = '<h2>X-ray</h2><div class="why">No prompt was captured for this request.</div>'; return; }
      const p = ps[Math.min(state.round, ps.length - 1)];
      const chat = state.rows.filter(r => r.stage === 'llm'), real = chat[state.round] ? num((chat[state.round].span.attrs || {})['gen_ai.usage.input_tokens']) : 0;
      const rounds = ps.length > 1 ? '<div class="rounds">' + ps.map((q, i) => '<button class="btn sm" type="button" data-r="' + i + '" aria-pressed="' + (i === state.round) + '">Round ' + q.round + '</button>').join('') + '</div>' : '';
      const sel = state.sel && p.segments.find(s => s.kind === state.sel) ? state.sel : p.segments[p.segments.length - 1].kind;
      const segs = p.segments.map(s => '<button class="xseg" type="button" data-k="' + s.kind + '" aria-pressed="' + (s.kind === sel) + '" style="--c:var(--kx-' + s.kind + ');flex:' + Math.max(s.tokens, p.totalTokens * 0.07) + ' 1 0" title="' + esc(s.label) + ', about ' + s.tokens + ' tokens">' + esc(s.label) + ' ' + s.tokens + '</button>').join('');
      const cur = p.segments.find(s => s.kind === sel);
      box.innerHTML = '<h2>X-ray: what the model really received ' + rounds + '</h2><div class="why">Your question is only the last slice. The split is estimated (characters ÷ 4)' + (real ? '; the provider counted <b>' + real + '</b> input tokens for this round, because it also adds formatting and tool schemas.' + (num((chat[state.round].span.attrs || {})['gen_ai.usage.cache_read.input_tokens']) > 0 ? ' <b>' + num((chat[state.round].span.attrs || {})['gen_ai.usage.cache_read.input_tokens']) + '</b> of them were read from the prompt cache (billed at the lower cached price).' : '') + (real - p.totalTokens > 20 && real > p.totalTokens * 1.3 ? ' That is about <b>' + (real - p.totalTokens) + '</b> more than the slices add up to: text you never wrote: the provider\'s own overhead (for example its instructions for structured output or tools, and any schema you sent). It is billed like any input.' : '') : '.') + ' Click a slice to read it.</div><div class="xbar">' + segs + '</div><pre class="xtext" id="xt"></pre>';
      box.querySelector('#xt').textContent = cur ? cur.text : '';
      box.querySelectorAll('.xseg').forEach(b => b.addEventListener('click', () => { state.sel = b.dataset.k; xray(); }));
      box.querySelectorAll('[data-r]').forEach(b => b.addEventListener('click', () => { state.round = +b.dataset.r; state.sel = null; xray(); }));
    }
    return {
      show, empty,
      busy() { stop(); root.classList.add('busy'); },
      hasTool() { return state.rows.some(r => r.stage === 'tool'); },
      rows() { return state.rows; }
    };
  }

  // ---------------------------------------------------------------- predict
  function predict(root, cfg) {
    const KEY = 'lab.streak', BADGES = [[10, 'Trace whisperer'], [6, 'Mental model builder'], [3, 'Pattern spotter'], [1, 'First guess']];
    let guess = null;
    const read = () => { try { return JSON.parse(localStorage.getItem(KEY) || '[]'); } catch (e) { return []; } };
    function draw(msg, cls) {
      const s = read(), right = s.filter(x => x).length, badge = (BADGES.find(b => right >= b[0]) || [0, ''])[1];
      root.className = 'card predict';
      root.innerHTML = '<h2>Predict before you send</h2><div class="why">' + esc(cfg.question) + '</div><div class="opts">' +
        cfg.options.map(o => '<button class="btn sm" type="button" data-o="' + esc(o[0]) + '" aria-pressed="' + (guess === o[0]) + '">' + esc(o[1]) + '</button>').join('') +
        '</div><div class="res ' + (cls || '') + '">' + (msg || 'Pick an answer, then press Send. Skipping is fine.') + '</div>' +
        '<div class="streak" title="your last 10 guesses">' + s.slice(-10).map(x => '<i class="' + (x ? 'y' : 'n') + '"></i>').join('') + (badge ? '<span class="small muted" style="margin-left:6px">' + esc(badge) + '</span>' : '') + '</div>';
      root.querySelectorAll('[data-o]').forEach(b => b.addEventListener('click', () => { guess = b.dataset.o; draw('Locked in: ' + b.textContent + '. Now press Send.'); }));
    }
    draw();
    return {
      reveal(correct, why) {
        if (guess === null) { draw('No guess this time. ' + why); return; }
        const ok = guess === correct, s = read(); s.push(ok ? 1 : 0);
        try { localStorage.setItem(KEY, JSON.stringify(s.slice(-30))); } catch (e) { /* storage blocked */ }
        guess = null; draw((ok ? 'Correct. ' : 'Not this time. ') + why, ok ? 'ok' : 'no');
      },
      reset() { guess = null; draw(); }
    };
  }

  // ---------------------------------------------------------------- course map
  const LINES = [
    ['Core GenAI', '#7F77DD', [['01', 'LLM basics'], ['02', 'Prompts'], ['03', 'Structured'], ['04', 'Memory'], ['16', 'Vision'], ['17', 'Providers']]],
    ['Retrieval', '#1D9E75', [['05', 'Embeddings'], ['06', 'RAG basics'], ['07', 'RAG advanced'], ['13', 'Evaluation']]],
    ['Agents', '#D85A30', [['08', 'Tools'], ['09', 'Agents'], ['10', 'MCP server'], ['11', 'MCP client']]],
    ['Production', '#BA7517', [['12', 'Guardrails'], ['14', 'Cost'], ['15', 'Resilience'], ['18', 'Capstone']]]
  ];
  function courseMap(root, current) {
    const host = location.hostname || 'localhost', proto = location.protocol === 'https:' ? 'https:' : 'http:';
    let svg = '<svg viewBox="0 0 680 320" role="img" aria-label="Course map: 18 modules on four lines. You are at module ' + esc(current) + '.">';
    const here = {};
    LINES.forEach((ln, row) => {
      const y = 40 + row * 78, n = ln[2].length, x0 = 150, x1 = 640, step = n > 1 ? (x1 - x0) / (n - 1) : 0;
      svg += '<line x1="' + x0 + '" y1="' + y + '" x2="' + (x0 + step * (n - 1)) + '" y2="' + y + '" stroke="' + ln[1] + '" stroke-width="6" stroke-linecap="round"/><text class="lt" x="12" y="' + (y + 4) + '">' + esc(ln[0]) + '</text>';
      ln[2].forEach((st, i) => {
        const x = x0 + step * i, port = 8080 + parseInt(st[0], 10);
        if (st[0] === current) here.pos = [x, y];
        svg += '<a href="' + proto + '//' + host + ':' + port + '/" data-port="' + port + '"><title>' + esc(st[0] + ' ' + st[1]) + ' on port ' + port + '</title><circle class="st off" cx="' + x + '" cy="' + y + '" r="10" stroke="' + ln[1] + '"/><text x="' + x + '" y="' + (y + 28) + '" text-anchor="middle">' + esc(st[0] + ' ' + st[1]) + '</text></a>';
      });
    });
    if (here.pos) svg += '<circle class="here" cx="' + here.pos[0] + '" cy="' + here.pos[1] + '" r="17"/>';
    svg += '</svg>';
    root.className = 'card mapbox';
    root.innerHTML = '<h2>Course map</h2><div class="why">Four lines, 18 stations. Solid circles are modules that are running right now on their port; dashed ones are stopped (start them with <span class="mono">scripts/start-all.sh</span>). The dashed ring is where you are.</div>' + svg;
    root.querySelectorAll('a[data-port]').forEach(a => {
      const ctl = new AbortController(), timer = setTimeout(() => ctl.abort(), 1500);
      fetch(proto + '//' + host + ':' + a.dataset.port + '/actuator/health', {mode: 'no-cors', signal: ctl.signal})
        .then(() => a.querySelector('circle').classList.remove('off'))
        .catch(() => { /* not running: leave dashed */ })
        .finally(() => clearTimeout(timer));
    });
  }

  // llmTokens: provider-reported tokens summed over the chat calls of one trace (key e.g. 'gen_ai.usage.output_tokens')
  const llmTokens = (trace, key) => sumAttr(rowsOf(trace), 'llm', key);
  return {esc, fmt, call, loadTrace, inspector, predict, courseMap, sleep, llmTokens};
})();
