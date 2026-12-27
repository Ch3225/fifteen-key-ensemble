#!/usr/bin/env python3
"""生成各 Minecraft 版本的附属 mod 工程（versions/<loader>-<mc>/）。

每个工程 = 构建脚本 + 元数据 + 3~4 个与该版本接口相关的类；
公共核心在 common/ 里，所有工程共享。

用法: python3 gen_versions.py <工程根目录> [只生成的工程名...]
"""
import os
import sys

ROOT = sys.argv[1]
ONLY = set(sys.argv[2:])
PKG = 'io/github/ch3225/fifteenkey'

# ------------------------------------------------------------------ 版本表
# 完整功能的工程不在这里，手工维护：forge-1.20.1、fabric-1.20.1、neoforge-1.21.1、fabric-1.21.1。
# fam: 绘制/输入接口分组；rl: 资源路径写法；btn: 按钮写法；comp: 文字组件写法
VERSIONS = [
    # name, loader, mc, java, fam, rl, btn, comp, extra
    dict(name='forge-1.19.2', loader='forge', mc='1.19.2', java=17, fam='A', rl='new', btn='ctor', comp='new',
         forge='43.1.7', mc_range='[1.19.2,1.19.3)', loader_range='[43,)', pack=9),
    dict(name='forge-1.19.4', loader='forge', mc='1.19.4', java=17, fam='A', rl='new', btn='builder', comp='new',
         forge='45.1.0', mc_range='[1.19.4,1.20)', loader_range='[45,)', pack=13),
    dict(name='neoforge-26.1.2', loader='neoforge', mc='26.1.2', java=25, fam='F', rl='identifier', btn='builder',
         comp='new', neo='26.1.2.80', mc_range='[26.1.2,26.2)', neo_range='[26.1,)', gradle='9.6.1'),
    dict(name='fabric-1.18.2', loader='fabric', mc='1.18.2', java=17, fam='A', rl='new', btn='ctor', comp='old',
         loader_ver='0.14.9', fabric='0.58.0+1.18.2', dep='~1.18.2'),
    dict(name='fabric-1.19.2', loader='fabric', mc='1.19.2', java=17, fam='A', rl='new', btn='ctor', comp='new',
         loader_ver='0.14.9', fabric='0.61.0+1.19.2', dep='~1.19.2'),
    dict(name='fabric-1.19.4', loader='fabric', mc='1.19.4', java=17, fam='A', rl='new', btn='builder', comp='new',
         loader_ver='0.14.21', fabric='0.86.1+1.19.4', dep='~1.19.4'),
    dict(name='fabric-1.20.6', loader='fabric', mc='1.20.6', java=21, fam='B1', rl='new', btn='builder', comp='new',
         loader_ver='0.16.5', fabric='0.100.8+1.20.6', dep='~1.20.6'),
    dict(name='fabric-1.21.3', loader='fabric', mc='1.21.3', java=21, fam='C', rl='factory', btn='builder', comp='new',
         loader_ver='0.16.9', fabric='0.114.1+1.21.3', dep='~1.21.3'),
    dict(name='fabric-1.21.4', loader='fabric', mc='1.21.4', java=21, fam='C', rl='factory', btn='builder', comp='new',
         loader_ver='0.16.9', fabric='0.119.3+1.21.4', dep='~1.21.4'),
    dict(name='fabric-1.21.5', loader='fabric', mc='1.21.5', java=21, fam='C', rl='factory', btn='builder', comp='new',
         loader_ver='0.16.10', fabric='0.128.2+1.21.5', dep='~1.21.5'),
    dict(name='fabric-1.21.8', loader='fabric', mc='1.21.8', java=21, fam='D', rl='factory', btn='builder', comp='new',
         loader_ver='0.16.14', fabric='0.136.1+1.21.8', dep='>=1.21.6 <1.21.9'),
    dict(name='fabric-1.21.10', loader='fabric', mc='1.21.10', java=21, fam='E', rl='factory', btn='builder', comp='new',
         loader_ver='0.19.3', fabric='0.138.4+1.21.10', dep='>=1.21.9 <1.21.11'),
    dict(name='fabric-1.21.11', loader='fabric', mc='1.21.11', java=21, fam='E', rl='identifier', btn='builder',
         comp='new', loader_ver='0.19.3', fabric='0.141.5+1.21.11', dep='~1.21.11', loom='1.14.10', gradle='9.2.0'),
    dict(name='fabric-26.1.2', loader='fabric', mc='26.1.2', java=25, fam='F', rl='identifier', btn='builder',
         comp='new', loader_ver='0.19.3', fabric='0.155.2+26.1.2', dep='~26.1.2', loom='1.17.16', gradle='9.6.1'),
    dict(name='fabric-26.2', loader='fabric', mc='26.2', java=25, fam='F', rl='identifier', btn='builder',
         comp='new', loader_ver='0.19.3', fabric='0.155.2+26.2', dep='~26.2', loom='1.17.16', gradle='9.6.1',
         gui_screen=True),
]


