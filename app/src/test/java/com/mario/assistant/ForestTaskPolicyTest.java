package com.mario.assistant;

import com.mario.assistant.domain.forest.ForestTask;
import com.mario.assistant.domain.forest.ForestTaskPolicy;
import com.mario.assistant.domain.forest.ForestTaskPolicy.AfterReturn;
import com.mario.assistant.domain.forest.ForestTaskProgress;

import org.junit.Test;
import static org.junit.Assert.*;

public class ForestTaskPolicyTest {
    private static final ForestTaskPolicy.Installed INSTALLED = pkg ->
            ForestTaskPolicy.ALIPAY.equals(pkg)
                    || "com.sankuai.meituan".equals(pkg)
                    || "com.taobao.taobao".equals(pkg);

    @Test public void skipsThirdPartyAppThatIsNotInstalled() {
        ForestTaskPolicy.Decision d = ForestTaskPolicy.decide(
                "去书旗看书追剧", "逛一逛", "", pkg -> false);
        assertEquals(ForestTask.Kind.SKIP, d.kind);
        assertTrue(d.reason.contains("未安装"));
    }

    @Test public void allowsInstalledThirdPartyApp() {
        ForestTaskPolicy.Decision d = ForestTaskPolicy.decide(
                "逛一逛美团视频", "去看看", "", INSTALLED);
        assertEquals(ForestTask.Kind.BROWSE, d.kind);
        assertEquals("com.sankuai.meituan", d.targetPackage);
        assertFalse(d.observeThirdParty);
    }

    @Test public void unknownThirdPartyIsObservedInsteadOfSkipped() {
        ForestTaskPolicy.Decision d = ForestTaskPolicy.decide(
                "逛惊喜市集领红包", "去看看", "", INSTALLED);
        assertEquals(ForestTask.Kind.BROWSE, d.kind);
        assertNull(d.targetPackage);
        assertTrue(d.observeThirdParty);
    }

    @Test public void alipayInternalTaskIsMappedToAlipay() {
        assertEquals(ForestTaskPolicy.ALIPAY, ForestTaskPolicy.decide(
                "逛支付宝会员中心", "逛一逛", "", INSTALLED).targetPackage);
        assertEquals(ForestTaskPolicy.ALIPAY, ForestTaskPolicy.decide(
                "来淘金币狂享20亿", "逛一逛", "", INSTALLED).targetPackage);
        assertEquals(ForestTaskPolicy.ALIPAY, ForestTaskPolicy.decide(
                "玩一玩森林乐消消", "去看看", "", INSTALLED).targetPackage);
    }

    @Test public void claimCtaIsClaimKind() {
        ForestTaskPolicy.Decision d = ForestTaskPolicy.decide(
                "逛农场得落叶肥料", "去领取", "", INSTALLED);
        assertEquals(ForestTask.Kind.CLAIM, d.kind);
    }

    @Test public void doneCtaIsNotActionable() {
        ForestTaskPolicy.Decision d = ForestTaskPolicy.decide(
                "连续7天收自己能量", "今日完成", "", INSTALLED);
        assertEquals(ForestTask.Kind.DONE, d.kind);
        assertFalse(d.kind == ForestTask.Kind.BROWSE || d.kind == ForestTask.Kind.CLAIM);
    }

    @Test public void skipsInsuranceFormAndTransactions() {
        assertEquals(ForestTask.Kind.SKIP, ForestTaskPolicy.decide(
                "给孩子添加1份保障", "去完成", "", INSTALLED).kind);
        assertEquals(ForestTask.Kind.SKIP, ForestTaskPolicy.decide(
                "生活缴费 每笔262g", "", "", INSTALLED).kind);
        assertEquals(ForestTask.Kind.SKIP, ForestTaskPolicy.decide(
                "地铁出行 每笔52g", "", "", INSTALLED).kind);
        assertEquals(ForestTask.Kind.SKIP, ForestTaskPolicy.decide(
                "ETC缴费 每笔23g", "", "", INSTALLED).kind);
        assertEquals(ForestTask.Kind.SKIP, ForestTaskPolicy.decide(
                "网购火车票 每笔136g", "", "", INSTALLED).kind);
    }

