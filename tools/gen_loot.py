# 生成战利品表（决策 #69）：自带的曲谱和乐器进生存模式。
# 用法：python tools/gen_loot.py <工程根目录>      重复运行无害。
#
# 生成两套文件（格式不同，内容相同）：
#   1.20.1  versions/forge-1.20.1/src/main/resources/data/fifteen_key_ensemble/loot_tables/
#   1.21.1  versions/neoforge-1.21.1/src/main/resources/data/fifteen_key_ensemble/loot_table/
# 每套里有：
#   scores/<组>.json      一组曲谱里随机一首（common = 普通箱子里的；其余是只在特别的地方出的）
#   scores/any.json       全部自带曲谱里随机一首（测试用：/loot give @s loot fifteen_key_ensemble:scores/any）
#   instruments.json      Music Maker 各版本都有的 21 件乐器里随机一件
#   inject/<原版表的路径>.json   挂到那张原版表上的内容：概率和条件都在这里，数据包可以覆盖
# 代码（两份 loot/LootInjection.java）只做一件事：原版表加载时给它加一个“引用 inject/<路径>”的池子。
# 本脚本同时把要挂的原版表的清单写进那两个 Java 文件里 <targets> 和 </targets> 之间。
#
# 改“哪首曲子在哪儿出”：改下面的 SPECIAL；改概率：改 CHESTS / ENTITIES / OTHER。改完再跑一遍。
import io, json, os, re, shutil, sys

ROOT = sys.argv[1]
NS = 'fifteen_key_ensemble'
SCORE_ITEM = NS + ':score'
MM = 'xercamusic'
CLASSIC = ['guitar', 'lyre', 'banjo', 'drum', 'cymbal', 'drum_kit', 'xylophone', 'tubular_bell', 'sansula', 'violin', 'cello',
           'flute', 'saxophone', 'piano', 'oboe', 'redstone_guitar', 'french_horn', 'bass_guitar', 'trumpet', 'redstone_piano', 'organ']
assert len(set(CLASSIC)) == 21

