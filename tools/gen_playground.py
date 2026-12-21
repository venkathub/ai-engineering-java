#!/usr/bin/env python3
"""
Generates (1) a playground web page per module and (2) a Bruno collection, both from playground_spec.py.

WHAT : code generator.   WHY: pages and Bruno requests are derived from one spec, so they never drift apart.
WHEN : after editing tools/playground_spec.py.   HOW: python3 tools/gen_playground.py   (no dependencies)
"""
import json, os, shutil, urllib.parse
from playground_spec import MODULES, R, F

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

# Capstone has its own hand-written chat page, but still gets Bruno requests.
MODULES.append(dict(dir="18-capstone-support-desk", port=8098, title="18 - Capstone Support Desk", page=False,
    intro="", needs="", requests=[
        R("chat", "Chat (RAG + tool + memory)", "POST", "/api/chat", "Full pipeline.",
          [F("conversationId", "bruno-1", "text", "b"), F("message", "How long is standard shipping, and where is order ORD-1001?", "area", "b")]),
        R("bad", "Validation error (expect 400)", "POST", "/api/chat", "Empty fields are rejected.",
          [F("conversationId", "", "text", "b"), F("message", "", "text", "b")]),
    ]))


def body_value(f):
    """Convert a spec field default into the JSON value that goes in a request body."""
    v, t = f["default"], f["type"]
    if t == "lines":
        return [l for l in str(v).split("\n") if l.strip()]
    if t == "json":
        return json.loads(v)
    if t == "number":
        return None if v == "" else v
    return v


def build_json_body(req):
    return {f["name"]: body_value(f) for f in req["fields"] if f["in"] == "b" and body_value(f) is not None}


