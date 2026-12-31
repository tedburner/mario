package com.mario.assistant;

import com.mario.assistant.domain.forest.AlipayEntryPolicy;
import com.mario.assistant.domain.forest.ManorPolicy;
import com.mario.assistant.domain.model.TextBlock;
import com.mario.assistant.domain.model.UiNode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ManorPolicyTest {
    private static final int W = 1200, H = 2670;

    private static UiNode node(int id, String text, int l, int t, int r, int b, boolean click) {
        return new UiNode(id, text, l, t, r, b, click, true, false, 0, Integer.MAX_VALUE);
    }

    @Test public void findsGridIconNotMessageBoxRowEvenAfterBannerShift() {
        List<UiNode> nodes = Arrays.asList(
                node(1, "扫一扫", 79, 433, 220, 495, false),
                node(2, "收付款", 379, 433, 520, 495, false),
                node(3, "蚂蚁庄园", 983, 874, 1145, 927, false),
                node(4, "芭芭农场", 751, 1093, 913, 1146, false),
                // 消息盒子里的同名行（y≈2066）不能被当成宫格图标
                node(5, "芭芭农场", 132, 2035, 304, 2097, false)
        );
        assertTrue(AlipayEntryPolicy.isAlipayHome(nodes));
        UiNode manor = AlipayEntryPolicy.findHomeIcon(nodes, "蚂蚁庄园", H);
        assertEquals(900, manor.centerY());
        UiNode farm = AlipayEntryPolicy.findHomeIcon(nodes, "芭芭农场", H);
        assertEquals(1119, farm.centerY());
        assertNull(AlipayEntryPolicy.findHomeIcon(nodes, "不存在的小程序", H));
    }

    /** 2026-12-31 11:36 真机饲料任务面板节点 + OCR（含「领取30克饲料」与图标误读「庄小罩堂」）。 */
    private static List<UiNode> panelNodesAfterQuiz() {
        return Arrays.asList(
                node(1, "关闭饲料任务弹窗", 1066, 776, 1200, 910, true),
                node(2, "已领取", 962, 1030, 1092, 1092, false),
                node(3, "领取30克饲料", 884, 1218, 1170, 1498, true),
                node(4, "去完成", 936, 1634, 1118, 1706, true),
                node(5, "去完成", 936, 1937, 1118, 2011, true),
                node(6, "去完成", 936, 2245, 1118, 2317, true),
                node(7, "去完成", 936, 2548, 1118, 2606, true),
                node(8, "返回", 26, 146, 105, 289, true),
                node(9, "蚂蚁庄园", 125, 175, 361, 261, true)
        );
    }

    private static List<TextBlock> panelOcrAfterQuiz() {
        return Arrays.asList(
                new TextBlock("饲料任务", 492, 829, 695, 877),
                new TextBlock("庄小罩堂", 89, 1296, 197, 1322),
                new TextBlock("庄园小课堂", 260, 1281, 472, 1329),
                new TextBlock("每天和小鸡一起答题,可获得1次小鸡饲", 260, 1347, 857, 1382),
                new TextBlock("看庄园小视频", 260, 1591, 520, 1632),
                new TextBlock("和小鸡一起看15s公益小视频,可获得", 260, 1652, 825, 1687),
                new TextBlock("去杂货铺逛一逛", 261, 1896, 564, 1937),
                new TextBlock("和小鸡一起逛15s杂货铺,可获得90g饲", 260, 1957, 853, 1994),
                new TextBlock("【限时】逛一逛得90克饲料", 285, 2223, 796, 2265),
                new TextBlock("去玩浪漫餐厅可得", 260, 2284, 532, 2317),
                new TextBlock("【抽抽乐】雪绒小披来啦", 285, 2529, 740, 2571),
                new TextBlock("领饲料家庭", 256, 2439, 560, 2492),
                new TextBlock("去捐蛋", 651, 2443, 773, 2485)
        );
    }

    @Test public void parsesPanelButtonsWithCorrectTitlesAndKinds() {
        List<UiNode> nodes = panelNodesAfterQuiz();
        List<TextBlock> ocr = panelOcrAfterQuiz();
        assertTrue(ManorPolicy.isFeedPanel(nodes, ocr, H));
        assertFalse(ManorPolicy.isManorHome(nodes, ocr, H));

        List<ManorPolicy.FeedTask> tasks = ManorPolicy.parseFeedTasks(nodes, ocr, W, H);
        assertEquals(5, tasks.size());
        ManorPolicy.FeedTask claim = tasks.get(0);
        assertEquals(ManorPolicy.FeedKind.CLAIM, claim.kind);
        assertEquals("领取30克饲料", claim.buttonText);

        assertEquals(ManorPolicy.FeedKind.VIDEO, tasks.get(1).kind);
        assertEquals("看庄园小视频", tasks.get(1).title);

        assertEquals(ManorPolicy.FeedKind.GROCERY, tasks.get(2).kind);
        assertEquals("去杂货铺逛一逛", tasks.get(2).title);

        assertEquals(ManorPolicy.FeedKind.SKIP, tasks.get(3).kind);
        assertEquals("【限时】逛一逛得90克饲料", tasks.get(3).title);

        assertEquals(ManorPolicy.FeedKind.SKIP, tasks.get(4).kind);
        assertNotNull(ManorPolicy.findCloseFeedPanel(nodes));
    }

    @Test public void quizButtonRowAndQuizFirstOptionOnFreshPanel() {
        List<UiNode> nodes = new ArrayList<>(Arrays.asList(
                node(1, "关闭饲料任务弹窗", 1066, 776, 1200, 910, true),
                node(2, "去答题", 936, 1329, 1118, 1400, true),
                node(3, "去完成", 936, 1634, 1118, 1706, true)
        ));
        List<TextBlock> ocr = new ArrayList<>(Arrays.asList(
                new TextBlock("饲料任务", 492, 829, 697, 877),
                new TextBlock("庄园小课堂", 260, 1281, 472, 1329),
                new TextBlock("看庄园小视频", 241, 1284 + 306, 533, 1331 + 306)
        ));
        List<ManorPolicy.FeedTask> tasks = ManorPolicy.parseFeedTasks(nodes, ocr, W, H);
        assertEquals(2, tasks.size());
        assertEquals(ManorPolicy.FeedKind.QUIZ, tasks.get(0).kind);
        assertEquals("庄园小课堂", tasks.get(0).title);
        assertEquals(ManorPolicy.FeedKind.VIDEO, tasks.get(1).kind);

        // 答题页（未作答）：选项在 y=1511 与 y=1716，上方干扰 tip「去看看」在 y=633
        List<UiNode> quiz = Arrays.asList(
                node(1, "我们和地球", 487, 666, 711, 715, false),
                node(2, "松露的独特香气来自于", 146, 767, 1053, 864, false),
                node(3, "自身颜色", 484, 1511, 715, 1573, false),
                node(4, "挥发性物质", 455, 1716, 744, 1777, false),
                node(5, "题目来源 - 答答星球", 159, 2431, 1040, 2470, false)
        );
        assertFalse(ManorPolicy.isQuizResult(quiz));
        List<UiNode> options = ManorPolicy.findQuizOptions(quiz, H);
        assertEquals(2, options.size());
        assertEquals("自身颜色", options.get(0).text);

        // 答题后：出现「答案：」与「去领取饲料」，不能选到上方的「去看看」
        List<UiNode> after = new ArrayList<>(quiz);
        after.add(node(10, "答案： 挥发性物质(我的答案： 自身颜色)", 87, 897, 1114, 965, false));
        after.add(node(11, "去看看", 939, 633, 1066, 692, false));
        after.add(node(12, "去领取饲料", 455, 2145, 744, 2203, false));
        assertTrue(ManorPolicy.isQuizResult(after));
        assertEquals("去领取饲料", ManorPolicy.findQuizClaimButton(after).text);
    }

    @Test public void detectsVideoDoneEggAndFeedBag() {
        assertTrue(ManorPolicy.isVideoTaskDone(Arrays.asList(
                new TextBlock("任务已完成", 992, 572, 1132, 599)), H));
        assertFalse(ManorPolicy.isVideoTaskDone(Arrays.asList(
                new TextBlock("看15s视频", 1000, 569, 1122, 599)), H));

        List<TextBlock> home = new ArrayList<>(Arrays.asList(
                new TextBlock("可收取", 167, 1913, 249, 1939),
                new TextBlock("领饲料家庭", 256, 2439, 560, 2492),
                new TextBlock("去捐蛋", 651, 2444, 772, 2485),
                new TextBlock("705g", 878, 2442, 984, 2492),
                new TextBlock("4125", 60, 430, 172, 475)
        ));
        List<UiNode> top = Arrays.asList(node(1, "蚂蚁庄园", 125, 175, 361, 261, true));
        assertTrue(ManorPolicy.isManorHome(top, home, H));
        assertNotNull(ManorPolicy.findEggCollectLabel(home, H));

        TextBlock bag = ManorPolicy.findFeedBag(home, W, H);
        assertNotNull(bag);
        assertEquals(705, ManorPolicy.feedGrams(bag));
        int[] pt = ManorPolicy.feedTapPoint(bag, H);
        assertEquals(931, pt[0]);
        assertTrue(pt[1] > 2340 && pt[1] < 2442); // 袋身区域，落在已验证的 2390 附近
    }

    @Test public void donateFlowButtonsAndSafety() {
        List<UiNode> donateList = Arrays.asList(
                node(1, "我已助力187个项目", 32, 932, 1166, 1043, false),
                node(2, "去捐蛋", 932, 1693, 1059, 1755, false),
                node(3, "去捐蛋", 932, 2525, 1059, 2587, false)
        );
        UiNode first = ManorPolicy.findDonateListFirstButton(donateList);
        assertNotNull(first);
        assertEquals(995, (first.left + first.right) / 2);
        assertFalse(ManorPolicy.isManorHome(donateList, Arrays.asList(
                new TextBlock("领饲料", 100, 2450, 200, 2490),
                new TextBlock("去捐蛋", 650, 2450, 750, 2490)), H));

        // 详情页：预加载了「捐爱心蛋」「当前还有…」文本与退化隐藏按钮 2606-2606，均不算弹窗打开（12-34 真机回归）
        List<UiNode> detailWithPreloaded = Arrays.asList(
                node(1, "立即捐蛋", 484, 2385, 715, 2528, false),
                node(2, "当前还有10颗爱心蛋可捐", 390, 2249, 809, 2301, false),
                node(3, "捐爱心蛋", 477, 1979, 721, 2044, false),
                node(4, "立即捐蛋", 484, 2606, 715, 2606, false)
        );
        assertFalse(ManorPolicy.isDonateModalOpen(detailWithPreloaded, H));

        // 数量确认弹窗真正打开：弹窗按钮落在 2414-2499
        List<UiNode> modal = new ArrayList<>(Arrays.asList(
                node(1, "立即捐蛋", 484, 2385, 715, 2528, false),
                node(2, "当前还有10颗爱心蛋可捐", 390, 2249, 809, 2301, false),
                node(3, "立即捐蛋", 484, 2414, 715, 2499, false),
                node(4, "捐爱心蛋", 477, 1979, 721, 2044, false)
        ));
        assertTrue(ManorPolicy.isDonateModalOpen(modal, H));
        assertEquals(10, ManorPolicy.donateModalEggsLeft(modal));
        assertEquals(2499, ManorPolicy.findImmediateDonateButton(modal).bottom);
        assertFalse(ManorPolicy.isManorHomeShell(modal));

        List<UiNode> zeroModal = Arrays.asList(
                node(2, "当前还有0颗爱心蛋可捐", 390, 2249, 809, 2301, false),
                node(3, "立即捐蛋", 484, 2414, 715, 2499, false)
        );
        assertEquals(0, ManorPolicy.donateModalEggsLeft(zeroModal));

        assertTrue(ManorPolicy.isDonateSuccess(Arrays.asList(
                node(1, "本次捐了1颗爱心蛋 得1装扮币", 133, 373, 1066, 510, false))));
        assertFalse(ManorPolicy.isDonateSuccess(modal));
    }
}