def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w', encoding='utf-8', newline='\n') as f:
        f.write(text.lstrip('\n'))


# ------------------------------------------------------------------ 公共片段
def rl_type(v):
    return 'Identifier' if v['rl'] == 'identifier' else 'ResourceLocation'


def rl_new(v, ns, path):
    if v['rl'] == 'new':
        return f'new ResourceLocation({ns}, {path})'
    return f'{rl_type(v)}.fromNamespaceAndPath({ns}, {path})'


def literal(v, s):
    return f'new TextComponent({s})' if v['comp'] == 'old' else f'Component.literal({s})'


def translatable(v, s):
    return f'new TranslatableComponent({s})' if v['comp'] == 'old' else f'Component.translatable({s})'


def component_imports(v):
    if v['comp'] == 'old':
        return 'import net.minecraft.network.chat.TextComponent;\nimport net.minecraft.network.chat.TranslatableComponent;\n'
    return 'import net.minecraft.network.chat.Component;\n'


def set_screen(v, mc, screen):
    # 26.2 起换界面要走 Minecraft.gui；26.1.x 仍是 Minecraft.setScreen
    return f'{mc}.gui.setScreen({screen})' if v.get('gui_screen') else f'{mc}.setScreen({screen})'


def button_expr(v, x, y, on_press):
    label = translatable(v, '"fifteen_key_ensemble.toggle_fifteen_key"')
    if v['btn'] == 'ctor':
        return f'new Button({x}, {y}, 80, 20, {label}, {on_press})'
    return (f'Button.builder({label}, {on_press})\n'
            f'                .bounds({x}, {y}, 80, 20)\n'
            f'                .tooltip(Tooltip.create({translatable(v, chr(34) + "fifteen_key_ensemble.toggle_fifteen_key.tooltip" + chr(34))}))\n'
            f'                .build()')


def button_imports(v):
    s = 'import net.minecraft.client.gui.components.Button;\n'
    if v['btn'] == 'builder':
        s += 'import net.minecraft.client.gui.components.Tooltip;\n'
    return s