    @Test public void skipsResourceSpendAndLevelPassTasks() {
        assertEquals(ForestTask.Kind.SKIP, ForestTaskPolicy.decide(
                "玩灵画师消耗30个包子得2次机会", "马上玩", "", INSTALLED).kind);
        assertEquals(ForestTask.Kind.SKIP, ForestTaskPolicy.decide(
                "通过1关一步两步可得2次机会", "马上玩", "", INSTALLED).kind);
    }

    /**
     * 真机 2026-12-28 奖励页：「给孩子添加1份保障 / 去完成」「添加小荷包能量插件 / 去完成」。
     * 即使按钮是「去完成」，保险/小荷包类涉及开通、保障与授权，按标题关键词整类跳过。
     */
    @Test public void skipsInsuranceAndBudgetPlanTopics() {
        assertEquals(ForestTask.Kind.SKIP, ForestTaskPolicy.decide(
                "车险双11查报价抽大奖", "去看看", "", INSTALLED).kind);
        assertEquals(ForestTask.Kind.SKIP, ForestTaskPolicy.decide(
                "西湖益联保启动参保", "去看看", "", INSTALLED).kind);
        assertEquals(ForestTask.Kind.SKIP, ForestTaskPolicy.decide(
                "车险双11查报价抽大奖", "去完成", "", INSTALLED).kind);
        assertEquals(ForestTask.Kind.SKIP, ForestTaskPolicy.decide(
                "开通小荷包领能量", "去完成", "", INSTALLED).kind);
    }

    /** 「去完成」不再一律跳过：落地页只停留浏览，不点任何按钮。 */
    @Test public void goCompleteIsBrowsed() {
        assertEquals(ForestTask.Kind.BROWSE, ForestTaskPolicy.decide(
                "登录灵光识别得能量", "去完成", "", INSTALLED).kind);
    }

    /** 真机 2026-11-10 奖励页：玩一玩森林乐消消 的按钮是「去抽奖」，之前整行解析不出来。 */
    @Test public void drawCtaIsDrawKind() {
        assertEquals(ForestTask.Kind.DRAW, ForestTaskPolicy.decide(
                "玩一玩森林乐消消", "去抽奖", "x1", INSTALLED).kind);
        assertEquals(ForestTask.Kind.DRAW, ForestTaskPolicy.decide(
                "森林寻宝", "立即抽奖", "", INSTALLED).kind);
        assertTrue(ForestTaskPolicy.decide(
                "玩一玩森林乐消消", "去抽奖", "x1", INSTALLED).kind
                == ForestTask.Kind.DRAW);
    }

    /** 真机 2026-11-10 奖励页：去守护古树得奖励 的按钮是「去守护」。 */
    @Test public void guardAndMarketCtasAreBrowsed() {
        assertEquals(ForestTask.Kind.BROWSE, ForestTaskPolicy.decide(
                "去守护古树得奖励", "去守护", "+10g", INSTALLED).kind);
        assertEquals(ForestTask.Kind.BROWSE, ForestTaskPolicy.decide(
                "逛蚂蚁森林集市得能量", "去逛逛", "", INSTALLED).kind);
        assertEquals(ForestTask.Kind.BROWSE, ForestTaskPolicy.decide(
                "逛蚂蚁森林集市得能量", "去逛集市", "", INSTALLED).kind);
    }

    /** 下单/支付类入口即使标题看着正常也不做。 */
    @Test public void transactionCtaIsSkipped() {
        assertEquals(ForestTask.Kind.SKIP, ForestTaskPolicy.decide(
                "去旧衣回收,领一棵梭梭", "去下单", "+30g", INSTALLED).kind);
        assertEquals(ForestTask.Kind.SKIP, ForestTaskPolicy.decide(
                "逛会场领红包", "去购买", "", INSTALLED).kind);
    }

    /** 真机 11-22/23/26/27 四轮 0 完成：小荷包插件需手动加桌面插件，两种点击都不跳转。 */
    @Test public void skipsPluginInstallRow() {
        ForestTaskPolicy.Decision d = ForestTaskPolicy.decide(
                "添加小荷包能量插件", "去完成", "", INSTALLED);
        assertEquals(ForestTask.Kind.SKIP, d.kind);
        assertEquals("标题命中跳过规则", d.reason);
    }

