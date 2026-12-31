package com.mario.assistant;

import com.mario.assistant.domain.forest.ForestTask;
import com.mario.assistant.domain.forest.ForestTaskParser;
import com.mario.assistant.domain.forest.ForestTaskPolicy;
import com.mario.assistant.domain.model.TextBlock;
import com.mario.assistant.domain.model.UiNode;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ForestTaskParserTest {
    private static final ForestTaskPolicy.Installed INSTALLED = pkg ->
            ForestTaskPolicy.ALIPAY.equals(pkg)
                    || "com.sankuai.meituan".equals(pkg)
                    || "com.taobao.taobao".equals(pkg);

    private static UiNode n(int id, String text, int l, int t, int r, int b) {
        return new UiNode(id, text, l, t, r, b, true, true);
    }

    private static List<UiNode> rewardPage() {
        List<UiNode> nodes = new ArrayList<>();
        // 行 1：逛支付宝会员中心（真机 bounds）
        nodes.add(n(0, "逛支付宝会员中心", 71, 1215, 1131, 1446));
        nodes.add(n(1, "逛支付宝会员中心", 100, 1248, 260, 1407));
        nodes.add(n(2, "逛支付宝会员中心", 282, 1287, 799, 1368));
        nodes.add(n(3, "逛一逛", 838, 1287, 1101, 1368));
        nodes.add(n(4, "+30g", 916, 1270, 1108, 1313));
        // 行 2：来淘金币狂享20亿
        nodes.add(n(5, "来淘金币狂享20亿", 71, 1446, 1131, 1677));
        nodes.add(n(6, "来淘金币狂享20亿", 100, 1478, 260, 1638));
        nodes.add(n(7, "来淘金币狂享20亿", 282, 1517, 799, 1599));
        nodes.add(n(8, "逛一逛", 838, 1517, 1101, 1599));
        nodes.add(n(9, "抽1次", 916, 1501, 1108, 1543));
        // 行 3：去书旗看书追剧（本机未安装）
        nodes.add(n(10, "去书旗看书追剧", 71, 1677, 1131, 1907));
        nodes.add(n(11, "去书旗看书追剧", 100, 1709, 260, 1868));
        nodes.add(n(12, "去书旗看书追剧", 282, 1748, 799, 1829));
        nodes.add(n(13, "逛一逛", 838, 1748, 1101, 1829));
        nodes.add(n(14, "+10g", 916, 1732, 1108, 1774));
        // 行 4：玩一玩森林乐消消
        nodes.add(n(15, "玩一玩森林乐消消", 71, 1907, 1131, 2138));
        nodes.add(n(16, "玩一玩森林乐消消", 100, 1940, 260, 2099));
        nodes.add(n(17, "玩一玩森林乐消消", 282, 1979, 799, 2060));
        nodes.add(n(18, "去看看", 838, 1979, 1101, 2060));
        nodes.add(n(19, "抽1次", 916, 1963, 1108, 2005));
        // 行 5：抽奖页式带说明的任务行
        nodes.add(n(20, "去森林市集逛一逛", 269, 2500, 884, 2574));
        nodes.add(n(21, "浏览市集15s，可得1次机会", 269, 2578, 708, 2630));
        nodes.add(n(22, "去逛逛", 923, 2526, 1118, 2604));
        // 屏外行：零 bounds，应被忽略
        nodes.add(new UiNode(23, "连续7天收自己能量", 0, 0, 0, 0, true, false));
        nodes.add(new UiNode(24, "今日完成", 0, 0, 0, 0, true, false));
        return nodes;
    }

    @Test public void parsesVisibleRowsWithoutHardcodedTitles() {
        List<ForestTask> tasks = ForestTaskParser.parse(rewardPage(), 1200, 2620, INSTALLED);
        assertEquals(5, tasks.size());
        assertEquals("逛支付宝会员中心", tasks.get(0).title);
        assertEquals("逛一逛", tasks.get(0).cta);
        assertEquals("+30g", tasks.get(0).reward);
        assertEquals(3, tasks.get(0).ctaId);
        assertEquals(ForestTask.Kind.BROWSE, tasks.get(0).kind);
        assertEquals(ForestTaskPolicy.ALIPAY, tasks.get(0).targetPackage);
    }

    @Test public void classifiesDynamicTaskListByPolicy() {
        List<ForestTask> tasks = ForestTaskParser.parse(rewardPage(), 1200, 2620, INSTALLED);
        assertEquals(ForestTask.Kind.SKIP, tasks.get(2).kind);
        assertTrue(tasks.get(2).reason.contains("未安装"));
        assertEquals(ForestTaskPolicy.ALIPAY, tasks.get(3).targetPackage);
    }

    @Test public void readsBrowseSecondsFromRowDetail() {
        List<ForestTask> tasks = ForestTaskParser.parse(rewardPage(), 1200, 2620, INSTALLED);
        ForestTask market = tasks.get(4);
        assertEquals("去森林市集逛一逛", market.title);
        assertEquals(15, market.browseSeconds());
    }

    /** 行内没有时长文案时默认 10s（2026-11-17 实测 22/22 全走默认，15s 拖爆 deadline）。 */
    @Test public void defaultsToTenSecondsWhenRowHasNoTiming() {
        ForestTask task = new ForestTask("逛支付宝会员中心", "逛一逛", "+30g", "", 0,
                0, 0, 0, 0, ForestTask.Kind.BROWSE, ForestTaskPolicy.ALIPAY, false, "");
        assertEquals(10, task.browseSeconds());
    }

    /**
     * 标题自带时长：真机 12-03 起「看15s直播」落地页读不到「浏览Ns」，首次按默认 5 秒白跑
     * （0 完成/3 次），重试 15 秒才成（6/6）。标题里的时长要先于默认值生效。
     */
    @Test public void readsBrowseSecondsFromTitleWhenRowHasNoTiming() {
        ForestTask live = new ForestTask("看15s直播", "去看看", "+10g", "", 0,
                0, 0, 0, 0, ForestTask.Kind.BROWSE, ForestTaskPolicy.ALIPAY, false, "");
        assertEquals(15, live.browseSeconds());
        ForestTask liveCn = new ForestTask("看15秒直播", "去看看", "+10g", "", 0,
                0, 0, 0, 0, ForestTask.Kind.BROWSE, ForestTaskPolicy.ALIPAY, false, "");
        assertEquals(15, liveCn.browseSeconds());
    }

    /** 行内时长仍优先于标题；标题里的数字不是「Ns/N秒」形式时不当时长用。 */
    @Test public void rowDetailWinsOverTitleAndPlainDigitsAreNotDurations() {
        ForestTask both = new ForestTask("看15s直播", "去看看", "+10g", "浏览30s", 0,
                0, 0, 0, 0, ForestTask.Kind.BROWSE, ForestTaskPolicy.ALIPAY, false, "");
        assertEquals(30, both.browseSeconds());
        ForestTask notTiming = new ForestTask("连续7天收自己能量", "今日完成", "", "", 0,
                0, 0, 0, 0, ForestTask.Kind.BROWSE, ForestTaskPolicy.ALIPAY, false, "");
        assertEquals(10, notTiming.browseSeconds());
        ForestTask pages = new ForestTask("浏览3个页面得能量", "去看看", "", "", 0,
                0, 0, 0, 0, ForestTask.Kind.BROWSE, ForestTaskPolicy.ALIPAY, false, "");
        assertEquals(10, pages.browseSeconds());
    }

    /** 真机 12-28 更多任务整列都是「继续看」：要能被解析出来并走策略跳过，而不是静默丢弃。 */
    @Test public void parsesContinueWatchingRowsAndSkipsThem() {
        List<UiNode> nodes = new ArrayList<>();
        nodes.add(n(0, "逛一逛美团视频", 282, 800, 799, 880));
        nodes.add(n(1, "继续看", 838, 800, 1101, 880));
        nodes.add(n(2, "+20g", 916, 784, 1108, 826));
        List<ForestTask> tasks = ForestTaskParser.parse(nodes, 1200, 2620, INSTALLED);
        assertEquals(1, tasks.size());
        assertEquals("逛一逛美团视频", tasks.get(0).title);
        assertEquals("继续看", tasks.get(0).cta);
        assertEquals(ForestTask.Kind.SKIP, tasks.get(0).kind);
        assertTrue(tasks.get(0).reason.contains("当日任务已完成"));
    }

    @Test public void ignoresZeroBoundsRows() {
        List<ForestTask> tasks = ForestTaskParser.parse(rewardPage(), 1200, 2620, INSTALLED);
        for (ForestTask task : tasks) {
            assertNotEquals("连续7天收自己能量", task.title);
        }
    }

    @Test public void ignoresRowsClippedByScrollViewport() {
        List<UiNode> nodes = new ArrayList<>();
        // 奖励页向上滚动后，顶部横幅后面的行坐标仍正常，但已被滚动容器裁掉
        nodes.add(new UiNode(0, "逛惊喜市集领红包", 282, 16, 799, 100, true, true, 445, 2620));
        nodes.add(new UiNode(1, "逛一逛", 838, 16, 1101, 100, true, true, 445, 2620));
        // 可见行
        nodes.add(new UiNode(2, "逛淘宝直播抢0元付定", 282, 711, 799, 793, true, true, 445, 2620));
        nodes.add(new UiNode(3, "逛一逛", 838, 711, 1101, 789, true, true, 445, 2620));
        List<ForestTask> tasks = ForestTaskParser.parse(nodes, 1200, 2670, INSTALLED);
        assertEquals(1, tasks.size());
        assertEquals("逛淘宝直播抢0元付定", tasks.get(0).title);
    }

    @Test public void rewardAndDuplicateTitleAreNotInDetail() {
        List<ForestTask> tasks = ForestTaskParser.parse(rewardPage(), 1200, 2620, INSTALLED);
        assertFalse(tasks.get(0).detail.contains("+30g"));
        assertFalse(tasks.get(0).detail.contains("逛支付宝会员中心"));
    }

    @Test public void parsesEnergyCollectActionableRow() {
        List<UiNode> nodes = new ArrayList<>();
        nodes.add(new UiNode(0, "去收一次好友能量", 282, 711, 799, 793, true, true));
        nodes.add(new UiNode(1, "去收取", 838, 711, 1101, 789, true, true));
        nodes.add(new UiNode(2, "+10g", 916, 695, 1108, 740, true, true));
        List<ForestTask> tasks = ForestTaskParser.parse(nodes, 1200, 2670, INSTALLED);
        assertEquals(1, tasks.size());
        assertEquals("去收一次好友能量", tasks.get(0).title);
        assertEquals(ForestTask.Kind.BROWSE, tasks.get(0).kind);
        assertEquals(ForestTaskPolicy.ALIPAY, tasks.get(0).targetPackage);
    }

    /** 真机 2026-11-10：奖励页顶部还有里程碑和「活力值去兑换」，它们不能当任务行点。 */
    @Test public void ignoresNodesAboveTaskProgressHeader() {
        List<UiNode> nodes = new ArrayList<>();
        nodes.add(n(0, "任务进度:", 71, 930, 250, 990));
        nodes.add(n(1, "12", 250, 930, 300, 990));
        nodes.add(n(2, "+40g立即领取", 440, 880, 620, 940));
        nodes.add(n(3, "我的活力值", 71, 460, 370, 520));
        nodes.add(n(4, "去兑换", 71, 560, 200, 620));
        nodes.add(n(5, "去守护古树得奖励", 282, 1979, 799, 2060));
        nodes.add(n(6, "去守护", 838, 1979, 1101, 2060));
        nodes.add(n(7, "+10g", 916, 1963, 1108, 2005));
        List<ForestTask> tasks = ForestTaskParser.parse(nodes, 1200, 2670, INSTALLED);
        assertEquals(1, tasks.size());
        assertEquals("去守护古树得奖励", tasks.get(0).title);
        assertEquals(ForestTask.Kind.BROWSE, tasks.get(0).kind);
    }

    /** 真机 2026-11-10 16:26：任务做满后「任务进度」变成「明天再来」，头部横幅被当成任务行点了。 */
    @Test public void headerBannerIsNotTaskAfterProgressBecomesTomorrow() {
        List<UiNode> nodes = new ArrayList<>();
        nodes.add(n(0, "今日累计奖励", 71, 900, 400, 1010));
        nodes.add(n(1, "明天再来", 71, 1000, 260, 1040));
        nodes.add(n(2, "我的活力值", 71, 500, 370, 560));
        nodes.add(n(3, "去看看", 1000, 500, 1150, 560));
        nodes.add(n(4, "2人每日得能量翻倍卡", 300, 380, 900, 440));
        nodes.add(n(5, "去看看", 1000, 380, 1150, 440));
        nodes.add(n(6, "登录灵光识别得能量", 282, 1330, 799, 1400));
        nodes.add(n(7, "去完成", 838, 1330, 1101, 1400));
        nodes.add(n(8, "+100g", 916, 1270, 1108, 1313));
        List<ForestTask> tasks = ForestTaskParser.parse(nodes, 1200, 2670, INSTALLED);
        assertEquals(1, tasks.size());
        assertEquals("登录灵光识别得能量", tasks.get(0).title);
    }

    /** 「明天再来」+ 里程碑都在、但「任务进度」已消失时，仍要挡住顶部横幅。 */
    @Test public void milestoneRowBoundsTaskListWhenProgressIsGone() {
        List<UiNode> nodes = new ArrayList<>();
        nodes.add(n(0, "明天再来", 71, 1000, 260, 1040));
        nodes.add(n(1, "+40g已领取", 440, 880, 620, 940));
        nodes.add(n(2, "2人每日得能量翻倍卡", 300, 380, 900, 440));
        nodes.add(n(3, "去看看", 1000, 380, 1150, 440));
        nodes.add(n(4, "去组队种树得森林周边", 282, 1330, 799, 1400));
        nodes.add(n(5, "立即领取", 838, 1330, 1101, 1400));
        nodes.add(n(6, "+10g", 916, 1270, 1108, 1313));
        List<ForestTask> tasks = ForestTaskParser.parse(nodes, 1200, 2670, INSTALLED);
        assertEquals(1, tasks.size());
        assertEquals("去组队种树得森林周边", tasks.get(0).title);
    }

    /** 真机 2026-11-10 16:32 滚动后行错位，抓到了「g」「--」这种碎片当标题。 */
    @Test public void ignoresFragmentTitlesFromScrollMisalignment() {
        List<UiNode> nodes = new ArrayList<>();
        nodes.add(n(0, "g", 282, 1500, 300, 1560));
        nodes.add(n(1, "去看看", 838, 1500, 1101, 1560));
        nodes.add(n(2, "--", 282, 1700, 320, 1760));
        nodes.add(n(3, "去看看", 838, 1700, 1101, 1760));
        nodes.add(n(4, "逛森林集市得能量", 282, 1900, 799, 1960));
        nodes.add(n(5, "去看看", 838, 1900, 1101, 1960));
        List<ForestTask> tasks = ForestTaskParser.parse(nodes, 1200, 2670, INSTALLED);
        assertEquals(1, tasks.size());
        assertEquals("逛森林集市得能量", tasks.get(0).title);
    }

    /** 真机 2026-11-19：任务行「去森林寻宝抽1t能量」含头部词「森林寻宝」，曾被整行误杀。 */
    @Test public void parsesTreasureHuntRowContainingHeaderWord() {
        List<UiNode> nodes = new ArrayList<>();
        nodes.add(n(0, "任务进度:", 71, 930, 250, 990));
        nodes.add(n(1, "去森林寻宝抽1t能量", 282, 1500, 799, 1580));
        nodes.add(n(2, "去参与", 838, 1500, 1101, 1580));
        nodes.add(n(3, "+10g", 916, 1484, 1108, 1528));
        List<ForestTask> tasks = ForestTaskParser.parse(nodes, 1200, 2670, INSTALLED);
        assertEquals(1, tasks.size());
        assertEquals("去森林寻宝抽1t能量", tasks.get(0).title);
        assertEquals("去参与", tasks.get(0).cta);
        assertEquals(ForestTask.Kind.BROWSE, tasks.get(0).kind);
        assertEquals(ForestTaskPolicy.ALIPAY, tasks.get(0).targetPackage);
    }

    /**
     * 真机 2026-12-31 09:57 取证：6 行真实任务的标题都是画布绘制（无节点），树上只有 CTA；
     * 左邻 ±90px 内的「重新加载」与底栏「森林广场/公益林」属于背景层（clip=0..MAX）。
     * 旧逻辑把 6 行错配成 3 个假任务、丢掉另外 3 行；OCR 配对后 6 行标题必须与截图一致。
     */
    private static final List<UiNode> REAL_12_31_NODES = new ArrayList<>();
    private static final List<TextBlock> REAL_12_31_OCR = new ArrayList<>();
    static {
        REAL_12_31_NODES.add(n(1, "任务进度:", 91, 942, 253, 997));
        REAL_12_31_NODES.add(n(2, "15", 292, 942, 331, 997));
        REAL_12_31_NODES.add(n(3, "+40g已领取", 445, 880, 627, 1001));
        // 背景层游离文字与底栏节点（clip 无约束）
        REAL_12_31_NODES.add(new UiNode(4, "重新加载", 494, 1560, 705, 1641, false, true));
        REAL_12_31_NODES.add(new UiNode(5, "森林广场", 48, 2219, 250, 2301, false, true));
        REAL_12_31_NODES.add(new UiNode(6, "公益林", 471, 2307, 689, 2564, true, true));

        String[][] ctas = {{"逛一逛", "1287"}, {"去抽奖", "1517"}, {"去看看", "1748"},
                {"去看看", "1979"}, {"去下单", "2210"}, {"去看看", "2444"}};
        String[] rewards = {"+30g", "x1", "+30g", "+10g", "+30g", "+10"};
        for (int i = 0; i < ctas.length; i++) {
            int top = Integer.parseInt(ctas[i][1]);
            REAL_12_31_NODES.add(new UiNode(10 + i, ctas[i][0], 838, top, 1098, top + 81,
                    true, true, 445, 2606));
            REAL_12_31_NODES.add(new UiNode(20 + i, rewards[i], 916, top - 17, 1108, top + 26,
                    false, true, 445, 2606));
        }
        String[] titles = {"逛支付宝会员中心", "玩一玩三国冰河时代", "逛一逛神奇海洋",
                "全新组队实物周边上线", "下单旧衣回收,就得能量", "逛一逛黄金频道"};
        int[] centers = {1327, 1558, 1788, 2019, 2250, 2483};
        for (int i = 0; i < titles.length; i++) {
            REAL_12_31_OCR.add(new TextBlock(titles[i], 282, centers[i] - 22, 700, centers[i] + 22));
        }
    }

    @Test public void pairsCanvasTitlesFromOcrAndNeverWithBackgroundNav() {
        List<ForestTask> tasks = ForestTaskParser.parse(REAL_12_31_NODES, REAL_12_31_OCR,
                1200, 2670, INSTALLED);
        assertEquals(6, tasks.size());
        assertEquals("逛支付宝会员中心", tasks.get(0).title);
        assertEquals("逛一逛", tasks.get(0).cta);
        assertEquals(ForestTask.Kind.BROWSE, tasks.get(0).kind);
        assertEquals("玩一玩三国冰河时代", tasks.get(1).title);
        assertEquals(ForestTask.Kind.DRAW, tasks.get(1).kind);
        assertEquals("逛一逛神奇海洋", tasks.get(2).title);
        assertEquals("全新组队实物周边上线", tasks.get(3).title);
        assertEquals("下单旧衣回收,就得能量", tasks.get(4).title);
        assertEquals(ForestTask.Kind.SKIP, tasks.get(4).kind);
        assertEquals("逛一逛黄金频道", tasks.get(5).title);
        assertEquals("去看看", tasks.get(5).cta);
        for (ForestTask t : tasks) {
            assertNotEquals("重新加载", t.title);
            assertNotEquals("森林广场", t.title);
            assertNotEquals("公益林", t.title);
        }
    }

    @Test public void backgroundNodesAreExcludedEvenWithoutOcr() {
        List<ForestTask> tasks = ForestTaskParser.parse(REAL_12_31_NODES, null,
                1200, 2670, INSTALLED);
        // 没有 OCR 时宁可解析不出，也绝不再拿背景底栏/游离文字冒充标题
        assertEquals(0, tasks.size());
    }

    @Test public void ocrIgnoresLeftIconNumbersAndHeaderBanner() {
        List<UiNode> nodes = new ArrayList<>();
        nodes.add(n(1, "任务进度:", 91, 942, 253, 997));
        nodes.add(new UiNode(2, "去看看", 838, 1517, 1098, 1599, true, true, 445, 2606));
        List<TextBlock> ocr = new ArrayList<>();
        ocr.add(new TextBlock("30g", 110, 1300, 190, 1350)); // 左侧圆图标里的数字
        ocr.add(new TextBlock("今日继续赚能量", 300, 1120, 600, 1170)); // 列表上方横幅，垂直距离过远
        ocr.add(new TextBlock("看15s直播得能量", 282, 1535, 660, 1580)); // 真实标题
        ocr.add(new TextBlock("x1", 916, 1501, 980, 1540)); // 右侧奖励角标
        List<ForestTask> tasks = ForestTaskParser.parse(nodes, ocr, 1200, 2670, INSTALLED);
        assertEquals(1, tasks.size());
        assertEquals("看15s直播得能量", tasks.get(0).title);
        assertEquals(15, tasks.get(0).browseSeconds());
    }

    /** 真机 12-31 10:02：列表滚到底（任务进度锚点离屏，listTop=0），背景「去保护」混进来，7 行「继续看」被分类器丢掉。 */
    @Test public void scrolledBottomListExcludesHomeCtaAndParsesContinueRows() {
        List<UiNode> nodes = new ArrayList<>();
        nodes.add(new UiNode(0, "去保护", 975, 282, 1101, 347, true, true, 0, Integer.MAX_VALUE));
        nodes.add(new UiNode(1, "422天", 390, 286, 529, 412, false, true));
        nodes.add(new UiNode(2, "继续看", 838, 1287, 1098, 1368, true, true, 445, 2606));
        nodes.add(new UiNode(3, "继续看", 838, 1748, 1098, 1829, true, true, 445, 2606));
        nodes.add(new UiNode(4, "已完成", 838, 1979, 1098, 2060, true, true, 445, 2606));
        nodes.add(n(5, "更多任务，敬请期待", 420, 2520, 800, 2570));
        List<TextBlock> ocr = new ArrayList<>();
        ocr.add(new TextBlock("422天", 390, 320, 529, 380));
        ocr.add(new TextBlock("去森林寻宝抽1t能量", 282, 1305, 720, 1350));
        ocr.add(new TextBlock("看15s直播得能量", 282, 1765, 680, 1810));
        ocr.add(new TextBlock("去收一次好友能量", 282, 1998, 660, 2042));
        List<ForestTask> tasks = ForestTaskParser.parse(nodes, ocr, 1200, 2670, INSTALLED);
        assertEquals(3, tasks.size());
        assertEquals("去森林寻宝抽1t能量", tasks.get(0).title);
        assertEquals(ForestTask.Kind.BROWSE, tasks.get(0).kind); // 寻宝继续看按策略进入
        assertEquals("看15s直播得能量", tasks.get(1).title);
        assertEquals(ForestTask.Kind.SKIP, tasks.get(1).kind); // 策略层决定跳过而非整行丢失
        assertEquals("去收一次好友能量", tasks.get(2).title);
        assertEquals(ForestTask.Kind.DONE, tasks.get(2).kind);
    }

    /** 真机 12-31 10:09 OCR：「30g」读成「300」与标题合并成「300看15s直播得能量[137,...-608,...]」。 */
    @Test public void stripsIconEnergyPrefixWhenOcrMergesCircleIntoTitle() {
        List<UiNode> nodes = new ArrayList<>();
        nodes.add(new UiNode(1, "继续看", 838, 1152, 1098, 1233, true, true, 445, 2606));
        nodes.add(new UiNode(2, "继续看", 838, 1382, 1098, 1463, true, true, 445, 2606));
        nodes.add(new UiNode(3, "继续看", 838, 1613, 1098, 1694, true, true, 445, 2606));
        List<TextBlock> ocr = new ArrayList<>();
        ocr.add(new TextBlock("300看15s直播得能量", 137, 1162, 608, 1225));
        ocr.add(new TextBlock("200逛惊喜市集领红包", 113, 1391, 628, 1457));
        ocr.add(new TextBlock("10g", 131, 1623, 227, 1702)); // 纯图标框，不能当标题
        ocr.add(new TextBlock("去AI摸鱼得能量", 286, 1628, 620, 1672));
        List<ForestTask> tasks = ForestTaskParser.parse(nodes, ocr, 1200, 2670, INSTALLED);
        assertEquals(3, tasks.size());
        assertEquals("看15s直播得能量", tasks.get(0).title);
        assertEquals(15, tasks.get(0).browseSeconds());
        assertEquals("逛惊喜市集领红包", tasks.get(1).title);
        assertEquals("去AI摸鱼得能量", tasks.get(2).title);
    }

    @Test public void stripsNonNumericIconNoiseToKeepTitleKeyStable() {
        List<UiNode> nodes = new ArrayList<>();
        nodes.add(new UiNode(1, "继续看", 838, 1152, 1098, 1233, true, true, 445, 2606));
        nodes.add(new UiNode(2, "已完成", 838, 1382, 1098, 1463, true, true, 445, 2606));
        List<TextBlock> ocr = new ArrayList<>();
        ocr.add(new TextBlock("r去森林寻宝抽1t能量", 120, 1162, 640, 1225));
        ocr.add(new TextBlock("(10g去淘宝看科普视频", 110, 1391, 640, 1457));
        List<ForestTask> tasks = ForestTaskParser.parse(nodes, ocr, 1200, 2670, INSTALLED);
        assertEquals(2, tasks.size());
        assertEquals("去森林寻宝抽1t能量", tasks.get(0).title);
        assertEquals("去淘宝看科普视频", tasks.get(1).title);
    }
}
