package io.github.ch3225.fifteenkey.core.editor;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 保存给谱子换了编号之后，带旧编号的下一份还认不认得出来。 */
class IdTrailTest {
    private static final UUID ALEX = UUID.randomUUID();
    private static final UUID STEVE = UUID.randomUUID();
    private static final UUID DRAFT = UUID.randomUUID();
    private static final UUID PIECE = UUID.randomUUID();
    private static final UUID DRAFT2 = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID();

    @Test
    void nothingIsAcceptedBeforeAnySave() {
        IdTrail trail = new IdTrail();
        assertFalse(trail.sameScore(ALEX, null, DRAFT));
        assertFalse(trail.sameScore(ALEX, DRAFT, PIECE));
        assertFalse(trail.sameScore(ALEX, DRAFT, null));
    }

    @Test
    void afterTheFirstSaveOfANewScoreASaveWithoutAnIdIsStillThatScore() {
        IdTrail trail = new IdTrail();
        trail.saved(ALEX, null, DRAFT);
        assertTrue(trail.sameScore(ALEX, null, DRAFT));
        // 手里换成了别的谱子（编号不是刚换上去的那个），或者手里那张没有编号：不认
        assertFalse(trail.sameScore(ALEX, null, OTHER));
        assertFalse(trail.sameScore(ALEX, null, null));
        // 没用过的编号不认
        assertFalse(trail.sameScore(ALEX, OTHER, DRAFT));
    }

    @Test
    void afterSigningASaveWithTheDraftIdIsStillThatScore() {
        IdTrail trail = new IdTrail();
        trail.saved(ALEX, DRAFT, PIECE);
        assertTrue(trail.sameScore(ALEX, DRAFT, PIECE));
        assertFalse(trail.sameScore(ALEX, null, PIECE), "这张谱子一开始就有编号");
        assertFalse(trail.sameScore(ALEX, DRAFT, OTHER));
        assertFalse(trail.sameScore(ALEX, OTHER, PIECE));
    }

    @Test
    void severalChangesInARowAreAllRemembered() {
        IdTrail trail = new IdTrail();
        trail.saved(ALEX, null, DRAFT);   // 新谱第一次保存
        trail.saved(ALEX, DRAFT, PIECE);  // 署名
        trail.saved(ALEX, PIECE, DRAFT2); // 署名后又改了再保存
        assertTrue(trail.sameScore(ALEX, null, DRAFT2));
        assertTrue(trail.sameScore(ALEX, DRAFT, DRAFT2));
        assertTrue(trail.sameScore(ALEX, PIECE, DRAFT2));
        // 物品已经不是中间那些编号了
        assertFalse(trail.sameScore(ALEX, DRAFT, PIECE));
        assertFalse(trail.sameScore(ALEX, null, DRAFT));
    }

    @Test
    void aSaveThatKeepsTheIdChangesNothing() {
        IdTrail trail = new IdTrail();
        trail.saved(ALEX, DRAFT, PIECE);
        trail.saved(ALEX, PIECE, PIECE);
        assertTrue(trail.sameScore(ALEX, DRAFT, PIECE));
    }

    @Test
    void goingBackToAnEarlierIdWorks() {
        IdTrail trail = new IdTrail();
        trail.saved(ALEX, PIECE, DRAFT); // 改了署过名的谱子
        trail.saved(ALEX, DRAFT, PIECE); // 更新回那一首
        assertTrue(trail.sameScore(ALEX, DRAFT, PIECE));
        assertFalse(trail.sameScore(ALEX, PIECE, DRAFT));
    }

    @Test
    void aSaveOfAnotherScoreStartsOver() {
        IdTrail trail = new IdTrail();
        trail.saved(ALEX, DRAFT, PIECE);
        trail.saved(ALEX, null, OTHER); // 另一张新谱（保存前的编号接不上）
        assertTrue(trail.sameScore(ALEX, null, OTHER));
        assertFalse(trail.sameScore(ALEX, DRAFT, PIECE), "上一张的记录不留");
        assertFalse(trail.sameScore(ALEX, DRAFT, OTHER));
    }

    @Test
    void openingTheEditorAgainForgets() {
        IdTrail trail = new IdTrail();
        trail.saved(ALEX, null, DRAFT);
        trail.forget(ALEX);
        assertFalse(trail.sameScore(ALEX, null, DRAFT));
        trail.forget(ALEX); // 没有记录时也不出错
    }

    @Test
    void eachPlayerHasTheirOwn() {
        IdTrail trail = new IdTrail();
        trail.saved(ALEX, null, DRAFT);
        trail.saved(STEVE, OTHER, PIECE);
        assertTrue(trail.sameScore(ALEX, null, DRAFT));
        assertTrue(trail.sameScore(STEVE, OTHER, PIECE));
        assertFalse(trail.sameScore(STEVE, null, DRAFT));
        assertFalse(trail.sameScore(ALEX, OTHER, PIECE));
        trail.forget(ALEX);
        assertTrue(trail.sameScore(STEVE, OTHER, PIECE));
    }

    @Test
    void theNewIdIsRequired() {
        IdTrail trail = new IdTrail();
        assertThrows(NullPointerException.class, () -> trail.saved(ALEX, DRAFT, null));
        assertThrows(NullPointerException.class, () -> trail.saved(null, DRAFT, PIECE));
    }
}
