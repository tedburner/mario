package com.mario.assistant;

import com.mario.assistant.domain.forest.ForestTaskProgress;

import org.junit.Test;
import static org.junit.Assert.*;

/** 任务台账：完成/未确认判定与领取重试预算。 */
public class ForestTaskProgressTest {

    @Test public void doneTaskIsSettled() {
        ForestTaskProgress progress = new ForestTaskProgress();
        progress.markDone("逛支付宝会员中心");
        assertTrue(progress.isDone("逛支付宝会员中心"));
        assertTrue(progress.isSettled("逛支付宝会员中心"));
        assertEquals(1, progress.doneCount());
    }

    @Test public void stuckTaskIsSettledButNotDone() {
        ForestTaskProgress progress = new ForestTaskProgress();
        progress.markStuck("玩一玩森林乐消消");
        assertTrue(progress.isStuck("玩一玩森林乐消消"));
        assertTrue(progress.isSettled("玩一玩森林乐消消"));
        assertFalse(progress.isDone("玩一玩森林乐消消"));
        assertEquals(0, progress.doneCount());
        assertEquals(1, progress.stuckCount());
    }

    @Test public void unknownTaskIsNotSettled() {
        ForestTaskProgress progress = new ForestTaskProgress();
        assertFalse(progress.isSettled("与兵马俑共守青绿"));
        assertFalse(progress.isSettled(null));
    }

    @Test public void laterDoneOverridesEarlierStuck() {
        ForestTaskProgress progress = new ForestTaskProgress();
        progress.markStuck("逛惊喜市集领红包");
        progress.markDone("逛惊喜市集领红包");
        assertTrue(progress.isDone("逛惊喜市集领红包"));
        assertFalse(progress.isStuck("逛惊喜市集领红包"));
        assertEquals(1, progress.doneCount());
        assertEquals(0, progress.stuckCount());
    }

    @Test public void laterStuckDropsEarlierDone() {
        ForestTaskProgress progress = new ForestTaskProgress();
        progress.markDone("登录灵光识别得能量");
        progress.markStuck("登录灵光识别得能量");
        assertFalse(progress.isDone("登录灵光识别得能量"));
        assertTrue(progress.isStuck("登录灵光识别得能量"));
    }

    @Test public void claimRetryStopsAtBudget() {
        ForestTaskProgress progress = new ForestTaskProgress();
        assertTrue(progress.canRetryClaim("逛一逛芝麻攒粒攻略"));
        assertEquals(1, progress.recordClaimFailure("逛一逛芝麻攒粒攻略"));
        assertTrue(progress.canRetryClaim("逛一逛芝麻攒粒攻略"));
        assertEquals(2, progress.recordClaimFailure("逛一逛芝麻攒粒攻略"));
        assertFalse(progress.canRetryClaim("逛一逛芝麻攒粒攻略"));
        assertEquals(ForestTaskProgress.MAX_CLAIM_FAILURES, 2);
    }

    @Test public void claimFailureIsTrackedPerTitle() {
        ForestTaskProgress progress = new ForestTaskProgress();
        progress.recordClaimFailure("A");
        assertTrue(progress.canRetryClaim("B"));
        assertEquals(0, progress.claimFailures("B"));
    }

    /**
     * 真机 11-25/11-27：玩一玩类小游戏首次浏览不够（按钮仍「去看看」），
     * 台账允许再浏览一次；第二次仍不变就按「未确认」收尾。
     */
    @Test public void gameBrowseRetryStopsAtBudget() {
        ForestTaskProgress progress = new ForestTaskProgress();
        assertTrue(progress.canRetryBrowse("玩一玩青云诀之伏魔"));
        assertEquals(1, progress.recordBrowseFailure("玩一玩青云诀之伏魔"));
        assertFalse(progress.canRetryBrowse("玩一玩青云诀之伏魔"));
        assertEquals(2, progress.recordBrowseFailure("玩一玩青云诀之伏魔"));
        assertEquals(ForestTaskProgress.MAX_BROWSE_FAILURES, 1);
    }

    @Test public void browseFailureIsTrackedPerTitleAndClearedOnDone() {
        ForestTaskProgress progress = new ForestTaskProgress();
        progress.recordBrowseFailure("玩一玩青云诀之伏魔");
        assertTrue(progress.canRetryBrowse("玩一玩几何王国"));
        assertEquals(0, progress.browseFailures("玩一玩几何王国"));
        progress.markDone("玩一玩青云诀之伏魔");
        assertTrue(progress.canRetryBrowse("玩一玩青云诀之伏魔"));
    }

