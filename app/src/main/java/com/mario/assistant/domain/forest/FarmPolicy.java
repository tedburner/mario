package com.mario.assistant.domain.forest;

import com.mario.assistant.domain.model.TextBlock;
import com.mario.assistant.domain.model.UiNode;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 芭芭农场纯 JVM 判定：主页识别、施肥与「立即领肥」里程碑、礼包弹窗、任务列表行分类与落地页状态。
 *
 * 真机 2026-12-31 取证（1200×2670）：
 * - 顶栏标题节点「支付宝·芭芭农场」；主页「任务列表」节点开任务面板，「关闭做任务集肥料弹窗」关面板。
 * - 树上「还差N次领肥料」满后变可点节点「立即领肥」，弹出「丰收礼包待领取」→ 点「立即领取」→
 *   出现「已领取/已发放」后下方灰色圆 X 在 (屏宽中线, ~71% 屏高)（实测 598,1894）。
 * - 面板 CTA 节点（去完成/领取/去逛逛）在滚动容器 clip=939..2606 内；标题与副标题节点在 CTA 左侧同带。
 * - 浏览任务落地「浏览得奖励」页当前可能显示「前方拥堵 / 刷新试试」（OCR 读作「前万拥堵」含「拥堵」）。
 */
public final class FarmPolicy {
    public enum RowKind { CLAIM, BROWSE, SKIP }
    public enum LandingState { NORMAL, CONGESTED, COMPLETED }

    public static final class TaskRow {
        public final UiNode button;
        public final String buttonText;
        public final String title;
        public final String fullText;
        public final String key;
        public final RowKind kind;
        public final String reason;

        TaskRow(UiNode button, String buttonText, String title, String fullText,
                RowKind kind, String reason) {
            this.button = button;
            this.buttonText = buttonText;
            this.title = title;
            this.fullText = fullText;
            this.key = rowKey(title);
            this.kind = kind;
            this.reason = reason;
        }
    }

    private static final Pattern COUNTER_PATTERN =
            Pattern.compile("[\\(（]\\s*\\d+\\s*/\\s*\\d+\\s*[\\)）]");
    private static final Pattern FERTILIZER_PATTERN = Pattern.compile("^肥料\\s*(\\d+)$");

    private static final String[] HARD_SKIP_KEYWORDS = {
            "充值", "下单", "购买", "支付", "开通", "捐款", "基金", "保险", "投保",
            "下载", "安装", "招募", "通关", "玩一玩", "冰河", "快手", "淘宝", "天猫", "京东"
    };

    private FarmPolicy() { }

    // ---------- 页面识别与主页节点 ----------

    /** 当前无障碍树是否已在芭芭农场小程序内（顶栏标题节点含「芭芭农场」）。 */
    public static boolean isInFarmPackage(List<UiNode> nodes) {
        if (nodes == null) return false;
        for (UiNode n : nodes) {
            if (n != null && n.visible && n.top < 320 && n.text != null
                    && n.text.replace(" ", "").contains("芭芭农场")) return true;
        }
        return false;
    }

    public static boolean isFarmMain(List<UiNode> nodes) {
        if (nodes == null) return false;
        boolean title = false;
        for (UiNode n : nodes) {
            if (n == null || !n.visible || n.text == null) continue;
            if (n.top < 320 && n.text.replace(" ", "").contains("芭芭农场")) title = true;
        }
        return title && findNodeByExact(nodes, "任务列表") != null;
    }

    public static boolean isTaskPanel(List<UiNode> nodes) {
        return findClosePanel(nodes) != null;
    }

    public static UiNode findClosePanel(List<UiNode> nodes) {
        return findNodeByExact(nodes, "关闭做任务集肥料弹窗");
    }

    public static UiNode findOpenPanelButton(List<UiNode> nodes) {
        return findNodeByExact(nodes, "任务列表");
    }

    public static UiNode findMilestoneClaimButton(List<UiNode> nodes) {
        return findNodeByExact(nodes, "立即领肥");
    }

