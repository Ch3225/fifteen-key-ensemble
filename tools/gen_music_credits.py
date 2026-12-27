#!/usr/bin/env python3
"""由预置曲 JSON 的 work / reference（和可选的 _sources：来源明细）字段生成随 jar 附带的曲目来源说明。用法：python tools/gen_music_credits.py"""
import json, os
R = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
D = os.path.join(R, 'common/src/main/resources/data/fifteen_key_ensemble/preset_scores')
OUT = os.path.join(R, 'common/src/main/resources/assets/fifteen_key_ensemble/licenses/MUSIC-CREDITS.txt')
L = ['Preset scores: sources and licences', '',
     'All melodies are in the public domain. Accompaniments and instrumentation were arranged for this mod',
     'and are released under the same licence as the mod (GPL-3.0). "Notes" names the score the notes were',
     'taken from or compared with, and its licence. "Sources", where present, lists in detail what a tune',
     'was checked against.',
     '', 'CC BY 4.0:    https://creativecommons.org/licenses/by/4.0/',
     'CC BY-SA 4.0: https://creativecommons.org/licenses/by-sa/4.0/',
     'Mutopia Project: https://www.mutopiaproject.org/ (piece number N: /cgibin/piece-info.cgi?id=N)', '']
for f in sorted(os.listdir(D)):
    v = json.load(open(os.path.join(D, f), encoding='utf-8'))
    L += [f"{f[:-5]} ({v['title']})", f"  Work:  {v['work']}", f"  Notes: {v['reference']}"]
    if v.get('_sources'):
        L += [f"  Sources: {v['_sources']}"]
    L += ['']
open(OUT, 'w', encoding='utf-8', newline='\n').write('\n'.join(L))
print(OUT)
