package com.mario.assistant.domain.forest;

import com.mario.assistant.domain.model.TextBlock;
import com.mario.assistant.domain.model.UiNode;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 蚂蚁庄园纯 JVM 判定：主页识别、饲料任务面板行解析、答题/视频/浏览/收蛋/喂食/捐蛋目标。
 *
 * 真机 2026-12-31 取证（1200×2670）：
 * - 庄园画布渲染，主页只有顶栏无障碍节点；底部「领饲料」与「家庭」会被 OCR 粘成「领饲料家庭」。
 * - 「饲料任务」面板有真实节点：关闭节点 contentDescription「关闭饲料任务弹窗」、按钮节点
 *   「去答题 / 去完成 / 领取30克饲料 / 领取90克饲料」，标题在按钮左上方（OCR），图标字在 x≈65~89。
 * - 答题后按钮节点为「去领取饲料」（上方有干扰 tip「去看看」不可点），领完回面板出现「领取N克饲料」。
 */
public final class ManorPolicy {
    public static final int FEED_PER_MEAL = 180;

    public enum FeedKind { CLAIM, QUIZ, VIDEO, GROCERY, SKIP }

    public static final class FeedTask {
        public final UiNode button;
        public final String buttonText;
        public final String title;
        public final String key;
        public final FeedKind kind;

        FeedTask(UiNode button, String buttonText, String title, FeedKind kind) {
            this.button = button;
            this.buttonText = buttonText;
            this.title = title;
            this.key = kind + "|" + buttonText + "|" + (title.isEmpty() ? buttonText : title);
            this.kind = kind;
        }
    }

    private static final Pattern GRAMS_PATTERN = Pattern.compile("^[^\\d]{0,2}(\\d{2,6})[gG]$");
    private static final Pattern EGGS_PATTERN = Pattern.compile("当前还有(\\d+)颗爱心蛋可捐");

    private ManorPolicy() { }

    // ---------- 主页与面板状态 ----------

    public static boolean isFeedPanel(List<UiNode> nodes, List<TextBlock> boxes, int height) {
        if (findCloseFeedPanel(nodes) != null) return true;
        if (boxes == null || height <= 0) return false;
        for (TextBlock b : boxes) {
            if (b != null && b.text != null && b.text.contains("饲料任务") && b.top < height * 40 / 100) {
                return true;
            }
        }
        return false;
    }

    public static UiNode findCloseFeedPanel(List<UiNode> nodes) {
        return findExactNode(nodes, "关闭饲料任务弹窗");
    }

    public static boolean isManorHome(List<UiNode> nodes, List<TextBlock> boxes, int height) {
        if (height <= 0 || !isManorPackageTitle(nodes)) return false;
        if (isFeedPanel(nodes, boxes, height)) return false;
        // 排除捐蛋面板/弹窗等覆盖态：有「我已助力」列表头或「当前还有…爱心蛋可捐」节点时不算主页。
        if (nodes != null) {
            for (UiNode n : nodes) {
                if (n == null || !n.visible || n.text == null) continue;
                String t = n.text.replace(" ", "");
                if (t.startsWith("我已助力") || EGGS_PATTERN.matcher(t).find()) return false;
            }
        }
        boolean feedLabel = false, donateLabel = false;
        if (boxes != null) {
            for (TextBlock b : boxes) {
                if (b == null || b.text == null || b.top < height * 88 / 100) continue;
                if (b.text.contains("领饲料")) feedLabel = true;
                if (b.text.contains("去捐蛋")) donateLabel = true;
            }
        }
        return feedLabel && donateLabel;
    }

    private static boolean isManorPackageTitle(List<UiNode> nodes) {
        if (nodes == null) return false;
        for (UiNode n : nodes) {
            if (n != null && n.visible && n.top < 320 && n.text != null
                    && n.text.replace(" ", "").equals("蚂蚁庄园")) return true;
        }
        return false;
    }

    /** 底部「领饲料」槽位图标中心（x≈27.3% 屏宽，y≈89.3% 屏高）；OCR 常把标签与右侧粘连，故用槽位几何。 */
    public static int[] feedEntryPoint(int width, int height) {
        return new int[]{width * 273 / 1000, height * 893 / 1000};
    }

    /** 底部「去捐蛋」槽位图标中心（x≈58.1% 屏宽，y≈89.3% 屏高）。 */
    public static int[] donateEntryPoint(int width, int height) {
        return new int[]{width * 581 / 1000, height * 893 / 1000};
    }

    // ---------- 饲料任务面板 ----------

    public static List<FeedTask> parseFeedTasks(List<UiNode> nodes, List<TextBlock> boxes,
                                                int width, int height) {
        List<FeedTask> out = new ArrayList<>();
        if (nodes == null || !isFeedPanel(nodes, boxes, height)) return out;
        for (UiNode n : nodes) {
            if (n == null || !n.visible || !n.hasBounds() || n.text == null) continue;
            String btn = clean(n.text);
            if (btn.equals("去答题") || btn.equals("去完成")) {
                String title = findRowTitle(boxes, n, width, height);
                out.add(new FeedTask(n, btn, title, classifyFeedButton(btn, title)));
            } else if (isClaimFeedLabel(btn)) {
                out.add(new FeedTask(n, btn, findRowTitle(boxes, n, width, height), FeedKind.CLAIM));
            }
        }
        out.sort((a, b) -> Integer.compare(a.button.top, b.button.top));
        return out;
    }

