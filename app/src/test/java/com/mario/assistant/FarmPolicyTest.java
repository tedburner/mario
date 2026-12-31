package com.mario.assistant;

import com.mario.assistant.domain.forest.FarmPolicy;
import com.mario.assistant.domain.model.TextBlock;
import com.mario.assistant.domain.model.UiNode;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class FarmPolicyTest {
    private static final int W = 1200, H = 2670;

    private static UiNode node(int id, String text, int l, int t, int r, int b, boolean click, int clipTop, int clipBottom) {
        return new UiNode(id, text, l, t, r, b, click, true, false, clipTop, clipBottom);
    }

    /** 真机 11:54 任务列表滚动到下方后的真实节点（clip=939..2606）。 */
    private static List<UiNode> scrolledPanelNodes() {
        return Arrays.asList(
                node(1, "关闭做任务集肥料弹窗", 997, 796, 1098, 897, true, 0, Integer.MAX_VALUE),
                node(2, "已领取", 923, 26, 1118, 97, false, 939, 2606),
                node(3, "去完成", 884, 1524, 1111, 1608, true, 939, 2606), // 任意充值行
                node(4, "任意充值得100000肥 (0/1)", 263, 1501, 874, 1573, false, 939, 2606),
                node(5, "【周年庆】去三国冰河充值可领", 263, 1569, 874, 1631, false, 939, 2606),
                node(6, "去完成", 884, 1732, 1111, 1816, true, 939, 2606), // 金豆夺宝
                node(7, "逛支付宝金豆夺宝 (0/1)", 263, 1709, 874, 1781, false, 939, 2606),
                node(8, "奖励300肥料，攒支金豆兑现金", 263, 1777, 874, 1839, false, 939, 2606),
                node(9, "去完成", 884, 1940, 1111, 2024, true, 939, 2606), // 去森林收能量
                node(10, "去森林收能量 (0/1)", 263, 1917, 874, 1989, false, 939, 2606),
                node(11, "去逛逛", 884, 2148, 1111, 2232, true, 939, 2606), // 去淘宝农场
                node(12, "去淘宝农场得肥料 (0/1)", 263, 2125, 874, 2197, false, 939, 2606),
                node(13, "领取", 884, 2356, 1111, 2440, true, 939, 2606), // 庄园小鸡肥料
                node(14, "蚂蚁庄园小鸡肥料", 263, 2333, 874, 2405, false, 939, 2606),
                node(15, "小鸡们产的肥料", 263, 2401, 874, 2463, false, 939, 2606),
                node(16, "去完成", 884, 2564, 1111, 2606, true, 939, 2606) // 逛一逛快手（底部半截）
        );
    }

    @Test public void parsesPanelRowsAndPairsTitlesWithoutNeighbourBleed() {
        List<UiNode> nodes = scrolledPanelNodes();
        assertTrue(FarmPolicy.isTaskPanel(nodes));
        List<FarmPolicy.TaskRow> rows = FarmPolicy.parseTaskRows(nodes, W, H);
        assertEquals(6, rows.size());

        assertEquals(FarmPolicy.RowKind.SKIP, rows.get(0).kind); // 充值硬跳过
        assertTrue(rows.get(0).fullText.contains("充值"));
        assertEquals(FarmPolicy.RowKind.SKIP, rows.get(1).kind); // 金豆夺宝非白名单
        assertFalse(rows.get(1).fullText.contains("充值")); // 未串到上一行
        assertEquals(FarmPolicy.RowKind.SKIP, rows.get(2).kind); // 去森林收能量非白名单
        assertEquals(FarmPolicy.RowKind.SKIP, rows.get(3).kind); // 去淘宝农场（去逛逛 CTA + 淘宝关键词）
        ManorPolicyNone(rows.get(4));
        assertEquals(FarmPolicy.RowKind.SKIP, rows.get(5).kind); // 逛一逛快手外部词
    }

    private static void ManorPolicyNone(FarmPolicy.TaskRow r) {
        assertEquals(FarmPolicy.RowKind.CLAIM, r.kind);
        assertEquals("蚂蚁庄园小鸡肥料", r.key); // 不带 (n/m) 计数
        assertEquals("领取", r.buttonText);
    }

    @Test public void initialPanelClassifiesOnlyWhitelistedBrowseAndHardSkipsRecharge() {
        List<UiNode> nodes = Arrays.asList(
                node(1, "关闭做任务集肥料弹窗", 997, 796, 1098, 897, true, 0, Integer.MAX_VALUE),
                node(2, "继续玩三国冰河时代 (0/3)", 263, 1283, 874, 1355, false, 939, 2606),
                node(3, "常规招募英雄3次必得3000肥", 263, 1352, 874, 1413, false, 939, 2606),
                node(4, "去完成", 884, 1306, 1111, 1391, true, 939, 2606),
                node(5, "逛好物最高得3000肥 (0/1)", 263, 1699, 874, 1771, false, 939, 2606),
                node(6, "逛15s最高得2000，找肥再得1000", 263, 1768, 874, 1829, false, 939, 2606),
                node(7, "去完成", 884, 1722, 1111, 1807, true, 939, 2606),
                node(8, "看精选商品得肥料 (1/3)", 263, 1907, 874, 1979, false, 939, 2606),
                node(9, "每浏览15s最高得2000肥", 263, 1976, 874, 2037, false, 939, 2606),
                node(10, "去完成", 884, 1930, 1111, 2015, true, 939, 2606)
        );
        List<FarmPolicy.TaskRow> rows = FarmPolicy.parseTaskRows(nodes, W, H);
        assertEquals(3, rows.size());
        assertEquals(FarmPolicy.RowKind.SKIP, rows.get(0).kind);
        assertEquals(FarmPolicy.RowKind.BROWSE, rows.get(1).kind);
        assertEquals("逛好物最高得3000肥", rows.get(1).key);
        assertEquals(FarmPolicy.RowKind.BROWSE, rows.get(2).kind);
        assertEquals("看精选商品得肥料", rows.get(2).key); // (1/3) 归一化后作 key
    }

    @Test public void scrolledOutCtasOutsideClipAreNotReturned() {
        List<UiNode> nodes = Arrays.asList(
                node(1, "关闭做任务集肥料弹窗", 997, 796, 1098, 897, true, 0, Integer.MAX_VALUE),
                node(2, "逛好物最高得3000肥 (0/1)", 263, 669, 874, 741, false, 939, 2606),
                node(3, "去完成", 884, 692, 1111, 776, true, 939, 2606) // centerY=734 < clipTop 939
        );
        assertTrue(FarmPolicy.parseTaskRows(nodes, W, H).isEmpty());
    }

    @Test public void mainPageFertilizeAndBalanceExcludeBatchLabel() {
        List<UiNode> mainNodes = Arrays.asList(
                node(1, "支付宝·芭芭农场", 125, 175, 568, 261, true, 0, Integer.MAX_VALUE),
                node(2, "任务列表", 949, 1881, 1173, 2106, true, 0, Integer.MAX_VALUE),
                node(3, "立即领肥", 474, 1472, 724, 1550, true, 0, Integer.MAX_VALUE)
        );
        assertTrue(FarmPolicy.isFarmMain(mainNodes));
        assertEquals("立即领肥", FarmPolicy.findMilestoneClaimButton(mainNodes).text);

        List<TextBlock> ocr = Arrays.asList(
                new TextBlock("一键施肥5次", 563, 1841, 736, 1877),
                new TextBlock("施肥", 535, 1936, 660, 1998),
                new TextBlock("肥料5785", 512, 2023, 684, 2058)
        );
        assertEquals(1967, FarmPolicy.findFertilizeLabel(ocr, H).centerY());
        assertEquals(5785, FarmPolicy.fertilizerBalance(ocr, H));

        // 只有「一键施肥5次」而没有精确「施肥」时绝不下手
        assertNull(FarmPolicy.findFertilizeLabel(Arrays.asList(
                new TextBlock("一键施肥5次", 563, 1841, 736, 1877),
                new TextBlock("肥料5785", 512, 2023, 684, 2058)), H));
    }

    @Test public void giftPackStatesAndLandingCongestion() {
        assertTrue(FarmPolicy.isGiftPackPending(Arrays.asList(
                new TextBlock("丰收礼包待领取", 291, 752, 908, 836))));
        TextBlock cta = FarmPolicy.findGiftClaimButton(Arrays.asList(
                new TextBlock("立即领取", 490, 1650, 710, 1700),
                new TextBlock("点此逛一逛再赚1000肥料>", 296, 1677, 902, 1725)));
        assertNotNull(cta);
        assertEquals(1675, cta.centerY());
        int[] closePt = FarmPolicy.giftClosePoint(W, H);
        assertEquals(600, closePt[0]);
        assertEquals(1895, closePt[1]);

        assertTrue(FarmPolicy.isGiftPackClaimed(Arrays.asList(
                new TextBlock("丰收札包己领取", 291, 752, 908, 836),
                new TextBlock("100肥料己发放", 385, 873, 808, 933))));
        assertFalse(FarmPolicy.isGiftPackPending(Arrays.asList(
                new TextBlock("点此逛一逛再赚1000肥料>", 296, 1677, 902, 1725))));

        List<TextBlock> congested = Arrays.asList(
                new TextBlock("浏览得奖励", 45, 187, 414, 245),
                new TextBlock("前万拥堵", 478, 1377, 720, 1440),
                new TextBlock("刷新试试", 520, 1485, 679, 1528)
        );
        assertEquals(FarmPolicy.LandingState.CONGESTED, FarmPolicy.classifyLanding(congested, H));
        assertNotNull(FarmPolicy.findRefreshButton(congested));
        assertEquals(FarmPolicy.LandingState.COMPLETED, FarmPolicy.classifyLanding(Arrays.asList(
                new TextBlock("任务已完成", 992, 572, 1132, 599)), H));
        assertEquals(FarmPolicy.LandingState.NORMAL, FarmPolicy.classifyLanding(Arrays.asList(
                new TextBlock("一起逛街咯", 100, 187, 300, 245)), H));

        // 滑动计时牌：「滑动以计时」→「已获得肥料」
        assertFalse(FarmPolicy.isBrowseRewardEarned(Arrays.asList(
                new TextBlock("滑动以计时", 645, 188, 912, 242)), H));
        assertTrue(FarmPolicy.isBrowseRewardEarned(Arrays.asList(
                new TextBlock("已获得肥料", 640, 188, 915, 242)), H));
        assertFalse(FarmPolicy.isBrowseRewardEarned(Arrays.asList(
                new TextBlock("已获得肥料", 100, 1900, 400, 1945)), H)); // 下方文案不算
        // 多档位板首档达成：顶部木牌「已领取」算完成，但「15s后领取」与下方商品券「已领取」不算
        assertTrue(FarmPolicy.isBrowseRewardEarned(Arrays.asList(
                new TextBlock("已领取", 280, 305, 400, 348)), H));
        assertFalse(FarmPolicy.isBrowseRewardEarned(Arrays.asList(
                new TextBlock("15s后领取", 245, 450, 420, 490)), H));
        assertFalse(FarmPolicy.isBrowseRewardEarned(Arrays.asList(
                new TextBlock("已领取", 923, 1059, 1059, 1124)), H));
    }
}
