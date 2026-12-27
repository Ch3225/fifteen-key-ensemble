package io.github.ch3225.fifteenkey.core.editor;

import java.util.List;
import java.util.UUID;

/**
 * 界面看到的曲库和署名情况：服务端发来的最新一份（决策 #47、#48）。
 *
 * @param known       外壳知不知道（false 时界面不显示“曲库”和“署名”，例如还没收到服务端的消息）
 * @param signed      手里这张是不是署了名的总谱（服务端最后告诉我们的状态，本地没保存的改动不算在内）
 * @param signer      署名人的角色名；没署名时为空串
 * @param update      手里这张可以“更新”的那首的编号：它就是自己曲库里现有的一首，或是从那首改出来的；不能更新时为 null
 * @param updateTitle 那首现在的标题；不能更新时为空串
 * @param slots       曲库最多几首
 * @param pieces      自己曲库里现有的曲子，最近署名的在前
 */
public record LibraryView(boolean known, boolean signed, String signer, UUID update, String updateTitle, int slots,
                          List<Entry> pieces) {
    /**
     * 曲库里的一首。
     *
     * @param title    标题；文件读不出来时为空串
     * @param rev      版本号（从 1 起，每次更新加 1）
     * @param parts    声部数
     * @param readable 服务端读不读得出这首
     */
    public record Entry(UUID id, String title, int rev, int parts, boolean readable) {
        public Entry {
            title = title == null ? "" : title;
        }
    }

    /** 外壳不知道：不显示曲库和署名。 */
    public static final LibraryView UNKNOWN = new LibraryView(false, false, "", null, "", 0, List.of());

    public LibraryView {
        signer = signer == null ? "" : signer;
        updateTitle = updateTitle == null ? "" : updateTitle;
        pieces = pieces == null ? List.of() : List.copyOf(pieces);
    }
}