# ------------------------------------------------------------------ web pages
PAGE = r"""<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>__TITLE__ - Playground</title>
<style>
:root{--bg:#f6f7f9;--card:#fff;--ink:#1c2230;--mut:#667085;--line:#e2e5ea;--acc:#3b5bdb;--ok:#2f9e44;--bad:#e03131;--warn:#e8890c}
@media(prefers-color-scheme:dark){:root{--bg:#12141a;--card:#1b1f29;--ink:#e8eaf0;--mut:#9aa3b2;--line:#2c3240;--acc:#7c93ff}}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--ink);font:15px/1.5 system-ui,sans-serif}
header{padding:1.2rem 1.5rem;border-bottom:1px solid var(--line);background:var(--card)}
h1{margin:0 0 .2rem;font-size:1.35rem}.sub{color:var(--mut)}
nav{display:flex;flex-wrap:wrap;gap:.35rem;padding:.7rem 1.5rem;border-bottom:1px solid var(--line)}
nav a{padding:.15rem .55rem;border:1px solid var(--line);border-radius:999px;color:var(--mut);text-decoration:none;font-size:.8rem;background:var(--card)}
nav a.cur{background:var(--acc);color:#fff;border-color:var(--acc)}
main{max-width:900px;margin:1rem auto;padding:0 1rem}
.card{background:var(--card);border:1px solid var(--line);border-radius:10px;padding:1rem;margin-bottom:1rem}
.card h2{margin:0;font-size:1.05rem}.m{font:600 .75rem ui-monospace,monospace;padding:.1rem .4rem;border-radius:4px;background:var(--acc);color:#fff;margin-right:.4rem}
.path{font-family:ui-monospace,monospace;color:var(--mut);font-size:.85rem}
.badge{font-size:.7rem;padding:.05rem .45rem;border-radius:999px;border:1px solid var(--line);margin-left:.4rem}
.badge.free{color:var(--ok);border-color:var(--ok)}.badge.cost{color:var(--warn);border-color:var(--warn)}
.tip{background:rgba(59,91,219,.08);border-left:3px solid var(--acc);padding:.35rem .6rem;margin:.6rem 0;font-size:.85rem;border-radius:0 6px 6px 0}
label{display:block;font-size:.8rem;color:var(--mut);margin:.55rem 0 .15rem}
input[type=text],input[type=number],textarea{width:100%;padding:.45rem .55rem;border:1px solid var(--line);border-radius:6px;background:var(--bg);color:var(--ink);font:inherit}
textarea{min-height:5.2rem;font-family:ui-monospace,monospace;font-size:.85rem}
button{margin-top:.7rem;padding:.45rem 1rem;border:0;border-radius:6px;background:var(--acc);color:#fff;font:inherit;cursor:pointer}
button.sec{background:transparent;color:var(--acc);border:1px solid var(--acc);margin-left:.4rem}
button:disabled{opacity:.5;cursor:wait}
pre{margin:.7rem 0 0;padding:.7rem;border-radius:6px;background:var(--bg);border:1px solid var(--line);white-space:pre-wrap;word-break:break-word;max-height:380px;overflow:auto;font-size:.85rem}
.meta{font-size:.78rem;margin-top:.5rem;color:var(--mut)}.s2{color:var(--ok)}.s4{color:var(--warn)}.s5{color:var(--bad)}
#health{font-size:.8rem}.up{color:var(--ok)}.down{color:var(--bad)}
</style></head><body>
<header><h1>__TITLE__</h1><div class="sub">__INTRO__</div>
<div class="sub" style="margin-top:.4rem">Needs: <b>__NEEDS__</b> &middot; Port __PORT__ &middot; <span id="health">checking...</span></div></header>
<nav id="nav"></nav><main id="main"></main>
<script>
const M = __DATA__;
const MODS = __NAV__;
const $ = (s, el=document) => el.querySelector(s);
document.getElementById('nav').innerHTML = MODS.map(m => `<a class="${m.dir===M.dir?'cur':''}" href="http://localhost:${m.port}/" title="${m.title}">${m.dir.split('-')[0]}</a>`).join('');
fetch('/actuator/health').then(r=>r.json()).then(j=>{const h=$('#health');h.textContent=j.status;h.className=j.status==='UP'?'up':'down'}).catch(()=>{$('#health').textContent='unreachable';$('#health').className='down'});
let mcpSession = null;

function field(req, f) {
  const id = `${req.id}__${f.name}`;
  let input;
  if (f.type === 'area' || f.type === 'lines' || f.type === 'json') input = `<textarea id="${id}"></textarea>`;
  else if (f.type === 'check') input = `<input type="checkbox" id="${id}">`;
  else if (f.type === 'file') input = `<input type="file" id="${id}">`;
  else input = `<input type="${f.type==='number'?'number':'text'}" step="any" id="${id}">`;
  const hint = f.type==='lines' ? ' (one per line)' : f.type==='json' ? ' (JSON)' : '';
  return `<label for="${id}">${f.label}${hint}</label>${input}`;
}
function val(req, f) {
  const el = document.getElementById(`${req.id}__${f.name}`);
  if (f.type === 'check') return el.checked;
  if (f.type === 'file') return el.files[0] || null;
  if (f.type === 'lines') return el.value.split('\n').map(s=>s.trim()).filter(Boolean);
  if (f.type === 'json') return JSON.parse(el.value);
  if (f.type === 'number') return el.value === '' ? null : Number(el.value);
  return el.value;
}
function render() {
  $('#main').innerHTML = M.requests.map(req => `
   <div class="card" id="c_${req.id}">
    <h2><span class="m">${req.method}</span>${req.name}<span class="badge ${req.cost==='free'?'free':'cost'}">${req.cost==='free'?'free':req.cost+' (costs tokens)'}</span></h2>
    <div class="path">${req.path}</div><p style="margin:.4rem 0">${req.desc}</p>
    ${req.tip?`<div class="tip">Try: ${req.tip}</div>`:''}
    ${req.fields.map(f=>field(req,f)).join('')}
    <button data-run="${req.id}">Send</button><button class="sec" data-curl="${req.id}">Copy curl</button>
    <div class="meta" id="m_${req.id}"></div><pre id="o_${req.id}" hidden></pre>
   </div>`).join('');
  M.requests.forEach(req => req.fields.forEach(f => {
    const el = document.getElementById(`${req.id}__${f.name}`);
    if (f.type==='check') el.checked = !!f.default; else if (f.type!=='file') el.value = f.type==='lines' ? String(f.default) : f.default;
  }));
  document.querySelectorAll('[data-run]').forEach(b => b.onclick = () => run(M.requests.find(r=>r.id===b.dataset.run), b));
  document.querySelectorAll('[data-curl]').forEach(b => b.onclick = () => copyCurl(M.requests.find(r=>r.id===b.dataset.curl)));
}
function build(req) {
  let path = req.path, q = new URLSearchParams(), body = {};
  const parts = new FormData();
  for (const f of req.fields) {
    const v = val(req, f);
    if (f.in === 'p') path = path.replace(`{${f.name}}`, encodeURIComponent(v));
    else if (f.in === 'q') { if (v !== null && v !== '') q.append(f.name, v); }
    else { if (v !== null && v !== '') body[f.name] = v; if (v !== null) parts.append(f.name, f.type==='file'?v:String(v)); }
  }
  const url = path + (q.toString() ? '?' + q : '');
  return {url, body, parts};
}
function show(req, status, ms, text) {
  const m = $('#m_'+req.id), o = $('#o_'+req.id);
  m.innerHTML = `<span class="s${String(status)[0]}">HTTP ${status}</span> &middot; ${ms} ms`;
  let shown = text; try { shown = JSON.stringify(JSON.parse(text), null, 2); } catch {}
  o.textContent = shown; o.hidden = false;
}
function sseJson(text) { // MCP answers as SSE ("data: {...}") or plain JSON
  const line = text.split('\n').find(l => l.startsWith('data:'));
  return line ? line.slice(5).trim() : text;
}
async function mcp(method, params, sessionNeeded=true) {
  const headers = {'Content-Type':'application/json','Accept':'application/json, text/event-stream'};
  if (mcpSession) headers['Mcp-Session-Id'] = mcpSession;
  const res = await fetch('/mcp', {method:'POST', headers, body: JSON.stringify(method.startsWith('notifications/') ? {jsonrpc:'2.0',method,params} : {jsonrpc:'2.0',id:Date.now(),method,params})});
  const sid = res.headers.get('Mcp-Session-Id'); if (sid) mcpSession = sid;
  return {res, text: await res.text()};
}
async function run(req, btn) {
  btn.disabled = true; const t0 = performance.now();
  try {
    const {url, body, parts} = build(req);
    if (req.kind === 'mcp') {
      if (!mcpSession && req.mcp.method !== 'initialize') {
        await mcp('initialize', {protocolVersion:'2025-06-18',capabilities:{},clientInfo:{name:'playground',version:'1'}});
        await mcp('notifications/initialized', {});
      }
      const params = req.mcp.tool ? {name: req.mcp.tool, arguments: body} : req.mcp.params;
      const {res, text} = await mcp(req.mcp.method, params);
      if (req.mcp.method === 'initialize') await mcp('notifications/initialized', {});
      show(req, res.status, Math.round(performance.now()-t0), sseJson(text) + (mcpSession ? `\n\n(session: ${mcpSession})` : ''));
    } else if (req.kind === 'stream') {
      const res = await fetch(url, {headers:{Accept:'text/event-stream'}});
      const o = $('#o_'+req.id); o.hidden = false; o.textContent = '';
      const rd = res.body.getReader(), dec = new TextDecoder(); let buf = '';
      while (true) { const {done, value} = await rd.read(); if (done) break;
        buf += dec.decode(value, {stream:true}); const lines = buf.split('\n'); buf = lines.pop();
        for (const l of lines) if (l.startsWith('data:')) o.textContent += l.slice(5).replace(/^ /,''); else if (l==='') {} }
      $('#m_'+req.id).innerHTML = `<span class="s${String(res.status)[0]}">HTTP ${res.status}</span> &middot; ${Math.round(performance.now()-t0)} ms (streamed)`;
    } else {
      const opt = {method: req.method, headers: {}};
      if (req.method !== 'GET' && req.body === 'json') { opt.headers['Content-Type']='application/json'; opt.body = JSON.stringify(body); }
      else if (req.body === 'text') { opt.headers['Content-Type']='text/plain'; opt.body = String(Object.values(body)[0] ?? ''); }
      else if (req.body === 'multipart') opt.body = parts;
      const res = await fetch(url, opt); const text = await res.text();
      show(req, res.status, Math.round(performance.now()-t0), text);
      const tid = res.headers.get('X-Trace-Id');
      if (tid) $('#m_'+req.id).innerHTML += ` &middot; trace id <b>${tid}</b> (search it in the IntelliJ console)`;
    }
  } catch (e) { show(req, 'ERR', Math.round(performance.now()-t0), String(e)); }
  btn.disabled = false;
}
function copyCurl(req) {
  const {url, body} = build(req); let c = `curl -s -X ${req.method} 'http://localhost:${M.port}${url}'`;
  if (req.kind === 'mcp') c = '# MCP needs a session; use the page or Bruno collection';
  else if (req.method !== 'GET' && req.body === 'json') c += ` -H 'Content-Type: application/json' -d '${JSON.stringify(body).replace(/'/g,"'\\''")}'`;
  else if (req.body === 'text') c += ` -H 'Content-Type: text/plain' -d '${String(Object.values(body)[0]??'').replace(/'/g,"'\\''")}'`;
  else if (req.body === 'multipart') c += ' -F file=@yourfile  # adjust field name';
  navigator.clipboard.writeText(c); $('#m_'+req.id).textContent = 'curl copied to clipboard';
}
render();
</script></body></html>
"""


