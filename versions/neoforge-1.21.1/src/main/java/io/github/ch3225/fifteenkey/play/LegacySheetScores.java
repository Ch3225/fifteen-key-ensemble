package io.github.ch3225.fifteenkey.play;

import com.mojang.logging.LogUtils;
import io.github.ch3225.fifteenkey.core.score.LegacyConverter;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.sheet.SheetData;
import io.github.ch3225.fifteenkey.core.sheet.SheetNote;
import io.github.ch3225.fifteenkey.score.MusicMakerBridge;
import io.github.ch3225.fifteenkey.score.MusicSheets;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 原版（Music Maker）乐谱 → 临时的一个声部的总谱（服务端，只在服务端线程调用）。
 *
 * <p>做法：{@link MusicMakerBridge#loadNotes} 读音符 → {@link LegacyConverter#convert} 换算（bps、高亮间隔取乐谱 NBT，
 * 默认乐器取 prevIns，负数按 0）→ {@link PlaybackServer#registerTransient(UUID, Score)} 登记成临时总谱。
 * id 由乐谱 id + 版本决定（{@link #scoreIdFor}），同一张乐谱的同一版本每次得到同一个 id，客户端可以缓存。
 * 换算结果有一个小缓存（{@value #CACHE_SIZE} 份），服务器停止时清空。</p>
 *
 * <p>用法（音乐盒）：{@code Result r = LegacySheetScores.fromSheet(sheet, server);
 * if (r != null) PlaybackServer.start(level, pos, r.id(), new int[]{乐器}, onComplete);}</p>
 */
public final class LegacySheetScores {
    private static final Logger LOGGER = LogUtils.getLogger();
    static final int CACHE_SIZE = 16;

    /** 换算结果：临时总谱的 id 与总谱（一个声部）。 */
    public record Result(UUID id, Score score) {
    }

    private static final Map<UUID, Score> CACHE = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Score> eldest) {
            return size() > CACHE_SIZE;
        }
    };

    private LegacySheetScores() {
    }

    /** 乐谱 id + 版本 → 临时总谱 id（确定的名字 UUID）。 */
    public static UUID scoreIdFor(UUID sheetId, int version) {
        return UUID.nameUUIDFromBytes(("fifteen_key_ensemble:legacy_sheet:" + sheetId + ":" + version).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 把一张已写的原版乐谱换算成临时总谱并登记。
     *
     * @return 结果；不是已写乐谱、服务端没有这张乐谱的数据、Music Maker 接口对不上或换算失败时为 null（后两种记日志）
     */
    public static @Nullable Result fromSheet(ItemStack sheet, MinecraftServer server) {
        if (!MusicSheets.isWritten(sheet)) {
            return null;
        }
        CompoundTag tag = MusicSheets.tag(sheet);
        UUID sheetId = tag.getUUID(MusicSheets.KEY_ID);
        int version = tag.getInt(MusicSheets.KEY_VERSION);
        UUID id = scoreIdFor(sheetId, version);
        Score cached = CACHE.get(id);
        if (cached != null) {
            PlaybackServer.registerTransient(id, cached);
            return new Result(id, cached);
        }
        List<SheetNote> notes;
        try {
            notes = MusicMakerBridge.loadNotes(sheetId, version, server);
        } catch (MusicMakerBridge.BrokenException e) {
            return null; // 已记过日志
        } catch (RuntimeException e) {
            LOGGER.warn("Reading sheet {} for playback failed", sheetId, e);
            return null;
        }
        if (notes == null) {
            LOGGER.debug("Sheet data {} (ver {}) not found on the server", sheetId, version);
            return null;
        }
        Score score;
        try {
            SheetData data = new SheetData(notes, MusicSheets.bps(tag), MusicSheets.highlight(tag));
            String title = tag.getString(MusicSheets.KEY_TITLE);
            score = LegacyConverter.convert(List.of(new LegacyConverter.LegacySheet(data,
                    MusicSheets.prevInstrument(tag), title))).score();
        } catch (RuntimeException e) {
            LOGGER.error("Cannot convert sheet {} for playback", sheetId, e);
            return null;
        }
        CACHE.put(id, score);
        PlaybackServer.registerTransient(id, score);
        return new Result(id, score);
    }

    static void clear() {
        CACHE.clear();
    }
}
