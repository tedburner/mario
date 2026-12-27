package com.mario.assistant.domain.welfare;

import com.mario.assistant.domain.model.TextBlock;

import java.util.List;

/**
 * 激励广告底部按钮的结构化定位：
 * 以固定锚点（平台披露行“进入详情页或第三方应用”，或视频播放态右下角“广告”标识）
 * 为基准，在其上方固定几何带内找唯一按钮。按钮文案不限——抢购、支付、充值等文案都可能
 * 出现，点击后本项目只在落地页停留计时、不做任何点击，不会产生订单；只拒绝会直接安装
 * 应用的按钮。
 */
public final class AdPromptMatcher {
    private static final String[] DENIED_LABELS = {"下载", "安装"};

    public static TextBlock findDetails(List<TextBlock> boxes, int width, int height) {
        if (width <= 0 || height <= 0) return null;
        TextBlock disclosure = findDisclosure(boxes);
        if (disclosure != null) {
            TextBlock action = findActionAbove(boxes, disclosure, width, height);
            if (action != null) return action;
        }
        return findVideoStateAction(boxes, width, height);
    }

    public static TextBlock findDisclosure(List<TextBlock> boxes) {
        TextBlock found = null;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            if (!isDisclosureLine(box.text.replace(" ", ""))) continue;
            if (found != null) return null;
            found = box;
        }
        return found;
    }

    /** 跨帧稳定性的锚点：优先披露行；视频播放态用“广告”平台标识证明页面未变。 */
    public static TextBlock findStabilityAnchor(List<TextBlock> boxes, int width, int height) {
        if (width <= 0 || height <= 0) return null;
        TextBlock disclosure = findDisclosure(boxes);
        if (disclosure != null) return disclosure;
        return findAdMark(boxes, height);
    }

    private static TextBlock findAdMark(List<TextBlock> boxes, int height) {
        TextBlock found = null;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            if (!"广告".equals(box.text.replace(" ", ""))) continue;
            if (box.top < height * 88 / 100) continue;
            if (found != null) return null;
            found = box;
        }
        return found;
    }

    private static TextBlock findActionAbove(List<TextBlock> boxes,
            TextBlock disclosure, int width, int height) {
        TextBlock result = null;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null || box == disclosure) continue;
            if (!inActionBand(box, disclosure, width, height)) continue;
            if (isDeniedLabel(box.text.replace(" ", ""))) return null;
            if (isDisclosureLike(box.text.replace(" ", ""))) continue;
            if (result != null) return null;
            result = box;
        }
        return result;
    }

    private static TextBlock findVideoStateAction(List<TextBlock> boxes,
            int width, int height) {
        TextBlock adMark = findAdMark(boxes, height);
        if (adMark == null) return null;
        TextBlock result = null;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null || box == adMark) continue;
            if (!inActionBand(box, adMark, width, height)) continue;
            if (isDeniedLabel(box.text.replace(" ", ""))) return null;
            // 披露行可能被 OCR 并入后续说明（真机：进入详倩页或第三方应用后,广告继续计时），
            // 此时严格模板不成立、视频态兜底又会把它当成第二个候选，必须显式排除。
            if (isDisclosureLike(box.text.replace(" ", ""))) continue;
            if (result != null) return null;
            result = box;
        }
        return result;
    }

    private static boolean isDisclosureLine(String text) {
        // 平台样板“进入详情页或第三方应用”共 11 字；实机 ML Kit 对第 4 字不稳定
        // （已观察 详/洋/祥：详惰、详倩、洋信），仅放行该单字差异，其余字符必须逐一一致。
        return text.length() == 11 && text.startsWith("进入") && text.endsWith("页或第三方应用");
    }

    /** 披露行被 OCR 并入说明文字时的识别（不要求严格 11 字，仅用于候选排除）。 */
    private static boolean isDisclosureLike(String text) {
        // 12-27 10:04 真机：同一披露行被读成「进入洋信页或第三方应用后,广告继续计时」，
        // 第 4 字变成「洋」，旧前缀「进入详」漏排，导致它和 CTA 同时成为候选、
        // findDetails 每帧返回 null，stage 1 空转到 240 秒静默停止。
        return text.startsWith("进入") && text.contains("页或第三方应用");
    }

    /** 真机实测 (1200x2670)：按钮文字行距披露行约 77px、水平居中、行高约 58px。 */
    private static boolean inActionBand(TextBlock box, TextBlock disclosure,
            int width, int height) {
        return box.left >= 0 && box.right <= width && box.left < box.right && box.top < box.bottom
                && box.top >= height * 7 / 10
                && box.bottom >= disclosure.top - 220 && box.bottom <= disclosure.top - 10
                && box.bottom - box.top <= 200
                && Math.abs((box.left + box.right) / 2 - width / 2) <= width / 8;
    }

    private static boolean isDeniedLabel(String text) {
        for (String denied : DENIED_LABELS) if (text.contains(denied)) return true;
        return false;
    }

    /** One-line diagnosis of why a frame did not match; mirrors findDetails' own predicates. */
    public static String describe(List<TextBlock> boxes, int width, int height) {
        boolean prompt = false;
        TextBlock anchor = width > 0 && height > 0 ? findStabilityAnchor(boxes, width, height) : null;
        boolean videoState = anchor != null && "广告".equals(anchor.text);
        StringBuilder lower = new StringBuilder();
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            String text = box.text.replace(" ", "");
            if (text.contains("点击") && text.contains("15") && text.contains("秒") && text.contains("奖励")) prompt = true;
            if (width > 0 && height > 0 && box.top >= height * 7 / 10 && box.top < box.bottom) {
                if (lower.length() > 0) lower.append(' ');
                lower.append(text).append('@').append(box.top).append('-').append(box.bottom);
            }
        }
        return "prompt=" + prompt + " anchor=" + (anchor != null) + " videoState=" + videoState
                + " lower=[" + lower + "]";
    }

    public static boolean hasReward(List<TextBlock> boxes) {
        if (boxes == null) return false;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            if (isRewardText(box.text.replace(" ", ""))) return true;
        }
        return false;
    }

    /**
     * 起点内嵌广告落地页（如京东商品页）顶部的激励提示「点击商品额外得2点币」。
     * 真机 12-26 15:05：这类页面在前台仍是起点包名，返回后停在上面；OCR 既没有底部披露行
     * 也没有奖励角标，stage 4 认不出是广告详情页，干等 45 秒误报「未能确认返回后的奖励」，
     * 而同一时刻福利中心里「限时惊喜」已经变成「已领取」。
     * 12-27 真机：同页 OCR 读成「额外奖励继续浏览8秒可获得奖励,点击商品额外得」——尾部
     * 「2点币」整段丢失，只认「点击 + 点币」会漏判；「点击」与「额外得」同样能确认该激励条。
     */
    public static boolean hasAdIncentive(List<TextBlock> boxes) {
        if (boxes == null) return false;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            String text = box.text.replace(" ", "");
            if (text.contains("点击") && (text.contains("点币") || text.contains("额外得"))) return true;
        }
        return false;
    }

    /**
     * 广告结束页奖励角标：真机 OCR 会把「恭喜已获得奖励」读成「恭喜已狭得奖励」
     * （12-01 09:01 实测），只认精确文案会让结束页永远关不掉。这里要求「恭喜」与「奖励」
     * 之间最多 4 个字，覆盖已获得/已狭得/已戌得等形近误读。
     */
    public static boolean isRewardText(String text) {
        if (text == null) return false;
        return REWARD_PATTERN.matcher(text.replace(" ", "")).find();
    }

    private static final java.util.regex.Pattern REWARD_PATTERN =
            java.util.regex.Pattern.compile("恭喜[^，,。.!！?？]{0,4}奖励");
}
