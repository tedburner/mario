package com.mario.assistant.domain.forest;

import java.util.regex.Pattern;

/** 森林任务的动态分类与安全边界；任务名不硬编码，按标题关键词 + CTA 判定。 */
public final class ForestTaskPolicy {
    public interface Installed {
        boolean has(String pkg);
    }

    public static final String ALIPAY = "com.eg.android.AlipayGphone";

    private static final String[] SKIP_TITLE_KEYWORDS = {
            "保障", "借款", "贷款", "信用卡", "开户",
            "缴费", "地铁", "ETC", "火车票", "还款", "充值", "转账", "身份证", "银行卡",
            "践行绿色行为",
            // 真机 11-11~11-22 三份日志实证「永不完成」的任务，浏览只会白耗 ~30 秒/次：
            // 能量雨需交互接雨滴（0 完成/8 未确认）；点淘点击后始终留在支付宝内、需跳装点淘 App（0/11）；
            // 小荷包插件 11-22/23/26/27 四轮 0 完成，无障碍+坐标两种点击都不跳转，需手动加桌面插件。
            // 注意「玩一玩」类小游戏（森林乐消消/梦幻消除战/青云诀）浏览后 CTA 变「去抽奖」，大多能完成，不能跳。
            "能量雨", "点淘", "插件",
            // 真机 12-03～12-26 日志：「录1条乡音,保护家乡话」要录音，首次 5 秒 + 重试 15 秒共 22 次尝试 0 完成，
            // 每天白耗 ~29 秒；「去百度看蚂蚁森林」5 次 0 完成，且落地页吞返回键、恢复路径 10 次全部
            // 以「无法自动回到奖励页」收场（整轮剩余任务漏做）。只跳这两类：用「乡音」「百度看」而非整个「百度」。
            "乡音", "百度看",
            // 真机 12-25：「当前落后快去赚能量反超吧」是 PK 横幅，被当成浏览任务点进去。
            "反超",
            // 真机 12-28 奖励页：保险/小荷包类即使按钮是「去完成」也涉及开通、保障或授权，一律不做。
            "保险", "参保", "车险", "小荷包"
    };
    /**
     * 奖励/天数进度碎片（真机 12-26：「417天/去保护」「153.5g12天/去领取」「376.5g13天/去看看」）。
     * 它们是能量条/古树状态行的碎片，不是任务行；点进去只会白耗一轮浏览。
     */
    private static final Pattern PROGRESS_FRAGMENT =
            Pattern.compile("^\\d+(?:\\.\\d+)?g?\\d*天$");
    private static final String[] INTERNAL_KEYWORDS = {
            "支付宝", "蚂蚁", "森林", "农场", "神奇海洋", "淘金币", "公益", "庄园", "芭芭", "能量", "活力值"
    };
    private static final String[][] APP_KEYWORDS = {
            {"书旗", "com.shuqi.controller"},
            {"美团", "com.sankuai.meituan"},
            {"一淘", "com.taobao.etao"},
            {"淘宝直播", "com.taobao.taobao"},
            {"淘宝", "com.taobao.taobao"},
            {"天猫", "com.tmall.wireless"},
            {"闲鱼", "com.taobao.idlefish"},
            {"优酷", "com.youku.phone"},
            {"微博", "com.sina.weibo"},
            {"高德", "com.autonavi.minimap"},
            {"饿了么", "me.ele"},
            {"飞猪", "com.taobao.trip"},
            {"京东", "com.jingdong.app.mall"},
            {"拼多多", "com.xunmeng.pinduoduo"},
            {"小红书", "com.xingin.xhs"},
            {"抖音", "com.ss.android.ugc.aweme"},
            {"快手", "com.smile.gifmaker"},
            {"爱奇艺", "com.qiyi.video"},
            {"腾讯视频", "com.tencent.qqlive"},
            {"夸克", "com.quark.browser"}
    };
    public static final class Decision {
        public final ForestTask.Kind kind;
        public final String targetPackage;
        public final boolean observeThirdParty;
        public final String reason;

        Decision(ForestTask.Kind kind, String targetPackage, boolean observeThirdParty, String reason) {
            this.kind = kind;
            this.targetPackage = targetPackage;
            this.observeThirdParty = observeThirdParty;
            this.reason = reason;
        }
    }