    /** 行变「去抽奖」重新纳入执行时，浏览失败计数一并清零，重开一轮浏览预算。 */
    @Test public void clearedSettledResetsBrowseFailures() {
        ForestTaskProgress progress = new ForestTaskProgress();
        progress.recordBrowseFailure("玩一玩森林乐消消");
        progress.clearSettled("玩一玩森林乐消消");
        assertTrue(progress.canRetryBrowse("玩一玩森林乐消消"));
        assertEquals(0, progress.browseFailures("玩一玩森林乐消消"));
    }

    @Test public void summaryWithoutStuckOnlyCountsDone() {
        ForestTaskProgress progress = new ForestTaskProgress();
        progress.markDone("A");
        progress.markDone("B");
        assertEquals("完成 2 项", progress.summary());
    }

    @Test public void summaryListsUnconfirmedTitles() {
        ForestTaskProgress progress = new ForestTaskProgress();
        progress.markDone("A");
        progress.markStuck("玩一玩森林乐消消");
        String summary = progress.summary();
        assertTrue(summary.startsWith("完成 1 项；未确认 1 项："));
        assertTrue(summary.contains("玩一玩森林乐消消"));
    }

    @Test public void summaryTruncatesLongStuckList() {
        ForestTaskProgress progress = new ForestTaskProgress();
        for (String title : new String[]{"A", "B", "C", "D", "E"}) progress.markStuck(title);
        String summary = progress.summary();
        assertTrue(summary.contains("未确认 5 项"));
        assertTrue(summary.contains("等 5 项"));
        assertFalse(summary.contains("E"));
    }

    @Test public void clearedStuckTaskBecomesActionableAgain() {
        ForestTaskProgress progress = new ForestTaskProgress();
        progress.markStuck("玩一玩森林乐消消");
        assertTrue(progress.isSettled("玩一玩森林乐消消"));
        progress.clearStuck("玩一玩森林乐消消");
        assertFalse(progress.isStuck("玩一玩森林乐消消"));
        assertFalse(progress.isSettled("玩一玩森林乐消消"));
        assertEquals(0, progress.stuckCount());
    }

    /**
     * 真机 2026-11-10：浏览完行会先消失（记已完成），过一会儿又带着「立即领取」回来。
     * 不清掉 done 就再也不会去领。
     */
    @Test public void clearedSettledTaskCanBeClaimedAgain() {
        ForestTaskProgress progress = new ForestTaskProgress();
        progress.markDone("逛森林集市得能量");
        assertTrue(progress.isSettled("逛森林集市得能量"));
        progress.clearSettled("逛森林集市得能量");
        assertFalse(progress.isSettled("逛森林集市得能量"));
        assertEquals(0, progress.doneCount());
    }

    /**
     * 真机 12-26：「森林广场」按「去看看」做完两轮记完成（ROUNDS_DONE），随后行上变成「去践行」新任务，
     * 台账按标题结算导致整行漏做。只有按钮换成另一种可点入口才算新阶段；同一入口不重开。
     */
    @Test public void doneRowWithDifferentCtaCountsAsNewTaskPhase() {
        ForestTaskProgress progress = new ForestTaskProgress();
        progress.markDone("森林广场", "去看看");
        assertTrue(progress.doneWithDifferentCta("森林广场", "去践行"));
        // 可重复任务仍挂同一个入口：不能重开，否则无限打转
        assertFalse(progress.doneWithDifferentCta("森林广场", "去看看"));
        // 未判完成的标题不适用
        progress.markDone("重新加载", "去抽奖");
        progress.clearSettled("重新加载");
        assertFalse(progress.doneWithDifferentCta("重新加载", "去支持"));
        // 未记录完成时按钮的旧调用（markDone(title)）保守不重开
        progress.markDone("旧任务");
        assertFalse(progress.doneWithDifferentCta("旧任务", "去看看"));
    }

    @Test public void blankTitleIsIgnored() {
        ForestTaskProgress progress = new ForestTaskProgress();
        progress.markDone(null);
        progress.markDone("  ");
        progress.markStuck("");
        assertEquals(0, progress.doneCount());
        assertEquals(0, progress.stuckCount());
        assertEquals(0, progress.recordClaimFailure(null));
    }
}
