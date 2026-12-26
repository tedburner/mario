package com.mario.assistant.domain.forest;

/**
 * 奖励页抽奖弹窗的单帧决策。弹窗是画布渲染的，无障碍树里只有底下的奖励页，只能靠 OCR；
 * 弹窗背后还透着奖励页的锚点文本（今日累计奖励/任务进度/更多任务），所以「读到奖励页」不等于「弹窗已关」。
 *
 * <p>步骤：0 = 找「立即抽奖」；1 = 已点抽奖、等结果层；2 = 已点「收下奖励」、确认回到奖励页。
 */
public final class LotteryPagePolicy {
    /**
     * 点「立即抽奖」后至少等这么久才允许「已回奖励页」的判定。抽奖动画期间的那一帧 OCR 读不到
     * 「收下奖励」，却能读到遮罩背后的奖励页锚点。真机 11-12～12-26：216 次点抽奖里 197 次在
     * 中位 2.0s、最大 4.0s 读到「收下奖励」；其余 19 次（2~5s 那一帧）提前判定「奖励已触发」回到任务阶段，
     * 结果层留在屏上吞掉后面所有点击（12-23 与 12-26 都是「重新加载、森林广场、公益林」整组未确认）。
     */
    public static final long RESULT_WAIT_MS = 8000;
    /** 点「收下奖励」后这么久还没回到奖励页：交给通用恢复重开奖励弹窗。 */
    public static final long COLLECT_SETTLE_MS = 4000;

    public enum Action {
        /** 本帧不动作，等下一帧。 */
        WAIT,
        TAP_DRAW,
        TAP_COLLECT,
        TAP_KNOW,
        /** 奖励页已露出来（或确认没有弹窗），回找任务阶段。 */
        BACK_TO_TASKS,
        /** 点过「收下奖励」却迟迟没回到奖励页。 */
        RECOVER,
        /** 超过等待时限仍什么都没认出来；由调用方按次数/时限走失败出口。 */
        UNRECOGNIZED
    }

    private LotteryPagePolicy() { }

    /**
     * @param step             当前步骤 0/1/2
     * @param sinceTapMs       距本步骤上一次点击的毫秒数
     * @param retryDrawAllowed 步骤 1 等满后是否还允许补点一次「立即抽奖」（调用方计数，防无限补点）
     */
    public static Action decide(int step, long sinceTapMs, boolean drawVisible, boolean collectVisible,
                                boolean knowVisible, boolean rewardSheetVisible, boolean retryDrawAllowed) {
        if (step == 0) {
            if (drawVisible) return Action.TAP_DRAW;
            if (collectVisible) return Action.TAP_COLLECT;
            if (knowVisible) return Action.TAP_KNOW;
            return rewardSheetVisible ? Action.BACK_TO_TASKS : Action.UNRECOGNIZED;
        }
        if (step == 1) {
            if (collectVisible) return Action.TAP_COLLECT;
            if (knowVisible) return Action.TAP_KNOW;
            // 结果层还没出来（或没读到）之前，遮罩背后的奖励页锚点不能当作「已回奖励页」。
            if (sinceTapMs < RESULT_WAIT_MS) return Action.WAIT;
            // 等满仍在抽奖页：首次点击没生效，补点一次；补点额度用完就交给失败出口。
            if (drawVisible) return retryDrawAllowed ? Action.TAP_DRAW : Action.UNRECOGNIZED;
            return rewardSheetVisible ? Action.BACK_TO_TASKS : Action.UNRECOGNIZED;
        }
        if (collectVisible) return Action.TAP_COLLECT;
        if (rewardSheetVisible) return Action.BACK_TO_TASKS;
        return sinceTapMs > COLLECT_SETTLE_MS ? Action.RECOVER : Action.WAIT;
    }
}