    public static UiNode findNodeByExact(List<UiNode> nodes, String expected) {
        if (nodes == null) return null;
        for (UiNode n : nodes) {
            if (n != null && n.visible && n.text != null && expected.equals(n.text.trim())) return n;
        }
        return null;
    }

    /** 主页「施肥」按钮文本 OCR：精确等于「施肥」（排除「一键施肥5次」），且下方附近有「肥料NNN」余额。 */
    public static TextBlock findFertilizeLabel(List<TextBlock> boxes, int height) {
        if (boxes == null || height <= 0) return null;
        for (TextBlock b : boxes) {
            if (b == null || b.text == null || !b.hasBounds()) continue;
            if (!"施肥".equals(clean(b.text))) continue;
            if (b.centerY() < height * 55 / 100 || b.centerY() > height * 88 / 100) continue;
            if (findFertilizerAmountBox(boxes, height) != null) return b;
        }
        return null;
    }

    public static TextBlock findFertilizerAmountBox(List<TextBlock> boxes, int height) {
        if (boxes == null || height <= 0) return null;
        for (TextBlock b : boxes) {
            if (b == null || b.text == null || !b.hasBounds()) continue;
            if (FERTILIZER_PATTERN.matcher(b.text.replace(" ", "").trim()).matches()
                    && b.top > height * 65 / 100 && b.top < height * 90 / 100) {
                return b;
            }
        }
        return null;
    }