# 只在特别的地方出的曲子：组名 → 预置曲的文件名（不带 .json）。没列在这里的都进 common。
SPECIAL = {
    'zombie': ['symphony_5'],            # “命运在敲门”，僵尸会敲门
    'phantom': ['nessun_dorma'],         # 今夜无人入睡：不睡觉它才来
    'pillager': ['william_tell'],        # 弩，射苹果的故事
    'witch': ['der_hoelle_rache'],       # 夜后
    'cat': ['morgenstimmung'],           # 晨景：猫早上送的礼物
    'piglin': ['galop_infernal'],        # 康康舞曲出自《地狱中的奥菲欧》
    'rain': ['raindrop_prelude'],        # 雨滴：下雨时钓到宝藏
    'snow': ['jingle_bells', 'silent_night', 'joy_to_the_world', 'we_wish_you_a_merry_christmas', 'nutcracker_march'],
    'desert': ['turkish_march'],
    'sea': ['santa_lucia', 'le_cygne', 'swan_lake', 'little_swans'],
    'mine': ['oh_susanna', 'red_river_valley', 'turkey_in_the_straw'],
    'outpost': ['radetzky_marsch', 'colonel_bogey', 'american_patrol'],
    'church': ['wedding_march', 'bridal_chorus'],
}
C, I = 'scores/common', 'instruments'
HOUSE = [(C, 0.10), (I, 0.05)]
# 原版箱子 → [(我们的表, 概率), …]
CHESTS = {
    'chests/stronghold_library': [(C, 0.40)],
    'chests/woodland_mansion': [(C, 0.30), (I, 0.15)],
    'chests/ancient_city': [(C, 0.25)],
    'chests/simple_dungeon': [(C, 0.20)],
    'chests/jungle_temple': [(C, 0.20)],
    'chests/buried_treasure': [(C, 0.25), ('scores/sea', 0.30)],
    'chests/end_city_treasure': [(C, 0.15)],
    'chests/abandoned_mineshaft': [(C, 0.12), ('scores/mine', 0.20)],
    'chests/desert_pyramid': [(C, 0.15), ('scores/desert', 0.20)],
    'chests/shipwreck_supply': [(C, 0.10), ('scores/sea', 0.15), (I, 0.08)],
    'chests/shipwreck_treasure': [(C, 0.10), ('scores/sea', 0.20)],
    'chests/shipwreck_map': [(C, 0.10), ('scores/sea', 0.15)],
    'chests/underwater_ruin_big': [(C, 0.12), ('scores/sea', 0.20)],
    'chests/underwater_ruin_small': [(C, 0.08), ('scores/sea', 0.12)],
    'chests/igloo_chest': [(C, 0.25), ('scores/snow', 0.40)],
    'chests/pillager_outpost': [(C, 0.15), ('scores/outpost', 0.35), (I, 0.08)],
    'chests/nether_bridge': [(C, 0.15)],
    'chests/bastion_other': [(C, 0.10)],
    'chests/ruined_portal': [(C, 0.08)],
    'chests/stronghold_corridor': [(C, 0.10)],
    'chests/stronghold_crossing': [(C, 0.10)],
    'chests/village/village_plains_house': HOUSE,
    'chests/village/village_savanna_house': HOUSE,
    'chests/village/village_taiga_house': HOUSE,
    'chests/village/village_desert_house': [(C, 0.10), ('scores/desert', 0.20), (I, 0.05)],
    'chests/village/village_snowy_house': [(C, 0.10), ('scores/snow', 0.25), (I, 0.05)],
    'chests/village/village_temple': [(C, 0.10), ('scores/church', 0.30)],
}
# 怪物 → (我们的表, 概率)：要玩家击杀；每级抢夺 +0.01
ENTITIES = {
    'entities/zombie': ('scores/zombie', 0.02),
    'entities/phantom': ('scores/phantom', 0.05),
    'entities/pillager': ('scores/pillager', 0.04),
    'entities/witch': ('scores/witch', 0.05),
}
# 其它：原版表 → (表的类型, [(我们的表, 概率, 要不要下雨), …])
OTHER = {
    'gameplay/cat_morning_gift': ('minecraft:gift', [('scores/cat', 0.15, False)]),
    'gameplay/piglin_bartering': ('minecraft:barter', [('scores/piglin', 0.025, False)]),
    # 钓到宝藏时（幸运、海之眷顾都让宝藏更常见）
    'gameplay/fishing/treasure': ('minecraft:fishing', [(C, 0.20, False), ('scores/rain', 0.50, True)]),
}
TARGETS = sorted(list(CHESTS) + list(ENTITIES) + list(OTHER))
assert len(set(TARGETS)) == len(TARGETS)

presets = sorted(f[:-5] for f in os.listdir(os.path.join(ROOT, 'common/src/main/resources/data', NS, 'preset_scores')) if f.endswith('.json'))
special = [p for g in SPECIAL.values() for p in g]
assert len(set(special)) == len(special), 'a tune is in two groups'
assert not set(special) - set(presets), sorted(set(special) - set(presets))
GROUPS = dict(SPECIAL)
GROUPS['common'] = [p for p in presets if p not in special]
GROUPS['any'] = presets
used = {t for spec in CHESTS.values() for t, _ in spec} | {t for t, _ in ENTITIES.values()} | {t for _, spec in OTHER.values() for t, _, _ in spec}
assert used == {'scores/' + g for g in SPECIAL} | {C, I}, sorted(used ^ ({'scores/' + g for g in SPECIAL} | {C, I}))


def chance(c):
    return {'condition': 'minecraft:random_chance', 'chance': c}


def looting(c, modern):
    if modern:
        return {'condition': 'minecraft:random_chance_with_enchanted_bonus', 'enchantment': 'minecraft:looting', 'unenchanted_chance': c,
                'enchanted_chance': {'type': 'minecraft:linear', 'base': round(c + 0.01, 4), 'per_level_above_first': 0.01}}
    return {'condition': 'minecraft:random_chance_with_looting', 'chance': c, 'looting_multiplier': 0.01}


