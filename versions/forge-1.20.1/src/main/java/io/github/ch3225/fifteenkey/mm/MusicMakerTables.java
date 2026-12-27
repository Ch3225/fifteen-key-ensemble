package io.github.ch3225.fifteenkey.mm;

import net.minecraft.world.level.block.Block;
import xerca.xercamusic.common.block.Blocks;
import xerca.xercamusic.common.item.IItemInstrument;
import xerca.xercamusic.common.item.Items;

/** Music Maker 里两个加载器写法不同的静态成员（Fabric 工程里有同名实现）。 */
final class MusicMakerTables {
    private MusicMakerTables() {
    }

    /** 乐器表；Music Maker 还没初始化时为 null。 */
    static IItemInstrument[] instruments() {
        return Items.instruments;
    }

    /** Music Maker 的音乐盒方块。 */
    static Block musicBox() {
        return Blocks.MUSIC_BOX.get();
    }
}