    /**
     * 「玩一玩」类小游戏行：落地页常常晚于 6 秒才渲染「浏览15秒」，甚至不显示时长；
     * 真机 12-02 与 12-03 两次都只能靠第二次浏览完成，首次直接用 15 秒避免白跑一轮。
     */
    public static boolean isGameBrowse(String title) {
        return normalize(title).contains("玩一玩");
    }

    /**
     * 点过「立即领取」/「去抽奖」行之后、行仍可点时，这一下算不算点击失败：只有行上还是同一类入口才算
     * （点了没生效）。行变成别的入口是正常后续动作——领取后变「去抽奖」、抽完变回「去看看」。
     * 真机 12-26：抽奖成功后行变回「去看看」，被记成「抽奖入口后仍可点击，准备重试（第 1 次）」，
     * 白占一次重试额度；额度用尽后同一行再出现「去抽奖」就不会重新纳入执行。
     */
    public static boolean entryClickFailed(boolean drawClicked, ForestTask.Kind rowKindNow) {
        return rowKindNow == (drawClicked ? ForestTask.Kind.DRAW : ForestTask.Kind.CLAIM);
    }

    /** 点击任务行后回到奖励页，这一行怎么结算（{@link #afterReturn}）。 */
    public enum AfterReturn {
        /** 返回后行不在当前视口：既不能当完成，也不能当失败，待下次看到再核对。 */
        UNVERIFIED,
        /** 行在视口内且已不可点：这一步做完。 */
        DONE,
        /** 点的领取/抽奖入口没生效：行上还是同一类入口。 */
        ENTRY_FAILED,
        /** 行变成了「立即领取」/「去抽奖」：正常后续动作，不算失败。 */
        NEXT_STEP,
        /** 领取/抽奖做完后行变回「去看看」：可重复任务的新一轮，浏览预算内再做一轮。 */
        ROUND_AGAIN,
        /** 浏览后行仍是「去看看」：浏览预算内再给一次。 */
        BROWSE_RETRY,
        /** 可重复任务的浏览预算用完：奖励已到手，按完成收尾。 */
        ROUNDS_DONE,
        /** 浏览预算用完行仍可点，又没有任何奖励到手的证据：如实记未确认。 */
        STUCK,
    }

    /**
     * 点完任务行回到奖励页，按行现状结算。浏览预算（{@link ForestTaskProgress#MAX_BROWSE_FAILURES}）对
     * 「可重复任务的新一轮」与「浏览没完成」一视同仁，所以两类行最多都做两轮。
     * 真机 12-26：「重新加载」两轮浏览+抽奖全部成功，收尾却被列成「未确认完成」——
     * 领取/抽奖做完后行变回「去看看」不是失败，预算用完应按完成收尾。
     *
     * @param rowVisible           这一行在当前帧视口内；false 时看不到行，不能推断任何结论
     * @param rowActionable        行仍在视口且可点
     * @param entryClicked         本轮点的是「立即领取」或「去抽奖」入口
     * @param browseFailuresBefore 这一行此前「浏览后仍可点」的次数（本次记账之前）
     */
    public static AfterReturn afterReturn(boolean rowVisible, boolean rowActionable, boolean entryClicked,
                                          boolean drawClicked, ForestTask.Kind rowKind, int browseFailuresBefore) {
        // 真机 12-26：返回时恢复路径重开奖励弹窗会把列表滚回顶部，「417天」不在视口被记成已完成，
        // 9 分钟后同一行还挂着「去保护」。当前帧没看见 ≠ 行消失 ≠ 完成，必须交给正面证据。
        if (!rowVisible) return AfterReturn.UNVERIFIED;
        if (!rowActionable) return AfterReturn.DONE;
        if (entryClicked && entryClickFailed(drawClicked, rowKind)) return AfterReturn.ENTRY_FAILED;
        if (rowKind == ForestTask.Kind.CLAIM || rowKind == ForestTask.Kind.DRAW) return AfterReturn.NEXT_STEP;
        boolean retryLeft = browseFailuresBefore < ForestTaskProgress.MAX_BROWSE_FAILURES;
        if (retryLeft) return entryClicked ? AfterReturn.ROUND_AGAIN : AfterReturn.BROWSE_RETRY;
        return entryClicked ? AfterReturn.ROUNDS_DONE : AfterReturn.STUCK;
    }

