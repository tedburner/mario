package com.mario.assistant;

import com.mario.assistant.domain.forest.LotteryPagePolicy;
import com.mario.assistant.domain.forest.LotteryPagePolicy.Action;

import org.junit.Test;
import static org.junit.Assert.*;

/** 奖励页抽奖弹窗的单帧决策：弹窗背后透着奖励页锚点，读得到奖励页不等于弹窗已关。 */
public class LotteryPagePolicyTest {
    private static Action step1(long sinceTapMs, boolean collect, boolean draw, boolean sheet) {
        return LotteryPagePolicy.decide(1, sinceTapMs, draw, collect, false, sheet, true);
    }

    /**
     * 真机 12-26 11:38 与六周里另外 18 次：点「立即抽奖」后 2~5 秒那一帧 OCR 还没读出「收下奖励」，
     * 却透过遮罩读到「任务进度」，被判成「奖励已触发」回到任务阶段，结果层吞掉后面全部点击。
     * 正常 197 次都在 4 秒内读出「收下奖励」。
     */
    @Test public void waitsForResultBeforeTrustingRewardSheetBehindOverlay() {
        assertEquals(Action.WAIT, step1(2000, false, false, true));
        assertEquals(Action.WAIT, step1(2400, false, false, true));
        assertEquals(Action.WAIT, step1(LotteryPagePolicy.RESULT_WAIT_MS - 1, false, false, true));
        // 时限取值依据：真机点抽奖→读出「收下奖励」最大 4.0 秒
        assertTrue(LotteryPagePolicy.RESULT_WAIT_MS >= 2 * 4000L);
    }

    @Test public void resultIsCollectedAsSoonAsItIsReadable() {
        assertEquals(Action.TAP_COLLECT, step1(1500, true, false, true));
        assertEquals(Action.TAP_COLLECT, step1(9000, true, false, true));
        assertEquals(Action.TAP_KNOW, LotteryPagePolicy.decide(1, 1500, false, false, true, true, true));
        // 结果层与「立即抽奖」同帧读到（旧帧残影）：先收结果
        assertEquals(Action.TAP_COLLECT, step1(1500, true, true, true));
    }

    /** 等满仍停在抽奖页：首次点击没生效，补点一次；补点额度用完交给失败出口。 */
    @Test public void retapsDrawOnceAfterWaitWhenLotteryPageIsStillThere() {
        assertEquals(Action.TAP_DRAW, step1(LotteryPagePolicy.RESULT_WAIT_MS, false, true, true));
        assertEquals(Action.TAP_DRAW, step1(LotteryPagePolicy.RESULT_WAIT_MS, false, true, false));
        assertEquals(Action.UNRECOGNIZED, LotteryPagePolicy.decide(
                1, LotteryPagePolicy.RESULT_WAIT_MS, true, false, false, true, false));
        // 没到时限即使还看得到「立即抽奖」也不补点：抽奖动画期间按钮可能仍在屏上
        assertEquals(Action.WAIT, step1(4000, false, true, true));
    }

    @Test public void afterWaitFallsBackToRewardSheetWhenNothingElseIsThere() {
        assertEquals(Action.BACK_TO_TASKS, step1(LotteryPagePolicy.RESULT_WAIT_MS, false, false, true));
        assertEquals(Action.UNRECOGNIZED, step1(LotteryPagePolicy.RESULT_WAIT_MS, false, false, false));
    }

    @Test public void step0TapsWhicheverLotteryButtonIsVisible() {
        assertTrue(LotteryPagePolicy.decide(0, 1500, true, false, false, true, true) == Action.TAP_DRAW);
        assertTrue(LotteryPagePolicy.decide(0, 1500, false, true, false, true, true) == Action.TAP_COLLECT);
        assertTrue(LotteryPagePolicy.decide(0, 1500, false, false, true, true, true) == Action.TAP_KNOW);
        // 还没点过任何东西就读到奖励页：确实没有弹窗，直接回去
        assertTrue(LotteryPagePolicy.decide(0, 1500, false, false, false, true, true) == Action.BACK_TO_TASKS);
        assertTrue(LotteryPagePolicy.decide(0, 1500, false, false, false, false, true) == Action.UNRECOGNIZED);
    }

    /** 点过「收下奖励」：按钮还在说明没点动，再点；按钮没了且读到奖励页才算收下。 */
    @Test public void collectedOnlyOnceTheButtonIsGone() {
        assertTrue(LotteryPagePolicy.decide(2, 1500, false, true, false, true, true) == Action.TAP_COLLECT);
        assertTrue(LotteryPagePolicy.decide(2, 1500, false, false, false, true, true) == Action.BACK_TO_TASKS);
        assertTrue(LotteryPagePolicy.decide(2, 3000, false, false, false, false, true) == Action.WAIT);
        assertEquals(Action.RECOVER, LotteryPagePolicy.decide(
                2, LotteryPagePolicy.COLLECT_SETTLE_MS + 1, false, false, false, false, true));
    }
}
