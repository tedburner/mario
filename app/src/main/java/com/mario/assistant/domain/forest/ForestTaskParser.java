package com.mario.assistant.domain.forest;

import com.mario.assistant.domain.model.TextBlock;
import com.mario.assistant.domain.model.UiNode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 从无障碍树拍平出的节点中解析森林任务行。
 * 不依赖任务名：用 CTA 文案定位行，再按几何关系取左侧标题、右侧奖励和行内说明。
 */
public final class ForestTaskParser {
    /**
     * 用于「这一行左边那句是不是标题」的严格判定。
     * 不能直接用 CtaClassifier：标题本身常以动词开头（「玩一玩森林乐消消」「去守护古树得奖励」），
     * 宽松判定会把标题误判成按钮，整行就丢了。
     */
    private static final String[] STRICT_CTA = {
            "逛一逛", "去看看", "去逛逛", "去参与", "去领取", "立即领取", "领取", "继续看", "得更多",
            "签到", "马上玩", "去完成", "今日完成", "已领取", "已完成", "去践行",
            "继续看", "得更多",
            "去收取", "去收", "收取", "去抽奖", "去守护", "去下单", "去购买", "去兑换",
            "去看全部", "立即抽奖", "收下奖励"
    };
    private static final int ROW_BAND = 90;
    /** 弹窗头部（活力值、森林寻宝、页签、顶部横幅）在锚点失效时会被误当任务行，直接排除。 */
    private static final String[] HEADER_TITLES = {
            "我的活力值", "森林寻宝", "天地灵根", "1吨能量", "活力值奖励", "小队奖励",
            "返回签到", "限时挑战", "今日累计奖励", "任务进度", "翻倍卡", "今日继续赚能量"
    };
    /** 标题至少要有中文或字母数字，排除滚动错位时抓到的「g」「--」这类碎片。 */
    private static final Pattern MEANINGFUL_TITLE = Pattern.compile("[\\u4e00-\\u9fa5A-Za-z0-9]");
    /** 图标能量数字被 OCR 与标题并成一行时的前缀（如「30g」读成「300」、「10g」）。 */
    private static final Pattern ICON_AMOUNT_PREFIX =
            Pattern.compile("^\\+?\\d+(?:\\.\\d+)?[gG]?(?=\\S)");
    private static final Pattern REWARD =
            Pattern.compile("^\\+?\\d+(\\.\\d+)?(g|G|t|T|kg|吨|次|个)?$");
    /** 里程碑那排（+40g已领取 / +60g立即领取），用作任务列表的上边界。 */
    private static final Pattern MILESTONE_ROW =
            Pattern.compile("^\\+?\\d+(\\.\\d+)?(g|G|t|T|kg)?(立即领取|已领取)$");

    public static List<ForestTask> parse(List<UiNode> nodes, int width, int height,
                                  ForestTaskPolicy.Installed installed) {
        return parse(nodes, null, width, height, installed);
    }