# Pages redesigned by hand on top of the shared lab kit (00-trace-logging/.../labkit). The generator must not overwrite them.
HANDWRITTEN = {"01", "02", "03", "04", "05", "06", "07", "08", "18"}


def write_pages():
    nav = [dict(dir=m["dir"], port=m["port"], title=m["title"]) for m in MODULES]
    for m in MODULES:
        if m.get("page", True) is False or m["dir"][:2] in HANDWRITTEN:
            continue
        html = (PAGE.replace("__TITLE__", m["title"]).replace("__INTRO__", m["intro"]).replace("__NEEDS__", m["needs"])
                .replace("__PORT__", str(m["port"])).replace("__DATA__", json.dumps(m)).replace("__NAV__", json.dumps(nav)))
        out = os.path.join(ROOT, m["dir"], "src/main/resources/static")
        os.makedirs(out, exist_ok=True)
        with open(os.path.join(out, "index.html"), "w") as fh:
            fh.write(html)


# ------------------------------------------------------------------ bruno
def indent(text, n=2):
    pad = " " * n
    return "\n".join(pad + l if l else l for l in text.split("\n"))


def bru_request(m, req, seq):
    url_path, query = req["path"], []
    for f in req["fields"]:
        if f["in"] == "p":
            url_path = url_path.replace("{%s}" % f["name"], urllib.parse.quote(str(f["default"])))
        elif f["in"] == "q" and f["default"] != "":
            query.append((f["name"], str(f["default"])))
    qs = "&".join(f"{k}={urllib.parse.quote(v)}" for k, v in query)
    url = "{{host}}:%d%s%s" % (m["port"], url_path, "?" + qs if qs else "")
    method = req["method"].lower()
    out = ["meta {", f"  name: {req['name']}", "  type: http", f"  seq: {seq}", "}", ""]
    kind = req["kind"]
    if kind == "mcp":
        mc = req["mcp"]
        params = mc["params"] if "params" in mc else {"name": mc["tool"], "arguments": build_json_body(req)}
        rpc = {"jsonrpc": "2.0", "method": mc["method"], "params": params}
        if mc["method"] != "notifications/initialized":
            rpc["id"] = seq
        out += ["post {", f"  url: {url}", "  body: json", "  auth: none", "}", "",
                "headers {", "  Content-Type: application/json", "  Accept: application/json, text/event-stream"]
        if mc["method"] != "initialize":
            out.append("  Mcp-Session-Id: {{mcpSession}}")
        out += ["}", "", "body:json {", indent(json.dumps(rpc, indent=2)), "}", ""]
        if mc["method"] == "initialize":
            out += ["script:post-response {", '  bru.setVar("mcpSession", res.headers["mcp-session-id"]);', "}", ""]
        out += ["assert {", f"  res.status: eq {req['status']}", "}", ""]
        return "\n".join(out)
    if req["body"] == "multipart":
        out += [f"{method} {{", f"  url: {url}", "  body: multipartForm", "  auth: none", "}", "", "body:multipart-form {"]
        for f in req["fields"]:
            out.append(f"  {f['name']}: @file(assets/{'red.png' if m['dir'].startswith('16') else 'handbook.txt'})" if f["type"] == "file"
                       else f"  {f['name']}: {f['default']}")
        out += ["}", ""]
    elif req["body"] == "text":
        txt = next(f["default"] for f in req["fields"] if f["in"] == "b")
        out += [f"{method} {{", f"  url: {url}", "  body: text", "  auth: none", "}", "", "headers {", "  Content-Type: text/plain", "}", "",
                "body:text {", indent(str(txt)), "}", ""]
    elif req["body"] == "json" and method != "get":
        out += [f"{method} {{", f"  url: {url}", "  body: json", "  auth: none", "}", "", "body:json {",
                indent(json.dumps(build_json_body(req), indent=2)), "}", ""]
    else:
        out += [f"{method} {{", f"  url: {url}", "  body: none", "  auth: none", "}", ""]
    if query:
        out += ["params:query {"] + [f"  {k}: {v}" for k, v in query] + ["}", ""]
    status = "eq 400" if req["id"] == "bad" else f"eq {req['status']}"
    out += ["assert {", f"  res.status: {status}"] + [f"  {a}" for a in req["asserts"]] + ["}", "", "docs {", indent(req["desc"] + (("\n\nTry: " + req["tip"]) if req["tip"] else "")), "}", ""]
    return "\n".join(out)