    public static boolean isClaimFeedLabel(String btn) {
        return btn.startsWith("领取") && btn.contains("饲料") && btn.length() <= 12;
    }

    public static FeedKind classifyFeedButton(String btn, String title) {
        String t = title == null ? "" : title;
        if (isClaimFeedLabel(btn)) return FeedKind.CLAIM;
        if ("去答题".equals(btn) || (btn.equals("去完成") && t.contains("小课堂"))) return FeedKind.QUIZ;
        if (btn.equals("去完成") && (t.contains("小视频") || t.contains("公益"))) return FeedKind.VIDEO;
        if (btn.equals("去完成") && t.contains("杂货铺")) return FeedKind.GROCERY;
        return FeedKind.SKIP;
    }

    /** 标题在按钮左上：left ≥ 16% 屏宽（排除 x≈70 的图标字）、right 在按钮左侧，取最靠上一条 OCR。 */
    private static String findRowTitle(List<TextBlock> boxes, UiNode button, int width, int height) {
        TextBlock best = null;
        if (boxes == null) return "";
        for (TextBlock b : boxes) {
            if (b == null || b.text == null || !b.hasBounds()) continue;
            String text = clean(b.text);
            if (text.length() < 2) continue;
            if (b.left < width * 16 / 100 || b.right > button.left - 20) continue;
            if (b.centerY() < button.centerY() - 120 || b.top > button.centerY() + 30) continue;
            if (best == null || b.top < best.top) best = b;
        }
        return best == null ? "" : clean(best.text);
    }

    // ---------- 答题子流程 ----------

    public static UiNode findQuizClaimButton(List<UiNode> nodes) {
        if (nodes == null) return null;
        UiNode best = null;
        for (UiNode n : nodes) {
            if (n == null || !n.visible || !n.hasBounds() || n.text == null) continue;
            String t = clean(n.text);
            if (t.startsWith("去领取") && t.contains("饲料") && t.length() <= 12) {
                if (best == null || n.top < best.top) best = n;
            }
        }
        return best;
    }

    public static boolean isQuizResult(List<UiNode> nodes) {
        if (findQuizClaimButton(nodes) != null) return true;
        if (nodes == null) return false;
        for (UiNode n : nodes) {
            if (n != null && n.visible && n.text != null
                    && (n.text.contains("答案：") || n.text.contains("答案:"))) return true;
        }
        return false;
    }

    /** 未作答时返回垂直居中偏下区域的选项（至少 2 个才视为有效答题页），按纵向排序。 */
    public static List<UiNode> findQuizOptions(List<UiNode> nodes, int height) {
        List<UiNode> out = new ArrayList<>();
        if (nodes == null || height <= 0) return out;
        for (UiNode n : nodes) {
            if (n == null || !n.visible || !n.hasBounds() || n.text == null) continue;
            String t = clean(n.text);
            if (t.length() < 2 || t.length() > 20) continue;
            if (t.contains("答案") || t.contains("解析") || t.contains("来源") || t.contains("看看")
                    || t.contains("正确") || t.contains("错误") || t.contains("领取")) continue;
            int cy = n.centerY();
            if (cy < height * 48 / 100 || cy > height * 80 / 100) continue;
            out.add(n);
        }
        out.sort((a, b) -> Integer.compare(a.top, b.top));
        return out;
    }

    // ---------- 浏览/视频子流程 ----------

    public static boolean isVideoTaskDone(List<TextBlock> boxes, int height) {
        if (boxes == null || height <= 0) return false;
        for (TextBlock b : boxes) {
            if (b != null && b.text != null && b.text.contains("任务已完成") && b.top < height / 3) return true;
        }
        return false;
    }

    // ---------- 主页收蛋与喂食 ----------

    /** 地上可收取鸡蛋的标签框；点击点在其中心略上方（图标/标签交界，实测有效）。 */
    public static TextBlock findEggCollectLabel(List<TextBlock> boxes, int height) {
        if (boxes == null || height <= 0) return null;
        for (TextBlock b : boxes) {
            if (b == null || b.text == null || !b.hasBounds()) continue;
            String t = clean(b.text);
            if (t.length() <= 4 && t.endsWith("可收取")) {
                if (b.centerY() > height * 50 / 100 && b.centerY() < height * 85 / 100) return b;
            }
        }
        return null;
    }