    /**
     * 解析奖励页任务行：按钮用无障碍节点拿精确坐标，标题优先用同行 OCR 文本。
     *
     * <p>真机 12-31 取证：弹窗里 6 行任务的标题都是画布绘制，无障碍树里只有右侧按钮节点；
     * 左邻 ±90px 内的文本其实是弹窗背后的游离字（如「重新加载」）或森林主页底栏（「森林广场」「公益林」），
     * 导致 6 行里 3 行整行丢失、3 行顶着假标题互相顶替。背景节点通过「与 CTA 同一滚动裁剪窗口」排除，
     * 标题区用 OCR 还原（OCR 看到的是不透明弹窗卡片上的真实行标题）。</p>
     */
    public static List<ForestTask> parse(List<UiNode> nodes, List<TextBlock> ocrBlocks, int width, int height,
                                  ForestTaskPolicy.Installed installed) {
        List<ForestTask> tasks = new ArrayList<>();
        if (width <= 0 || height <= 0) return tasks;
        // 「任务进度:」以下才是任务列表；上方是活力值兑换、森林寻宝抽奖、里程碑奖励，不能当任务行点。
        int listTop = taskListTop(nodes);
        // 奖励弹窗内的任务按钮都在列表滚动容器内（真机 clipTop=445）；背景层按钮（如「去保护」）clipTop=0。
        int sheetClipTop = 0;
        for (UiNode node : nodes) {
            if (node != null && node.visible && node.hasBounds() && node.inViewport()
                    && isCta(normalize(node.text))) {
                sheetClipTop = Math.max(sheetClipTop, node.clipTop);
            }
        }
        int titleMinX = width / 5;
        Set<String> seen = new HashSet<>();
        for (UiNode cta : nodes) {
            if (cta == null || !cta.visible || !cta.hasBounds() || !cta.inViewport()) continue;
            if (cta.centerY() < listTop) continue;
            if (sheetClipTop > 0 && cta.clipTop != sheetClipTop) continue;
            String ctaText = normalize(cta.text);
            if (!isCta(ctaText)) continue;
            if (cta.left < 0 || cta.right > width || cta.top < 0 || cta.bottom > height) continue;

            UiNode titleNode = null;
            String reward = null;
            StringBuilder detail = new StringBuilder();
            for (UiNode node : nodes) {
                if (node == null || node == cta || !node.visible || !node.hasBounds() || !node.inViewport()) continue;
                if (!sameScrollClip(node, cta)) continue;
                String text = normalize(node.text);
                if (text.isEmpty()) continue;
                if (node.right <= cta.left && node.left >= titleMinX) {
                    if (Math.abs(node.centerY() - cta.centerY()) <= 60
                            && !isCtaLike(text) && !isReward(text)) {
                        if (titleNode == null || node.right > titleNode.right
                                || (node.right == titleNode.right && area(node) < area(titleNode))) {
                            titleNode = node;
                        }
                    }
                } else if (node.right > cta.left && reward == null && isReward(text)
                        && Math.abs(node.centerY() - cta.centerY()) <= ROW_BAND) {
                    reward = text;
                }
            }
            String ocrTitle = findOcrTitle(ocrBlocks, cta.centerY(), cta.left, titleMinX);
            String title = ocrTitle != null ? ocrTitle : (titleNode == null ? null : normalize(titleNode.text));
            if (title == null || title.isEmpty() || title.equals(ctaText)) continue;
            if (title.length() < 2 || !MEANINGFUL_TITLE.matcher(title).find()) continue;
            if (isHeaderTitle(title)) continue;
            for (UiNode node : nodes) {
                if (node == null || node == cta || node == titleNode) continue;
                if (!node.visible || !node.hasBounds() || !node.inViewport()) continue;
                if (!sameScrollClip(node, cta)) continue;
                if (Math.abs(node.centerY() - cta.centerY()) > ROW_BAND) continue;
                String text = normalize(node.text);
                if (text.isEmpty() || text.equals(title) || isCtaLike(text) || isReward(text)) continue;
                if (detail.length() > 0) detail.append(' ');
                detail.append(text);
            }
            appendOcrDetail(ocrBlocks, detail, title, cta.centerY(), cta.left, titleMinX);
            String key = title + "|" + ctaText;
            if (!seen.add(key)) continue;
            ForestTaskPolicy.Decision decision =
                    ForestTaskPolicy.decide(title, ctaText, detail.toString(), installed);
            tasks.add(new ForestTask(title, ctaText, reward, detail.toString(), cta.id,
                    cta.left, cta.top, cta.right, cta.bottom, decision.kind,
                    decision.targetPackage, decision.observeThirdParty, decision.reason));
        }
        tasks.sort((a, b) -> Integer.compare(a.top, b.top));
        return tasks;
    }

    private static boolean sameScrollClip(UiNode node, UiNode cta) {
        return node.clipTop == cta.clipTop && node.clipBottom == cta.clipBottom;
    }

    private static String findOcrTitle(List<TextBlock> boxes, int ctaCenterY, int ctaLeft,
                                       int titleMinX) {
        if (boxes == null || boxes.isEmpty()) return null;
        List<TextBlock> matched = new ArrayList<>();
        for (TextBlock box : boxes) {
            String text = ocrTitleText(box, ctaCenterY, ctaLeft, titleMinX);
            if (text == null) continue;
            matched.add(new TextBlock(text, Math.max(box.left, titleMinX), box.top, box.right, box.bottom));
        }
        if (matched.isEmpty()) return null;
        matched.sort(Comparator.comparingInt(b -> b.left));
        StringBuilder sb = new StringBuilder();
        for (TextBlock box : matched) sb.append(box.text);
        return sb.toString();
    }