# ------------------------------------------------------------------ Canvas
def canvas_java(v):
    fam = v['fam']
    t = rl_type(v)
    rl_import = f'import net.minecraft.resources.{t};\n'
    idfun = f'''
    private static {t} id(String path) {{
        return IDS.computeIfAbsent(path, p -> {rl_new(v, 'KeyboardTheme.MOD_ID', 'p')});
    }}
'''
    color = '((Math.round(alpha * 255) & 0xFF) << 24) | 0xFFFFFF'
    if fam == 'A':
        gfx_import = ('import com.mojang.blaze3d.systems.RenderSystem;\nimport com.mojang.blaze3d.vertex.PoseStack;\n'
                      'import net.minecraft.client.gui.GuiComponent;\nimport net.minecraft.client.renderer.GameRenderer;\n')
        gtype = 'PoseStack'
        texture = '''        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, id(path));
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1f, 1f, 1f, alpha);
        // 纹理尺寸记为 1x1、取样区域 1x1：整张贴图拉伸到 w*h
        GuiComponent.blit(g, x, y, w, h, 0f, 0f, 1, 1, 1, 1);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        RenderSystem.disableBlend();'''
        fill = '        GuiComponent.fill(g, x1, y1, x2, y2, argb);'
        text = '        font.drawShadow(g, text, x, y, argb);'
    else:
        gtype = 'GuiGraphicsExtractor' if fam == 'F' else 'GuiGraphics'
        gfx_import = f'import net.minecraft.client.gui.{gtype};\n'
        if fam in ('B0', 'B1'):
            gfx_import += 'import com.mojang.blaze3d.systems.RenderSystem;\n'
            texture = '''        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1f, 1f, 1f, alpha);
        // 纹理尺寸记为 1x1、取样区域 1x1：整张贴图拉伸到 w*h
        g.blit(id(path), x, y, w, h, 0f, 0f, 1, 1, 1, 1);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        RenderSystem.disableBlend();'''
        elif fam == 'C':
            gfx_import += 'import net.minecraft.client.renderer.RenderType;\n'
            texture = f'        g.blit(RenderType::guiTextured, id(path), x, y, 0f, 0f, w, h, 1, 1, 1, 1, {color});'
        else:
            gfx_import += 'import net.minecraft.client.renderer.RenderPipelines;\n'
            texture = f'        g.blit(RenderPipelines.GUI_TEXTURED, id(path), x, y, 0f, 0f, w, h, 1, 1, 1, 1, {color});'
        fill = '        g.fill(x1, y1, x2, y2, argb);'
        text = '        g.text(font, text, x, y, argb, true);' if fam == 'F' else '        g.drawString(font, text, x, y, argb, true);'
    return f'''
package io.github.ch3225.fifteenkey;

{gfx_import}import io.github.ch3225.fifteenkey.core.UiCanvas;
import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.resources.language.I18n;
{rl_import}
import java.util.HashMap;
import java.util.Map;

final class Canvas implements UiCanvas {{
    private static final Map<String, {t}> IDS = new HashMap<>();
    private final {gtype} g;
    private final Font font;

    Canvas({gtype} g, Font font) {{
        this.g = g;
        this.font = font;
    }}
{idfun}
    @Override
    public void texture(String path, int x, int y, int w, int h, float alpha) {{
{texture}
    }}

    @Override
    public void fill(int x1, int y1, int x2, int y2, int argb) {{
{fill}
    }}

    @Override
    public void text(String text, int x, int y, int argb) {{
{text}
    }}

    @Override
    public int textWidth(String text) {{
        return font.width(text);
    }}

    @Override
    public String translate(String key) {{
        return I18n.get(key);
    }}
}}
'''