    /**
     * 真机 12-03～12-26：「录1条乡音,保护家乡话」22 次 0 完成（要录音）；「去百度看蚂蚁森林」5 次 0 完成
     * 且落地页吞返回键。其余含「百度」的普通浏览行不受影响。
     */
    @Test public void skipsRowsThatNeverCompleteByBrowsing() {
        assertEquals(ForestTask.Kind.SKIP, ForestTaskPolicy.decide(
                "录1条乡音,保护家乡话", "去完成", "", INSTALLED).kind);
        assertEquals(ForestTask.Kind.SKIP, ForestTaskPolicy.decide(
                "去百度看蚂蚁森林", "去看看", "", INSTALLED).kind);
        assertEquals(ForestTask.Kind.BROWSE, ForestTaskPolicy.decide(
                "去百度地图领红包", "去看看", "", pkg -> true).kind);
    }

    /**
     * 真机 12-26：抽奖成功后行变回「去看看」，被记成「抽奖入口后仍可点击，准备重试（第 1 次）」。
     * 只有行上还是同一类入口才算点击没生效。
     */
    @Test public void entryClickCountsAsFailureOnlyWhileSameEntryRemains() {
        // 点了领取没生效：行还是「立即领取」
        assertTrue(ForestTaskPolicy.entryClickFailed(false, ForestTask.Kind.CLAIM));
        assertTrue(ForestTaskPolicy.entryClickFailed(true, ForestTask.Kind.DRAW));
        // 领取成功后变「去抽奖」、抽奖成功后变回「去看看」：都是后续动作
        assertFalse(ForestTaskPolicy.entryClickFailed(false, ForestTask.Kind.DRAW));
        assertFalse(ForestTaskPolicy.entryClickFailed(true, ForestTask.Kind.BROWSE));
        assertFalse(ForestTaskPolicy.entryClickFailed(false, ForestTask.Kind.BROWSE));
    }

    /** 真机 12-26：「重新加载」「公益林」领取/抽奖都成功、行变回「去看看」，收尾却被记成「未确认完成」。 */
    @Test public void settlesRowByWhatItShowsAfterTheClick() {
        ForestTask.Kind BROWSE = ForestTask.Kind.BROWSE, CLAIM = ForestTask.Kind.CLAIM, DRAW = ForestTask.Kind.DRAW;
        int max = ForestTaskProgress.MAX_BROWSE_FAILURES;
        // 行在视口内且已不可点：完成
        assertEquals(AfterReturn.DONE, ForestTaskPolicy.afterReturn(true, false, false, false, null, 0));
        // 普通浏览后行仍是「去看看」：预算内再给一次，预算用完记未确认
        assertEquals(AfterReturn.BROWSE_RETRY, ForestTaskPolicy.afterReturn(true, true, false, false, BROWSE, 0));
        assertEquals(AfterReturn.STUCK, ForestTaskPolicy.afterReturn(true, true, false, false, BROWSE, max));
        // 浏览完行变「立即领取」/「去抽奖」，或领取完变「去抽奖」：后续动作
        assertEquals(AfterReturn.NEXT_STEP, ForestTaskPolicy.afterReturn(true, true, false, false, CLAIM, 0));
        assertEquals(AfterReturn.NEXT_STEP, ForestTaskPolicy.afterReturn(true, true, false, false, DRAW, 0));
        assertEquals(AfterReturn.NEXT_STEP, ForestTaskPolicy.afterReturn(true, true, true, false, DRAW, 0));
        // 领取/抽奖入口点了没生效
        assertEquals(AfterReturn.ENTRY_FAILED, ForestTaskPolicy.afterReturn(true, true, true, false, CLAIM, 0));
        assertEquals(AfterReturn.ENTRY_FAILED, ForestTaskPolicy.afterReturn(true, true, true, true, DRAW, 0));
        // 领取/抽奖成功后行变回「去看看」：可重复任务的新一轮，不是失败；预算用完按完成收尾
        assertEquals(AfterReturn.ROUND_AGAIN, ForestTaskPolicy.afterReturn(true, true, true, true, BROWSE, 0));
        assertEquals(AfterReturn.ROUND_AGAIN, ForestTaskPolicy.afterReturn(true, true, true, false, BROWSE, 0));
        assertEquals(AfterReturn.ROUNDS_DONE, ForestTaskPolicy.afterReturn(true, true, true, true, BROWSE, max));
        assertEquals(AfterReturn.ROUNDS_DONE, ForestTaskPolicy.afterReturn(true, true, true, false, BROWSE, max));
    }

