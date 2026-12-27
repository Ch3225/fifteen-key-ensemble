# 从一张表生成两套成就文件（1.20.1：advancements/，图标写 item；1.21.1：advancement/，图标写 id + count），并把标题、说明加进三种语言。
# 用法：python tools/gen_adv.py <工程根目录>     重复运行无害。成就的条件都是 minecraft:impossible，由服务端代码发放（advance/Achievements）。
# 加成就：在下面的表 T 里加一行，在两套 Achievements.java（或 FollowRewards）里加名字和发放的地方，再跑一遍本脚本。
import io, json, os, sys
ROOT = sys.argv[1]
NS = 'fifteen_key_ensemble'
CLASSIC = ['guitar', 'lyre', 'banjo', 'drum', 'cymbal', 'drum_kit', 'xylophone', 'tubular_bell', 'sansula', 'violin', 'cello',
           'flute', 'saxophone', 'piano', 'oboe', 'redstone_guitar', 'french_horn', 'bass_guitar', 'trumpet', 'redstone_piano', 'organ']
# 名字, 上一级, 图标, 边框, 隐藏, (中文标题, 说明), (英文), (日文)
T = [
 ('root', None, NS + ':score', 'task', False,
  ('十五键合奏', '演奏、谱曲、合奏'),
  ('Fifteen-Key Ensemble', 'Play, compose, play together'),
  ('十五鍵アンサンブル', '演奏・作曲・合奏')),
 ('first_instrument', 'root', 'xercamusic:guitar', 'task', False,
  ('音乐入门', '拿到第一件乐器'),
  ('First Steps in Music', 'Get your first instrument'),
  ('音楽入門', 'はじめての楽器を手に入れる')),
 ('all_instruments', 'first_instrument', 'xercamusic:violin', 'goal', False,
  ('乐器收藏家', 'Music Maker 的 21 种经典乐器，每一种都拿到过'),
  ('Instrument Collector', "Have held every one of Music Maker's 21 classic instruments"),
  ('楽器コレクター', 'Music Maker の定番の楽器 21 種をすべて手にする')),
 ('voice_of_god', 'all_instruments', 'xercamusic:god', 'goal', True,
  ('神之声', '得到那件只在沙漠神殿里才找得到的乐器'),
  ('Voice of God', 'Find the instrument that only turns up in desert pyramids'),
  ('神の声', '砂漠のピラミッドでしか見つからない楽器を手に入れる')),
 ('follow_complete', 'first_instrument', 'minecraft:music_disc_13', 'task', False,
  ('音游爱好者', '跟着谱子把一首曲子弹到曲终'),
  ('Rhythm Gamer', 'Play along with a score to the end of the piece'),
  ('音ゲー好き', '楽譜に合わせて一曲を最後まで弾く')),
 ('all_hit', 'follow_complete', 'minecraft:rabbit_foot', 'goal', False,
  ('一音不差', '实时跟弹一首曲子，一个音都没漏。奖励：幸运 III'),
  ('Not a Note Missed', 'Play along with a piece in real time without missing a single note. Reward: Luck III'),
  ('一音も外さず', 'リアルタイムで一曲を弾ききり、一音も外さない。ごほうび：幸運 III')),
 ('long_all_hit', 'all_hit', 'minecraft:nether_star', 'challenge', False,
  ('千锤百炼', '一首三分钟以上的曲子，一个音都没漏'),
  ('The Long Haul', 'Do it on a piece three minutes or longer'),
  ('百戦錬磨', '3 分以上の曲で一音も外さない')),
 ('music_box_play', 'first_instrument', NS + ':music_box', 'task', False,
  ('开演', '用合奏音乐盒放一首曲子'),
  ('Curtain Up', 'Play a piece on an Ensemble Music Box'),
  ('開演', '合奏オルゴールで曲を流す')),
 ('ensemble', 'music_box_play', NS + ':metronome', 'goal', False,
  ('合奏', '用合奏节拍器和另一位玩家同时开始'),
  ('Ensemble', "Start together with another player on the Ensemble Metronome's count"),
  ('合奏', '合奏メトロノームの合図でほかのプレイヤーと同時に始める')),
 ('quartet', 'ensemble', 'minecraft:bell', 'challenge', False,
  ('四重奏', '由合奏节拍器让四个参加者（人或音乐盒）一起开始'),
  ('Quartet', 'Start four participants at once: players or music boxes'),
  ('カルテット', 'プレイヤーとオルゴール、合わせて 4 つを同時に始める')),
 ('classic_score', 'root', 'minecraft:chest', 'task', False,
  ('寻谱', '得到一张自带的名曲乐谱。箱子里、怪物身上、鱼钩上、猫和猪灵那里都可能有'),
  ('Sheet Hunter', 'Get one of the classic scores that come with the mod. Chests, monsters, fishing, cats and piglins may all have one'),
  ('楽譜さがし', '同梱の名曲の楽譜をひとつ手に入れる。チェスト、モンスター、釣り、ネコやピグリンから出ることがある')),
 ('first_note', 'root', 'minecraft:writable_book', 'task', False,
  ('编曲入门', '在总谱里写下第一个音'),
  ('Arranging 101', 'Write your first note into a Score'),
  ('編曲入門', '総譜に最初の音符を書く')),
 ('three_parts', 'first_note', NS + ':score', 'task', False,
  ('配器', '存下一份有三个以上声部的总谱'),
  ('Orchestration', 'Save a Score with three or more parts'),
  ('オーケストレーション', '3 パート以上の総譜を保存する')),
 ('signed', 'three_parts', 'minecraft:written_book', 'goal', False,
  ('作曲家', '给一首曲子署名'),
  ('Composer', 'Sign a piece'),
  ('作曲家', '曲に署名する')),
 ('ten_signed', 'signed', 'minecraft:bookshelf', 'challenge', False,
  ('著作等身', '曲库里署名的曲子满十首'),
  ('Prolific', 'Have ten signed pieces in your library'),
  ('多作', '曲庫に署名した曲が 10 曲そろう')),
 # 彩蛋：在对的场合弹完对的曲子（隐藏）
 ('egg_underworld', 'follow_complete', 'minecraft:netherrack', 'goal', True,
  ('地狱中的奥菲欧', '在下界弹完《Galop infernal》'),
  ('Orpheus in the Underworld', 'Play the Galop infernal through - in the Nether'),
  ('地獄のオルフェ', 'ネザーで「Galop infernal」を弾ききる')),
 ('egg_fate', 'follow_complete', 'minecraft:lightning_rod', 'goal', True,
  ('命运在敲门', '雷雨天弹完《命运》第一乐章'),
  ('Fate Knocks at the Door', 'Play the first movement of the Fifth Symphony through during a thunderstorm'),
  ('運命はかく扉を叩く', '雷雨のなか「運命」第 1 楽章を弾ききる')),
 ('egg_raindrop', 'follow_complete', 'minecraft:water_bucket', 'goal', True,
  ('雨滴', '下雨时弹完《雨滴》前奏曲'),
  ('Raindrops', 'Play the "Raindrop" Prelude through while it rains'),
  ('雨だれ', '雨の日に「雨だれ」の前奏曲を弾ききる')),
 ('egg_serenade', 'follow_complete', 'minecraft:clock', 'goal', True,
  ('小夜曲', '夜里弹完《弦乐小夜曲》'),
  ('A Little Night Music', 'Play Eine kleine Nachtmusik through at night'),
  ('小さな夜の音楽', '夜に「アイネ・クライネ・ナハトムジーク」を弾ききる')),
 ('egg_moonlight', 'follow_complete', 'minecraft:spyglass', 'goal', True,
  ('月光', '夜里在露天弹完《月光》'),
  ('Moonlight', 'Play the Moonlight Sonata through at night, under the open sky'),
  ('月光', '夜、空の下で「月光」を弾ききる')),
 ('egg_morning', 'follow_complete', 'minecraft:sunflower', 'goal', True,
  ('晨景', '日出前后弹完《晨景》'),
  ('Morning Mood', 'Play Morning Mood through around sunrise'),
  ('朝', '日の出のころに「朝」を弾ききる')),
 ('egg_birthday', 'follow_complete', 'minecraft:cake', 'goal', True,
  ('生日快乐', '在蛋糕旁边弹完《生日快乐》'),
  ('Happy Birthday', 'Play Happy Birthday through next to a cake'),
  ('ハッピーバースデー', 'ケーキのそばで「ハッピーバースデー」を弾ききる')),
 ('egg_sakura', 'follow_complete', 'minecraft:cherry_sapling', 'goal', True,
  ('花见', '在樱花林里弹完《さくらさくら》'),
  ('Hanami', 'Play Sakura Sakura through in a cherry grove'),
  ('お花見', '桜の林で「さくらさくら」を弾ききる')),
]
names = [t[0] for t in T]
assert len(set(names)) == len(names)
for t in T:
    assert t[1] is None or t[1] in names[:names.index(t[0])], t[0]   # 上一级排在前面

