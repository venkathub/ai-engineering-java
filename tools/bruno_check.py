#!/usr/bin/env python3
"""Runs a Bruno collection's requests and checks their `assert { ... }` blocks, without installing the Bruno CLI.

What : replays every .bru file of one folder against a running module and evaluates each assertion.
Why  : the Bruno desktop app is manual; this makes the same checks repeatable from a terminal or CI.
Usage: python3 tools/bruno_check.py bruno/01-llm-fundamentals [--port 18081] [--host http://localhost] [--skip free-only]
Scope: supports the Bruno subset the generated collection uses: get/post/delete, a headers block, body:json, and the operators
       eq neq gt gte lt lte isString isNumber isBoolean isArray isJson isDefined isUndefined contains.
       Paths: res.status, res.responseTime, res.body, res.body.a.b, res.body.a[0].b.
Note : requests marked as spending money really call the model. Use --free to run only the free ones.
"""
import argparse, json, re, sys, time, urllib.error, urllib.request
from pathlib import Path


def blocks(text):
    """Split a .bru file into {name: body} using brace matching (bodies hold JSON with braces)."""
    out, i = {}, 0
    for m in re.finditer(r"^([A-Za-z:_]+)\s*\{\s*$", text, re.M):
        if m.start() < i:
            continue
        depth, j = 1, m.end()
        while j < len(text) and depth:
            depth += {"{": 1, "}": -1}.get(text[j], 0)
            j += 1
        out[m.group(1)] = text[m.end():j - 1].strip("\n")
        i = j
    return out


def kv(body):
    return {k.strip(): v.strip() for k, v in (l.split(":", 1) for l in body.splitlines() if ":" in l)}


def pairs(body):
    """Like kv, but keeps every line: an assert block may test one field twice (gte and lt)."""
    return [(k.strip(), v.strip()) for k, v in (l.split(":", 1) for l in body.splitlines() if ":" in l)]


def parse_value(s):
    s = s.strip()
    if s in ("true", "false"):
        return s == "true"
    if re.fullmatch(r"-?\d+(\.\d+)?", s):
        return float(s) if "." in s else int(s)
    return s.strip("'\"")


def lookup(path, res):
    """res.status / res.body.a[0].b -> value, or UNDEF."""
    cur = res
    for part in re.findall(r"[^.\[\]]+|\[\d+\]", path[4:]):
        if part.startswith("["):
            idx = int(part[1:-1])
            cur = cur[idx] if isinstance(cur, list) and idx < len(cur) else UNDEF
        else:
            cur = cur.get(part, UNDEF) if isinstance(cur, dict) else UNDEF
        if cur is UNDEF:
            break
    return cur


UNDEF = object()


def check(op_expr, actual):
    op, _, arg = op_expr.strip().partition(" ")
    want = parse_value(arg) if arg else None
    num = isinstance(actual, (int, float)) and not isinstance(actual, bool)
    table = {
        "eq": lambda: actual == want or (num and isinstance(want, (int, float)) and float(actual) == float(want)),
        "neq": lambda: actual != want,
        "gt": lambda: num and actual > want,
        "gte": lambda: num and actual >= want,
        "lt": lambda: num and actual < want,
        "lte": lambda: num and actual <= want,
        "isString": lambda: isinstance(actual, str),
        "isNumber": lambda: num,
        "isBoolean": lambda: isinstance(actual, bool),
        "isArray": lambda: isinstance(actual, list),
        "isJson": lambda: isinstance(actual, (dict, list)),
        "isDefined": lambda: actual is not UNDEF,
        "isUndefined": lambda: actual is UNDEF,
        "contains": lambda: isinstance(actual, str) and str(want) in actual,
    }
    if op not in table:
        raise SystemExit(f"unsupported operator in .bru: {op!r}")
    return bool(table[op]())


def run(path, host, port):
    text = path.read_text()
    b = blocks(text)
    meta = kv(b.get("meta", ""))
    method = next((m for m in ("post", "delete", "put", "patch") if m in b), "get")
    req = kv(b[method])
    url = req["url"].replace("{{host}}", host)
    url = re.sub(r":\d+/", f":{port}/", url, count=1) if port else url
    body = None
    if "body:json" in b:
        body = b["body:json"].encode()
    headers = kv(b.get("headers", ""))
    if body:
        headers.setdefault("Content-Type", "application/json")
    r = urllib.request.Request(url, data=body, method=method.upper(), headers=headers)
    t0 = time.time()
    try:
        resp = urllib.request.urlopen(r, timeout=120)
        status, raw = resp.status, resp.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        status, raw = e.code, e.read().decode("utf-8", "replace")
    ms = int((time.time() - t0) * 1000)
    try:
        parsed = json.loads(raw)
    except ValueError:
        parsed = raw
    res = {"status": status, "responseTime": ms, "body": parsed}
    results = []
    for k, v in pairs(b.get("assert", "")):
        actual = lookup(k, res)
        results.append((k, v, check(v, actual), "undefined" if actual is UNDEF else repr(actual)[:60]))
    return meta.get("name", path.stem), status, ms, results, ("docs" in b and "free" in b["docs"].lower()), text


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("folder")
    ap.add_argument("--port", type=int, default=0, help="override the port in the .bru urls")
    ap.add_argument("--host", default="http://localhost")
    ap.add_argument("--only", default="", help="only files whose name contains this text")
    a = ap.parse_args()
    files = sorted(p for p in Path(a.folder).glob("*.bru") if p.name != "folder.bru" and a.only in p.name)
    if not files:
        sys.exit("no .bru files found")
    total = failed = 0
    for f in files:
        name, status, ms, results, _, _ = run(f, a.host, a.port)
        bad = [r for r in results if not r[2]]
        total += len(results)
        failed += len(bad)
        print(f"{'FAIL' if bad else 'ok  '} {f.name:<18} HTTP {status} {ms:>6} ms  {len(results) - len(bad)}/{len(results)} assertions  {name}")
        for k, v, _, actual in bad:
            print(f"       expected {k}: {v}   actual: {actual}")
    print(f"\n{total - failed}/{total} assertions passed in {len(files)} requests")
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
