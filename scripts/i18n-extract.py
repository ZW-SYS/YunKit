#!/usr/bin/env python3
"""Collect every Chinese string literal in the Kotlin sources into i18n/keys.tsv (runtime form, ⟦n⟧ for ${...}/$x)."""
import re, os, json
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "app/src/main/java")

def split_template(lit):
    # replace ${...} (balanced braces) and $ident with ⟦n⟧
    out, i, n = [], 0, 0
    while i < len(lit):
        c = lit[i]
        if c == '\\' and i + 1 < len(lit):
            out.append(lit[i:i+2]); i += 2; continue
        if c == '$' and i + 1 < len(lit) and lit[i+1] == '{':
            d, j = 1, i + 2
            while j < len(lit) and d:
                if lit[j] == '{': d += 1
                elif lit[j] == '}': d -= 1
                j += 1
            out.append('⟦%d⟧' % n); n += 1; i = j; continue
        if c == '$' and i + 1 < len(lit) and (lit[i+1].isalpha() or lit[i+1] == '_'):
            j = i + 1
            while j < len(lit) and (lit[j].isalnum() or lit[j] == '_'): j += 1
            out.append('⟦%d⟧' % n); n += 1; i = j; continue
        out.append(c); i += 1
    return ''.join(out)

def unescape(s):
    r, i = [], 0
    while i < len(s):
        c = s[i]
        if c == '\\' and i + 1 < len(s):
            e = s[i+1]
            if e == 'n': r.append('\n'); i += 2
            elif e == 't': r.append('\t'); i += 2
            elif e == 'r': r.append('\r'); i += 2
            elif e == 'u': r.append(chr(int(s[i+2:i+6], 16))); i += 6
            else: r.append(e); i += 2
        else: r.append(c); i += 1
    return ''.join(r)

keys = {}
lit_re = re.compile(r'"((?:[^"\\\n]|\\.)*)"')
for root, _, fs in os.walk(SRC):
    for f in sorted(fs):
        if not f.endswith('.kt'): continue
        for line in open(os.path.join(root, f), encoding='utf-8'):
            if line.lstrip().startswith('//') or line.lstrip().startswith('*'): continue
            for m in lit_re.finditer(line):
                t = m.group(1)
                if not re.search(r'[\u4e00-\u9fff]', t): continue
                k = unescape(split_template(t))
                keys.setdefault(k, f)
def esc(s): return s.replace('\\', '\\\\').replace('\n', '\\n').replace('\t', '\\t').replace('\r', '')
with open(os.path.join(ROOT, "i18n/keys.tsv"), "w", encoding="utf-8") as o:
    for k, f in keys.items(): o.write(esc(k) + "\t" + f + "\n")
print(len(keys))
