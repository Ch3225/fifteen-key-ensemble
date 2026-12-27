package io.github.ch3225.fifteenkey.core.library;

import java.util.UUID;

/**
 * 署名的结果。
 *
 * @param status 成没成、为什么没成
 * @param piece  成功时是曲子编号（新的一首是新编号，更新是原来的编号）；没成时为 null
 * @param rev    成功时是这一版的版本号；没成时为 0
 */
public record SignResult(Status status, UUID piece, int rev) {
    public enum Status {
        OK,
        /** 谱子里一个音都没有。 */
        EMPTY,
        /** 没有标题。 */
        NO_TITLE,
        /** 曲库里已经有同名的另一首。 */
        NAME_TAKEN,
        /** 槽满了（只在新出一首时）。 */
        FULL,
        /** 要更新的那首不在这个人的曲库里（没有过、被拿掉了、是别人的）。 */
        GONE,
        /** 这个人当前各首加起来超过总量上限。 */
        TOO_BIG,
        /** 写文件失败或标题不合规。 */
        FAILED
    }

    public boolean ok() {
        return status == Status.OK;
    }

    static SignResult fail(Status status) {
        return new SignResult(status, null, 0);
    }
}