# ------------------------------------------------------------------ Screen
def screen_java(v):
    fam = v['fam']
    imports = component_imports(v)
    tip_comp = literal(v, 'tip')
    if fam == 'A':
        imports = 'import com.mojang.blaze3d.vertex.PoseStack;\n' + imports
        render = f'''
    @Override
    public void render(PoseStack g, int mouseX, int mouseY, float partialTick) {{
        Canvas canvas = new Canvas(g, font);
        keyboard.render(canvas, mouseX, mouseY);
        super.render(g, mouseX, mouseY, partialTick);
        String tip = keyboard.hoverTooltip(canvas, mouseX, mouseY);
        if (tip != null) {{
            renderTooltip(g, {tip_comp}, mouseX, mouseY);
        }}
    }}
'''
    else:
        gtype = 'GuiGraphicsExtractor' if fam == 'F' else 'GuiGraphics'
        imports = f'import net.minecraft.client.gui.{gtype};\n' + imports
        render_name = 'extractRenderState' if fam == 'F' else 'render'
        bg_name = 'extractBackground' if fam == 'F' else 'renderBackground'
        if fam in ('B0', 'B1', 'C'):
            tooltip = f'g.renderTooltip(font, {tip_comp}, mouseX, mouseY);'
        else:
            tooltip = f'g.setTooltipForNextFrame(font, {tip_comp}, mouseX, mouseY);'
        bg = '' if fam == 'B0' else f'''
    @Override
    public void {bg_name}({gtype} g, int mouseX, int mouseY, float partialTick) {{
        // 不画原版的模糊背景，让世界透出来；背景由 FifteenKeyboard 自己画
    }}
'''
        render = f'''{bg}
    @Override
    public void {render_name}({gtype} g, int mouseX, int mouseY, float partialTick) {{
        Canvas canvas = new Canvas(g, font);
        keyboard.render(canvas, mouseX, mouseY);
        super.{render_name}(g, mouseX, mouseY, partialTick);
        String tip = keyboard.hoverTooltip(canvas, mouseX, mouseY);
        if (tip != null) {{
            {tooltip}
        }}
    }}
'''
    if fam in ('E', 'F'):
        imports += 'import net.minecraft.client.input.KeyEvent;\nimport net.minecraft.client.input.MouseButtonEvent;\n'
        input_methods = '''
    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0) {
            FifteenKeyboard.Action action = keyboard.mouseClicked(event.x(), event.y());
            if (action == FifteenKeyboard.Action.SWITCH_TO_NORMAL) {
                switchToNormal();
                return true;
            }
            if (action == FifteenKeyboard.Action.HANDLED) {
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        keyboard.mouseReleased();
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        keyboard.mouseDragged(event.x(), event.y());
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (keyboard.keyPressed(event.key())) {
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        if (keyboard.keyReleased(event.key())) {
            return true;
        }
        return super.keyReleased(event);
    }
'''
    else:
        input_methods = '''
    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button == 0) {
            FifteenKeyboard.Action action = keyboard.mouseClicked(x, y);
            if (action == FifteenKeyboard.Action.SWITCH_TO_NORMAL) {
                switchToNormal();
                return true;
            }
            if (action == FifteenKeyboard.Action.HANDLED) {
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        keyboard.mouseReleased();
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        keyboard.mouseDragged(x, y);
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (keyboard.keyPressed(key)) {
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int key, int scanCode, int modifiers) {
        if (keyboard.keyReleased(key)) {
            return true;
        }
        return super.keyReleased(key, scanCode, modifiers);
    }
'''
    return f'''
package io.github.ch3225.fifteenkey;

import io.github.ch3225.fifteenkey.core.FifteenKeyboard;
import io.github.ch3225.fifteenkey.core.XercaBridge;
import net.minecraft.client.gui.screens.Screen;
{imports}
public class FifteenKeyScreen extends Screen {{
    private final XercaBridge bridge;
    private final Screen original;
    private final FifteenKeyboard keyboard;

    public FifteenKeyScreen(XercaBridge bridge, Screen original) {{
        super(original.getTitle());
        this.bridge = bridge;
        this.original = original;
        this.keyboard = new FifteenKeyboard(bridge, bridge.minOctave(), bridge.maxOctave());
    }}

    @Override
    public boolean isPauseScreen() {{
        return false;
    }}

    @Override
    protected void init() {{
        keyboard.layout(width, height);
    }}
{render}{input_methods}
    @Override
    public void tick() {{
        // 原界面的 tick 会在乐器方块被拆掉时关闭界面
        original.tick();
    }}

    @Override
    public void removed() {{
        keyboard.close();
        original.removed();
    }}

    private void switchToNormal() {{
        XercaBridge.fifteenKeyMode = false;
        Object normal = bridge.newNormalScreen(original.getTitle());
        {set_screen(v, 'minecraft', 'normal instanceof Screen s ? s : null')};
    }}
}}
'''


# ------------------------------------------------------------------ 加载器入口
def open_screen_method(v, mc_expr):
    return f'''
    private static void openFifteenKey(Screen original) {{
        XercaBridge bridge = XercaBridge.create(original);
        if (bridge == null) {{
            XercaBridge.fifteenKeyMode = false;
            return;
        }}
        XercaBridge.fifteenKeyMode = true;
        {set_screen(v, mc_expr, 'new FifteenKeyScreen(bridge, original)')};
    }}
'''


def forge_like_hooks(v):
    if v['loader'] == 'forge':
        ev = 'import net.minecraftforge.client.event.ScreenEvent;\nimport net.minecraftforge.eventbus.api.SubscribeEvent;\n'
    else:
        ev = 'import net.neoforged.bus.api.SubscribeEvent;\nimport net.neoforged.neoforge.client.event.ScreenEvent;\n'
    return f'''
package io.github.ch3225.fifteenkey;

import io.github.ch3225.fifteenkey.core.XercaBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
{button_imports(v)}{component_imports(v)}{ev}
/** 在原 Music Maker 乐器界面上加“十五键模式”按钮；上次用的是十五键模式时直接切过去。 */
public final class ClientHooks {{
    private ClientHooks() {{
    }}

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {{
        Screen screen = event.getScreen();
        if (!XercaBridge.isInstrumentScreen(screen)) {{
            return;
        }}
        if (XercaBridge.fifteenKeyMode) {{
            openFifteenKey(screen);
            return;
        }}
        event.addListener({button_expr(v, 'screen.width - 100', '10', 'b -> openFifteenKey(screen)')});
    }}
{open_screen_method(v, 'Minecraft.getInstance()')}}}
'''


