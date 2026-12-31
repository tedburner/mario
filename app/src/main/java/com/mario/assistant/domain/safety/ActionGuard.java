package com.mario.assistant.domain.safety;

/**
 * 所有点击文案的统一安全闸门。
 * 硬边界：绝不下单/支付/购买/充值/开通/借款/投保，绝不下载或安装应用；
 * 「找能量」页只允许「一键收」，「立即签到」只允许签到入口。
 */
public final class ActionGuard {
    public enum Surface {
        TASK_ROW, AD_PROMPT, SIGNIN, CLAIM, ENERGY_PAGE, DIALOG, NAVIGATION, CHECKIN,
        /** 签到收尾专用：完成标记出现后，成功弹窗上的领奖/关闭按钮。 */
        CHECKIN_DISMISS,
        /** 蚂蚁庄园饲料任务面板与答题领奖按钮。 */
        MANOR_TASK,
        /** 蚂蚁庄园捐爱心蛋按钮：精确放行捐蛋，绝不含「捐款」。 */
        MANOR_DONATE,
        /** 芭芭农场任务面板、里程碑领肥、施肥与礼包领取按钮。 */
        FARM_TASK
    }

    public static final class Decision {
        public final boolean allowed;
        public final String reason;

        private Decision(boolean allowed, String reason) {
            this.allowed = allowed;
            this.reason = reason;
        }

        static Decision allow(String reason) { return new Decision(true, reason); }
        static Decision deny(String reason) { return new Decision(false, reason); }
    }

    private static final String[] FORBIDDEN = {
            "下载", "安装", "下单", "购买", "支付", "充值", "开通", "续费", "订购",
            "借款", "贷款", "投保", "保险", "签约"
    };
    private static final String[] DIALOG_LABELS = {
            "知道了", "关闭", "点击退出关闭视频", "立即抽奖", "收下奖励",
            /** 森林寻宝抽奖结果弹窗：右上角 X 点不动，这个按钮是实测可用的关闭出口。 */
            "做任务继续抽",
            /** 森林寻宝「消耗活力值兑抽奖机会」确认弹窗（真机 11-28：去兑换 → 兑换确认 → 确认兑换）。 */
            "确认兑换"
    };
    /** 签到完成后起点把任务行按钮换成「领奖励」：只认领取类文案，避免误点同位置的其他按钮。 */
    private static final String[] CLAIM_LABELS = {"领奖励", "领取奖励"};
    /** 每日签到名单 APP 的入口/动作按钮：只认精确文案，同屏推广（签到领红包等）一律不点。 */
    private static final String[] CHECKIN_LABELS = {"签到", "立即签到", "去签到", "签到福利"};
    /** 日历型签到页（E充站）签到动作就是「今天」格，单独放行这一个文案。 */
    private static final String[] CHECKIN_TODAY = {"今天"};
    /**
     * 签到收尾阶段的弹窗按钮：只有运行器在「完成标记已出现」或「找不到签到按钮但有遮挡弹窗」
     * 时才会走到这个闸门，普通签到流程不会触碰，避免把推广页的「打开」当成签到入口误点。
     * 全部精确文案；「打开」用于比亚迪连签奖励弹窗（真机 2026-11-12/11-13「签到成功+打开」，
     * 此前每轮都把奖励留在弹窗里不领）。
     */
    private static final String[] CHECKIN_DISMISS_LABELS = {
            "打开", "领取", "领取奖励", "好的", "我知道了", "知道了", "关闭", "收下", "开心收下"
    };

    private ActionGuard() { }

    public static Decision evaluate(Surface surface, String label) {
        String text = label == null ? "" : label.replace(" ", "").trim();
        if (text.isEmpty()) return Decision.deny("文案为空");
        if (surface == Surface.SIGNIN) {
            return text.contains("立即签到") ? Decision.allow("签到入口")
                    : Decision.deny("签到页只允许「立即签到」");
        }
        if (surface == Surface.CHECKIN) {
            for (String allowed : CHECKIN_LABELS) {
                if (allowed.equals(text)) return Decision.allow("每日签到入口");
            }
            for (String allowed : CHECKIN_TODAY) {
                if (allowed.equals(text)) return Decision.allow("日历签到今天格");
            }
            return Decision.deny("每日签到只允许已知签到文案");
        }
        if (surface == Surface.CHECKIN_DISMISS) {
            for (String allowed : CHECKIN_DISMISS_LABELS) {
                if (allowed.equals(text)) return Decision.allow("签到收尾弹窗按钮");
            }
            return Decision.deny("签到收尾只允许已知领奖/关闭文案");
        }
        if (surface == Surface.CLAIM) {
            for (String allowed : CLAIM_LABELS) {
                if (allowed.equals(text)) return Decision.allow("签到行领奖励");
            }
            return Decision.deny("领奖入口只允许「领奖励」");
        }
        if (surface == Surface.ENERGY_PAGE) {
            return text.contains("一键收") ? Decision.allow("一键收")
                    : Decision.deny("找能量页只允许「一键收」");
        }
        if (surface == Surface.DIALOG) {
            for (String allowed : DIALOG_LABELS) {
                if (allowed.equals(text)) return Decision.allow("弹窗关闭/领奖");
            }
            return Decision.deny("仅允许已知关闭与领奖按钮");
        }
        if (surface == Surface.MANOR_DONATE) {
            if ("去捐蛋".equals(text) || "立即捐蛋".equals(text)) {
                return Decision.allow("庄园捐蛋入口");
            }
            return Decision.deny("庄园仅允许精确「去捐蛋/立即捐蛋」（不含捐款）");
        }
        if (surface == Surface.MANOR_TASK) {
            if (isForbiddenText(text) || text.contains("捐款")) return Decision.deny("禁止交易/捐款类文案");
            if ("去答题".equals(text) || "去完成".equals(text) || "答题选项".equals(text)) {
                return Decision.allow("庄园饲料任务/答题入口");
            }
            if (text.contains("饲料") && (text.startsWith("领取") || text.startsWith("去领取")) && text.length() <= 12) {
                return Decision.allow("庄园领取饲料");
            }
            return Decision.deny("庄园只允许答题/饲料任务白名单入口");
        }
        if (surface == Surface.FARM_TASK) {
            if (isForbiddenText(text) || text.contains("捐款")) return Decision.deny("禁止交易/捐款类文案");
            if ("去完成".equals(text) || "领取".equals(text) || "立即领肥".equals(text)
                    || "立即领取".equals(text) || "刷新试试".equals(text) || "施肥".equals(text)) {
                return Decision.allow("芭芭农场安全按钮");
            }
            return Decision.deny("芭芭农场仅允许白名单按钮（精确「施肥」，不含一键施肥）");
        }
        if (surface == Surface.AD_PROMPT) {
            // 广告入口文案不设限，只拒绝会直接安装应用的按钮。
            if (text.contains("下载")) return Decision.deny("禁止下载");
            if (text.contains("安装")) return Decision.deny("禁止安装");
            return Decision.allow("广告入口");
        }
        for (String forbidden : FORBIDDEN) {
            if (text.contains(forbidden)) return Decision.deny("禁止交易/安装类文案：" + forbidden);
        }
        return Decision.allow(surface == Surface.TASK_ROW ? "任务行" : "页面导航");
    }

    private static boolean isForbiddenText(String text) {
        for (String forbidden : FORBIDDEN) if (text.contains(forbidden)) return true;
        return false;
    }
}