    /**
     * 真机 12-26：恢复路径重开奖励弹窗把列表滚回顶部，「417天」不在当前视口就被记成已完成，
     * 9 分钟后同一行还挂着「去保护」。当前帧没看见 ≠ 行消失 ≠ 完成。
     */
    @Test public void rowOutOfViewportIsNotTreatedAsDone() {
        ForestTask.Kind BROWSE = ForestTask.Kind.BROWSE, CLAIM = ForestTask.Kind.CLAIM;
        assertEquals(AfterReturn.UNVERIFIED,
                ForestTaskPolicy.afterReturn(false, false, false, false, null, 0));
        assertEquals(AfterReturn.UNVERIFIED,
                ForestTaskPolicy.afterReturn(false, false, false, false, BROWSE, 0));
        assertEquals(AfterReturn.UNVERIFIED,
                ForestTaskPolicy.afterReturn(false, false, true, false, CLAIM, 0));
        // 别的结算不受影响
        assertEquals(AfterReturn.DONE,
                ForestTaskPolicy.afterReturn(true, false, false, false, null, 0));
    }

    /**
     * 真机 12-26：奖励页里的进度碎片与 PK 横幅不是任务行：
     * 「417天/去保护」「153.5g12天/去领取」「376.5g13天/去看看」「当前落后快去赚能量反超吧/逛一逛」。
     */
    @Test public void skipsProgressFragmentsAndBannerRows() {
        assertEquals(ForestTask.Kind.SKIP, ForestTaskPolicy.decide(
                "417天", "去保护", "", INSTALLED).kind);
        assertEquals(ForestTask.Kind.SKIP, ForestTaskPolicy.decide(
                "153.5g12天", "去领取", "", INSTALLED).kind);
        assertEquals(ForestTask.Kind.SKIP, ForestTaskPolicy.decide(
                "376.5g13天", "去看看", "", INSTALLED).kind);
        assertEquals(ForestTask.Kind.SKIP, ForestTaskPolicy.decide(
                "当前落后快去赚能量反超吧", "逛一逛", "", INSTALLED).kind);
        // 真实任务标题不受碎片规则影响
        assertEquals(ForestTask.Kind.BROWSE, ForestTaskPolicy.decide(
                "连续7天收自己能量", "去看看", "", INSTALLED).kind);
    }

    /** 真机 12-25/12-26：「公益林」领完后变「去录音」，需要真的录音，浏览只会白耗 15 秒。 */
    @Test public void skipsRecordingTaskCta() {
        ForestTaskPolicy.Decision d = ForestTaskPolicy.decide(
                "公益林", "去录音", "", INSTALLED);
        assertEquals(ForestTask.Kind.SKIP, d.kind);
        assertTrue(d.reason.contains("录音"));
    }

    /** 真机 12-02 / 12-03：玩一玩落地页的 15 秒文案常晚于首次探测，首次直接按小游戏 15 秒。 */
    @Test public void gameBrowseRowsAreMarkedForGameDefault() {
        assertTrue(ForestTaskPolicy.isGameBrowse("玩一玩青云诀之伏魔"));
        assertTrue(ForestTaskPolicy.isGameBrowse("玩一玩几何王国"));
        assertFalse(ForestTaskPolicy.isGameBrowse("逛一逛菜鸟裹酱"));
        assertFalse(ForestTaskPolicy.isGameBrowse(null));
    }

    /**
     * 真机 11-28：任务访问后按钮变「继续看 / 得更多」。寻宝行的「继续看」要多段任务重进；
     * 其余行当日部分已完成，浏览只留「未确认」噪音（实测一轮 19 项），跳过。
     */
    @Test public void treasureContinueRowEntersAndOthersSkip() {
        ForestTaskPolicy.Decision treasure = ForestTaskPolicy.decide(
                "去森林寻宝抽1t能量", "继续看", "", INSTALLED);
        assertEquals(ForestTask.Kind.BROWSE, treasure.kind);
        assertEquals(ForestTaskPolicy.ALIPAY, treasure.targetPackage);

        ForestTaskPolicy.Decision member = ForestTaskPolicy.decide(
                "逛支付宝会员中心", "继续看", "", INSTALLED);
        assertEquals(ForestTask.Kind.SKIP, member.kind);
        assertTrue(member.reason.contains("当日任务已完成"));

        ForestTaskPolicy.Decision game = ForestTaskPolicy.decide(
                "玩一玩青云诀之伏魔", "得更多", "", INSTALLED);
        assertEquals(ForestTask.Kind.SKIP, game.kind);
    }
}