    /** 取出标题区 OCR 文本：图标区起点（left < titleMinX）的合并框先剥掉开头的能量数字。 */
    private static String ocrTitleText(TextBlock box, int ctaCenterY, int ctaLeft, int titleMinX) {
        if (box == null || box.text == null || !box.hasBounds()) return null;
        if (Math.abs(box.centerY() - ctaCenterY) > 45) return null;
        // 框右边界必须真正伸进标题文字区（过滤纯图标框「10g」），右端不越过按钮
        if (box.right < titleMinX + 30 || box.right > ctaLeft - 10) return null;
        String text = normalize(box.text);
        if (box.left < titleMinX) text = stripIconPrefix(text);
        if (text.length() < 2) return null;
        if (isReward(text) || ForestTaskPolicy.PROGRESS_FRAGMENT.matcher(text).matches()) return null;
        if (isHeaderTitle(text) || !MEANINGFUL_TITLE.matcher(text).find()) return null;
        return text;
    }

    private static final String[] TITLE_START_VERBS = {
            "去", "逛", "看", "玩", "马上", "立即", "领", "签到", "收", "做", "参与",
            "登录", "升级", "添加", "录", "给", "下", "全"
    };

    /** 图标区合并框剥前缀：优先截到前 5 字内最早出现的标题起始动词，兼容「r去…」「(10g去…」「TUa去…」。 */
    private static String stripIconPrefix(String raw) {
        String text = ICON_AMOUNT_PREFIX.matcher(raw).replaceFirst("");
        for (String verb : TITLE_START_VERBS) {
            if (text.startsWith(verb)) return text;
        }
        int best = -1;
        for (String verb : TITLE_START_VERBS) {
            int idx = text.indexOf(verb);
            if (idx > 0 && idx <= 5 && (best < 0 || idx < best)) best = idx;
        }
        if (best > 0) return text.substring(best);
        return text.replaceAll("^[^\\u4e00-\\u9fa5]+", "");
    }

    private static void appendOcrDetail(List<TextBlock> boxes, StringBuilder detail, String title,
                                        int ctaCenterY, int ctaLeft, int titleMinX) {
        if (boxes == null) return;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null || !box.hasBounds()) continue;
            int dy = Math.abs(box.centerY() - ctaCenterY);
            if (dy <= 45 || dy > 75) continue; // 标题行本身不再重复塞进 detail
            String text = ocrTitleText(box, ctaCenterY, ctaLeft, titleMinX);
            if (text == null || text.isEmpty() || isCtaLike(text)) continue;
            if (title.contains(text) || detail.indexOf(text) >= 0) continue;
            if (detail.length() > 0) detail.append(' ');
            detail.append(text);
        }
    }

    public static String describe(List<ForestTask> tasks) {
        StringBuilder sb = new StringBuilder();
        for (ForestTask task : tasks) {
            if (sb.length() > 0) sb.append(" | ");
            sb.append(task.title).append('/').append(task.cta).append('/').append(task.kind);
            if (task.kind == ForestTask.Kind.SKIP) sb.append("(").append(task.reason).append(')');
        }
        return sb.toString();
    }

    private static boolean isCta(String text) {
        return CtaClassifier.classify(text) != CtaClassifier.Action.NONE;
    }

    private static boolean isCtaLike(String text) {
        for (String cta : STRICT_CTA) if (cta.equals(text)) return true;
        return false;
    }

    private static boolean isHeaderTitle(String title) {
        // 必须用 startsWith：任务行「去森林寻宝抽1t能量」包含「森林寻宝」，
        // 之前的 contains 把它当头部横幅整行排除，真机 2026-11-19 确认该任务从未进入候选。
        for (String header : HEADER_TITLES) if (title.startsWith(header)) return true;
        return false;
    }

    /**
     * 任务列表的起始 y。
     *
     * <p>真机上「今日累计奖励」是画布文本，无障碍树里没有；任务做满后「任务进度」又会变成
     * 「明天再来」，两个锚点都会消失。所以再退一层：用里程碑那排（+40g已领取 / +60g立即领取）
     * 的底边作分界。三者都没有（已经滚出屏）才按 0 处理——那种情况下头部也不在屏上。</p>
     */
    private static int taskListTop(List<UiNode> nodes) {
        int top = 0;
        for (UiNode node : nodes) {
            if (node == null || node.text == null) continue;
            String text = normalize(node.text);
            if (text.startsWith("任务进度") || text.contains("今日累计奖励")
                    || text.startsWith("明天再来") || MILESTONE_ROW.matcher(text).matches()) {
                top = Math.max(top, node.bottom);
            }
        }
        return top;
    }

    private static boolean isReward(String text) {
        return REWARD.matcher(text).matches();
    }

    private static int area(UiNode node) {
        return (node.right - node.left) * (node.bottom - node.top);
    }

    private static String normalize(String text) {
        return text == null ? "" : text.replace(" ", "").replace("\u00a0", "")
                .replace("，", ",").replace("|", "").trim();
    }
}
