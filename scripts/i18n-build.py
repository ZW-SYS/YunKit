#!/usr/bin/env python3
"""Builds app/src/main/assets/i18n/{en,zh-TW}.tsv from i18n/keys.tsv + i18n/en_NN (one translation per key line, '=' = keep)."""
import os, re, glob, sys
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
keys = [l.rstrip('\n').split('\t')[0] for l in open(os.path.join(ROOT, 'i18n/keys.tsv'), encoding='utf-8')]
en = []
for f in sorted(glob.glob(os.path.join(ROOT, 'i18n/en_[0-9][0-9]'))):
    en += [l.rstrip('\n') for l in open(f, encoding='utf-8')]
# extra hand-kept translations for keys added later: i18n/en_extra.tsv  (key\ttranslation)
extra = {}
p = os.path.join(ROOT, 'i18n/en_extra.tsv')
if os.path.exists(p):
    for l in open(p, encoding='utf-8'):
        if '\t' in l: k, v = l.rstrip('\n').split('\t', 1); extra[k] = v
out_en, bad, missing = [], [], []
base = [l.rstrip('\n') for l in open(os.path.join(ROOT, 'i18n/base-keys.txt'), encoding='utf-8')]
chunked = dict(zip(base, en))
for k in keys:
    v = extra.get(k, chunked.get(k))
    if v is None: missing.append(k); continue
    if v == '=': continue
    if sorted(re.findall(r'⟦\d⟧', k)) != sorted(re.findall(r'⟦\d⟧', v)): bad.append((k, v)); continue
    out_en.append(k + '\t' + v)
import opencc
cc = opencc.OpenCC('s2twp')
out_tw = []
for k in keys:
    t = cc.convert(k)
    if t != k: out_tw.append(k + '\t' + t.replace('許可權', '權限'))
d = os.path.join(ROOT, 'app/src/main/assets/i18n'); os.makedirs(d, exist_ok=True)
open(os.path.join(d, 'en.tsv'), 'w', encoding='utf-8').write('\n'.join(out_en) + '\n')
open(os.path.join(d, 'zh-TW.tsv'), 'w', encoding='utf-8').write('\n'.join(out_tw) + '\n')
print('en', len(out_en), 'tw', len(out_tw), 'missing', len(missing), 'bad', len(bad))
for k, v in bad: print('BAD', k, '=>', v)
for k in missing[:50]: print('MISSING', k)
