package io.github.ch3225.fifteenkey.selftest;

import io.github.ch3225.fifteenkey.core.score.Part;
import io.github.ch3225.fifteenkey.core.score.Score;
import io.github.ch3225.fifteenkey.core.score.ScoreTimeline;
import io.github.ch3225.fifteenkey.score.ScoreItem;
import io.github.ch3225.fifteenkey.score.ScoreStorage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.GenericDirtMessageScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraftforge.registries.ForgeRegistries;
import xerca.xercamusic.common.MusicManager;
import xerca.xercamusic.common.NoteEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * 自检里要进世界的命令（仅客户端主线程调用；要碰服务端的部分通过 {@link #onServer} 交给内置服务端线程执行并等结果）。
 * 命令说明见 {@link SelfTestRunner} 和 docs/notes/selftest-notes.md。
 */
final class WorldCommands {
    /** 服务端线程上执行一次的最长等待。 */
    private static final long SERVER_TIMEOUT_SEC = 20;

    private WorldCommands() {
    }

    // ======================= 世界 =======================

    /**
     * 走原版“创建新的世界”界面建一个世界（创造、超平坦、和平、允许作弊），按界面上的“创建新的世界”按钮。
     * 世界存放在开发客户端工作目录（run-selftest）的 saves 下。返回后调用方等到玩家出现、没有界面为止。
     */
    static void createWorld(Minecraft mc, String name) {
        if (mc.level != null) {
            throw new IllegalStateException("already in a world");
        }
        CreateWorldScreen.openFresh(mc, new TitleScreen());
        if (!(mc.screen instanceof CreateWorldScreen cws)) {
            throw new IllegalStateException("create-world screen did not open: " + SelfTestRunner.screenName(mc));
        }
        WorldCreationUiState st = cws.getUiState();
        st.setName(name);
        st.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
        st.setDifficulty(Difficulty.PEACEFUL);
        st.setAllowCheats(true);
        WorldCreationUiState.WorldTypeEntry flat = Stream.concat(st.getNormalPresetList().stream(),
                        st.getAltPresetList().stream())
                .filter(e -> e.preset() != null && e.preset().is(WorldPresets.FLAT))
                .findFirst().orElseThrow(() -> new IllegalStateException("no flat world preset"));
        st.setWorldType(flat);
        Button create = null;
        for (GuiEventListener l : cws.children()) {
            if (l instanceof Button b && b.getMessage().getContents() instanceof TranslatableContents tc
                    && tc.getKey().equals("selectWorld.create")) {
                create = b;
            }
        }
        if (create == null) {
            throw new IllegalStateException("no create button on the create-world screen");
        }
        // 下一轮主循环再按（与真实点击一样在主循环里处理，不在本命令的调用栈里启动内置服务端）
        Button press = create;
        mc.tell(press::onPress);
    }

    /** 世界已进好：有玩家、有世界、没有界面（加载界面已关）。 */
    static boolean inWorld(Minecraft mc) {
        return mc.level != null && mc.player != null && mc.screen == null && mc.getSingleplayerServer() != null;
    }

    /** 和暂停菜单的“保存并退出到标题画面”相同的做法（在下一轮主循环里做）。 */
    static void leaveWorld(Minecraft mc) {
        mc.tell(() -> {
            if (mc.level == null) {
                return;
            }
            boolean local = mc.isLocalServer();
            mc.level.disconnect();
            if (local) {
                mc.clearLevel(new GenericDirtMessageScreen(Component.translatable("menu.savingLevel")));
            } else {
                mc.clearLevel();
            }
            mc.setScreen(new TitleScreen());
        });
    }

    // ======================= 服务端 =======================

    /** 在内置服务端线程上对本玩家执行 f，等结果（异常原样抛出）。 */
    static <T> T onServer(Minecraft mc, Function<ServerPlayer, T> f) throws Exception {
        IntegratedServer srv = mc.getSingleplayerServer();
        if (srv == null || mc.player == null) {
            throw new IllegalStateException("not in a single-player world");
        }
        UUID uuid = mc.player.getUUID();
        try {
            return srv.submit(() -> {
                ServerPlayer sp = srv.getPlayerList().getPlayer(uuid);
                if (sp == null) {
                    throw new IllegalStateException("server player not found");
                }
                return f.apply(sp);
            }).get(SERVER_TIMEOUT_SEC, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            Throwable c = e.getCause();
            if (c instanceof Exception ex) {
                throw ex;
            }
            throw e;
        }
    }

    /** 以本玩家身份（权限 4）执行一条服务端命令，返回命令结果。 */
    static String command(Minecraft mc, String command) throws Exception {
        String c = command.startsWith("/") ? command.substring(1) : command;
        int r = onServer(mc, sp -> sp.server.getCommands().performPrefixedCommand(
                sp.createCommandSourceStack().withPermission(4), c));
        return "result=" + r;
    }

    /** 服务端把物品放进本玩家的主手（当前选中的快捷栏格）。snbt 可为 null。 */
    static String hold(Minecraft mc, String itemId, String snbt) throws Exception {
        Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(itemId));
        if (item == null || item == Items.AIR) {
            throw new IllegalArgumentException("unknown item " + itemId);
        }
        CompoundTag tag = snbt == null || snbt.isBlank() ? null : TagParser.parseTag(snbt);
        return onServer(mc, sp -> {
            ItemStack stack = new ItemStack(item);
            if (tag != null) {
                stack.setTag(tag.copy());
            }
            sp.setItemInHand(InteractionHand.MAIN_HAND, stack);
            return "slot=" + sp.getInventory().selected;
        });
    }

    /** 客户端主手里是不是这个物品（hold 之后等同步）。 */
    static boolean clientHolds(Minecraft mc, String itemId) {
        if (mc.player == null) {
            return false;
        }
        ResourceLocation key = ForgeRegistries.ITEMS.getKey(mc.player.getMainHandItem().getItem());
        return key != null && key.toString().equals(itemId);
    }

    /** 真实的右键使用物品路径：客户端 MultiPlayerGameMode.useItem（先在客户端调用 Item.use，再发 ServerboundUseItemPacket）。 */
    static String use(Minecraft mc) {
        if (mc.player == null || mc.gameMode == null) {
            throw new IllegalStateException("not in a world");
        }
        InteractionResult r = mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        return "result=" + r;
    }

    /** 客户端主手物品 NBT 里的整数（没有时 null）。 */
    static Integer clientHeldInt(Minecraft mc, String key) {
        if (mc.player == null) {
            return null;
        }
        CompoundTag tag = mc.player.getMainHandItem().getTag();
        return tag != null && tag.contains(key, Tag.TAG_ANY_NUMERIC) ? tag.getInt(key) : null;
    }

    // ======================= 读回事实 =======================

    /**
     * 服务端主手物品的事实（有序）：item、id（none 或 UUID）、ver、title、bps、parts，以及每个声部 i 的
     * name&lt;i&gt;、ins&lt;i&gt;、notes&lt;i&gt;、src&lt;i&gt;（yes/no）、blank&lt;i&gt;（yes/no）；
     * 有 id 时再加存档文件的 file（yes/no，路径 = 世界目录\fifteen_key_ensemble\scores\&lt;id&gt;.nbt）、fver、fparts、fnotes&lt;i&gt;（发声音符数）。
     */
    static Map<String, String> heldFacts(Minecraft mc) throws Exception {
        return onServer(mc, sp -> {
            Map<String, String> m = new LinkedHashMap<>();
            ItemStack stack = sp.getMainHandItem();
            ResourceLocation key = ForgeRegistries.ITEMS.getKey(stack.getItem());
            m.put("item", String.valueOf(key));
            CompoundTag tag = stack.getTag();
            UUID id = tag != null && tag.hasUUID(ScoreItem.KEY_ID) ? tag.getUUID(ScoreItem.KEY_ID) : null;
            m.put("id", id == null ? "none" : id.toString());
            m.put("hasid", id == null ? "no" : "yes");
            m.put("ver", tag != null && tag.contains(ScoreItem.KEY_VER) ? String.valueOf(tag.getInt(ScoreItem.KEY_VER)) : "none");
            m.put("title", tag != null && tag.contains(ScoreItem.KEY_TITLE) ? tag.getString(ScoreItem.KEY_TITLE) : "none");
            m.put("bps", tag != null && tag.contains(ScoreItem.KEY_BPS) ? String.valueOf(tag.getInt(ScoreItem.KEY_BPS)) : "none");
            ListTag parts = ScoreItem.parts(tag);
            m.put("parts", String.valueOf(parts.size()));
            for (int i = 0; i < parts.size(); i++) {
                CompoundTag p = parts.getCompound(i);
                m.put("name" + i, p.getString(ScoreItem.PART_NAME));
                m.put("ins" + i, String.valueOf(p.getInt(ScoreItem.PART_INS)));
                m.put("notes" + i, p.contains(ScoreItem.PART_NOTES) ? String.valueOf(p.getInt(ScoreItem.PART_NOTES)) : "none");
                m.put("src" + i, p.contains(ScoreItem.PART_SRC, Tag.TAG_COMPOUND) ? "yes" : "no");
                m.put("blank" + i, ScoreItem.isBlankPart(p) ? "yes" : "no");
            }
            if (id != null) {
                MinecraftServer server = sp.server;
                Path file = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                        .resolve("fifteen_key_ensemble").resolve("scores").resolve(id + ".nbt");
                m.put("file", Files.isRegularFile(file) ? "yes" : "no");
                Score s = ScoreStorage.get(server).load(id);
                if (s != null) {
                    m.put("fver", String.valueOf(s.meta().version()));
                    m.put("ftitle", s.meta().title());
                    m.put("fparts", String.valueOf(s.parts().size()));
                    for (int i = 0; i < s.parts().size(); i++) {
                        Part p = s.parts().get(i);
                        m.put("fnotes" + i, String.valueOf(ScoreTimeline.soundingNotes(p, s.tempo()).size()));
                        m.put("fins" + i, String.valueOf(p.defaultInstrument()));
                    }
                }
            }
            return m;
        });
    }

    /** 服务端主手物品的完整 NBT（SNBT）。 */
    static String heldNbt(Minecraft mc) throws Exception {
        return onServer(mc, sp -> {
            CompoundTag tag = sp.getMainHandItem().getTag();
            return tag == null ? "{}" : tag.toString();
        });
    }

    static String format(Map<String, String> m) {
        StringBuilder sb = new StringBuilder();
        m.forEach((k, v) -> sb.append(sb.length() == 0 ? "" : " ").append(k).append('=').append(v.replace(' ', '_')));
        return sb.toString();
    }

    // ======================= 合成总谱 =======================

    /** 第一张乐谱：旋律 5 个音（含一个两音和弦），与 ScoreGameTests 的 NOTES_A 相同。音高、起点、音量、长度。 */
    private static final int[][] NOTES_A = {{60, 0, 64, 4}, {62, 4, 64, 4}, {64, 8, 80, 8}, {60, 16, 100, 4}, {64, 16, 100, 4}};
    /** 第二张乐谱：低音 2 个音（NOTES_B）。 */
    private static final int[][] NOTES_B = {{48, 0, 70, 8}, {55, 8, 70, 8}};
    /** 乐器：钢琴 14、大提琴 10（Music Maker 乐器表下标）。 */
    private static final int INS_A = 14, INS_B = 10;

    /**
     * 在服务端写入两张 Music Maker 乐谱的数据（{@code MusicManager.setMusicData}，与 ScoreGameTests 相同），
     * 用书 + 这两张乐谱走 RecipeManager 找到合成配方并 assemble（与合成台结果格相同），把结果放进主手。
     */
    static String mergedScore(Minecraft mc, String title) throws Exception {
        return onServer(mc, sp -> {
            MinecraftServer server = sp.server;
            ItemStack a = sheet(seed(server, NOTES_A), title, INS_A);
            ItemStack b = sheet(seed(server, NOTES_B), title + "_bass", INS_B);
            CraftingContainer inv = grid(new ItemStack(Items.BOOK), a, b);
            Optional<CraftingRecipe> r = server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, inv, sp.level());
            if (r.isEmpty()) {
                throw new IllegalStateException("no crafting recipe matches book + 2 sheets");
            }
            ItemStack out = r.get().assemble(inv, server.registryAccess());
            sp.setItemInHand(InteractionHand.MAIN_HAND, out);
            return "recipe=" + r.get().getId() + " item=" + ForgeRegistries.ITEMS.getKey(out.getItem());
        });
    }

    private static UUID seed(MinecraftServer server, int[][] notes) {
        UUID id = UUID.randomUUID();
        List<NoteEvent> events = new ArrayList<>();
        for (int[] n : notes) {
            events.add(new NoteEvent((byte) n[0], (short) n[1], (byte) n[2], (byte) n[3]));
        }
        MusicManager.setMusicData(id, 1, events, server);
        return id;
    }

    /** 已写乐谱物品（键和类型与 Music Maker 编辑器写出的一致，同 ScoreGameTests.sheetTag）。 */
    private static ItemStack sheet(UUID id, String title, int ins) {
        CompoundTag t = new CompoundTag();
        t.putUUID("id", id);
        t.putInt("ver", 1);
        t.putByte("bps", (byte) 8);
        t.putString("title", title);
        t.putByte("prevIns", (byte) ins);
        t.putInt("generation", 1);
        t.putString("author", "SelfTest");
        ItemStack s = new ItemStack(ForgeRegistries.ITEMS.getValue(new ResourceLocation("xercamusic", "music_sheet")));
        s.setTag(t);
        return s;
    }

    private static CraftingContainer grid(ItemStack... stacks) {
        AbstractContainerMenu dummy = new AbstractContainerMenu(null, -1) {
            @Override
            public ItemStack quickMoveStack(Player player, int index) {
                return ItemStack.EMPTY;
            }

            @Override
            public boolean stillValid(Player player) {
                return true;
            }
        };
        CraftingContainer inv = new TransientCraftingContainer(dummy, 3, 3);
        for (int i = 0; i < stacks.length; i++) {
            inv.setItem(i, stacks[i]);
        }
        return inv;
    }
}
