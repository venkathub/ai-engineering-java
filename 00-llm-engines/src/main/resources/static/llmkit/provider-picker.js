// WHAT : the provider badge for pages that can run on Claude, OpenAI or an OpenAI-compatible gateway (OpenCode, AICredits): a dropdown that switches which PROVIDER answers (not how it is reached;
//        that is the engine badge). Applies to the whole running app; a restart returns to Claude. Hidden when the app has only one provider.
// HOW  : <span id="prov" hidden></span> in the page header, then <script src="/llmkit/provider-picker.js" data-url="/provider"></script>.
(function () {
  const URL_ = (document.currentScript && document.currentScript.dataset.url) || '/provider';
  let LABELS = {anthropic: 'Claude', openai: 'OpenAI'};
  const e = document.getElementById('prov');
  if (!e) return;
  const st = document.createElement('style');
  st.textContent = '#prov select{background:transparent;color:inherit;border:0;font:inherit;cursor:pointer;outline:none}#prov select option{color:#111;background:#fff}';
  document.head.appendChild(st);
  const hdr = () => { const k = localStorage.getItem('labKey'); return k ? {'X-Lab-Key': k} : {}; };
  function draw(j) {
    if (!j.available || j.available.length < 2) return;
    if (j.labels) LABELS = {...LABELS, ...j.labels};
    e.innerHTML = 'model from: <select aria-label="Provider that answers"></select>';
    const sel = e.querySelector('select');
    for (const n of j.available) { const o = document.createElement('option'); o.value = n; o.textContent = LABELS[n] || n; o.selected = n === j.provider; sel.appendChild(o); }
    e.title = 'Which provider answers every call on this page. Change it here to run the same prompt, schema and rules on another provider; applies to the whole running app until restart.';
    e.hidden = false;
    sel.onchange = async () => {
      sel.disabled = true;
      try {
        const r = await fetch(URL_, {method: 'POST', headers: {'Content-Type': 'application/json', ...hdr()}, body: JSON.stringify({provider: sel.value})});
        const b = await r.json().catch(() => ({}));
        if (!r.ok) throw new Error((b && b.error) || ('HTTP ' + r.status));
        draw(b);
      } catch (err) { alert('Could not switch provider: ' + err.message); sel.value = j.provider; sel.disabled = false; }
    };
  }
  fetch(URL_, {headers: hdr()}).then(r => r.json()).then(draw).catch(() => { /* badge stays hidden */ });
})();
