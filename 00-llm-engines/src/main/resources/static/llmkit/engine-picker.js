// WHAT : the engine badge for every lab page: a dropdown that shows which engine talks to the model (Spring AI, plain Java, official SDK)
//        and switches it for the whole running app. Not saved: a restart returns to app.llm.engine (env LLM_ENGINE).
// WHY  : it was pasted into three pages; now it ships WITH the endpoint it calls (module 00-llm-engines), so they change together.
// HOW  : <span id="eng" hidden></span> in the page header, then <script src="/llmkit/engine-picker.js" data-url="/engine"></script>.
//        data-url is the endpoint ("/engine" works in every module; "/lab/engine" too). The lab key, if any, is read from localStorage.labKey.
(function () {
  const URL_ = (document.currentScript && document.currentScript.dataset.url) || '/engine';
  const LABELS = {springai: 'Spring AI', plain: 'plain Java', sdk: 'official SDK'};
  const e = document.getElementById('eng');
  if (!e) return;
  const st = document.createElement('style');
  st.textContent = '#eng select{background:transparent;color:inherit;border:0;font:inherit;cursor:pointer;outline:none}#eng select option{color:#111;background:#fff}';
  document.head.appendChild(st);
  const hdr = () => { const k = localStorage.getItem('labKey'); return k ? {'X-Lab-Key': k} : {}; };
  function draw(j) {
    e.innerHTML = 'engine: <select aria-label="Engine that talks to the model"></select>';
    const sel = e.querySelector('select');
    for (const n of j.available) { const o = document.createElement('option'); o.value = n; o.textContent = LABELS[n] || n; o.selected = n === j.engine; sel.appendChild(o); }
    e.title = 'Which engine talks to the model: ' + j.description + '. Change it here; it applies to the whole running app until restart.';
    e.hidden = false;
    sel.onchange = async () => {
      sel.disabled = true;
      try {
        const r = await fetch(URL_, {method: 'POST', headers: {'Content-Type': 'application/json', ...hdr()}, body: JSON.stringify({engine: sel.value})});
        const b = await r.json().catch(() => ({}));
        if (!r.ok) throw new Error((b && b.error) || ('HTTP ' + r.status + (r.status === 401 ? " - set localStorage.labKey = 'your key'" : '')));
        draw(b);
      } catch (err) { alert('Could not switch engine: ' + err.message); sel.value = j.engine; sel.disabled = false; }
    };
  }
  fetch(URL_, {headers: hdr()}).then(r => r.json()).then(draw).catch(() => { /* badge stays hidden */ });
})();