def forge_mod_class(v):
    if v['loader'] == 'forge':
        return '''
package io.github.ch3225.fifteenkey;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;

@Mod(KeyboardTheme.MOD_ID)
public class FifteenKeyMod {
    public FifteenKeyMod() {
        if (FMLEnvironment.dist == Dist.CLIENT) {
            MinecraftForge.EVENT_BUS.register(ClientHooks.class);
        }
    }
}
'''
    return '''
package io.github.ch3225.fifteenkey;

import io.github.ch3225.fifteenkey.core.KeyboardTheme;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = KeyboardTheme.MOD_ID, dist = Dist.CLIENT)
public class FifteenKeyMod {
    public FifteenKeyMod() {
        NeoForge.EVENT_BUS.register(ClientHooks.class);
    }
}
'''


def fabric_client(v):
    return f'''
package io.github.ch3225.fifteenkey;

import io.github.ch3225.fifteenkey.core.XercaBridge;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
{button_imports(v)}{component_imports(v)}
/** 在原 Music Maker 乐器界面上加“十五键模式”按钮；上次用的是十五键模式时直接切过去。 */
public class FifteenKeyClient implements ClientModInitializer {{
    @Override
    public void onInitializeClient() {{
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {{
            if (!XercaBridge.isInstrumentScreen(screen)) {{
                return;
            }}
            if (XercaBridge.fifteenKeyMode) {{
                openFifteenKey(screen);
                return;
            }}
            Screens.{'getWidgets' if v['fam'] == 'F' else 'getButtons'}(screen).add({button_expr(v, 'width - 100', '10', 'b -> openFifteenKey(screen)')});
        }});
    }}
{open_screen_method(v, 'Minecraft.getInstance()')}}}
'''


# ------------------------------------------------------------------ 构建脚本与元数据
WRAPPER = '''distributionBase=GRADLE_USER_HOME
distributionPath=wrapper/dists
distributionUrl=https\\://services.gradle.org/distributions/gradle-{g}-bin.zip
networkTimeout=10000
validateDistributionUrl=true
zipStoreBase=GRADLE_USER_HOME
zipStorePath=wrapper/dists
'''

COMMON_SRC = '''
sourceSets.main.java.srcDir '../../common/src/main/java'
sourceSets.main.resources.srcDir '../../common/src/main/resources'
'''

DESC = 'A 15-key playing screen with play-along for the instruments of Music Maker Mod, plus multi-part scores with a staff editor, an ensemble music box and a metronome.'