    public static TextBlock findFeedBag(List<TextBlock> boxes, int width, int height) {
        if (boxes == null || width <= 0 || height <= 0) return null;
        TextBlock best = null;
        for (TextBlock b : boxes) {
            if (b == null || b.text == null || !b.hasBounds()) continue;
            String t = clean(b.text);
            if (!GRAMS_PATTERN.matcher(t).matches()) continue;
            if (b.centerX() < width * 65 / 100 || b.centerY() < height * 88 / 100) continue;
            if (best == null || b.right > best.right) best = b;
        }
        return best;
    }

    public static int feedGrams(TextBlock bag) {
        if (bag == null || bag.text == null) return -1;
        Matcher m = GRAMS_PATTERN.matcher(clean(bag.text));
        if (!m.matches()) return -1;
        try {
            return Integer.parseInt(m.group(1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** 饲料袋图标在克数文本上方：点击点取袋身（实测 (930,2386) 喂食扣 180g）。 */
    public static int[] feedTapPoint(TextBlock bag, int height) {
        return new int[]{bag.centerX(), bag.top - height * 20 / 1000};
    }

    // ---------- 捐爱心蛋 ----------

    public static UiNode findDonateListFirstButton(List<UiNode> nodes) {
        UiNode best = null;
        if (nodes == null) return null;
        for (UiNode n : nodes) {
            if (n == null || !n.visible || !n.hasBounds() || n.text == null) continue;
            if (!"去捐蛋".equals(clean(n.text)) || n.top < 300) continue;
            if (best == null || n.top < best.top) best = n;
        }
        return best;
    }

    /** 详情页或数量确认弹窗里的「立即捐蛋」：弹窗按钮高 85px，背景页按钮高 143px，取最扁的弹窗按钮节点。 */
    public static UiNode findImmediateDonateButton(List<UiNode> nodes) {
        UiNode best = null;
        if (nodes == null) return null;
        for (UiNode n : nodes) {
            if (n == null || !n.visible || !n.hasBounds() || n.text == null) continue;
            if (!"立即捐蛋".equals(clean(n.text))) continue;
            if (best == null || (n.bottom - n.top) < (best.bottom - best.top)) best = n;
        }
        return best;
    }

    /**
     * 数量确认弹窗的真实确认按钮。真机 12-34 实测：详情页 a11y 树预加载了隐藏的弹窗节点——
     * 标题「捐爱心蛋」、余额行「当前还有N颗爱心蛋可捐」都在，而隐藏弹窗按钮是退化框 2606-2606（被父容器裁掉），
     * 详情页按钮是 2385-2528；弹窗真正打开时弹窗按钮才落在 2414-2499（top ≥ 90% 屏高、非退化框）。
     */
    public static UiNode findDonateModalConfirmButton(List<UiNode> nodes, int height) {
        if (nodes == null || height <= 0) return null;
        for (UiNode n : nodes) {
            if (n == null || !n.visible || !n.hasBounds() || n.text == null) continue;
            if (!"立即捐蛋".equals(clean(n.text))) continue;
            if (n.top >= height * 90 / 100 && n.bottom <= height * 96 / 100
                    && n.bottom - n.top >= 20) return n;
        }
        return null;
    }

    public static boolean isDonateModalOpen(List<UiNode> nodes, int height) {
        return findDonateModalConfirmButton(nodes, height) != null;
    }

    /** 庄园主页壳（顶栏「蚂蚁庄园」且已无捐蛋面板/详情按钮）：退捐蛋时用它及时停按 BACK，防多按退出小程序。 */
    public static boolean isManorHomeShell(List<UiNode> nodes) {
        if (!isManorPackageTitle(nodes)) return false;
        for (UiNode n : nodes) {
            if (n == null || !n.visible || n.text == null) continue;
            String t = clean(n.text);
            if (t.equals("去捐蛋") || t.equals("立即捐蛋") || t.startsWith("我已助力")
                    || t.contains("本次捐了")) return false;
        }
        return true;
    }

    /** 返回 -1 表示尚未读到弹窗余额行；读到余额行时返回剩余可捐颗数。 */
    public static int donateModalEggsLeft(List<UiNode> nodes) {
        if (nodes == null) return -1;
        for (UiNode n : nodes) {
            if (n == null || !n.visible || n.text == null) continue;
            Matcher m = EGGS_PATTERN.matcher(n.text.replace(" ", ""));
            if (m.find()) {
                try {
                    return Integer.parseInt(m.group(1));
                } catch (NumberFormatException ignored) { }
            }
        }
        return -1;
    }

    public static boolean isDonateSuccess(List<UiNode> nodes) {
        if (nodes == null) return false;
        for (UiNode n : nodes) {
            if (n != null && n.visible && n.text != null) {
                String t = n.text.replace(" ", "");
                if (t.contains("本次捐了") && t.contains("爱心蛋")) return true;
            }
        }
        return false;
    }

    public static UiNode findExactNode(List<UiNode> nodes, String expected) {
        if (nodes == null) return null;
        for (UiNode n : nodes) {
            if (n != null && n.visible && n.text != null && expected.equals(n.text.trim())) return n;
        }
        return null;
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace(" ", "").replace("　", "").trim();
    }
}
