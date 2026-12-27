package io.github.ch3225.fifteenkey.gametest;

import io.github.ch3225.fifteenkey.core.score.PresetScores;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.editor.ScoreEditorOpener;
import io.github.ch3225.fifteenkey.score.PresetScoreManager;
import io.github.ch3225.fifteenkey.score.ScoreItem;
import io.github.ch3225.fifteenkey.score.ScoreRegistry;
import io.github.ch3225.fifteenkey.score.ScoreStorage;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * 数据驱动的预置总谱：从数据包加载、创造栏物品（只带 preset id）→ 服务端实例化成独立的存储总谱、未知 id 不崩、坏文件被跳过。
 * 改动全局预置表的测试在同一个方法里还原，不影响别的测试。
 */
@GameTestHolder("fifteen_key_ensemble")
@PrefixGameTestTemplate(false)
public class PresetGameTests {
    private static final String TEMPLATE = "empty";
    private static final String TWINKLE = "fifteen_key_ensemble:twinkle";
    private static final String AULD = "fifteen_key_ensemble:auld_lang_syne";

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new GameTestAssertException(message);
        }
    }

    private static ItemStack presetStack(String id) {
        ItemStack s = new ItemStack(ScoreRegistry.SCORE.get());
        s.getOrCreateTag().putString(ScoreItem.KEY_PRESET, id);
        return s;
    }

    private static String builtinText(String name) {
        try (InputStream in = PresetScores.class.getResourceAsStream(PresetScores.RESOURCE_DIR + name + ".json")) {
            check(in != null, "built-in preset file " + name + " not on the classpath");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new GameTestAssertException("cannot read " + name + ": " + e);
        }
    }

    private static void sameContent(Score expected, Score actual, String what) {
        check(expected.parts().equals(actual.parts()), what + ": parts differ");
        check(expected.tempo().equals(actual.tempo()), what + ": tempo differs");
        check(expected.timeSigs().equals(actual.timeSigs()), what + ": time signatures / pickup differ");
        check(expected.keySigs().equals(actual.keySigs()), what + ": key signatures differ");
    }

    @GameTest(template = TEMPLATE)
    public static void presetsLoadedFromDataPack(GameTestHelper helper) {
        PresetScoreManager.Entry twinkle = PresetScoreManager.get(TWINKLE);
        PresetScoreManager.Entry auld = PresetScoreManager.get(AULD);
        check(twinkle != null, "fifteen_key_ensemble:twinkle was not loaded from the data pack");
        check(auld != null, "fifteen_key_ensemble:auld_lang_syne was not loaded from the data pack");
        check(auld.score().pickupTicks() > 0, "auld_lang_syne should have a pickup bar");
        check(twinkle.summary().parts().size() >= 1, "twinkle summary has no parts");
        check(!twinkle.summary().title().isEmpty(), "twinkle summary has no title");
        check(!twinkle.summary().parts().get(0).instrument().isEmpty(), "twinkle part 1 has no instrument item id");
        List<PresetScores.Summary> list = PresetScoreManager.summaries();
        check(list.size() >= 2, "expected at least 2 summaries, got " + list.size());
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void presetItemBecomesStoredScore(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        for (String id : new String[] {TWINKLE, AULD}) {
            ItemStack stack = presetStack(id);
            check(stack.getHoverName().getString().equals(PresetScoreManager.get(id).summary().title()),
                    id + ": item name should be the preset title but was " + stack.getHoverName().getString());
            ScoreItem.ensureStored(stack, server);
            CompoundTag tag = stack.getTag();
            check(tag != null && tag.hasUUID(ScoreItem.KEY_ID), id + ": no score id after instantiation");
            check(!tag.contains(ScoreItem.KEY_PRESET), id + ": preset key should be removed");
            check(ScoreItem.parts(tag).size() == PresetScoreManager.get(id).score().parts().size(),
                    id + ": item parts count differs from the preset");
            Score stored = ScoreStorage.get(server).load(tag.getUUID(ScoreItem.KEY_ID));
            check(stored != null, id + ": nothing saved in the score storage");
            sameContent(PresetScoreManager.get(id).score(), stored, id);
            ScoreEditorOpener.Prepared p = ScoreEditorOpener.prepare(stack, server);
            check(p != null && p.id() != null, id + ": editor cannot open the instantiated score");
        }
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void twoCopiesAreIndependent(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ItemStack a = presetStack(TWINKLE);
        ItemStack b = presetStack(TWINKLE);
        ScoreItem.ensureStored(a, server);
        ScoreItem.ensureStored(b, server);
        UUID ida = a.getTag().getUUID(ScoreItem.KEY_ID);
        UUID idb = b.getTag().getUUID(ScoreItem.KEY_ID);
        check(!ida.equals(idb), "two copies share one score id");
        // 改 a 的存储内容（换标题），b 和预置本身都不变
        Score orig = ScoreStorage.get(server).load(ida);
        Score changed = new Score(new io.github.ch3225.fifteenkey.core.score.ScoreMeta("edited", orig.meta().author(),
                orig.meta().version() + 1), orig.tempo(), orig.timeSigs(), orig.keySigs(), orig.parts());
        check(ScoreStorage.get(server).save(ida, changed), "saving the edited copy failed");
        Score other = ScoreStorage.get(server).load(idb);
        check(other != null && !"edited".equals(other.meta().title()), "editing one copy changed the other");
        check(!"edited".equals(PresetScoreManager.get(TWINKLE).score().meta().title()), "editing a copy changed the preset");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void unknownPresetIsHarmless(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ItemStack stack = presetStack("fifteen_key_ensemble:no_such_preset");
        ScoreItem.ensureStored(stack, server);
        check(!ScoreItem.instantiatePreset(stack, server), "unknown preset must not instantiate");
        CompoundTag tag = stack.getTag();
        check(tag != null && tag.contains(ScoreItem.KEY_PRESET) && !tag.hasUUID(ScoreItem.KEY_ID),
                "unknown preset item must stay untouched");
        check(ScoreEditorOpener.prepare(stack, server) == null, "unknown preset must not open an editor");
        check(!stack.getHoverName().getString().isEmpty(), "unknown preset has no name");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void badFilesAreSkipped(GameTestHelper helper) {
        Map<String, PresetScoreManager.Entry> saved = PresetScoreManager.snapshot();
        try {
            Map<String, String> texts = new TreeMap<>();
            texts.put("test:good", builtinText("twinkle"));
            texts.put("test:broken", "{ this is not json");
            texts.put("test:wrong", "{\"format\": 99}");
            int n = PresetScoreManager.load(texts);
            check(n == 1, "expected exactly the good preset to load, got " + n);
            check(PresetScoreManager.get("test:good") != null, "good preset missing");
            check(PresetScoreManager.get("test:broken") == null, "broken preset must be skipped");
            check(PresetScoreManager.get("test:wrong") == null, "wrong-format preset must be skipped");
        } finally {
            PresetScoreManager.restore(saved);
        }
        check(PresetScoreManager.get(TWINKLE) != null, "presets were not restored");
        helper.succeed();
    }
}
