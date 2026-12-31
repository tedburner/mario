package com.mario.assistant.domain.welfare;

import com.mario.assistant.domain.model.TextBlock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 起点首页/导航阶段遮挡弹窗（画布运营 PopupWindow）的识别与关闭目标判定。
 *
 * 真机 2026-12-31 11:00：书架弹出「全订称号倒计时 限时领别错过 / 立即查看」PopupWindow，
 * 无障碍树无按钮节点、BACK 关不掉，遮罩背后的底部「我」仍被 OCR 读出，导航阶段每 8 秒
 * 点一次「我」共 8 次全部被遮罩拦截。实测关闭点是 CTA「立即查看」正下方的灰色圆底 X
 * （人工点 (600,1938) 立即关闭；ML Kit 在该截图读出 X 字形框 582,1932-617,1967）。
 *
 * 安全边界：
 * - 只把白名单居中 CTA 当作定位锚点，绝不点击 CTA 本身（点了会进推广页）；
 * - 优先点 OCR 读出的、位于 CTA 正下方居中带的孤立小尺寸 X 框中心；
 * - X 没被 OCR 读出时，才退到 CTA 底部正下方的几何关闭位（需底部标签栏在场佐证首页壳）；
 * - 要求双帧位置稳定、点击间隔冷却与每轮尝试次数上限，避免在普通书架/内页误点内容。
 */
public final class HomePopupDismissPolicy {
    /** 每轮最多点击首页遮挡弹窗关闭位的次数。 */
    public static final int MAX_CLOSE_TAPS = 3;
    /** 两次关闭点击的最小间隔：留给弹窗消失动画和下一轮 OCR。 */
    public static final long COOLDOWN_MS = 6000;
    /** 帧时间戳距现在超过该值视为过期帧，不执行点击。 */
    public static final long MAX_FRAME_AGE_MS = 5000;

    /** 常见首页运营弹窗 CTA 文案（精确匹配，仅作定位锚点，绝不作为点击目标）。 */
    private static final String[] CTA_LABELS = {
            "立即查看", "去看看", "立即领取", "去领取", "立即参与", "立即体验"
    };
    /** 单字符关闭图标：必须整框等于其中之一，避免「连載·X」之类含 X 的正文被误判。 */
    private static final String[] CLOSE_MARKS = {"X", "x", "×", "✕", "☓"};
    private static final String[] BOTTOM_TABS = {"书架", "精选", "发现", "我", "我的"};

    public enum Action {
        /** 当前帧不是已识别的首页遮挡弹窗，交回正常导航流程。 */
        NONE,
        /** 疑似弹窗在场（等待双帧稳定 / 点击冷却 / 过期帧），本帧不执行其他导航点击。 */
        WAIT,
        /** 双帧稳定且过了冷却，按 target 的 (x, y) 点击关闭位。 */
        CLICK,
        /** 已尝试 MAX_CLOSE_TAPS 次弹窗仍在，交运行器如实停止。 */
        STOP
    }

    public static final class Target {
        /** 定位锚点 CTA（绝不点击它）。 */
        public final TextBlock cta;
        public final int x, y;
        /** ocr-x：点 OCR 读出的 X 框中心；below-cta：CTA 下方几何关闭位兜底。 */
        public final String method;

        Target(TextBlock cta, int x, int y, String method) {
            this.cta = cta;
            this.x = x;
            this.y = y;
            this.method = method;
        }
    }

    public static final class Decision {
        public final Action action;
        public final Target target;

        Decision(Action action, Target target) {
            this.action = action;
            this.target = target;
        }
    }

    private HomePopupDismissPolicy() { }

    public static Decision decide(List<TextBlock> boxes, int width, int height,
                                  Target prior, int taps, long lastTapAt, long now, long capturedAt) {
        Target candidate = findTarget(boxes, width, height);
        if (candidate == null) return new Decision(Action.NONE, null);
        if (taps >= MAX_CLOSE_TAPS) return new Decision(Action.STOP, candidate);
        if (capturedAt > 0 && now - capturedAt > MAX_FRAME_AGE_MS) {
            return new Decision(Action.WAIT, candidate);
        }
        if (taps > 0 && now - lastTapAt < COOLDOWN_MS) return new Decision(Action.WAIT, candidate);
        if (!isStable(prior, candidate, width, height)) return new Decision(Action.WAIT, candidate);
        return new Decision(Action.CLICK, candidate);
    }