    public static Decision decide(String title, String cta, String detail, Installed installed) {
        String t = normalize(title);
        String c = normalize(cta);
        // 真机 11-28：任务访问后按钮常变「继续看 / 得更多」。寻宝行的「继续看」是多段任务，
        // 必须重进寻宝页继续；其余行的「继续看 / 得更多」当日部分已完成，浏览只会白耗
        // 30~90 秒并留下一串「未确认」（实测一轮 19 项），如实跳过。
        boolean treasureContinue = "继续看".equals(c) && t.contains("寻宝");
        if (("继续看".equals(c) || "得更多".equals(c)) && !treasureContinue) {
            return skip("当日任务已完成（" + c + "）");
        }
        CtaClassifier.Action action = CtaClassifier.classify(c);
        // 寻宝行的「继续看」虽然归为 DONE 类文案，但要多段任务重进寻宝页，不能被这里的 DONE 截走。
        if (action == CtaClassifier.Action.DONE && !treasureContinue) {
            return new Decision(ForestTask.Kind.DONE, null, false, "已完成");
        }
        if (action == CtaClassifier.Action.REJECT) {
            return skip("交易/安装类入口：" + c);
        }
        if (PROGRESS_FRAGMENT.matcher(t).matches()) {
            return skip("进度碎片不是任务行");
        }
        if (c.contains("录音")) {
            // 真机 12-25/12-26：「公益林」领完后行变「去录音」，需要真的录音，浏览 15 秒后仍挂原按钮。
            return skip("需要录音：" + c);
        }
        if (containsAny(t, SKIP_TITLE_KEYWORDS)) {
            return skip("标题命中跳过规则");
        }
        if (treasureContinue) {
            // 寻宝行多段任务：重进寻宝页继续（运行器按标题含「寻宝」进入寻宝子流程）。
            String pkg = packageFor(t);
            if (pkg == null && containsAny(t, INTERNAL_KEYWORDS)) pkg = ALIPAY;
            if (pkg != null && !installed.has(pkg)) return skip("未安装 " + pkg);
            return new Decision(ForestTask.Kind.BROWSE, pkg, false, "寻宝任务继续看");
        }
        if (t.contains("消耗") && (t.contains("包子") || t.contains("活力值")
                || t.contains("金币") || t.contains("积分"))) {
            return skip("需消耗资源");
        }
        if (t.contains("通过1关") || t.contains("过一关") || t.contains("闯关")) {
            return skip("需完成关卡");
        }
        if (action == CtaClassifier.Action.NONE) {
            return skip("未识别的按钮文案：" + c);
        }
        ForestTask.Kind kind;
        if (action == CtaClassifier.Action.CLAIM) {
            kind = ForestTask.Kind.CLAIM;
        } else if (action == CtaClassifier.Action.DRAW) {
            kind = ForestTask.Kind.DRAW;
        } else {
            // 「去完成」「去守护」「去逛集市」等一律按浏览执行：只进页面停留，落地页内不做任何点击。
            kind = ForestTask.Kind.BROWSE;
        }
        String pkg = packageFor(t);
        if (pkg == null && containsAny(t, INTERNAL_KEYWORDS)) pkg = ALIPAY;
        if (pkg != null) {
            if (!installed.has(pkg)) return skip("未安装 " + pkg);
            return new Decision(kind, pkg, false, "已映射 " + pkg);
        }
        return new Decision(kind, null, true, "未知第三方，点开观察");
    }

    private static String packageFor(String title) {
        for (String[] entry : APP_KEYWORDS) {
            if (title.contains(entry[0])) return entry[1];
        }
        return null;
    }

    private static Decision skip(String reason) {
        return new Decision(ForestTask.Kind.SKIP, null, false, reason);
    }

    private static boolean containsAny(String text, String[] words) {
        for (String word : words) if (text.contains(word)) return true;
        return false;
    }

    private static String normalize(String text) {
        return text == null ? "" : text.replace(" ", "").replace("\u00a0", "").trim();
    }
}