def ref(name, modern):
    return {'type': 'minecraft:loot_table', ('value' if modern else 'name'): NS + ':' + name}


def pool(entries, conditions=None):
    p = {'rolls': 1, 'bonus_rolls': 0}
    if conditions:
        p['conditions'] = conditions
    p['entries'] = entries
    return p


def score(preset, modern):
    return {'type': 'minecraft:item', 'name': SCORE_ITEM, 'functions': [
        {'function': 'minecraft:set_custom_data' if modern else 'minecraft:set_nbt', 'tag': '{preset:"%s:%s"}' % (NS, preset)}]}


def tables(modern):
    out = {}
    for g, tunes in GROUPS.items():
        out['scores/' + g] = {'pools': [pool([score(t, modern) for t in tunes])]}
    out[I] = {'pools': [pool([{'type': 'minecraft:item', 'name': '%s:%s' % (MM, i)} for i in CLASSIC])]}
    for path, spec in CHESTS.items():
        out['inject/' + path] = {'type': 'minecraft:chest', 'pools': [pool([ref(t, modern)], [chance(c)]) for t, c in spec]}
    for path, (t, c) in ENTITIES.items():
        out['inject/' + path] = {'type': 'minecraft:entity', 'pools': [
            pool([ref(t, modern)], [{'condition': 'minecraft:killed_by_player'}, looting(c, modern)])]}
    for path, (kind, spec) in OTHER.items():
        out['inject/' + path] = {'type': kind, 'pools': [
            pool([ref(t, modern)], ([{'condition': 'minecraft:weather_check', 'raining': True}] if rain else []) + [chance(c)])
            for t, c, rain in spec]}
    return out


total = 0
for ver, folder, modern in (('forge-1.20.1', 'loot_tables', False), ('neoforge-1.21.1', 'loot_table', True)):
    base = os.path.join(ROOT, 'versions', ver, 'src/main/resources/data', NS, folder)
    for sub in ('scores', 'inject'):  # 只清我们自己生成的这两个子目录；blocks/ 等别的不动
        shutil.rmtree(os.path.join(base, sub), ignore_errors=True)
    t = tables(modern)
    for name, table in t.items():
        p = os.path.join(base, name + '.json')
        os.makedirs(os.path.dirname(p), exist_ok=True)
        io.open(p, 'w', encoding='utf-8', newline='\n').write(json.dumps(table, ensure_ascii=False, indent=2) + '\n')
    total += len(t)
    # 自查：引用的表都在；inject 的清单和 TARGETS 一致
    for name, table in t.items():
        for pl in table['pools']:
            for e in pl['entries']:
                if e['type'] == 'minecraft:loot_table':
                    r = e.get('value') or e.get('name')
                    assert r.startswith(NS + ':') and r[len(NS) + 1:] in t, (name, r)
    assert sorted(n[len('inject/'):] for n in t if n.startswith('inject/')) == TARGETS

    java = os.path.join(ROOT, 'versions', ver, 'src/main/java/io/github/ch3225/fifteenkey/loot/LootInjection.java')
    src = io.open(java, encoding='utf-8', newline='').read()
    nl = '\r\n' if '\r\n' in src else '\n'
    block = ('// <targets>' + nl + '    private static final Set<String> TARGETS = Set.of(' + nl
             + (',' + nl).join('            "%s"' % x for x in TARGETS) + ');' + nl + '    // </targets>')
    new, n = re.subn(r'// <targets>.*?// </targets>', lambda m: block, src, flags=re.S)
    assert n == 1, java
    if new != src:
        io.open(java, 'w', encoding='utf-8', newline='').write(new)
print('tables written', total, '| targets', len(TARGETS), '| tunes', len(presets), '= common', len(GROUPS['common']), '+ special', len(special))