def gen_forge(v, d):
    write(f'{d}/settings.gradle', f'''
pluginManagement {{
    repositories {{
        gradlePluginPortal()
        maven {{ url = 'https://maven.minecraftforge.net/' }}
    }}
}}
plugins {{
    id 'org.gradle.toolchains.foojay-resolver-convention' version '0.5.0'
}}
rootProject.name = 'fifteen_key_ensemble-{v['name']}'
''')
    write(f'{d}/gradle.properties', f'''
org.gradle.jvmargs=-Xmx3G
org.gradle.daemon=false
minecraft_version={v['mc']}
forge_version={v['forge']}
mod_version=1.0.0
''')
    write(f'{d}/build.gradle', f'''
plugins {{
    id 'net.minecraftforge.gradle' version '[6.0,6.2)'
}}

version = "forge-${{minecraft_version}}-${{mod_version}}"
group = 'io.github.ch3225.fifteenkey'
base {{ archivesName = 'fifteen_key_ensemble' }}

java.toolchain.languageVersion = JavaLanguageVersion.of(17)
{COMMON_SRC}
minecraft {{
    mappings channel: 'official', version: minecraft_version
    copyIdeResources = true
    runs {{
        client {{
            workingDirectory project.file('run')
            mods {{ fifteen_key_ensemble {{ source sourceSets.main }} }}
        }}
    }}
}}

dependencies {{
    minecraft "net.minecraftforge:forge:${{minecraft_version}}-${{forge_version}}"
}}

tasks.named('processResources', ProcessResources).configure {{
    inputs.property 'version', mod_version
    filesMatching(['META-INF/mods.toml']) {{ expand version: mod_version }}
}}

tasks.named('jar', Jar).configure {{ finalizedBy 'reobfJar' }}

tasks.withType(JavaCompile).configureEach {{ options.encoding = 'UTF-8' }}
''')
    write(f'{d}/src/main/resources/META-INF/mods.toml', f'''
modLoader = "javafml"
loaderVersion = "{v['loader_range']}"
license = "GPL-3.0-only"

[[mods]]
modId = "fifteen_key_ensemble"
version = "${{version}}"
displayName = "Fifteen-Key Ensemble"
authors = "Ch3225"
credits = "Built on Music Maker Mod by xerca"
displayTest = "IGNORE_ALL_VERSION"
description = \'\'\'{DESC}\'\'\'

[[dependencies.fifteen_key_ensemble]]
modId = "forge"
mandatory = true
versionRange = "{v['loader_range']}"
ordering = "NONE"
side = "CLIENT"

[[dependencies.fifteen_key_ensemble]]
modId = "minecraft"
mandatory = true
versionRange = "{v['mc_range']}"
ordering = "NONE"
side = "CLIENT"

[[dependencies.fifteen_key_ensemble]]
modId = "xercamusic"
mandatory = true
versionRange = "*"
ordering = "AFTER"
side = "CLIENT"
''')
    write(f'{d}/src/main/resources/pack.mcmeta',
          '{ "pack": { "description": "Fifteen-Key Ensemble resources", "pack_format": %d } }\n' % v['pack'])
    write(f'{d}/gradle/wrapper/gradle-wrapper.properties', WRAPPER.format(g=v.get('gradle', '8.14')))


def gen_neoforge(v, d):
    write(f'{d}/settings.gradle', f'''
pluginManagement {{
    repositories {{
        mavenCentral()
        gradlePluginPortal()
        maven {{ url = 'https://maven.neoforged.net/releases' }}
    }}
}}
plugins {{
    id 'org.gradle.toolchains.foojay-resolver-convention' version '1.0.0'
}}
rootProject.name = 'fifteen_key_ensemble-{v['name']}'
''')
    write(f'{d}/gradle.properties', f'''
org.gradle.jvmargs=-Xmx2G
org.gradle.daemon=false
minecraft_version={v['mc']}
neo_version={v['neo']}
mod_version=1.0.0
''')
    write(f'{d}/build.gradle', f'''
plugins {{
    id 'net.neoforged.moddev' version '2.0.141'
}}

version = "neoforge-${{minecraft_version}}-${{mod_version}}"
group = 'io.github.ch3225.fifteenkey'
base {{ archivesName = 'fifteen_key_ensemble' }}

java.toolchain.languageVersion = JavaLanguageVersion.of({v['java']})
{COMMON_SRC}
neoForge {{
    version = project.neo_version
    runs {{
        client {{ client() }}
    }}
    mods {{
        fifteen_key_ensemble {{ sourceSet sourceSets.main }}
    }}
}}

processResources {{
    inputs.property 'version', mod_version
    filesMatching('META-INF/neoforge.mods.toml') {{ expand version: mod_version }}
}}

tasks.withType(JavaCompile).configureEach {{
    options.encoding = 'UTF-8'
    options.release = {v['java']}
}}
''')
    write(f'{d}/src/main/resources/META-INF/neoforge.mods.toml', f'''
modLoader = "javafml"
loaderVersion = "[1,)"
license = "GPL-3.0-only"

[[mods]]
modId = "fifteen_key_ensemble"
version = "${{version}}"
displayName = "Fifteen-Key Ensemble"
authors = "Ch3225"
credits = "Built on Music Maker Mod by xerca"
description = \'\'\'{DESC}\'\'\'

[[dependencies.fifteen_key_ensemble]]
modId = "neoforge"
type = "required"
versionRange = "{v['neo_range']}"
ordering = "NONE"
side = "CLIENT"

[[dependencies.fifteen_key_ensemble]]
modId = "minecraft"
type = "required"
versionRange = "{v['mc_range']}"
ordering = "NONE"
side = "CLIENT"

[[dependencies.fifteen_key_ensemble]]
modId = "xercamusic"
type = "required"
versionRange = "*"
ordering = "AFTER"
side = "CLIENT"
''')
    write(f'{d}/gradle/wrapper/gradle-wrapper.properties', WRAPPER.format(g=v.get('gradle', '8.14')))


