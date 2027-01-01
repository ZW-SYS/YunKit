#!/usr/bin/env python3
"""Regenerates plugins/index.json: the MT plugins YunKit's in-app repository lists.
Only links to the authors' own public downloads on GitHub (nothing is re-hosted).
Usage: GH_API=<cmd> python3 scripts/update-plugin-index.py   (reads sources from plugins/sources.json)"""
import json, os, re, subprocess, sys, urllib.request, zipfile, io, datetime

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = json.load(open(os.path.join(ROOT, "plugins/sources.json"), encoding="utf-8"))

def api(*args):
    out = subprocess.run(["apicall", "github", *args], capture_output=True, text=True).stdout
    try: return json.loads(out)
    except Exception: return None

def lenient(t):
    t = re.sub(r'(?m)^\s*//.*$', '', t)
    t = re.sub(r'([{,]\s*)([A-Za-z_]\w*)\s*:', r'\1"\2":', t)
    t = re.sub(r',(\s*[}\]])', r'\1', t)
    return json.loads(t)

def mtl(z, lang_pref=("zh-CN", "zh", "")):
    maps = {}
    for n in z.namelist():
        m = re.match(r'(?:assets/)?(?:strings|String)(?:-([\w-]+))?\.mtl$', n)
        if not m: continue
        d = {}
        for line in z.read(n).decode("utf-8", "replace").splitlines():
            if ':' in line and not line.lstrip().startswith('#'):
                k, v = line.split(':', 1); d[k.strip()] = v.strip()
        maps[m.group(1) or ""] = d
    def get(k):
        for l in lang_pref:
            if k in maps.get(l, {}): return maps[l][k]
        for d in maps.values():
            if k in d: return d[k]
        return None
    return get

def meta(url):
    data = urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "YunKit"}), timeout=60).read()
    z = zipfile.ZipFile(io.BytesIO(data))
    m = lenient(z.read("manifest.json").decode("utf-8-sig"))
    get = mtl(z)
    res = lambda v: (get(v[1:-1]) or v) if isinstance(v, str) and v.startswith("{") and v.endswith("}") else v
    return {"id": m.get("pluginID"), "name": res(m.get("name", "")), "description": re.sub(r"\n{3,}", "\n\n", res(m.get("description", "")).replace("\\r", "").replace("\\n", "\n").replace("\\t", "  ")).strip(),
            "versionName": m.get("versionName", ""), "versionCode": m.get("versionCode", 0), "sdk": m.get("pluginSdkVersion", 2), "size": len(data)}

items = []
for s in SRC["sources"]:
    owner, repo = s["repo"].split("/")
    urls = []
    rels = api("releases_list", f"owner={owner}", f"repo={repo}", "per_page=30") or []
    seen = set()
    for r in rels if isinstance(rels, list) else []:
        for a in r.get("assets", []):
            if not a["name"].endswith(".mtp"): continue
            key = re.sub(r'[_-]?v?\d.*$', '', a["name"].rsplit('.', 1)[0]) or a["name"]
            if key in seen: continue
            seen.add(key); urls.append(a["browser_download_url"])
    if not urls:
        tree = api("git_tree_get", f"owner={owner}", f"repo={repo}", "tree_sha=HEAD", "recursive=1") or {}
        br = (api("repo_get", f"owner={owner}", f"repo={repo}") or {}).get("default_branch", "main")
        for t in tree.get("tree", []):
            if t["path"].endswith(".mtp"):
                urls.append(f"https://raw.githubusercontent.com/{owner}/{repo}/{br}/" + urllib.parse.quote(t["path"]))
    for u in urls:
        try:
            m = meta(u)
        except Exception as e:
            print("skip", u, e, file=sys.stderr); continue
        if any(i["id"] == m["id"] for i in items): continue
        m.update({"author": owner, "repo": s["repo"], "url": u, "home": f"https://github.com/{s['repo']}"})
        items.append(m); print("ok", m["name"], m["versionName"], u, file=sys.stderr)

json.dump({"updated": datetime.date.today().isoformat(), "plugins": items}, open(os.path.join(ROOT, "plugins/index.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
print(len(items), "plugins")