    public static int fertilizerBalance(List<TextBlock> boxes, int height) {
        TextBlock box = findFertilizerAmountBox(boxes, height);
        if (box == null) return -1;
        try {
            return Integer.parseInt(box.text.replace(" ", "").trim().substring(2));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // ---------- 丰收礼包弹窗 ----------

    public static boolean isGiftPackPending(List<TextBlock> boxes) {
        return boxes != null && containsAnyText(boxes, "丰收礼包待领取", "丰收札包待领取", "礼包待领取");
    }

    /** 领取后的正面证据：「丰收礼包已领取」「100肥料已发放」（容忍 OCR「礼→札」「已→己」）。 */
    public static boolean isGiftPackClaimed(List<TextBlock> boxes) {
        if (boxes == null) return false;
        for (TextBlock b : boxes) {
            if (b == null || b.text == null) continue;
            String t = clean(b.text);
            if (t.contains("已发放") || t.contains("己发放") || t.contains("已發放")) return true;
            if (t.contains("礼包") && (t.contains("已领取") || t.contains("己领取"))) return true;
            if (t.contains("札包") && (t.contains("已领取") || t.contains("己领取"))) return true;
        }
        return false;
    }

    public static TextBlock findGiftClaimButton(List<TextBlock> boxes) {
        if (boxes == null) return null;
        for (TextBlock b : boxes) {
            if (b != null && b.text != null && b.hasBounds() && "立即领取".equals(clean(b.text))) {
                return b;
            }
        }
        return null;
    }

    /** 礼包弹窗灰色圆 X 关闭钮：实测在屏幕中线、约 71% 屏高（1200×2670 上为 (600,1896)，实测 (598,1894)）。 */
    public static int[] giftClosePoint(int width, int height) {
        return new int[]{width / 2, height * 71 / 100};
    }

    // ---------- 任务列表面板 ----------

    public static List<TaskRow> parseTaskRows(List<UiNode> nodes, int width, int height) {
        List<TaskRow> out = new ArrayList<>();
        if (nodes == null || !isTaskPanel(nodes)) return out;
        for (UiNode cta : nodes) {
            if (cta == null || !cta.visible || !cta.hasBounds() || cta.text == null) continue;
            String btn = clean(cta.text);
            if (!btn.equals("去完成") && !btn.equals("领取") && !btn.equals("去逛逛")) continue;
            if (!cta.inViewport() || cta.centerY() < 900) continue;

            List<UiNode> texts = new ArrayList<>();
            for (UiNode n : nodes) {
                if (n == null || !n.visible || !n.hasBounds() || n.text == null || n == cta) continue;
                String t = clean(n.text);
                if (t.isEmpty() || btn.equals(t)) continue;
                if (n.right > cta.left - 5 || n.left < width * 15 / 100) continue;
                int cy = n.centerY();
                if (cy < cta.top - 60 || cy > cta.bottom + 60) continue;
                texts.add(n);
            }
            texts.sort((a, b) -> Integer.compare(a.top, b.top));
            StringBuilder full = new StringBuilder();
            String title = "";
            for (UiNode n : texts) {
                String t = n.text.replace(" ", "").trim();
                if (title.isEmpty()) title = t;
                if (full.length() > 0) full.append(' ');
                full.append(t);
            }
            out.add(classifyRow(cta, btn, title, full.toString()));
        }
        out.sort((a, b) -> Integer.compare(a.button.top, b.button.top));
        return out;
    }

    static String rowKey(String title) {
        String t = title == null ? "" : title;
        return COUNTER_PATTERN.matcher(t).replaceAll("").replace(" ", "").trim();
    }

    private static TaskRow classifyRow(UiNode cta, String btn, String title, String fullText) {
        for (String kw : HARD_SKIP_KEYWORDS) {
            if (fullText.contains(kw)) {
                return new TaskRow(cta, btn, title, fullText, RowKind.SKIP, "跳过风险/外部词：" + kw);
            }
        }
        if ("去逛逛".equals(btn)) {
            return new TaskRow(cta, btn, title, fullText, RowKind.SKIP, "去逛逛跳外部页不做");
        }
        if ("领取".equals(btn)) {
            return new TaskRow(cta, btn, title, fullText, RowKind.CLAIM, "领取肥料奖励");
        }
        // 精确白名单浏览行（真机验证入口），排除招募/通关/外部跳转类任务。
        if (title.contains("逛好物") || title.contains("看精选商品")) {
            return new TaskRow(cta, btn, title, fullText, RowKind.BROWSE, "15s浏览类任务");
        }
        return new TaskRow(cta, btn, title, fullText, RowKind.SKIP, "非白名单任务类型");
    }

    // ---------- 浏览落地页 ----------

    public static LandingState classifyLanding(List<TextBlock> boxes, int height) {
        if (boxes == null) return LandingState.NORMAL;
        for (TextBlock b : boxes) {
            if (b == null || b.text == null) continue;
            if (b.text.contains("拥堵") || b.text.contains("刷新试试")) return LandingState.CONGESTED;
        }
        for (TextBlock b : boxes) {
            if (b == null || b.text == null) continue;
            if (b.top < height / 3 && (b.text.contains("任务已完成") || b.text.contains("浏览完成")
                    || b.text.contains("奖励已到账"))) {
                return LandingState.COMPLETED;
            }
        }
        return LandingState.NORMAL;
    }

    public static TextBlock findRefreshButton(List<TextBlock> boxes) {
        if (boxes == null) return null;
        for (TextBlock b : boxes) {
            if (b != null && b.text != null && b.text.replace(" ", "").contains("刷新试试")) return b;
        }
        return null;
    }

    /**
     * 「浏览得奖励」页顶部木牌完成标志：真机 12-31 实测开始是「滑动以计时」（必须滑动才计时，纯停留不走表），
     * 滑够后木牌变为「已获得肥料」且任务行从列表消失。只认顶部带（top < 18% 屏高），排除页面下方商品文案。
     */
    public static boolean isBrowseRewardEarned(List<TextBlock> boxes, int height) {
        if (boxes == null || height <= 0) return false;
        for (TextBlock b : boxes) {
            if (b == null || b.text == null || b.top >= height * 22 / 100) continue;
            String t = clean(b.text);
            // 单板模板完结文案「已获得肥料」；多档位模板首档达成后标签变为「已领取」（限定顶部木牌带）
            if (t.contains("已获得肥料") || t.contains("已获得肥")) return true;
            if ("已领取".equals(t) || "己领取".equals(t)) return true;
        }
        return false;
    }

    private static boolean containsAnyText(List<TextBlock> boxes, String... needles) {
        for (TextBlock b : boxes) {
            if (b == null || b.text == null) continue;
            for (String n : needles) if (b.text.contains(n)) return true;
        }
        return false;
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace(" ", "").replace("　", "").trim();
    }
}