def write_bruno():
    base = os.path.join(ROOT, "bruno")
    if os.path.isdir(base):
        shutil.rmtree(base)
    os.makedirs(os.path.join(base, "environments"))
    os.makedirs(os.path.join(base, "assets"))
    with open(os.path.join(base, "bruno.json"), "w") as fh:
        json.dump({"version": "1", "name": "ai-engineering-java", "type": "collection", "ignore": ["node_modules", ".git"]}, fh, indent=2)
    with open(os.path.join(base, "environments", "local.bru"), "w") as fh:
        fh.write("vars {\n  host: http://localhost\n}\n")
    with open(os.path.join(base, "assets", "handbook.txt"), "w") as fh:
        fh.write("Employees receive 24 days of paid leave per year. Unused leave up to 5 days carries over.\n"
                 "Remote work is allowed up to 3 days per week with manager approval.\n")
    src = os.path.join(os.path.dirname(__file__), "assets", "red.png")
    if os.path.exists(src):
        shutil.copy(src, os.path.join(base, "assets", "red.png"))
    for i, m in enumerate(MODULES, 1):
        d = os.path.join(base, m["dir"])
        os.makedirs(d)
        with open(os.path.join(d, "folder.bru"), "w") as fh:
            fh.write(f"meta {{\n  name: {m['dir']}\n  seq: {i}\n}}\n")
        for seq, req in enumerate(m["requests"], 1):
            fname = f"{seq:02d}-{req['id']}.bru"
            with open(os.path.join(d, fname), "w") as fh:
                fh.write(bru_request(m, req, seq))


if __name__ == "__main__":
    write_pages()
    write_bruno()
    print("generated pages and bruno collection")