def gen_fabric(v, d):
    unobf = v['fam'] == 'F'  # 26.x 起 Minecraft 不再混淆：不需要映射，依赖也不再 remap
    loom_id = 'net.fabricmc.fabric-loom' if unobf else 'fabric-loom'
    loom_ver = v.get('loom', '1.11-SNAPSHOT')
    mappings = '' if unobf else '    mappings loom.officialMojangMappings()\n'
    impl = 'implementation' if unobf else 'modImplementation'
    write(f'{d}/settings.gradle', f'''
pluginManagement {{
    repositories {{
        maven {{ url = 'https://maven.fabricmc.net/' }}
        mavenCentral()
        gradlePluginPortal()
    }}
}}
plugins {{
    id 'org.gradle.toolchains.foojay-resolver-convention' version '1.0.0'
}}
rootProject.name = 'fifteen_key_ensemble-{v['name']}'
''')
    write(f'{d}/gradle.properties', f'''
org.gradle.jvmargs=-Xmx2G
org.gradle.daemon=false
minecraft_version={v['mc']}
minecraft_dep={v['dep']}
loader_version={v['loader_ver']}
fabric_version={v['fabric']}
java_version={v['java']}
mod_version=1.0.0
''')
    write(f'{d}/build.gradle', f'''
plugins {{
    id '{loom_id}' version '{loom_ver}'
}}

version = "fabric-${{minecraft_version}}-${{mod_version}}"
group = 'io.github.ch3225.fifteenkey'
base {{ archivesName = 'fifteen_key_ensemble' }}
{COMMON_SRC}
dependencies {{
    minecraft "com.mojang:minecraft:${{minecraft_version}}"
{mappings}    {impl} "net.fabricmc:fabric-loader:${{loader_version}}"
    {impl} "net.fabricmc.fabric-api:fabric-api:${{fabric_version}}"
}}

processResources {{
    inputs.property 'version', mod_version
    inputs.property 'minecraft_dep', minecraft_dep
    filesMatching('fabric.mod.json') {{ expand version: mod_version, minecraft_dep: minecraft_dep }}
}}

java.toolchain.languageVersion = JavaLanguageVersion.of(java_version as int)
tasks.withType(JavaCompile).configureEach {{
    options.encoding = 'UTF-8'
    options.release = java_version as int
}}
''')
    write(f'{d}/src/main/resources/fabric.mod.json', f'''
{{
  "schemaVersion": 1,
  "id": "fifteen_key_ensemble",
  "version": "${{version}}",
  "name": "Fifteen-Key Ensemble",
  "description": "{DESC}",
  "authors": ["Ch3225"],
  "contributors": ["xerca (Music Maker Mod)"],
  "license": "GPL-3.0-only",
  "environment": "client",
  "entrypoints": {{
    "client": ["io.github.ch3225.fifteenkey.FifteenKeyClient"]
  }},
  "depends": {{
    "fabricloader": ">=0.14.0",
    "fabric-screen-api-v1": "*",
    "minecraft": "${{minecraft_dep}}",
    "xercamusic": "*"
  }}
}}
''')
    write(f'{d}/gradle/wrapper/gradle-wrapper.properties', WRAPPER.format(g=v.get('gradle', '8.14')))


def main():
    for v in VERSIONS:
        if ONLY and v['name'] not in ONLY:
            continue
        d = f'{ROOT}/versions/{v["name"]}'
        src = f'{d}/src/main/java/{PKG}'
        if v['loader'] == 'fabric':
            gen_fabric(v, d)
            write(f'{src}/FifteenKeyClient.java', fabric_client(v))
            stale = f'{d}/src/main/resources/pack.mcmeta'
            if os.path.exists(stale):
                os.remove(stale)
        else:
            (gen_forge if v['loader'] == 'forge' else gen_neoforge)(v, d)
            write(f'{src}/FifteenKeyMod.java', forge_mod_class(v))
            write(f'{src}/ClientHooks.java', forge_like_hooks(v))
        write(f'{src}/Canvas.java', canvas_java(v))
        write(f'{src}/FifteenKeyScreen.java', screen_java(v))
        print('generated', v['name'])


if __name__ == '__main__':
    main()