    /** 识别当前帧首页遮挡弹窗并给出关闭点击位置；未识别时返回 null。 */
    public static Target findTarget(List<TextBlock> boxes, int width, int height) {
        if (boxes == null || width <= 0 || height <= 0) return null;
        if (!hasBottomTabs(boxes, height)) return null;

        List<TextBlock> ctas = new ArrayList<>();
        for (TextBlock box : boxes) {
            if (!isCta(box, width, height)) continue;
            ctas.add(box);
        }
        if (ctas.size() != 1) return null;
        TextBlock cta = ctas.get(0);

        TextBlock bestX = null;
        int bestDistance = Integer.MAX_VALUE;
        int expectedY = cta.bottom + height * 52 / 1000;
        for (TextBlock box : boxes) {
            if (!isCloseMarkBelowCta(box, cta, width, height)) continue;
            int dx = box.centerX() - width / 2;
            int dy = box.centerY() - expectedY;
            int distance = dx * dx + dy * dy;
            if (distance < bestDistance) {
                bestDistance = distance;
                bestX = box;
            }
        }
        if (bestX != null) {
            return new Target(cta, bestX.centerX(), bestX.centerY(), "ocr-x");
        }
        return new Target(cta, width / 2, expectedY, "below-cta");
    }

    private static boolean hasBottomTabs(List<TextBlock> boxes, int height) {
        Set<String> found = new HashSet<>();
        for (TextBlock box : boxes) {
            if (box == null || box.text == null || !box.hasBounds()) continue;
            if (box.top < height * 88 / 100) continue;
            String text = box.text.replace(" ", "").trim();
            for (String tab : BOTTOM_TABS) {
                boolean match = "书架".equals(tab) ? text.endsWith(tab) : tab.equals(text);
                if (match) found.add(tab);
            }
        }
        return found.size() >= 2;
    }

    private static boolean isCta(TextBlock box, int width, int height) {
        if (box == null || box.text == null || !box.hasBounds()) return false;
        if (box.left < 0 || box.top < 0 || box.right > width || box.bottom > height) return false;
        String text = box.text.replace(" ", "").trim();
        boolean known = false;
        for (String label : CTA_LABELS) if (label.equals(text)) known = true;
        if (!known) return false;
        int boxWidth = box.right - box.left;
        if (boxWidth < width * 12 / 100 || boxWidth > width * 45 / 100) return false;
        if (Math.abs(box.centerX() - width / 2) > width * 6 / 100) return false;
        return box.top >= height * 30 / 100 && box.bottom <= height * 85 / 100;
    }

    private static boolean isCloseMarkBelowCta(TextBlock box, TextBlock cta, int width, int height) {
        if (box == null || box.text == null || !box.hasBounds()) return false;
        String text = box.text.replace(" ", "").trim();
        boolean mark = false;
        for (String candidate : CLOSE_MARKS) if (candidate.equals(text)) mark = true;
        if (!mark) return false;
        int w = box.right - box.left, h = box.bottom - box.top;
        if (w < 8 || h < 8 || w > width * 8 / 100 || h > height * 3 / 100) return false;
        int gap = box.centerY() - cta.bottom;
        if (gap < height * 2 / 100 || gap > height * 11 / 100) return false;
        if (box.centerY() > height * 85 / 100) return false;
        return Math.abs(box.centerX() - width / 2) <= width * 8 / 100;
    }

    private static boolean isStable(Target prior, Target current, int width, int height) {
        if (prior == null) return false;
        if (!VisualTargetGuard.stable(prior.cta, current.cta, width, height)) return false;
        int tolerance = Math.max(16, width / 25);
        return Math.abs(prior.x - current.x) <= tolerance
                && Math.abs(prior.y - current.y) <= tolerance;
    }
}
