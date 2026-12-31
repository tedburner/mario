package com.mario.assistant.domain.welfare;

import com.mario.assistant.domain.model.TextBlock;
import java.util.List;

public final class WelfareTaskLocator {
    /** 福利中心任务行，按用户指定优先级排列（限时任务在变体列表里，最优先）。 */
    public static final String[] ROW_TITLES = {"激励任务", "完成3个广告任务得奖励", "完成1个广告任务得奖励",
            "去携程签到领积分"};
    /** 限时行的台账键（{@link TaskEntryBudget#LIMITED_AD_TITLE} 与运行器日志都用它，保持一致）。 */
    public static final String LIMITED_AD_ROW_TITLE = "限时广告加点";

    /** 福利中心页的稳定文案锚点，覆盖顶部、任务区、限时福利和底部兑换区（页面滚到任何位置都能认出）。 */
    public static final String[] WELFARE_MARKERS = {"福利中心", "完成任务得奖励", "做任务领惊喜福利", "本周收益", "积分商城",
            "限时福利", "携程签到", "添加小组件", "阅读得积分", "参与活动领福利", "积分全额兑", "今日必抢", "补签卡",
            "仅正式会员可兑换", "更多积分好礼"};

    public static boolean isWelfareCenter(List<TextBlock> boxes) {
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            String text = box.text.replace(" ", "");
            for (String marker : WELFARE_MARKERS) if (text.contains(marker)) return true;
        }
        return false;
    }

    public static final class Row {
        public final String title;
        public final TextBlock button;
        public final boolean goRead;
        public final boolean signin;
        Row(String title, TextBlock button, boolean goRead, boolean signin) {
            this.title = title; this.button = button; this.goRead = goRead; this.signin = signin;
        }
    }
    public static Row find(List<TextBlock> boxes, int width) {
        if (width <= 0) return null;
        TextBlock limitedTitle = soleLimitedAdTitle(boxes);
        if (limitedTitle != null) {
            // 真机观察：该行的首个任务可直接“去完成”；后续任务需先点“阅读1分钟/去阅读”解锁。
            TextBlock button = soleButton(boxes, limitedTitle, width, "去完成", "阅读1分钟", "去阅读");
            if (button != null) return new Row(LIMITED_AD_ROW_TITLE, button, !"去完成".equals(button.text), false);
        }
        for (String title : ROW_TITLES) {
            TextBlock titleBox = soleTitle(boxes, title);
            if (titleBox == null && "去携程签到领积分".equals(title)) titleBox = soleCtripSigninTitle(boxes);
            if (titleBox == null && "完成3个广告任务得奖励".equals(title)) titleBox = soleThreeAdsTitle(boxes);
            if (titleBox == null && "完成1个广告任务得奖励".equals(title)) titleBox = soleOneAdTitle(boxes);
            if (titleBox == null) {
                // 兜底：标题整行认不出来（真机 11-23 14:05 该行被滚出屏幕上缘，标题/副标题/按钮
                // 三样一起消失，被当成「不存在」直接收尾）时，用这一行独有的副标题还原整行。
                if ("完成3个广告任务得奖励".equals(title)) {
                    Row bySubtitle = rowFromMilestoneSubtitle(boxes, width);
                    if (bySubtitle != null) return bySubtitle;
                }
                continue;
            }
            if ("去携程签到领积分".equals(title)) {
                // 真机 ML Kit 把该行按钮读成“领奖励”（其余行是“去完成”）；文案不可靠，
                // 按“标题右侧、同一行内的唯一短标签”做几何定位。
                TextBlock button = soleSigninButton(boxes, titleBox, width);
                if (button == null || cleanButtonLabel(button.text).startsWith("已")) continue;
                return new Row(title, button, false, true);
            }
            TextBlock button = soleButton(boxes, titleBox, width, new String[]{"去完成"});
            if (button == null) continue;
            return new Row(title, button, false, false);
        }
        return null;
    }
    /** 携程行已领取：标题唯一，右侧同一行带内有“已…”标签（真机为“已领取”或误读成“已领”）。 */
    public static boolean claimedSignin(List<TextBlock> boxes, int width) {
        TextBlock title = soleCtripSigninTitle(boxes);
        if (title == null) return false;
        if (title.left < 0 || title.right >= width || title.top >= title.bottom) return false;
        int titleCenter = (title.top + title.bottom) / 2;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            String text = cleanButtonLabel(box.text);
            if (!text.startsWith("已") || text.length() > 6 || text.contains("携程")) continue;
            if (box.left <= title.right || box.right > width || box.left >= box.right || box.top >= box.bottom) continue;
            int overlap = Math.min(title.bottom, box.bottom) - Math.max(title.top, box.top);
            int centerDiff = Math.abs((box.top + box.bottom) / 2 - titleCenter);
            if (overlap <= 0 && centerDiff > 60) continue;
            return true;
        }
        return false;
    }
    /**
     * 携程行签到完成后的「领奖励」按钮。
     *
     * 真机（2026-11-10 14:01）：点完携程「立即签到」回到福利中心，该行按钮从「去完成」
     * 变成「领奖励」，必须再点一次 +1 点币才真正到账；此前流程直接判定完成收尾。
     * 仍然按「标题右侧、同一行带内的唯一短标签」定位，只接受领取类文案。
     */
    public static TextBlock signinClaimButton(List<TextBlock> boxes, int width) {
        TextBlock title = soleCtripSigninTitle(boxes);
        if (title == null) return null;
        TextBlock button = soleSigninButton(boxes, title, width);
        if (button == null || button.text == null) return null;
        String text = cleanButtonLabel(button.text);
        if (text.length() > 6 || !text.startsWith("领")) return null;
        return button;
    }

    /**
     * 按钮短标签去噪：去掉 OCR 粘在开头的非文字符号。
     * 真机 12-27 09:56 携程行的「领奖励」被读成「|领奖励」「||领奖励」，旧判据 startsWith("领")
     * 失效后既认不出领取态、又把点击误当成「去携程签到」入口。
     */
    public static String cleanButtonLabel(String text) {
        if (text == null) return "";
        return text.replace(" ", "").replaceFirst("^[^\\u4e00-\\u9fa5A-Za-z0-9]+", "");
    }
    /**
     * 「完成3个广告任务得奖励」是否仍未完成：该行未完成时副标题为「+10点章节卡再完成3次可得」，
     * 领取后副标题消失。真机 2026-11-20 14:48 福利中心上滑过头，该行标题被顶栏盖住、
     * find() 取不到整行，只认标题会导致直接跳做携程签到、里程碑整轮漏做。
     */
    public static boolean milestonePending(List<TextBlock> boxes) {
        return milestoneSubtitle(boxes) != null;
    }

    /**
     * 里程碑行的副标题框：`+10点章节卡 再完成N次可得`。
     *
     * 这一行是福利中心里唯一带「再完成」的文案（订阅行是「再订阅」），比标题更适合当锚点：
     * 标题会被读成「完成3个广广告任务得奖励」「完成3个广告任冬猩控励」，副标题反而稳定。
     * 「可得」也常被读成「可俱」，所以只认「再完成」这个不会变形的词根。
     */
    public static TextBlock milestoneSubtitle(List<TextBlock> boxes) {
        if (boxes == null) return null;
        TextBlock found = null;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            String text = box.text.replace(" ", "");
            if (!text.contains("再完成")) continue;
            if (found != null) return null; // 两个候选说明识别不可靠，宁可不算
            found = box;
        }
        return found;
    }

    /** 里程碑行寻位：行在视口下方（短距上滑露出）。 */
    public static final int SEEK_BELOW = 1;
    /** 里程碑行寻位：行在视口上方（短距下滑露出）。 */
    public static final int SEEK_ABOVE = -1;
    /** 里程碑行寻位：锚点不可辨，交给常规交替回扫。 */
    public static final int SEEK_UNKNOWN = 0;

    /**
     * 「完成3个广告任务得奖励」行相对当前视口的位置判定，供收尾回扫选择滑动距离。
     *
     * 真机 11-28 08:27 实测：标准 50% 屏高的交替回扫会在两个稳定位置间跳变——
     * 里程碑标题压在屏幕底缘（按钮在屏外，y=2577/2670）或整行顶出视口上方，
     * 永远凑不出「标题+按钮都在屏内」的可点击帧。必须按锚点短距寻位：
     * 激励任务卡可见而两个里程碑行都不可见 → 行恰好折叠在视口下缘之下；
     * 完成1个行可见 → 完成3个行紧贴其上、刚出视口上缘。
     */
    public static int milestoneSeekDirection(List<TextBlock> boxes, int height) {
        boolean incentiveCard = false;
        boolean oneAdRow = false;
        TextBlock threeAdTitle = null;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            String text = box.text.replace(" ", "");
            if (text.equals("激励任务")) incentiveCard = true;
            if (text.contains("1个广") && text.contains("任务得")) oneAdRow = true;
            if (text.contains("3个广") && text.contains("任务得")) threeAdTitle = box;
        }
        if (threeAdTitle != null) {
            // 标题在屏但被压到底缘（按钮在屏外）→ 短距上滑露出按钮；已在可点位置则交给 find()
            return height > 0 && threeAdTitle.top >= height * 80 / 100 ? SEEK_BELOW : SEEK_UNKNOWN;
        }
        if (incentiveCard && !oneAdRow) return SEEK_BELOW;
        if (oneAdRow) return SEEK_ABOVE;
        return SEEK_UNKNOWN;
    }

    /**
     * 副标题驱动还原整行：标题 OCR 全废时，用副标题 + 同行的「去完成」重建 Row。
     *
     * 几何依据（真机 8-41 帧）：标题 @1804、副标题 @1878、按钮「去完成」@1838 —— 按钮纵向
     * 居中于「标题 top ~ 副标题 bottom」这一整行，所以用行中心匹配按钮，而不是和副标题求 overlap。
     */
    public static Row rowFromMilestoneSubtitle(List<TextBlock> boxes, int width) {
        if (width <= 0 || boxes == null) return null;
        TextBlock subtitle = milestoneSubtitle(boxes);
        if (subtitle == null) return null;
        TextBlock title = null;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null || box == subtitle) continue;
            if (box.bottom > subtitle.top || box.top >= box.bottom) continue; // 必须在副标题上方
            if (box.top < subtitle.top - 120) continue;                       // 且紧邻上一行
            if (Math.abs(box.left - subtitle.left) > 45) continue;            // 同一行块左对齐
            if (title == null || box.bottom > title.bottom) title = box;
        }
        if (title == null || title.left < 0 || title.right >= width) return null;
        int rowCenter = (title.top + subtitle.bottom) / 2;
        TextBlock button = null;
        int bestDiff = Integer.MAX_VALUE;
        for (TextBlock box : boxes) {
            if (box == null || !"去完成".equals(box.text)) continue;
            if (box.left <= title.right || box.right > width || box.top >= box.bottom) continue;
            int diff = Math.abs((box.top + box.bottom) / 2 - rowCenter);
            if (diff > 90 || diff >= bestDiff) continue;
            bestDiff = diff;
            button = box;
        }
        if (button == null) return null;
        return new Row("完成3个广告任务得奖励", button, false, false);
    }

    /**
     * 里程碑行在屏上且已完成：标题认得出、副标题里没有「再完成」。
     *
     * 这是「可以宣布全部完成」的唯一正面证据。返回 false 有两种可能——未完成，
     * 或者该行根本不在这一帧里（被滚出屏幕、被顶栏盖住），两者必须由调用方回扫区分。
     */
    public static boolean milestoneCleared(List<TextBlock> boxes) {
        if (boxes == null || milestonePending(boxes)) return false;
        return soleThreeAdsTitle(boxes) != null;
    }
    /** 签到行的按钮：标题右侧、纵向同一条带内的唯一短标签（不接受含“携程”的文案）。 */
    private static TextBlock soleSigninButton(List<TextBlock> boxes, TextBlock title, int width) {
        if (title.left < 0 || title.right >= width || title.top >= title.bottom) return null;
        int titleCenter = (title.top + title.bottom) / 2;
        TextBlock result = null;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            String text = box.text.replace(" ", "");
            if (text.isEmpty() || text.length() > 6 || text.contains("携程")) continue;
            if (box.left <= title.right || box.right > width || box.left >= box.right || box.top >= box.bottom) continue;
            int overlap = Math.min(title.bottom, box.bottom) - Math.max(title.top, box.top);
            int centerDiff = Math.abs((box.top + box.bottom) / 2 - titleCenter);
            if (overlap <= 0 && centerDiff > 60) continue;
            if (result != null) return null;
            result = box;
        }
        return result;
    }
    private static TextBlock soleTitle(List<TextBlock> boxes, String text) {
        TextBlock found = null;
        for (TextBlock box : boxes) {
            if (box == null || !text.equals(box.text)) continue;
            if (found != null) return null;
            found = box;
        }
        return found;
    }
    /** 携程行标题允许 OCR 轻微差异（真机为“去携程签到领积分”）。 */
    private static TextBlock soleCtripSigninTitle(List<TextBlock> boxes) {
        TextBlock found = null;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            String text = box.text.replace(" ", "");
            if (!text.contains("携程") || !text.contains("签到")) continue;
            if (found != null) return null;
            found = box;
        }
        return found;
    }

    /**
     * 「完成3个广告任务得奖励」标题容忍 OCR 变形：真机 ML Kit 会把“广告”读成
     * “广广告”（34 帧）或插入“厂”字，精确 equals 匹配失败导致整行被跳过、
     * 直接落到下一优先级的携程行（真机 2026-11-14 09:02 做完第 1 个广告就去做携程了）。
     *
     * 判据与「完成1个广告任务得奖励」保持一致（都只要求到「任务得」）：
     * 「奖」是最容易丢笔画的字，真机 11-23 13:42 同页的 1 广告行已被读成「任务得大前」。
     * 若这里仍要求「任务得奖励」，3 广告行会因此整行失效，而失效的代价是整轮漏做。
     * 「3个广」保证不会误中「完成1个广告任务得奖励」（1 个广 不含 3 个广）。
     */
    private static TextBlock soleThreeAdsTitle(List<TextBlock> boxes) {
        TextBlock found = null;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            String text = box.text.replace(" ", "");
            if (!text.contains("3个广") || !text.contains("任务得")) continue;
            if (found != null) return null;
            found = box;
        }
        return found;
    }
    /**
     * 「完成1个广告任务得奖励」标题容忍 OCR 变形：真机 2026-11-23 13:42 该行被读成
     * 「完成1个广告任务得大前」——「奖」丢笔画、「广告」可能叠字。用「1个广」+「任务得」
     * 双片段定位，与「完成3个广告任务得奖励」互不误中（3 个广 不含 1 个广）。
     */
    private static TextBlock soleOneAdTitle(List<TextBlock> boxes) {
        TextBlock found = null;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            String text = box.text.replace(" ", "");
            if (!text.contains("1个广") || !text.contains("任务得")) continue;
            if (found != null) return null;
            found = box;
        }
        return found;
    }
    /**
     * 限时行标题容忍 OCR 变形，按「限时 + 加点」双片段定位（与里程碑行「3个广 + 任务得」同纪律：
     * 只认不会变形的词根，不认整句）。真机 12-13 前标题是「【限时】广告·加点！」（114 帧），
     * 12-17 起 App 改成「【限时惊喜】广告·加点！」——原判据去装饰后要求整句相等，插入「惊喜」
     * 后 237 帧一帧都认不出，整行连续 10 天漏做，收尾还报「全部任务结束」。其余变体：
     * 「告·加点」（广字丢失）、「惊畫」「加加点」。区块标题「限时福利」不含「加点」，不会误中。
     */
    private static TextBlock soleLimitedAdTitle(List<TextBlock> boxes) {
        TextBlock found = null;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            if (!isLimitedAdStripped(stripDecoration(box.text))) continue;
            if (found != null) return null;
            found = box;
        }
        return found;
    }

    /** 限时行匹配的片段判据；{@link #describe} 用同一份，保证诊断口径与定位一致。 */
    public static boolean isLimitedAdStripped(String stripped) {
        return stripped != null && stripped.contains("限时") && stripped.contains("加点");
    }

    /** 限时行的「已领取」终态：标题在屏且右侧同行带内有「已…」短标签（真机为「已领取」）。 */
    public static boolean limitedAdClaimed(List<TextBlock> boxes, int width) {
        TextBlock title = soleLimitedAdTitle(boxes);
        if (title == null || width <= 0) return false;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            String text = cleanButtonLabel(box.text);
            if (!text.startsWith("已") || text.length() > 4 || text.contains("携程")) continue;
            if (box.left <= title.right || box.right > width || box.top >= box.bottom) continue;
            if (Math.min(title.bottom, box.bottom) - Math.max(title.top, box.top) > 0) return true;
        }
        return false;
    }
    public static String stripDecoration(String text) {
        return text.replaceAll("[【】\\[\\]·・!！!。.，,]", "");
    }
    private static final String[] EXCLUDED_SHELF_TEXTS =
            {"书架", "精选", "发现", "福利中心", "我的账户", "活动中心", "阅读1分钟", "去阅读", "去完成",
                    "已领取", "规则", "每日导读", "浏览记录", "最近阅读", "筛选", "领福利", "管理"};

    /** 书架页第一本书：“书架”页头以下的区域才是书籍列表（页头上方是每日导读等推荐卡）；页头/导航文字排除。 */
    public static TextBlock firstBook(List<TextBlock> boxes, int height) {
        if (height <= 0) return null;
        int listTop = 0;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            String text = box.text.replace(" ", "");
            // 实测页头文字会被 OCR 合并（“书架浏览记录”），包含“书架”且在上部 30% 即认作页头。
            if (!text.contains("书架")) continue;
            if (box.top >= height * 30 / 100) continue; // 屏幕底部标签栏的“书架”不算页头
            listTop = Math.max(listTop, box.bottom);
        }
        if (listTop == 0) return null; // 无页头锚点时宁可不点（扫描日志可诊断，书架标签兜底可重定向）
        int minTop = Math.max(height * 12 / 100, listTop);
        TextBlock top = null;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            String text = box.text.replace(" ", "");
            if (text.length() < 2) continue;
            boolean excluded = false;
            for (String excludedText : EXCLUDED_SHELF_TEXTS) {
                if (text.contains(excludedText)) { excluded = true; break; }
            }
            if (excluded) continue;
            if (box.top < minTop || box.bottom > height * 85 / 100) continue;
            if (top == null || box.top < top.top) top = box;
        }
        return top;
    }

    /**
     * 书籍阅读页：没有书架页头，正文区挤满成行的长文本。
     *
     * 真机 2026-12-28 14:12：点「阅读1分钟」后起点直接打开上次读的书，帧里全是
     * 「第一章今日宜出行…」「农历二月初二…」这类正文行，没有书架页头。旧逻辑只认书架列表，
     * firstBook 恒为 null，干等到超时报「阅读解锁未完成」。
     * 书架页正文区最多 4 行 ≥10 字（书名 + 作者 + 章节状态），阅读页一屏 12+ 行，取 6 行做门槛。
     */
    public static boolean isReaderPage(List<TextBlock> boxes, int height) {
        if (boxes == null || height <= 0) return false;
        int longLines = 0;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            String text = box.text.replace(" ", "");
            if (box.top < height * 30 / 100 && text.contains("书架")) return false;
            if (text.length() < 10) continue;
            if (box.left >= box.right || box.top >= box.bottom) continue;
            if (box.top < height * 12 / 100 || box.bottom > height * 82 / 100) continue;
            if (++longLines >= 6) return true;
        }
        return false;
    }

    private static TextBlock soleButton(List<TextBlock> boxes, TextBlock title, int width, String... labels) {
        if (title.left < 0 || title.right >= width || title.top >= title.bottom) return null;
        TextBlock result = null;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            boolean matched = false;
            for (String label : labels) if (label.equals(box.text)) { matched = true; break; }
            if (!matched || box.left <= title.right
                    || box.right > width || box.left >= box.right || box.top >= box.bottom) continue;
            int overlap = Math.min(title.bottom, box.bottom) - Math.max(title.top, box.top);
            if (overlap <= 0) continue;
            if (result != null) return null;
            result = box;
        }
        return result;
    }
    public static String describe(List<TextBlock> boxes, int height) {
        StringBuilder titles = new StringBuilder();
        StringBuilder buttons = new StringBuilder();
        StringBuilder bottom = new StringBuilder();
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            for (String title : ROW_TITLES) if (title.equals(box.text)) titles.append(title).append(' ');
            if (isLimitedAdStripped(stripDecoration(box.text))) titles.append(box.text).append(' ');
            if ("去完成".equals(box.text) || "已领取".equals(box.text)) {
                buttons.append(box.text).append('@').append(box.top).append(' ');
            }
            if (height > 0 && box.top >= height * 88 / 100 && box.top < box.bottom) {
                if (bottom.length() > 0) bottom.append(' ');
                bottom.append(box.text).append('@').append(box.left).append(',').append(box.top)
                        .append('-').append(box.right).append(',').append(box.bottom);
            }
        }
        return "titles=[" + titles.toString().trim() + "] buttons=[" + buttons.toString().trim()
                + "] bottom=[" + bottom.toString().trim() + "]";
    }
}