def advancement(t, modern):
    name, parent, icon, frame, hidden, *_ = t
    d = {}
    if parent:
        d['parent'] = '%s:main/%s' % (NS, parent)
    disp = {'icon': {'id': icon, 'count': 1} if modern else {'item': icon},
            'title': {'translate': 'advancements.%s.%s.title' % (NS, name)},
            'description': {'translate': 'advancements.%s.%s.description' % (NS, name)},
            'frame': frame}
    if parent is None:
        disp['background'] = 'minecraft:textures/block/dark_oak_planks.png'
        disp['show_toast'] = False
        disp['announce_to_chat'] = False
    else:
        disp['show_toast'] = True
        disp['announce_to_chat'] = True
    disp['hidden'] = hidden
    d['display'] = disp
    crit = CLASSIC if name == 'all_instruments' else ['done']
    d['criteria'] = {c: {'trigger': 'minecraft:impossible'} for c in crit}
    return d

n = 0
for ver, folder, modern in (('forge-1.20.1', 'advancements', False), ('neoforge-1.21.1', 'advancement', True)):
    out = os.path.join(ROOT, 'versions', ver, 'src/main/resources/data', NS, folder, 'main')
    os.makedirs(out, exist_ok=True)
    for t in T:
        text = json.dumps(advancement(t, modern), ensure_ascii=False, indent=2) + '\n'
        io.open(os.path.join(out, t[0] + '.json'), 'w', encoding='utf-8', newline='\n').write(text)
        n += 1
    extra = sorted(set(os.listdir(out)) - {x + '.json' for x in names})
    assert not extra, extra
