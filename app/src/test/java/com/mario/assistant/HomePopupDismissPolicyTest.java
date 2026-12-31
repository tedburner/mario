package com.mario.assistant;

import com.mario.assistant.domain.model.TextBlock;
import com.mario.assistant.domain.welfare.HomePopupDismissPolicy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class HomePopupDismissPolicyTest {
    private static final int W = 1200, H = 2670;

    /** 2026-12-31 真机「全订称号倒计时」弹窗截图的 ML Kit 真实 OCR 输出（保留关键框与干扰框）。 */
    private static List<TextBlock> realPopupBoxes() {
        return new ArrayList<>(Arrays.asList(
                new TextBlock("签到升级等你解锁", 93, 192, 448, 235),
                new TextBlock("书架浏览记录", 53, 591, 427, 644),
                new TextBlock("连載·X", 263, 884, 478, 924),
                new TextBlock("限领别鐵", 267, 1529, 952, 1715),
                new TextBlock("医路坦途", 73, 1904, 215, 1937),
                new TextBlock("立即查看", 489, 1756, 711, 1810),
                new TextBlock("X", 582, 1932, 617, 1967),
                new TextBlock("臧福生·3167章未读", 274, 1992, 634, 2030),
                new TextBlock("重生2004:独行文坛", 272, 2208, 763, 2255),
                new TextBlock("|书架", 89, 2553, 150, 2581),
                new TextBlock("精选", 329, 2554, 391, 2583),
                new TextBlock("发现", 808, 2553, 867, 2584),
                new TextBlock("我", 1066, 2554, 1092, 2582)
        ));
    }

    private static boolean inside(TextBlock b, int x, int y) {
        return x >= b.left && x <= b.right && y >= b.top && y <= b.bottom;
    }

    @Test public void realPopupPrefersOcrCloseMarkOverCta() {
        HomePopupDismissPolicy.Target t = HomePopupDismissPolicy.findTarget(realPopupBoxes(), W, H);
        assertNotNull(t);
        assertEquals("ocr-x", t.method);
        assertEquals(599, t.x);
        assertEquals(1949, t.y);
        // 绝不落在 CTA 按钮内
        assertFalse(inside(t.cta, t.x, t.y));
    }

    @Test public void missingCloseMarkFallsBackBelowCtaNearVerifiedPosition() {
        List<TextBlock> boxes = realPopupBoxes();
        boxes.removeIf(b -> "X".equals(b.text));
        HomePopupDismissPolicy.Target t = HomePopupDismissPolicy.findTarget(boxes, W, H);
        assertNotNull(t);
        assertEquals("below-cta", t.method);
        assertEquals(W / 2, t.x);
        // 实测可关闭位置在 (600, 1938~1950) 一带，兜底点必须落在这个圆钮附近且远低于 CTA
        assertTrue(t.y > 1810 + 100);
        assertTrue(Math.hypot(t.x - 600, t.y - 1945) < 20);
        assertFalse(inside(t.cta, t.x, t.y));
    }

    @Test public void embeddedXOrOtherXPositionsAreNotMistakenForCloseButton() {
        List<TextBlock> boxes = realPopupBoxes();
        boxes.removeIf(b -> "X".equals(b.text));
        // 「连載·X」在 CTA 上方、含 X 但不是孤立关闭符；再放两个位置不对或粘连的 X
        boxes.add(new TextBlock("关闭X", 570, 1880, 630, 1920));
        boxes.add(new TextBlock("X", 1040, 1932, 1075, 1967)); // 太偏右
        boxes.add(new TextBlock("x", 590, 1000, 622, 1032));   // 离 CTA 太远（在上方）
        HomePopupDismissPolicy.Target t = HomePopupDismissPolicy.findTarget(boxes, W, H);
        assertNotNull(t);
        assertEquals("below-cta", t.method);
    }

    @Test public void ctaVariantsAreAnchorsButNeverClickTargets() {
        for (String label : new String[]{"去看看", "立即领取", "去领取", "立即参与", "立即体验"}) {
            List<TextBlock> boxes = realPopupBoxes();
            boxes.removeIf(b -> b.text.startsWith("立即查看") || b.text.equals("X"));
            boxes.add(new TextBlock(label, 489, 1756, 711, 1810));
            HomePopupDismissPolicy.Target t = HomePopupDismissPolicy.findTarget(boxes, W, H);
            assertNotNull(label, t);
            assertFalse(inside(t.cta, t.x, t.y));
        }
    }

    @Test public void rejectsInnerPagesBookshelfWithoutPopupAndOffCenterOrHighCta() {
        // 没有底部标签栏（内页）：居中的「立即查看」不处理
        List<TextBlock> noTabs = realPopupBoxes();
        noTabs.removeIf(b -> b.top > 2500);
        assertNull(HomePopupDismissPolicy.findTarget(noTabs, W, H));

        // 普通书架（只有标签栏，无弹窗 CTA）
        List<TextBlock> plainShelf = new ArrayList<>(Arrays.asList(
                new TextBlock("书架浏览记录", 53, 591, 427, 644),
                new TextBlock("沧星宗", 278, 730, 420, 780),
                new TextBlock("|书架", 89, 2553, 150, 2581),
                new TextBlock("精选", 329, 2554, 391, 2583),
                new TextBlock("发现", 808, 2553, 867, 2584),
                new TextBlock("我", 1066, 2554, 1092, 2582)
        ));
        assertNull(HomePopupDismissPolicy.findTarget(plainShelf, W, H));

        // 福利中心页特征
        List<TextBlock> welfare = new ArrayList<>(Arrays.asList(
                new TextBlock("福利中心", 100, 300, 400, 360),
                new TextBlock("去完成", 900, 800, 1080, 860)
        ));
        assertNull(HomePopupDismissPolicy.findTarget(welfare, W, H));

        // 顶部横幅 CTA 不碰
        List<TextBlock> topBanner = realPopupBoxes();
        topBanner.removeIf(b -> b.text.equals("立即查看") || b.text.equals("X"));
        topBanner.add(new TextBlock("立即查看", 489, 200, 711, 254));
        assertNull(HomePopupDismissPolicy.findTarget(topBanner, W, H));

        // 明显偏离屏幕中线的左对齐按钮不碰
        List<TextBlock> offCenter = realPopupBoxes();
        offCenter.removeIf(b -> b.text.equals("立即查看") || b.text.equals("X"));
        offCenter.add(new TextBlock("立即查看", 80, 1756, 302, 1810));
        assertNull(HomePopupDismissPolicy.findTarget(offCenter, W, H));
    }

    @Test public void ambiguousMultipleCtasAreIgnored() {
        List<TextBlock> boxes = realPopupBoxes();
        boxes.add(new TextBlock("去看看", 480, 2100, 720, 2154));
        assertNull(HomePopupDismissPolicy.findTarget(boxes, W, H));
    }

    @Test public void doubleFrameStabilityCooldownAndAttemptCapAreEnforced() {
        List<TextBlock> boxes = realPopupBoxes();
        // 首帧 WAIT，不点
        HomePopupDismissPolicy.Decision d1 = HomePopupDismissPolicy.decide(
                boxes, W, H, null, 0, 0, 10000, 9800);
        assertEquals(HomePopupDismissPolicy.Action.WAIT, d1.action);
        assertNotNull(d1.target);

        // 过期帧（截图采集于 7 秒前）即便位置稳定也不点
        HomePopupDismissPolicy.Decision stale = HomePopupDismissPolicy.decide(
                boxes, W, H, d1.target, 0, 0, 10000, 2000);
        assertEquals(HomePopupDismissPolicy.Action.WAIT, stale.action);

        // 第二帧位置稳定 → CLICK，点击目标是 X 而非 CTA
        HomePopupDismissPolicy.Decision d2 = HomePopupDismissPolicy.decide(
                boxes, W, H, d1.target, 0, 0, 14000, 13800);
        assertEquals(HomePopupDismissPolicy.Action.CLICK, d2.action);

        // 点击后 6 秒内冷却 WAIT；冷却过后若弹窗仍在，重新凑双帧再点
        HomePopupDismissPolicy.Decision cool = HomePopupDismissPolicy.decide(
                boxes, W, H, null, 1, 14000, 17000, 16800);
        assertEquals(HomePopupDismissPolicy.Action.WAIT, cool.action);
        HomePopupDismissPolicy.Decision frameA = HomePopupDismissPolicy.decide(
                boxes, W, H, null, 1, 14000, 21000, 20800);
        assertEquals(HomePopupDismissPolicy.Action.WAIT, frameA.action);
        HomePopupDismissPolicy.Decision frameB = HomePopupDismissPolicy.decide(
                boxes, W, H, frameA.target, 1, 14000, 25000, 24800);
        assertEquals(HomePopupDismissPolicy.Action.CLICK, frameB.action);

        // 位置跳动大不算稳定
        List<TextBlock> shifted = realPopupBoxes();
        shifted.removeIf(b -> b.text.equals("X"));
        shifted.add(new TextBlock("X", 582, 2132, 617, 2167)); // 超出 CTA 下方窗口（gap=322 > 11% 屏高）→ 走兜底
        HomePopupDismissPolicy.Target movedFallback = HomePopupDismissPolicy.findTarget(shifted, W, H);
        assertEquals("below-cta", movedFallback.method);
        // 用另一个跳动很大的候选测试 isStable 门
        HomePopupDismissPolicy.Target jump = newTargetAt(d2.target, 300);
        HomePopupDismissPolicy.Decision unstable = HomePopupDismissPolicy.decide(
                boxes, W, H, jump, 0, 0, 30000, 29800);
        assertEquals(HomePopupDismissPolicy.Action.WAIT, unstable.action);

        // 达到最大尝试次数后 STOP
        HomePopupDismissPolicy.Decision stop = HomePopupDismissPolicy.decide(
                boxes, W, H, d2.target, HomePopupDismissPolicy.MAX_CLOSE_TAPS, 0, 30000, 29800);
        assertEquals(HomePopupDismissPolicy.Action.STOP, stop.action);

        // 弹窗消失后回到 NONE
        List<TextBlock> gone = realPopupBoxes();
        gone.removeIf(b -> b.text.equals("立即查看") || b.text.equals("X"));
        HomePopupDismissPolicy.Decision none = HomePopupDismissPolicy.decide(
                gone, W, H, d2.target, 1, 14000, 30000, 29800);
        assertEquals(HomePopupDismissPolicy.Action.NONE, none.action);
        assertNull(none.target);
    }

    private static HomePopupDismissPolicy.Target newTargetAt(HomePopupDismissPolicy.Target base, int deltaY) {
        // 通过一帧垂直位置整体偏移的等价输入构造稳定比较：直接改 CTA 与 X 框位置
        List<TextBlock> boxes = realPopupBoxes();
        boxes.removeIf(b -> b.text.equals("立即查看") || b.text.equals("X"));
        boxes.add(new TextBlock(base.cta.text, base.cta.left, base.cta.top + deltaY,
                base.cta.right, base.cta.bottom + deltaY));
        return HomePopupDismissPolicy.findTarget(boxes, W, H);
    }
}
