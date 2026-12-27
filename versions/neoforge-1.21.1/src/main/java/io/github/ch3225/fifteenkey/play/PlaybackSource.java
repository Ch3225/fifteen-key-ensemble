package io.github.ch3225.fifteenkey.play;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import java.util.Objects;

/**
 * 播放的“声源键”：一次播放在哪里响。两端通用（不引用客户端类）。
 *
 * <p>线上格式（固定，以后加新种类也不变）：{@code kind: byte, dimension: ResourceLocation, value: long}。
 * <ul>
 *   <li>{@link #KIND_BLOCK} = 0：方块位置，value = {@link BlockPos#asLong()}，声音在方块中心。</li>
 *   <li>{@link #KIND_ENTITY} = 1：实体（手持演奏的玩家），value = 实体的网络 id（{@code Entity.getId()}），
 *       每个音在起音那一刻按实体当时的位置发声。</li>
 * </ul>
 * 客户端收到不认识的 kind 时忽略这条消息。
 *
 * @param kind      种类
 * @param dimension 维度
 * @param value     种类相关的值
 */
public record PlaybackSource(byte kind, ResourceKey<Level> dimension, long value) {
    public static final byte KIND_BLOCK = 0;
    public static final byte KIND_ENTITY = 1;

    public PlaybackSource {
        Objects.requireNonNull(dimension, "dimension");
    }

    /** 方块声源。 */
    public static PlaybackSource block(ResourceKey<Level> dimension, BlockPos pos) {
        return new PlaybackSource(KIND_BLOCK, dimension, pos.asLong());
    }

    /** 实体声源（value = 实体网络 id）。 */
    public static PlaybackSource entity(ResourceKey<Level> dimension, int entityId) {
        return new PlaybackSource(KIND_ENTITY, dimension, entityId);
    }

    public boolean isBlock() {
        return kind == KIND_BLOCK;
    }

    public boolean isEntity() {
        return kind == KIND_ENTITY;
    }

    /** 实体网络 id（只对实体声源有意义）。 */
    public int entityId() {
        return (int) value;
    }

    /** 方块位置（只对方块声源有意义）。 */
    public BlockPos blockPos() {
        return BlockPos.of(value);
    }

    /** 方块声源所在区块；其它种类返回 null。 */
    public ChunkPos chunk() {
        return isBlock() ? new ChunkPos(blockPos()) : null;
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeByte(kind);
        buf.writeResourceLocation(dimension.location());
        buf.writeLong(value);
    }

    public static PlaybackSource read(FriendlyByteBuf buf) {
        byte kind = buf.readByte();
        ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, buf.readResourceLocation());
        return new PlaybackSource(kind, dim, buf.readLong());
    }

    @Override
    public String toString() {
        return isBlock() ? "block " + dimension.location() + " " + blockPos().toShortString()
                : isEntity() ? "entity " + dimension.location() + " #" + value
                : "kind" + kind + " " + dimension.location() + " " + value;
    }
}