print('advancement files', n)

lang = os.path.join(ROOT, 'common/src/main/resources/assets', NS, 'lang')
for fi, col in (('zh_cn', 5), ('en_us', 6), ('ja_jp', 7)):
    p = os.path.join(lang, fi + '.json')
    raw = io.open(p, encoding='utf-8', newline='').read()
    have = json.loads(raw)
    nl = '\r\n' if '\r\n' in raw else '\n'
    add = []
    for t in T:
        for kind, text in (('title', t[col][0]), ('description', t[col][1])):
            k = 'advancements.%s.%s.%s' % (NS, t[0], kind)
            if k not in have:
                add.append('  %s: %s' % (json.dumps(k), json.dumps(text, ensure_ascii=False)))
            else:
                assert have[k] == text, (fi, k, have[k], text)
    if add:
        body = raw.rstrip()
        assert body.endswith('}')
        body = body[:-1].rstrip()
        raw2 = body + ',' + nl + (',' + nl).join(add) + nl + '}' + nl
        assert json.loads(raw2) == {**have, **{json.loads(a.split(': ', 1)[0]): json.loads(a.split(': ', 1)[1]) for a in add}}
        io.open(p, 'w', encoding='utf-8', newline='').write(raw2)
    print(fi, 'keys added', len(add), 'total', len(json.loads(io.open(p, encoding='utf-8').read())))
if len(sys.argv) > 2:  # 可选：把成就名的清单写到这个文件（检查用）
    json.dump(names, open(sys.argv[2], 'w'))
