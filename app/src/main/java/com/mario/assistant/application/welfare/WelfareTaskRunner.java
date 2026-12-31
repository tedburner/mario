package com.mario.assistant.application.welfare;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import com.mario.assistant.application.ActionGate;
import com.mario.assistant.application.RunHost;
import com.mario.assistant.application.RunToken;
import com.mario.assistant.application.TaskRunner;
import com.mario.assistant.domain.model.Bounds;
import com.mario.assistant.domain.model.TextBlock;
import com.mario.assistant.domain.safety.ActionGuard;
import com.mario.assistant.domain.welfare.AdCarouselPolicy;
import com.mario.assistant.domain.welfare.AdFlow;
import com.mario.assistant.domain.welfare.AdPromptMatcher;
import com.mario.assistant.domain.welfare.DialogDismissPolicy;
import com.mario.assistant.domain.welfare.HomePopupDismissPolicy;
import com.mario.assistant.domain.welfare.ReadingNavigationPolicy;
import com.mario.assistant.domain.welfare.SigninPolicy;
import com.mario.assistant.domain.welfare.TaskEntryBudget;
import com.mario.assistant.domain.welfare.VisualTargetGuard;
import com.mario.assistant.domain.welfare.WelfareTaskLocator;
import com.mario.assistant.infrastructure.a11y.Gestures;
import com.mario.assistant.infrastructure.a11y.UiTree;
import com.mario.assistant.infrastructure.system.DeviceEnvironment;
import com.mario.assistant.infrastructure.ui.Diag;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** 起点福利中心任务：广告浏览、携程签到、阅读解锁，逐行走完并自动返回福利中心。 */
public final class WelfareTaskRunner implements TaskRunner {
    private static final String TAG = "MarioAdDiag";
    private static final String QIDIAN = DeviceEnvironment.QIDIAN;
    private static final int STAGE_SIGNIN = 6;
    /** 奖励弹窗唯一关闭按钮的节点原文；节点点击不依赖 OCR 坐标与合并后的文案。 */
    private static final String DISMISS_LABEL = "知道了";

    private RunHost host;
    private RunToken token;
    private ActionGate gate;
    private boolean finished;

    private long deadline;
    private int stage; // 0: task entry, 1: ad, 2: waiting for detail, 3: viewing, 4: return
    private AdFlow adFlow;
    private TextBlock priorAdTarget;
    private TextBlock priorAdAnchor;
    private int rewardFrames;
    private boolean navigationAttempted;
    private TextBlock priorReadingTarget;
    private int adSheetFrames;
    /** stage 2 停在起点内的激励视频浮层上时，超时后重新点击「立即领取」的次数。 */
    private int adSheetRetries;
    private static final int MAX_AD_SHEET_RETRIES = 2;
    /**
     * 点了浏览入口后底部操作区还在原地多久算「点击没生效」。原值 30 秒：真机 12-03 起 32 次触发，
     * 每次白等 30 秒；而正常情况点击后 1.8 秒（p90 也是 1.8 秒）就进入广告，重点一次后同样 1.8 秒。
     * 12 秒足够区分「页面还在加载」和「点击被吞」。
     */
    private static final long AD_SHEET_STUCK_MS = 12000;
    private TextBlock priorTabTarget;
    private int emptyScans;
    private int scrollAttempts;
    private boolean scrollReversed;
    /** 上滑过头、里程碑行标题被顶栏盖住时的回扫次数；每次试运行最多 2 次，防止来回滑动。 */
    private int upperScanTries;
    private static final int MAX_UPPER_SCANS = 2;
    /**
     * 本轮是否已确认「完成3个广告任务得奖励」的真实状态。
     *
     * 真机 2026-11-23 14:05：滚动位置偏下，该行整行（标题、副标题、按钮）被顶出屏幕上缘，
     * 于是「当前帧没有可点行 + 携程已领取」被当成「全部任务完成」，5 秒收尾、
     * 实际那一行还挂着「去完成 · 再完成3次可得」。没看见不等于不存在，更不等于已完成。
     */
    private boolean milestoneChecked;
    /** 收尾前为核对里程碑追加的扫描次数（上下来回），用尽后只能如实报告「未确认」。 */
    private int milestoneCheckScans;
    private static final int MAX_MILESTONE_CHECK_SCANS = 4;
    /**
     * 本轮是否在屏上见过「限时惊喜」行的「已领取」：与里程碑同纪律的正面证据锁存。
     * 真机 12-17～12-26 该行因标题改版漏做，收尾仍报「全部任务结束」——收尾闸门必须同时
     * 核对它：没见过已领取就回扫，扫不出来在结果里如实注明，不笼统报完成。
     */
    private boolean limitedAdChecked;
    /** 本轮是否在屏上见过携程行的「已领取」：它是正面证据，不随该行滚出视口而失效。 */
    private boolean signinClaimedSeen;
    private int claimedFrames;
    private long unlockDeadline;
    private int unlockAttempts;
    private boolean signinTask;
    private int signinFrames;
    private long signinTapAt;
    private boolean signinClaimSeen;
    private int signinIdleFrames;
    /** 携程签到行「领奖励」的点击次数与连续帧：签到完成后起点还要再点一次才真正到账。 */
    private int signinClaimTaps;
    private int signinClaimFrames;
    private static final int MAX_SIGNIN_CLAIMS = 2;
    private String currentTaskTitle;
    private boolean currentSignin;
    private int carouselFrames;
    private int carouselSwipes;
    private long carouselSwipeAt;
    private int dialogFrames;
    private long dialogTapAt;
    private long adEntryAt;
    private int adEntryRetries;
    private int readingPhase; // stage 5 内：0=找书架第一本书，1=书中阅读
    private long readingStartedAt;
    /** 进入 stage 5（点击阅读入口）的时刻；阅读解锁的各阶段时限都以它为锚点。 */
    private long readingEntryAt;
    private TextBlock priorBookTarget;
    private int bookScans;
    private int priorWidth, priorHeight;
    private long adTransitionDeadline;
    private long returnConfirmDeadline;
    /** stage 4：是否已确认起点回到前台；确认后不再走切回兜底。 */
    private boolean returnConfirmed;
    /** stage 4 切回兜底进度：0 未兜底，1 已按 Home，2 已重新打开起点。 */
    private int returnFallbackStep;
    /** 已确认回到起点后，前台再次被其他应用抢走的连续帧数与首帧时刻（判定用 8s 时间窗）。 */
    private int returnLostFrames;
    private long returnLostAt;
    /** 以「请手动处理」类结果收尾：协调器据此不再接续串联队列中的下一棒。 */
    private boolean chainBlocked;
    /** 同一条任务行在一次试运行内的进入预算，防止「行内状态未刷新」导致整轮反复。 */
    private final TaskEntryBudget entryBudget = new TaskEntryBudget();
    /** 本轮是广告任务行：只有它会向预算回报「是否真的走到了广告页」。 */
    private boolean adRoundTracked;
    /** 本轮是否确认进入了广告详情页（stage 2→3）；累计型任务靠它区分「有进展」和「空进」。 */
    private boolean adRoundProgressed;
    /** 起点停在阅读页/内页（没有标签栏）时按返回键的次数与连续帧计数。 */
    private int tabBacks;
    private int tabStuckFrames;
    private static final int MAX_TAB_BACKS = 2;
    /** 起点首页/导航阶段画布遮挡弹窗：双帧稳定锚点、已点关闭次数与上次点击时刻。 */
    private HomePopupDismissPolicy.Target priorHomePopupTarget;
    private int homePopupTaps;
    private long homePopupTapAt;
    /** 起点停在吞返回键的广告/内页时，回桌面清栈重启起点的次数。 */
    private int freshRestarts;
    private static final int MAX_FRESH_RESTARTS = 2;
    /** stage 4「领取奖励」按钮的连续帧与点击次数（试玩任务页，真机 2026-11-12 08:31）。 */
    private int rewardClaimFrames;
    private int rewardClaimTaps;
    private static final int MAX_REWARD_CLAIMS = 3;
    /** stage 4 返回后仍停在广告详情页的连续帧与已执行动作数（真机 2026-11-13 08:36 BioGaia）。 */
    private int detailResidueFrames;
    private int detailResidueActions;
    /** 关闭节点存在但点击无效的连续帧：节点在图文详情页上可能出现却点不动（真机 11-18/11-19）。 */
    private int nodeStallFrames;
    private static final int NODE_STALL_FRAMES = 4;
    private static final int MAX_DETAIL_RESIDUE_ACTIONS = 4;
    /**
     * 单条任务行的总预算。原先 300 秒按「广告任务也就两三支」定的，但真机 2026-11-23
     * 激励任务是 9 档、单支广告 47~83 秒，300 秒连一半都走不完（本轮 4 支即到点，
     * 收尾报「未能确认返回后的奖励」）。改成 12 分钟，真正的卡死交给 {@link #STALL_LIMIT_MS}。
     */
    private static final long TASK_BUDGET_MS = 720000;
    /**
     * 连续多久没有任何进展就停：修好关闭逻辑后单支广告应在 90 秒内走完、阅读解锁约 230 秒，
     * 240 秒的静默窗口足以兜住真卡死，又不会像绝对时长那样把正常的长任务链掐断。
     */
    private static final long STALL_LIMIT_MS = 240000;
    /** 上一次「有实质进展」的时刻：点进任务行/确认广告详情页/关掉弹窗/完成阅读都算。 */
    private long lastProgressAt;
    /** 广告链把前台留给支付宝等第三方时，stage 0 主动回桌面重开起点的连续帧与次数。 */
    private int offQidianScans;
    private int offQidianRecoveries;
    private static final int MAX_QIDIAN_RECOVERIES = 3;
    /** 弹窗 OCR 抖动容忍：粘连框时有时无时不立刻清零双帧计数。 */
    private int dialogMissFrames;    /** 弹窗 STOP 判定的连续帧：粘连是随机的，给 OCR 3 帧翻盘机会再停。 */
    private int dialogStopFrames;
    /** 本帧是否真的点出去关闭了弹窗（dismissKnownDialog 返回 true 也可能只是在等）。 */
    private boolean dialogTappedThisFrame;
    /**
     * 阅读解锁的停留时长。真机 12-26 90 秒偶尔不足，放大到 120 秒后 12-27 首轮读满 124 秒
     * 仍未解锁、第二轮 121 秒才变成「去完成」，故再加余量到 150 秒。
     */
    private static final long READING_DURATION_MS = 150000;
    /** 本 run 启动时刻与工作量统计：finish 行带 run=Ns ads=N popups=N，复盘不用再手推时间戳。 */
    private long startedAtMs;
    private int adEntries;
    private int popupCloses;
    /** 上一次 tick 的 elapsedRealtime；用于记录进程被冻结造成的扫描空窗。 */
    private long lastTickAt;

    @Override public String id() { return "welfare"; }

    @Override public long tickIntervalMs() {
        // 转换期（stage 1-4：确认浏览入口/跳转/15s 到点/返回确认）降到 2s——这些阶段每个
        // 广告周期要过 2-3 次，4s tick 下 OCR 等待占单周期 ~50s 的七成（真机 2026-11-12
        // 09:00-09:07 连续 9 个广告实测）。stage 0 是福利中心扫描期：webview 加载慢，
        // emptyScans 双帧缓冲依赖 4s tick 防止把加载中当成空页误滑，保持不动；
        // stage 5 是 2 分钟纯阅读计时，4s 足够。
        return stage == 0 || stage == 5 ? 4000 : 2000;
    }

    @Override public long initialDelayMs() { return 1000; }

    @Override public boolean isFinished() { return finished; }

    @Override public boolean chainShouldContinue() { return !chainBlocked; }

    @Override public void onStart(RunHost host, RunToken token) {
        this.host = host;
        this.token = token;
        this.gate = new ActionGate(host.log(), token);
        startedAtMs = host.now();
        adEntries = 0;
        popupCloses = 0;
        upperScanTries = 0;
        milestoneChecked = false;
        limitedAdChecked = false;
        milestoneCheckScans = 0;
        adFlow = new AdFlow();
        priorHomePopupTarget = null;
        homePopupTaps = 0;
        homePopupTapAt = 0;
        // 串联运行时上一个任务可能把前台留在其他应用：不在起点就自行唤起
        // （单独运行时主界面已启动起点，这里只是把已有任务栈唤到前台，不改页面）。
        if (!QIDIAN.equals(host.env().foreground()) && !host.env().launch(QIDIAN, false)) {
            finish("未找到起点读书，已跳过起点任务。");
            return;
        }
        host.env().resetForeground();
        deadline = host.now() + TASK_BUDGET_MS;
        lastProgressAt = host.now();
        log("等待起点福利中心，将打开可执行的广告任务行。");
    }

    @Override public void onTick(long now) {
        if (finished || !token.isCurrent()) return;
        if (now >= deadline) {
            stop(timeoutMessage());
            return;
        }
        // 绝对时长只管「别无限跑」，真卡死用静默窗口判定：修好关闭逻辑后单支广告 90 秒内必走完。
        if (now - lastProgressAt >= STALL_LIMIT_MS) {
            stop("已连续 " + (STALL_LIMIT_MS / 1000) + " 秒没有任何进展（stage=" + stage
                    + "，前台：" + foregroundName() + "），已停止；请手动核对福利中心任务状态。");
            return;
        }
        String pkg;
        AccessibilityNodeInfo root = null;
        UiTree tree = null;
        if (stage == 2 || stage == 3) {
            // 前台包名以当前活动窗口为准：第三方页面上层弹出时仍可能收到起点的窗口事件，
            // 只用事件记录会把真实前台（如携程签到页）误判成起点（真机实测）。
            pkg = host.trees().activePackage();
            if (pkg.isEmpty()) pkg = host.env().foreground();
        } else {
            tree = host.trees().capture();
            root = tree.root;
            pkg = tree.packageName;
        }
        if (lastTickAt > 0 && now - lastTickAt > 15000) {
            // 真机被 MIUI 冻结时扫描循环会整段停摆；恢复后首帧留下空窗，便于回看卡顿位置。
            Diag.i(TAG, "tick gap=" + (now - lastTickAt) + "ms stage=" + stage
                    + " pkg=" + pkg + " fg=" + host.env().foreground());
        }
        lastTickAt = now;
        Diag.i(TAG, "scan stage=" + stage + " busy=" + host.ocr().busy() + " pkg=" + pkg);
        if (stage == 2) {
            if (adFlow.observeDetail(pkg, now)) {
                stage = 3;
                adRoundProgressed = true;
                lastProgressAt = now;
                log("已进入广告详情页，等待至少 15 秒。");
            } else if (adFlow.isBlockedLanding(pkg)) {
                stop("广告跳转到应用商店/安装页（" + pkg + "），已停止自动操作，请手动返回起点。");
            } else if (adFlow.isTransient(pkg)) {
                // 系统浮层/桌面的瞬时前台：继续等待真正的落地应用。
            } else if (QIDIAN.equals(pkg) && !host.ocr().busy()) {
                // 疑似起点内落地页：用 OCR 确认广告底部操作区是否已消失。
                inspectScreen();
            } else if (!pkg.isEmpty()) {
                stop("广告进入未适配的应用（" + pkg + "），已停止自动操作。");
            } else if (now >= adTransitionDeadline) {
                stop("广告点击后未确认详情页打开（前台记录："
                        + (host.env().foreground().isEmpty() ? "无，若持续如此请关闭再开启无障碍服务" : host.env().foreground())
                        + "），已超时停止。");
            }
        } else if (stage == 3) {
            if (QIDIAN.equals(pkg) && !adFlow.isInApp()) {
                // 外部广告自己退回起点：不再按键/重开，直接进入返回后的奖励确认。
                // 内嵌落地页（如起点包名下的京东商品页）前台同样是 QIDIAN，必须留满 15 秒
                // 再按返回键，否则会被这里当成「已自行返回起点」提前跳走（真机 12-27 09:04）。
                beginReturnConfirmation(now, 0);
                log("广告已自行返回起点，等待奖励确认。");
            } else if (adFlow.isBlockedLanding(pkg)) {
                stop("广告跳转到应用商店/安装页（" + pkg + "），已停止自动操作，请手动返回起点。");
            } else if (adFlow.isTransient(pkg)) {
                // 桌面/系统浮层帧：忽视，等真正的前台应用。
            } else if (adFlow.observeChainHop(pkg)) {
                log("广告链继续跳转到 " + pkg + "（链路：" + adFlow.chainDescription()
                        + "），15 秒计时不重置。");
            } else if (!adFlow.isDestination(pkg)) {
                stop("广告跳转到未识别的应用（" + foregroundName() + "），已停止自动操作。");
            } else if (adFlow.shouldReturn(pkg, now)) {
                if (adFlow.isInApp()) {
                    if (host.env().back()) {
                        adFlow.returnRequested();
                        beginReturnConfirmation(now, 0);
                        log("已在起点内停留 15 秒，已按返回键退出详情页，等待奖励提示。");
                    } else {
                        stop("无法执行返回操作，请手动返回。");
                    }
                } else if (host.env().reopen(QIDIAN)) {
                    adFlow.returnRequested();
                    beginReturnConfirmation(now, 5000);
                    log("已在广告链停留 15 秒（" + adFlow.chainDescription()
                            + "），已请求切回起点，等待前台窗口切换。");
                } else {
                    stop("无法返回起点，请手动切回。");
                }
            }
        } else if (stage == 4) {
            boolean backInReading = QIDIAN.equals(host.env().foreground()) || QIDIAN.equals(pkg);
            if (backInReading) {
                returnConfirmed = true;
                returnConfirmDeadline = 0;
                returnFallbackStep = 0;
                returnLostFrames = 0;
            }
            if (!returnConfirmed) {
                long now2 = host.now();
                if (returnFallbackStep == 0 && returnConfirmDeadline > 0 && now2 >= returnConfirmDeadline) {
                    returnFallbackStep = 1;
                    if (host.env().home()) {
                        log("切回起点未生效（前台：" + foregroundName() + "），已按 Home 回到桌面，准备重新打开起点。");
                    } else {
                        stop("无法切回起点，请手动切换后重试。");
                        return;
                    }
                }
                if (returnFallbackStep == 1 && now2 >= returnConfirmDeadline + 2000) {
                    returnFallbackStep = 2;
                    if (!host.env().reopen(QIDIAN)) {
                        stop("无法重新打开起点，请手动切换后重试。");
                        return;
                    }
                    log("已从桌面重新打开起点。");
                }
                if (returnFallbackStep == 2 && now2 >= returnConfirmDeadline + 7000) {
                    stop("切回起点失败（前台：" + foregroundName()
                            + "），请检查 MIUI「后台弹出界面」与「显示悬浮窗」权限后重试。");
                    return;
                }
                if (now2 >= adTransitionDeadline) {
                    stop("未能确认返回后的奖励，请手动检查。");
                    return;
                }
                if (!host.ocr().busy() && (root != null || QIDIAN.equals(host.env().foreground()))) {
                    // 返回起点后的奖励/轮播提示只能靠 OCR 判定，必须在此持续触发识别。
                    inspectScreen();
                }
            } else {
                if (!backInReading) {
                    if (returnLostFrames == 0) returnLostAt = now;
                    returnLostFrames++;
                    // 已确认回到起点后又被第三方应用抢走：如实说明是前台变化，不再误报 MIUI 权限。
                    // 判定用时间窗（≥2 帧且持续 ≥8s）：stage 4 已降到 2s tick，纯帧数会把 8s 容忍
                    // 缩成 4s，切回慢一点就会误停（音量条/悬浮窗等瞬时前台也靠这个窗口过滤）。
                    if (returnLostFrames >= 2 && now - returnLostAt >= 8000) {
                        stop("已离开起点（前台：" + (pkg == null || pkg.isEmpty() ? foregroundName() : pkg)
                                + "），已停止自动操作。");
                        return;
                    }
                } else {
                    returnLostFrames = 0;
                }
                if (now >= adTransitionDeadline) {
                    stop("未能确认返回后的奖励，请手动检查。");
                } else if (!host.ocr().busy() && (root != null || QIDIAN.equals(host.env().foreground()))) {
                    inspectScreen();
                }
            }
        } else if (stage == 5) {
            // 阅读解锁两阶段：找到书架第一本书 → 书中阅读 1 分钟 → 返回并重走导航
            if (now >= unlockDeadline) {
                stop("阅读解锁未完成，请手动检查限时任务状态。");
            } else if (readingPhase == 1) {
                // 真机 12-26：90 秒里扣掉书架点书到阅读页加载（约 15～30s）后偶尔不足 60 秒，
                // 12-27 120 秒仍出现首轮未解锁，故统一按 READING_DURATION_MS 留足余量。
                if (now - readingStartedAt >= READING_DURATION_MS && !host.ocr().busy()) {
                    if (host.env().back()) {
                        stage = 0;
                        readingPhase = 0;
                        // 返回键落到书架页：必须重置导航标记，才能重新走 我→福利中心 链路。
                        navigationAttempted = false;
                        emptyScans = 0;
                        scrollAttempts = 0;
                        lastProgressAt = host.now();
                        log("阅读时间已满，已退出书籍，将重新进入 我-福利中心 继续任务。");
                    } else {
                        stop("无法执行返回操作，请手动返回福利中心。");
                    }
                }
            } else if (!host.ocr().busy() && root != null && QIDIAN.equals(pkg)) {
                inspectScreen(); // OCR 驱动：任务行可见性 / 书架第一本书定位
            }
        } else if (stage == STAGE_SIGNIN) {
            // 签到页可能在携程应用内，也可能内嵌在起点；统一靠 OCR 找“立即签到”。
            if (signinTapAt > 0 && now - signinTapAt >= 5000) {
                returnAfterSignin(now);
            } else if (!host.ocr().busy()) {
                inspectScreen();
            }
        } else if (stage == 0 && !QIDIAN.equals(pkg)) {
            // 广告链收尾后前台可能停在支付宝等第三方（真机 19:26 百度地图→支付宝链）：
            // 旧逻辑只等 Qidian 帧，会一直空转到 5 分钟总超时。
            // 记当前帧的 pkg 而不是 window 事件缓存：真机 2026-11-23 13:59 前台已是 miui.home，
            // 事件缓存还停在起点，日志写成「已离开起点（前台：com.qidian.QDReader）」自相矛盾。
            String actual = pkg == null || pkg.isEmpty() ? foregroundName() : pkg;
            if (++offQidianScans >= 3) {
                offQidianScans = 0;
                if (offQidianRecoveries >= MAX_QIDIAN_RECOVERIES) {
                    stop("已离开起点（前台：" + actual + "），重开起点 "
                            + MAX_QIDIAN_RECOVERIES + " 次仍失败，已停止。");
                    return;
                }
                offQidianRecoveries++;
                if (host.env().homeThenReopen(QIDIAN)) {
                    log("已离开起点（前台：" + actual + "），正在重新打开起点。");
                } else {
                    stop("无法重新打开起点，请手动切换后重试。");
                }
            }
            return;
        } else if (!host.ocr().busy() && root != null && QIDIAN.equals(pkg)) {
            offQidianScans = 0;
            if (stage != 0 || !openReadingCenterIfNeeded(tree)) inspectScreen();
        }
    }

    @Override public void onStop() {
        finished = true;
        if (adFlow != null) adFlow.cancel();
    }

    private void inspectScreen() {
        if (android.os.Build.VERSION.SDK_INT < 30) {
            stop("系统不支持屏幕识别。");
            return;
        }
        final long capturedAt = host.now();
        final int width = host.env().screenWidth();
        final int height = host.env().screenHeight();
        host.ocr().recognize(boxes -> {
            if (!token.isCurrent() || finished) return;
            if (boxes == null) {
                stop("起点页面识别失败，本次未操作。");
                return;
            }
            handleOcrText(boxes, width, height, capturedAt);
        }, errorCode -> {
            if (!token.isCurrent() || finished) return;
            stop("无法读取起点页面，截图错误码：" + errorCode + "；本次未操作。");
        });
    }

    /** OCR 结果的业务判定；固定在流程线程执行。 */
    private void handleOcrText(List<TextBlock> boxes, int imageWidth, int imageHeight, long capturedAt) {
        if (finished) return;
        UiTree tree = host.trees().capture();
        if (stage == STAGE_SIGNIN) {
            // 签到页属于携程应用，必须在起点的包名过滤之前处理。
            handleSigninOcr(boxes, tree, imageWidth, imageHeight);
            return;
        }
        String currentPkg = tree.root == null ? null : tree.packageName;
        boolean qidian = currentPkg != null
                ? QIDIAN.equals(currentPkg)
                : QIDIAN.equals(host.env().foreground());
        if (!qidian) return;
        if (!AdCarouselPolicy.isContinuePrompt(boxes)) carouselFrames = 0;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null || !box.text.contains("恭喜")) continue;
            Diag.i(TAG, "ocr congrats: " + allText(boxes));
            break;
        }
        for (TextBlock box : boxes) {
            if (box == null || box.text == null || !box.text.contains("知道")) continue;
            Diag.i(TAG, "ocr know: " + allText(boxes));
            break;
        }
        if (stage == 1) {
            inspectAdPrompt(tree, boxes, imageWidth, imageHeight, capturedAt);
            return;
        }
        if (stage == 2) {
            handleStageTwoOcr(boxes, imageWidth, imageHeight);
            return;
        }
        if (stage == 5) {
            handleReadingUnlockOcr(boxes, imageWidth, imageHeight, capturedAt);
            return;
        }
        if (stage == 4) {
            Diag.i(TAG, "stage4 boxes=" + allText(boxes));
            if (!signinTask && AdCarouselPolicy.isContinuePrompt(boxes)) {
                handleCarouselPrompt(imageWidth, imageHeight);
                return;
            }
            if (dismissKnownDialog(tree, boxes, imageWidth, imageHeight)) return;
            if (signinTask) {
                // 签到任务：签到页只负责点「立即签到」，真正的到账还要在福利中心点一次「领奖励」
                // （真机 2026-11-10 14:01 回到福利中心时该行按钮正是「领奖励」+1点币，此前直接收尾）。
                if (AdPromptMatcher.hasReward(boxes)) {
                    signinFrames = 0;
                    return;
                }
                if (currentSignin) {
                    TextBlock claim = WelfareTaskLocator.signinClaimButton(boxes, imageWidth);
                    if (claim == null) {
                        signinClaimFrames = 0;
                    } else if (++signinClaimFrames >= 2) {
                        signinClaimFrames = 0;
                        if (signinClaimTaps >= MAX_SIGNIN_CLAIMS) {
                            stop("携程签到行的「领奖励」已点击 " + signinClaimTaps
                                    + " 次仍未变成已领取，已停止；请手动确认。");
                            return;
                        }
                        if (!allow(ActionGuard.Surface.CLAIM, claim.text)) {
                            stop("签到奖励按钮「" + claim.text + "」被安全策略拒绝，已停止。");
                            return;
                        }
                        signinClaimTaps++;
                        tap(claim.left, claim.top, claim.right, claim.bottom,
                                "已点击携程签到行的「领奖励」，等待奖励弹窗。", "领取签到奖励被中断。");
                        return;
                    } else {
                        return; // 等下一帧确认按钮位置，避免误点
                    }
                }
                if (++signinFrames >= 2) {
                    if (currentSignin) {
                        // 携程行处理完不等于全部做完：上滑过头时「完成3个广告任务得奖励」只剩副标题，
                        // 先回扫上方补做，再收尾。
                        if (reverseScanForPendingMilestone(boxes, imageWidth, imageHeight, "携程签到已处理，")) {
                            nextTask("「去携程签到领积分」已处理；");
                            return;
                        }
                        // 真机 11-28 08:09：里程碑行整行在视口上方（ subtitle 不可见）时，
                        // reverseScanForPendingMilestone 两个当前帧检查都落空，直接宣布「全部任务结束」，
                        // 「完成3个广告任务得奖励（再完成1次可得）」整行漏做。与 stage 0 的收尾闸门
                        // 同纪律：回 stage 0 来回扫满次数、确认该行不在屏上才收尾；回扫途中该行
                        // 一旦可见就会被 find() 按优先级执行。12-26 起限时惊喜行一并纳入闸门。
                        if ((!milestoneChecked || !limitedAdChecked)
                                && milestoneCheckScans < MAX_MILESTONE_CHECK_SCANS) {
                            stage = 0;
                            navigationAttempted = true; // 已在福利中心页，跳过 tab 导航
                            milestoneCheckSweep(boxes, imageWidth, imageHeight,
                                    "收尾前核对里程碑与限时惊喜行：");
                            return;
                        }
                        String unconfirmed = limitedAdChecked ? "" : "「限时惊喜」未确认；";
                        finish(signinClaimTaps > 0
                                ? "「去携程签到领积分」奖励已领取，全部任务结束；" + unconfirmed + "请在福利中心核对。"
                                : "「去携程签到领积分」已完成，但页面上没有出现「领奖励」；" + unconfirmed + "请在福利中心手动确认。");
                    } else {
                        nextTask("「" + currentTaskTitle + "」已返回起点；");
                    }
                }
                return;
            }
            // 广告任务：回到福利中心的第一帧就交给 stage 0 的双帧稳定判定（本帧目标记为前一帧）。
            // 原先这里要连续两帧看到任务行才回 stage 0，回去后又要求连续两帧稳定才点——同一件事
            // 确认了两遍；真机 12-03 起 198 次从「关闭奖励弹窗」到「点击下一条」中位 8.2 秒，
            // 其中一半是这两帧。少一帧不降低门槛：点击仍需要相邻两帧看到同一个按钮。
            // 结束页残留、试玩「领取奖励」、奖励弹窗已在上面按原顺序处理过。
            WelfareTaskLocator.Row returned = WelfareTaskLocator.find(boxes, imageWidth);
            if (returned != null) {
                nextTask("「" + currentTaskTitle + "」已返回福利中心；");
                priorReadingTarget = returned.button;
                priorWidth = imageWidth;
                priorHeight = imageHeight;
                return;
            }
            // 顺序：福利中心任务行优先（上）；其次广告详情页残留（点X/返回）；再试玩页「领取奖励」；
            // 最后才是奖励弹窗识别——每一层都只在下一层判定之前拦截自己认识的画面。
            if (handleAdDetailResidue(tree, boxes, imageWidth, imageHeight)) return;
            if (handleRewardClaim(boxes)) return;
            inspectReward(boxes, tree, imageWidth, imageHeight, capturedAt);
            return;
        }
        if (stage != 0) return;
        if (AdCarouselPolicy.isContinuePrompt(boxes)) { // 上次运行中断在广告轮播页时，先左滑继续
            handleCarouselPrompt(imageWidth, imageHeight);
            return;
        }
        if (dismissKnownDialog(tree, boxes, imageWidth, imageHeight)) {
            // 奖励弹窗是浮层，底下的任务行在它消失后位置不变：刚点掉弹窗的这一帧若看得到任务行，
            // 就把它记为「前一帧」，下一帧（弹窗已消失）同一个按钮即稳定可点。点击坐标仍取自下一帧，
            // 门槛不变；省掉的是从零再数双帧的一个 4 秒 tick——真机 12-26 实测「关闭奖励弹窗 → 点击下一条」
            // 稳定在 8 秒（11:22:53→11:23:01、11:23:33→11:23:42、11:24:14→11:24:23），全是这两帧。
            if (dialogTappedThisFrame) {
                WelfareTaskLocator.Row under = WelfareTaskLocator.find(boxes, imageWidth);
                if (under != null) {
                    priorReadingTarget = under.button;
                    priorWidth = imageWidth;
                    priorHeight = imageHeight;
                }
            }
            return;
        }
        WelfareTaskLocator.Row row = WelfareTaskLocator.find(boxes, imageWidth);
        // 「该行在屏上且副标题不再是再完成N次」是里程碑已领取的正面证据；看到一次就记住。
        // 反向不成立：看不见该行既可能是已完成、也可能是滚出屏幕，由下面的收尾闸门区分。
        if (!milestoneChecked && WelfareTaskLocator.milestoneCleared(boxes)) {
            milestoneChecked = true;
            log("已确认「完成3个广告任务得奖励」已领取。");
        }
        if (!limitedAdChecked && WelfareTaskLocator.limitedAdClaimed(boxes, imageWidth)) {
            limitedAdChecked = true;
            log("已确认「限时惊喜」任务已领取。");
        }
        if (row == null) {
            priorReadingTarget = null;
            Diag.i(TAG, WelfareTaskLocator.describe(boxes, imageHeight));
            logSigninGeometry(boxes);
            boolean onWelfarePage = navigationAttempted || WelfareTaskLocator.isWelfareCenter(boxes);
            if (onWelfarePage && reverseScanForPendingMilestone(boxes, imageWidth, imageHeight, "任务行未匹配，")) return;
            boolean signinClaimedNow = WelfareTaskLocator.claimedSignin(boxes, imageWidth);
            if (signinClaimedNow) signinClaimedSeen = true;
            if (signinClaimedNow || (signinClaimedSeen && onWelfarePage)) {
                // 收尾闸门（真机 2026-11-23 14:05 实测）：扫到携程行已领取时，
                // 「完成3个广告任务得奖励」常被滚出屏幕上缘，标题/副标题/按钮三样一起消失，
                // 旧逻辑因此 5 秒收尾并报「全部任务完成」，而那一行实际还挂着「再完成3次可得」。
                // 没有正面证据就先来回扫一遍，扫不出来才收尾，且文案如实标注未确认。
                //
                // 「已领取」看到一次就记住（真机 12-17/12-19）：该行在页面顶部，第一、二次回扫就把它
                // 滑出视口，此后 claimedSignin 恒为 false，第三次的收尾闸门再也无法触发，只剩
                // emptyScans 在页底反复上滑直到 deadline，以「已超时停止」收场——活其实都干完了。
                if ((!milestoneChecked || !limitedAdChecked)
                        && milestoneCheckScans < MAX_MILESTONE_CHECK_SCANS) {
                    milestoneCheckSweep(boxes, imageWidth, imageHeight,
                            "收尾前核对里程碑与限时惊喜行：");
                    return;
                }
                if (++claimedFrames >= 2) {
                    String unconfirmed = limitedAdChecked ? "" : "「限时惊喜」未确认；";
                    finish(milestoneChecked
                            ? "「去携程签到领积分」已领取，本轮任务全部完成；" + unconfirmed + "请在福利中心核对各项奖励。"
                            : "「去携程签到领积分」已领取；「完成3个广告任务得奖励」已来回扫描 "
                                + milestoneCheckScans + " 次仍未出现，未确认其状态；" + unconfirmed + "请在福利中心核对。");
                }
                return;
            }
            claimedFrames = 0;
            if (onWelfarePage) {
                emptyScans++;
                if (emptyScans >= 2 && scrollAttempts < 6) {
                    emptyScans = 0;
                    scrollAttempts++;
                    swipe(imageWidth, imageHeight, !scrollReversed);
                } else if (emptyScans >= 2 && scrollAttempts >= 6 && !scrollReversed) {
                    // 起点可能停在福利中心底部：继续往下滑不会动，反向回扫找回任务行。
                    emptyScans = 0;
                    scrollAttempts = 0;
                    scrollReversed = true;
                    swipe(imageWidth, imageHeight, false);
                }
            } else {
                emptyScans = 0;
                if (dismissHomeOverlayPopup(boxes, imageWidth, imageHeight, capturedAt)) return;
                attemptTabNavigation(boxes, imageWidth, imageHeight, capturedAt);
            }
            return;
        }
        emptyScans = 0;
        claimedFrames = 0;
        // 优先级更高的「完成3个广告任务得奖励」若只剩副标题可见，先回扫补出来，别直接做携程签到。
        if (row.signin && reverseScanForPendingMilestone(boxes, imageWidth, imageHeight, "优先处理里程碑任务，")) return;
        if (priorWidth != imageWidth || priorHeight != imageHeight
                || !VisualTargetGuard.stable(priorReadingTarget, row.button, imageWidth, imageHeight)
                || host.now() - capturedAt > 5000) {
            priorReadingTarget = row.button;
            priorWidth = imageWidth;
            priorHeight = imageHeight;
            return;
        }
        priorReadingTarget = null;
        if (entryBudget.stalled(row.title) >= TaskEntryBudget.MAX_STALLED_ENTRIES) {
            // 进去了但连续两轮都没走到广告页：任务状态确实没推进，立刻停止而不是继续重试。
            stop("「" + row.title + "」连续 " + entryBudget.stalled(row.title)
                    + " 次进入后都没有走到广告页，任务状态未推进，已停止；请手动核对。");
            return;
        }
        if (!entryBudget.tryEnter(row.title)) {
            // 累计型任务每轮推进一档，只有打到硬上限才停；一次性任务则说明状态没有刷新。
            stop("「" + row.title + "」已进入 " + entryBudget.entries(row.title)
                    + " 次（上限 " + TaskEntryBudget.maxEntries(row.title)
                    + " 次）仍未完成，已停止；请手动核对任务状态。");
            return;
        }
        if (!allow(ActionGuard.Surface.TASK_ROW, row.button.text)) {
            stop("任务行「" + row.title + "」被安全策略拒绝，已停止。");
            return;
        }
        if (row.signin) {
            // 签到类任务：点「去完成」后进入携程签到页，由 STAGE_SIGNIN 点「立即签到」再切回。
            // 该行已是「领奖励」时是「签到过但没领」，复用同一路径等待奖励弹窗即可。
            String buttonText = WelfareTaskLocator.cleanButtonLabel(row.button.text);
            boolean claimOnly = buttonText.startsWith("领");
            signinTask = true;
            signinFrames = 0;
            signinTapAt = 0;
            signinClaimSeen = false;
            signinIdleFrames = 0;
            signinClaimTaps = 0;
            signinClaimFrames = 0;
            currentTaskTitle = row.title;
            currentSignin = true;
            adRoundTracked = false;
            stage = STAGE_SIGNIN;
            lastProgressAt = host.now();
            // 签到要跨应用跳转（起点 → 携程 → 起点），45 秒会在回跳途中超时；放到 90 秒。
            deadline = host.now() + 90000;
            tap(row.button.left, row.button.top, row.button.right, row.button.bottom,
                    claimOnly ? "已点击携程签到行的「领奖励」，等待奖励弹窗。"
                            : "已点击「" + row.title + "」，等待签到页面。",
                    "签到入口点击被中断。");
            return;
        }
        signinTask = false;
        currentSignin = false;
        if (row.goRead) {
            currentTaskTitle = TaskEntryBudget.LIMITED_AD_TITLE;
            adRoundTracked = false;
            if (unlockAttempts >= 2) {
                finish("阅读解锁未生效（已尝试 " + unlockAttempts + " 次），请手动完成后重试。");
                return;
            }
            unlockAttempts++;
            stage = 5;
            readingPhase = 0;
            // 阅读链路本身就是 READING_DURATION_MS 阅读 + 找书导航，静默窗口不能被它自己耗光。
            lastProgressAt = host.now();
            priorBookTarget = null;
            bookScans = 0;
            readingEntryAt = host.now();
            unlockDeadline = readingEntryAt + READING_DURATION_MS + 80000;
            // 阅读解锁要等页面 + 读满阅读时长，会超过本轮 300 秒的看门狗；按阅读预算顺延，
            // 否则会在读完前一刻被全局 deadline 掐断（真机实测差 1 秒）。
            deadline = Math.max(deadline, unlockDeadline + 60000);
            tap(row.button.left, row.button.top, row.button.right, row.button.bottom,
                    "已点击「阅读1分钟」，将打开书架第一本书阅读 " + (READING_DURATION_MS / 1000) + " 秒。",
                    "阅读入口点击被中断。");
            return;
        }
        stage = 1;
        adEntryAt = host.now();
        adEntries++;
        lastProgressAt = host.now();
        currentTaskTitle = row.title;
        adRoundTracked = true;
        adRoundProgressed = false;
        tap(row.button.left, row.button.top, row.button.right, row.button.bottom,
                "已点击「" + row.title + "」任务入口，等待广告页面。", "任务入口点击被中断。");
    }

    /**
     * 把本轮结果回报给进入预算：走到广告页算「有进展」，没走到算「空进」。
     *
     * 累计型任务（激励任务里程碑）每轮都会让任务行保持「去完成」，因此不能只看进入次数；
     * 只有连续空进才说明点击没生效、页面没打开这类真正的状态未推进。
     */
    private void recordRoundOutcome() {
        if (!adRoundTracked) return;
        if (adRoundProgressed) {
            entryBudget.recordProgress(currentTaskTitle);
        } else {
            entryBudget.recordStalled(currentTaskTitle);
        }
        adRoundTracked = false;
        adRoundProgressed = false;
    }

    /** 单个任务流程结束：回到 stage 0 继续下一个任务；滚动预算与各阶段状态重置，截止时间顺延。 */
    private void nextTask(String reason) {
        recordRoundOutcome();
        stage = 0;
        signinTask = false;
        signinFrames = 0;
        signinTapAt = 0;
        signinClaimSeen = false;
        signinIdleFrames = 0;
        signinClaimTaps = 0;
        signinClaimFrames = 0;
        adSheetFrames = 0;
        adSheetRetries = 0;
        unlockAttempts = 0;
        readingPhase = 0;
        priorReadingTarget = null;
        priorAdTarget = null;
        priorAdAnchor = null;
        priorTabTarget = null;
        scrollAttempts = 0;
        scrollReversed = false;
        claimedFrames = 0;
        emptyScans = 0;
        carouselFrames = 0;
        carouselSwipes = 0;
        carouselSwipeAt = 0;
        dialogFrames = 0;
        dialogMissFrames = 0;
        dialogStopFrames = 0;
        dialogTapAt = 0;
        rewardClaimFrames = 0;
        rewardClaimTaps = 0;
        detailResidueFrames = 0;
        detailResidueActions = 0;
        nodeStallFrames = 0;
        offQidianScans = 0;
        offQidianRecoveries = 0;
        adEntryAt = 0;
        adEntryRetries = 0;
        returnConfirmDeadline = 0;
        returnConfirmed = false;
        returnFallbackStep = 0;
        returnLostFrames = 0;
        returnLostAt = 0;
        if (adFlow != null) adFlow.reset();
        deadline = host.now() + TASK_BUDGET_MS;
        lastProgressAt = host.now();
        log(reason + "继续查找下一个任务。");
    }

    /**
     * 导航阶段关闭起点首页画布遮挡弹窗（PopupWindow 吞返回键、拦截「我的」标签点击）。
     * 只点判定给出的关闭位（OCR 读出的 CTA 正下方孤立 X，或 CTA 下方几何关闭位），绝不点弹窗 CTA；
     * 返回 true 表示本帧按遮挡弹窗处理（等待或已点关闭），不再触发底部「我的」标签点击。
     */
    private boolean dismissHomeOverlayPopup(List<TextBlock> boxes, int imageWidth, int imageHeight,
                                            long capturedAt) {
        long now = host.now();
        HomePopupDismissPolicy.Decision decision = HomePopupDismissPolicy.decide(
                boxes, imageWidth, imageHeight, priorHomePopupTarget, homePopupTaps, homePopupTapAt, now, capturedAt);
        if (decision.action == HomePopupDismissPolicy.Action.NONE) {
            priorHomePopupTarget = null;
            return false;
        }
        // 遮挡弹窗处理期间清掉标签双帧缓存，避免弹窗刚关掉就用旧锚点立刻点「我」。
        priorTabTarget = null;
        priorHomePopupTarget = decision.target;
        if (decision.action == HomePopupDismissPolicy.Action.WAIT) {
            Diag.i(TAG, "home-popup wait cta=" + boxSummary(decision.target.cta)
                    + " close=" + decision.target.x + "," + decision.target.y
                    + " method=" + decision.target.method + " taps=" + homePopupTaps);
            return true;
        }
        if (decision.action == HomePopupDismissPolicy.Action.STOP) {
            stop("起点首页遮挡弹窗（「" + decision.target.cta.text + "」）已尝试关闭 "
                    + homePopupTaps + " 次仍未消失，请手动关闭后重试。");
            return true;
        }
        if (!allow(ActionGuard.Surface.DIALOG, "关闭")) return true;
        homePopupTaps++;
        homePopupTapAt = now;
        priorHomePopupTarget = null;
        popupCloses++;
        int x = decision.target.x, y = decision.target.y;
        Diag.i(TAG, "home-popup close tap at=" + x + "," + y + " method=" + decision.target.method
                + " taps=" + homePopupTaps + " cta=" + boxSummary(decision.target.cta));
        tap(x - 4, y - 4, x + 4, y + 4,
                "已点击起点首页遮挡弹窗的关闭按钮。", "关闭起点首页遮挡弹窗被中断。");
        return true;
    }

    /** 福利中心之外且尚未进入任务页时，点击底部唯一的“我的”标签实现全自动进入我的页面。 */
    private void attemptTabNavigation(List<TextBlock> boxes, int imageWidth, int imageHeight, long capturedAt) {
        int width = imageWidth, height = imageHeight;
        if (width <= 0 || height <= 0 || navigationAttempted) return;
        boolean markerVisible = false;
        int candidates = 0;
        TextBlock tab = null;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            String text = box.text.replace(" ", "");
            if (text.equals("我的账户") || text.equals("福利中心")) markerVisible = true;
            if (!"我".equals(box.text)) continue;
            if (box.left < 0 || box.right > width || box.top < height * 88 / 100 || box.top >= box.bottom) continue;
            candidates++;
            tab = box;
        }
        boolean stableNow = tab != null && VisualTargetGuard.stable(priorTabTarget, tab, width, height);
        Diag.i(TAG, "tabnav attempted=" + navigationAttempted + " marker=" + markerVisible
                + " candidates=" + candidates + " tab=" + boxSummary(tab) + " prior=" + boxSummary(priorTabTarget)
                + " stable=" + stableNow);
        if (markerVisible || candidates != 1) {
            priorTabTarget = null;
            // candidates == 0 且没有任何我的页锚点：起点停在阅读页/内页，根本没有标签栏可点。
            // 只按返回键（有次数上限）把它带回主页面，返回键无效时如实停止而不是干等到超时。
            if (!markerVisible && candidates == 0) {
                if (++tabStuckFrames < 2) return;
                tabStuckFrames = 0;
                if (tabBacks >= MAX_TAB_BACKS) {
                    // 实测贴片广告 Activity 会吞返回键（真机 19:33 geTui 黑屏创意），
                    // 只能回桌面后清栈重启起点，否则整轮都在广告页上空转。
                    if (freshRestarts >= MAX_FRESH_RESTARTS) {
                        stop("起点停留在广告或内页，返回键与重启均无效，已停止。");
                        return;
                    }
                    freshRestarts++;
                    if (host.env().homeThenLaunch(QIDIAN, true)) {
                        tabBacks = 0;
                        navigationAttempted = false;
                        emptyScans = 0;
                        scrollAttempts = 0;
                        log("起点停留在广告或内页且返回键无效，正在重启起点（第 "
                                + freshRestarts + " 次）。");
                    } else {
                        stop("无法重新打开起点，请手动切换后重试。");
                    }
                    return;
                }
                tabBacks++;
                if (host.env().back()) {
                    log("起点当前不在主页面（无标签栏），已按返回键回到主页面。");
                } else {
                    stop("无法执行返回操作，请手动切回起点主页面。");
                }
            } else {
                tabStuckFrames = 0;
            }
            return;
        }
        tabStuckFrames = 0;
        if (!ReadingNavigationPolicy.mayTapMyTab(1, true)) return;
        if (!stableNow || host.now() - capturedAt > 5000) {
            priorTabTarget = tab;
            return;
        }
        priorTabTarget = null;
        if (!allow(ActionGuard.Surface.NAVIGATION, "我")) return;
        tap(tab.left, tab.top, tab.right, tab.bottom,
                "已点击「我的」标签，前往我的页面。", "「我的」标签点击被中断。");
    }

    /** 福利中心页内找不到任务行时滑动，暴露屏外任务行；每次试运行每方向最多 6 次。 */
    private void swipe(int width, int height, boolean revealBelow) {
        if (width <= 0 || height <= 0) return;
        if (revealBelow) {
            host.gestures().swipe(width / 2, height * 3 / 4, width / 2, height / 4, 300,
                    swipeCallback("swipe", "已向上滑动福利中心，寻找下方任务行。"));
        } else {
            host.gestures().swipe(width / 2, height / 4, width / 2, height * 3 / 4, 300,
                    swipeCallback("swipe back", "已向下滑动福利中心，回扫上方任务行。"));
        }
    }

    /** 短距滑动（25% 屏高）：里程碑行寻位用，标准 50% 滑动会在两个扫描位置间跳过它。 */
    private void shortSwipe(int width, int height, boolean revealBelow) {
        if (width <= 0 || height <= 0) return;
        int quarter = height / 4;
        int mid = height / 2;
        if (revealBelow) {
            host.gestures().swipe(width / 2, mid + quarter / 2, width / 2, mid - quarter / 2, 300,
                    swipeCallback("short swipe", "已短距上滑福利中心，露出里程碑整行。"));
        } else {
            host.gestures().swipe(width / 2, mid - quarter / 2, width / 2, mid + quarter / 2, 300,
                    swipeCallback("short swipe back", "已短距下滑福利中心，露出里程碑整行。"));
        }
    }

    /**
     * 收尾前核对「完成3个广告任务得奖励」的一次寻位滑动。
     *
     * 真机 11-28 08:27-08:28 实测：标准 50% 交替回扫在两个稳定位置间跳变——
     * 里程碑标题压在屏幕底缘（按钮在屏外，OCR 读成「空成z个广生4タ但汐动@2577」）或整行
     * 顶出视口上方，三次回扫全部落空。按定位器的锚点判定短距寻位；锚点不可辨才退回
     * 常规交替滑动。返回 true 表示已发起寻位滑动，调用方应 return 等下一帧。
     */
    private boolean milestoneCheckSweep(List<TextBlock> boxes, int imageWidth, int imageHeight, String reason) {
        milestoneCheckScans++;
        emptyScans = 0;
        claimedFrames = 0;
        scrollAttempts = 0;
        int seek = WelfareTaskLocator.milestoneSeekDirection(boxes, imageHeight);
        if (seek == WelfareTaskLocator.SEEK_BELOW) {
            shortSwipe(imageWidth, imageHeight, true);
            log(reason + "锚点在屏而里程碑行在视口下方，短距上滑露出整行（第 "
                    + milestoneCheckScans + "/" + MAX_MILESTONE_CHECK_SCANS + " 次）。");
        } else if (seek == WelfareTaskLocator.SEEK_ABOVE) {
            shortSwipe(imageWidth, imageHeight, false);
            log(reason + "「完成1个」行在屏而里程碑行在视口上方，短距下滑露出整行（第 "
                    + milestoneCheckScans + "/" + MAX_MILESTONE_CHECK_SCANS + " 次）。");
        } else {
            boolean lookUp = milestoneCheckScans % 2 == 1;
            swipe(imageWidth, imageHeight, !lookUp);
            log(reason + "当前帧未见该行，" + (lookUp ? "回扫上方" : "回扫下方")
                    + "确认（第 " + milestoneCheckScans + "/" + MAX_MILESTONE_CHECK_SCANS + " 次）。");
        }
        return true;
    }

    /**
     * 上滑过头时「完成3个广告任务得奖励」的标题会藏到顶栏下面，只剩副标题「…再完成3次可得」；
     * 此时先向下回扫把整行露出来，而不是按优先级直接跳去做携程签到。
     * 返回 true 表示本帧已发起回扫，调用方应直接 return。
     */
    private boolean reverseScanForPendingMilestone(List<TextBlock> boxes, int width, int height, String reason) {
        if (upperScanTries >= MAX_UPPER_SCANS) return false;
        if (!WelfareTaskLocator.milestonePending(boxes)) return false;
        upperScanTries++;
        emptyScans = 0;
        claimedFrames = 0;
        scrollAttempts = 0;
        scrollReversed = false;
        log(reason + "「完成3个广告任务得奖励」仍未完成，已回扫上方任务行（第 "
                + upperScanTries + "/" + MAX_UPPER_SCANS + " 次）。");
        swipe(width, height, false);
        return true;
    }

    /** 广告轮播左滑：手指从右向左，取视频区域中部，避开顶部轮播面板与底部广告卡片。 */
    private void swipeLeft(int width, int height) {
        if (width <= 0 || height <= 0) return;
        host.gestures().swipe(width * 85 / 100, height * 45 / 100, width * 15 / 100, height * 45 / 100, 300,
                swipeCallback("left swipe", "广告轮播已完成一个任务，已左滑继续下一个任务。"));
    }

    private Gestures.Callback swipeCallback(String tag, String success) {
        return new Gestures.Callback() {
            @Override public void onCompleted() {
                Diag.i(TAG, tag + " completed");
                if (token.isCurrent() && !finished) log(success);
            }
            @Override public void onCancelled() {
                Diag.i(TAG, tag + " cancelled");
            }
            @Override public void onRejected() {
                Diag.i(TAG, tag + " rejected");
            }
        };
    }

    /** stage 5 phase 0：任务行可见=去阅读没生效；否则在书架页定位第一本书（双帧稳定后点击）。 */
    private void handleReadingUnlockOcr(List<TextBlock> boxes, int imageWidth, int imageHeight, long capturedAt) {
        long now = host.now();
        // 以「点击阅读入口」为锚点计时；此前用 unlockDeadline-150000 反推，导致进入后前 55 秒空转。
        long sinceEntry = readingEntryAt > 0 ? now - readingEntryAt : 0;
        if (readingPhase == 1) return;
        if (sinceEntry > 10000 && WelfareTaskLocator.find(boxes, imageWidth) != null) {
            stage = 0;
            readingPhase = 0;
            log("阅读页未打开，重新查找任务行。");
            return;
        }
        if (sinceEntry < 5000) return;
        TextBlock book = WelfareTaskLocator.firstBook(boxes, imageHeight);
        StringBuilder content = new StringBuilder();
        for (TextBlock box : boxes) {
            if (box == null || box.text == null || box.text.length() < 2) continue;
            int h = imageHeight;
            if (box.top < h * 12 / 100 || box.bottom > h * 85 / 100) continue;
            if (content.length() > 0) content.append(' ');
            content.append(box.text).append('@').append(box.top).append('-').append(box.bottom);
        }
        Diag.i(TAG, "bookshelf book=" + (book == null ? "null" : boxSummary(book))
                + " content=[" + content + "]");
        if (book == null) {
            priorBookTarget = null;
            if (WelfareTaskLocator.isReaderPage(boxes, imageHeight)) {
                // 真机 2026-12-28：点阅读入口后起点直接打开上次读的书，没有书架页可点第一本书，
                // 已在正文页就直接开始计时，别等书架页头空转到超时。
                readingPhase = 1;
                readingStartedAt = now;
                lastProgressAt = now;
                log("已处于书籍阅读页，开始阅读 " + (READING_DURATION_MS / 1000) + " 秒。");
                return;
            }
            if (++bookScans >= 2 && hasOcrText(boxes, "书架")) {
                // 书架内容识别不到但标签可见：点“书架”标签回到书架页
                TextBlock tab = null;
                for (TextBlock box : boxes) {
                    if (box == null || !"书架".equals(box.text) || box.top < imageHeight * 88 / 100) continue;
                    if (tab != null) { tab = null; break; }
                    tab = box;
                }
                if (tab != null && allow(ActionGuard.Surface.NAVIGATION, "书架")
                        && VisualTargetGuard.stable(priorBookTarget, tab, imageWidth, imageHeight)) {
                    priorBookTarget = null;
                    tap(tab.left, tab.top, tab.right, tab.bottom,
                            "已点击「书架」标签，查找第一本书。", "书架标签点击被中断。");
                } else if (tab != null) {
                    priorBookTarget = tab;
                }
            }
            return;
        }
        bookScans = 0;
        if (!VisualTargetGuard.stable(priorBookTarget, book, imageWidth, imageHeight)
                || now - capturedAt > 5000) {
            priorBookTarget = book;
            return;
        }
        priorBookTarget = null;
        if (!allow(ActionGuard.Surface.NAVIGATION, book.text)) return;
        readingPhase = 1;
        readingStartedAt = now;
        tap(book.left, book.top, book.right, book.bottom,
                "已打开书架第一本书，开始阅读 " + (READING_DURATION_MS / 1000) + " 秒。",
                "打开书籍被中断。");
    }

    /** 签到页：连续两帧确认「立即签到」再点；只认这一个文案，推广按钮一概不碰。 */
    private void handleSigninOcr(List<TextBlock> boxes, UiTree tree, int imageWidth, int imageHeight) {
        if (signinTapAt > 0) return;
        // 签到已完成后，起点把该行按钮换成“领奖励”，点击后直接弹“恭喜获得 +1点币 / 知道了”。
        if (dismissKnownDialog(tree, boxes, imageWidth, imageHeight)) { signinClaimSeen = true; signinIdleFrames = 0; return; }
        TextBlock button = SigninPolicy.findSigninButton(boxes);
        if (button != null) {
            if (++signinFrames < 2) return;
            signinFrames = 0;
            if (!allow(ActionGuard.Surface.SIGNIN, button.text)) {
                stop("签到按钮「" + button.text + "」被安全策略拒绝，已停止。");
                return;
            }
            signinTapAt = host.now();
            tap(button.left, button.top, button.right, button.bottom,
                    "已点击携程「立即签到」，稍后返回起点。", "携程签到点击被中断。");
            return;
        }
        signinFrames = 0;
        if (signinClaimSeen && ++signinIdleFrames >= 2) {
            finish("「去携程签到领积分」奖励已领取，全部任务结束；请在福利中心核对各项奖励。");
        }
    }

    /** 已发起切回起点：stage 4 从这里开始确认前台，并给后台启动被拦截留出兜底时间。 */
    private void beginReturnConfirmation(long now, long confirmDelayMs) {
        stage = 4;
        returnConfirmed = false;
        returnFallbackStep = 0;
        returnLostFrames = 0;
        detailResidueFrames = 0;
        nodeStallFrames = 0;
        // 45s：广告落地页自身的读秒/倒计时结束后关闭按钮才出现（真机 2026-11-17 实测
        // 切回到成功关闭需 26-28s），30s 时限会让第三支广告恰好在边界被掐断。
        adTransitionDeadline = now + 45000;
        returnConfirmDeadline = confirmDelayMs > 0 ? now + confirmDelayMs : 0;
    }

    private String foregroundName() {
        String fg = host.env().foreground();
        return fg == null || fg.isEmpty() ? "未知" : fg;
    }

    /** 签到点击完成后切回起点，由 stage 4 的签到分支核对奖励并收尾。 */
    private void returnAfterSignin(long now) {
        if (!host.env().reopen(QIDIAN)) {
            stop("无法返回起点，请手动返回。");
            return;
        }
        signinFrames = 0;
        // 签到链路（去完成 → 携程页加载 → 立即签到 → 回起点）本身就可能吃掉 60~70 秒，
        // 回来还要点「领奖励」并过里程碑/限时惊喜收尾闸门；不顺延 90 秒签到预算时，
        // 真机 2026-12-28 15:05 在第 3 次回扫时被 deadline 掐断，报成「未找到可执行的广告任务入口」。
        deadline = now + TASK_BUDGET_MS;
        beginReturnConfirmation(now, 5000);
        log("携程签到已点击，正在切回起点核对任务状态。");
    }

    /** stage 2 且前台仍在起点：广告底部操作区连续两帧消失即确认起点内落地页；若已回到福利中心则如实停止。 */
    private void handleStageTwoOcr(List<TextBlock> boxes, int imageWidth, int imageHeight) {
        if (AdPromptMatcher.hasReward(boxes)) {
            // 激励视频在起点自己的广告 Activity 内播完会直接弹奖励（不跳第三方）：
            // 按「已进入详情页并返回」收口，交给 stage 4 的残留关闭逻辑。
            adFlow.observeDetailInApp(host.now());
            adFlow.returnRequested();
            beginReturnConfirmation(host.now(), 0);
            log("广告已在起点内播放完成并显示奖励，等待关闭。");
            return;
        }
        boolean sheetPresent = AdPromptMatcher.findDisclosure(boxes) != null
                || AdPromptMatcher.findDetails(boxes, imageWidth, imageHeight) != null;
        if (sheetPresent) {
            adSheetFrames = 0;
            if (host.now() >= adTransitionDeadline) retryAdSheet(boxes, imageWidth, imageHeight);
            return;
        }
        if (WelfareTaskLocator.find(boxes, imageWidth) != null) {
            stop("广告点击后回到了福利中心，未打开详情页；请手动核对任务状态。");
            return;
        }
        if (++adSheetFrames >= 2 && adFlow.confirmInAppDetail()) {
            adFlow.observeDetailInApp(host.now());
            stage = 3;
            adRoundProgressed = true;
            log("已在起点内打开广告详情页，停留 15 秒后将自动返回。");
        }
    }

    /**
     * stage 2 在起点内的激励视频浮层上超时不跳转（真机 19:33 geTui 贴片广告：
     * 点击「立即领取」后前台一直停在 RewardvideoPortraitADActivity）：重新点一次按钮。
     * 原先这里只看披露行存在就无限等待，adTransitionDeadline 被遮蔽到全局 5 分钟超时。
     */
    private void retryAdSheet(List<TextBlock> boxes, int imageWidth, int imageHeight) {
        if (adSheetRetries >= MAX_AD_SHEET_RETRIES) {
            stop("广告页点击 " + (1 + MAX_AD_SHEET_RETRIES) + " 次仍未跳转，请手动检查该广告。");
            return;
        }
        TextBlock retry = AdPromptMatcher.findDetails(boxes, imageWidth, imageHeight);
        if (retry == null) {
            stop("广告页停留超过 " + AD_SHEET_STUCK_MS / 1000
                    + " 秒且未找到可点击入口，请手动检查该广告。");
            return;
        }
        if (!allow(ActionGuard.Surface.AD_PROMPT, retry.text)) {
            stop("广告入口「" + retry.text + "」被安全策略拒绝，已停止自动操作。");
            return;
        }
        adSheetRetries++;
        adTransitionDeadline = host.now() + AD_SHEET_STUCK_MS;
        log("广告页停留超过 " + AD_SHEET_STUCK_MS / 1000 + " 秒未跳转，正在重新点击「" + retry.text
                + "」（第 " + adSheetRetries + " 次重试）。");
        tap(retry.left, retry.top, retry.right, retry.bottom,
                "已重新点击广告入口，继续等待。", "广告入口重试点击被中断。");
    }

    private void inspectAdPrompt(UiTree tree, List<TextBlock> boxes, int imageWidth, int imageHeight, long capturedAt) {
        if (dismissKnownDialog(tree, boxes, imageWidth, imageHeight)) {
            // 福利中心奖励弹窗会吞掉任务入口点击；当前仍在福利中心，退回找任务阶段重新定位。
            navigationAttempted = true;
            stage = 0;
            return;
        }
        if (AdCarouselPolicy.isContinuePrompt(boxes)) {
            handleCarouselPrompt(imageWidth, imageHeight);
            return;
        }
        if (AdPromptMatcher.hasReward(boxes)) {
            // 点击任务后广告直接在起点内结束并显示奖励（不再跳转详情页）：
            // 结束页是独立 Activity、会吞返回键，交给 stage 4 的残留关闭逻辑点顶部角标后继续做下一个任务。
            // 真机 11-30 三轮都在这里直接 stop，导致整轮作废。
            beginReturnConfirmation(host.now(), 0);
            log("广告在起点内直接显示奖励，等待关闭结束页。");
            return;
        }
        int width = imageWidth, height = imageHeight;
        TextBlock anchor = AdPromptMatcher.findStabilityAnchor(boxes, width, height);
        TextBlock target = AdPromptMatcher.findDetails(boxes, width, height);
        Diag.i(TAG, "target=" + (target != null) + " anchor=" + (anchor != null)
                + " boxes=" + boxes.size() + " age=" + (host.now() - capturedAt)
                + " prior=" + (priorAdTarget != null)
                + " stable=" + VisualTargetGuard.stableDetails(priorAdTarget, target, priorAdAnchor, anchor, width, height));
        if (target == null || anchor == null) {
            priorAdTarget = null;
            priorAdAnchor = null;
            Diag.i(TAG, AdPromptMatcher.describe(boxes, width, height));
            if (WelfareTaskLocator.find(boxes, width) != null
                    && host.now() - adEntryAt > 12000) {
                // 入口点击未生效（弹窗吞点击/按钮无响应）：回到找任务阶段重新定位，最多重试 2 次。
                if (++adEntryRetries >= 3) {
                    stop("点击任务入口后未进入广告页，已停止自动操作。");
                } else {
                    navigationAttempted = true;
                    stage = 0;
                }
            }
            return;
        }
        if (priorWidth != width || priorHeight != height
                || !VisualTargetGuard.stableDetails(priorAdTarget, target, priorAdAnchor, anchor, width, height)
                || host.now() - capturedAt > 5000) {
            Diag.i(TAG, "stable-wait prior=" + boxSummary(priorAdTarget) + " target=" + boxSummary(target)
                    + " anchor=" + boxSummary(anchor));
            priorAdTarget = target;
            priorAdAnchor = anchor;
            priorWidth = width;
            priorHeight = height;
            return;
        }
        if (!allow(ActionGuard.Surface.AD_PROMPT, target.text)) {
            stop("广告入口「" + target.text + "」被安全策略拒绝，已停止自动操作。");
            return;
        }
        adFlow.detailsRequested();
        Diag.i(TAG, "dispatch details");
        stage = 2;
        adSheetFrames = 0;
        adSheetRetries = 0;
        adTransitionDeadline = host.now() + AD_SHEET_STUCK_MS;
        tap(target.left, target.top, target.right, target.bottom,
                "已点击浏览入口，等待进入广告详情页。", "广告详情点击被中断。");
    }

    /** 轮播页“滑动继续完成”：连续两帧确认后左滑到下一支广告，并按新广告页重新识别浏览入口。 */
    private void handleCarouselPrompt(int imageWidth, int imageHeight) {
        long now = host.now();
        if (now - carouselSwipeAt < 6000) { carouselFrames = 0; return; } // 刚滑过，等下一支广告加载
        if (++carouselFrames < 2) return;
        carouselFrames = 0;
        if (carouselSwipes >= 3) {
            stop("广告轮播已连续左滑 3 次仍未切换到下一任务，请手动检查。");
            return;
        }
        carouselSwipes++;
        carouselSwipeAt = now;
        priorAdTarget = null;
        priorAdAnchor = null;
        adSheetFrames = 0;
        if (adFlow != null) adFlow.reset();
        stage = 1;
        adEntryAt = now;
        deadline = now + TASK_BUDGET_MS;
        lastProgressAt = now;
        swipeLeft(imageWidth, imageHeight);
    }

    /**
     * 轮播完成后的奖励弹窗：唯一“知道了”按钮，连续两帧确认后点击关闭。
     *
     * 三级取舍：无障碍节点精确文本 → OCR 文案过闸门 → 居中单行按钮带的几何兜底。
     * 真机实测 OCR 会把同一行的「10点 / 知道了 / 888点」并成「10(0知道了8)8点」，
     * 文案过不了白名单、起点的弹窗又不暴露可点节点（节点查不到），此前会每帧
     * 「找到→拒绝→不点击」空转到 300 秒超时；三者都不成立时立刻停止，不再空转。
     */
    private boolean dismissKnownDialog(UiTree tree, List<TextBlock> boxes, int imageWidth, int imageHeight) {
        dialogTappedThisFrame = false;
        TextBlock target = AdCarouselPolicy.findDismissButton(boxes);
        AccessibilityNodeInfo node = null;
        if (target != null && tree != null) {
            node = tree.findClickableText(DISMISS_LABEL);
            if (node == null) node = tree.findClickableContaining(DISMISS_LABEL);
        }
        boolean ocrAllowed = target != null
                && ActionGuard.evaluate(ActionGuard.Surface.DIALOG, target.text).allowed;
        boolean centeredRow = AdCarouselPolicy.isCenteredButtonRow(target, imageWidth, imageHeight);
        // 整行粘连（「10点章节卡惊喜礼(知道了)券」）时文案与左右边界都不可信，但按钮行仍居中：
        // 只要框里含「知道了」就允许按屏幕中线兜底点击，避免整轮卡在弹窗上（真机 2026-11-23）。
        boolean embeddedLabel = target != null && target.text != null
                && target.text.replace(" ", "").contains(DISMISS_LABEL);
        if (target != null) {
            Rect nodeRect = new Rect();
            if (node != null) node.getBoundsInScreen(nodeRect);
            Diag.i(TAG, "dialog ocr=" + boxSummary(target)
                    + " node=" + (node == null ? "null" : nodeRect.left + "," + nodeRect.top
                    + "-" + nodeRect.right + "," + nodeRect.bottom)
                    + " allowed=" + ocrAllowed + " centered=" + centeredRow
                    + " embedded=" + embeddedLabel);
        }
        DialogDismissPolicy.Action action = DialogDismissPolicy.decide(
                target != null, node != null, ocrAllowed, centeredRow, embeddedLabel);
        if (action == DialogDismissPolicy.Action.IGNORE) {
            // OCR 单帧抖动（粘连框时有时无，真机 2026-11-12 09:00 弹窗连续 3 帧才关掉）：
            // 容忍 1 帧缺口，避免双帧确认反复从头再等；连续 2 帧没有弹窗才算真的没有。
            if (dialogFrames > 0 && dialogMissFrames < 1) {
                dialogMissFrames++;
                return true; // 仍按"弹窗在场"处理，不让后续逻辑去点弹窗底下的内容
            }
            dialogMissFrames = 0;
            dialogFrames = 0;
            dialogStopFrames = 0;
            return false;
        }
        dialogMissFrames = 0;
        // 注意：这里不能清零 dialogStopFrames——它记录「连续几帧都判 STOP」，
        // 原先放在判定前清零，使得 ++dialogStopFrames 恒等于 1，STOP 分支永远走不到，
        // 弹窗关不掉时会一直空转（真机 2026-11-23 13:31-13:34 空转 160 秒）。
        long now = host.now();
        if (dialogTapAt > 0 && now - dialogTapAt < 5000) return true; // 刚点过，等弹窗消失
        // 首帧即点的可信路径：无障碍节点精确命中（坐标来自节点树）；OCR 文案被粘连
        // 但框通过 isCenteredButtonRow 三重几何校验（水平居中+按钮宽度+单行行高）；以及
        // 干净的单框「知道了」。真机 12-27 09:56 携程奖励弹窗只在首帧读出一次「知道了」，
        // 下一帧起只剩「恭喜获得+1点币」，双帧确认永远凑不齐、弹窗一直盖着。
        boolean cleanDismissLabel = target != null && target.text != null
                && target.text.replace(" ", "").equals(DISMISS_LABEL);
        boolean firstFrameSafe = node != null || cleanDismissLabel
                || action == DialogDismissPolicy.Action.CLICK_CENTERED
                || action == DialogDismissPolicy.Action.CLICK_EMBEDDED_CENTER;
        if (!firstFrameSafe && ++dialogFrames < 2) return true;
        dialogFrames = 0;
        if (action == DialogDismissPolicy.Action.STOP) {
            // OCR 粘连是随机的（真机 2026-11-14 09:03 携程奖励弹窗「+10点币再玩10分钟可(知道了」
            // 粘连框过不了居中按钮带校验，直接停止把整轮丢给用户手动收尾）：多等几帧让 OCR 有
            // 机会读出干净文案或框位摆正，连续 3 帧仍无法确认才停止——兼顾"不空转"与"给随机性
            // 翻盘机会"。
            if (++dialogStopFrames < 3) return true;
            // 找到弹窗但按钮无法确认：停止比继续空转更符合“不确定即停止”的边界。
            stop("奖励弹窗按钮「" + target.text + "」无法确认，请手动关闭后重试。");
            return true;
        }
        dialogStopFrames = 0;
        if (action == DialogDismissPolicy.Action.CLICK_NODE) {
            if (!allow(ActionGuard.Surface.DIALOG, DISMISS_LABEL)) {
                stop("奖励弹窗关闭按钮被安全策略拒绝，已停止。");
                return true;
            }
            dialogTapAt = now;
            dialogTappedThisFrame = true;
            Rect rect = new Rect();
            node.getBoundsInScreen(rect);
            if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                popupCloses++;
                log("已关闭奖励弹窗。");
            } else if (!rect.isEmpty()) {
                tap(rect.left, rect.top, rect.right, rect.bottom,
                        "已关闭奖励弹窗。", "关闭奖励弹窗被中断。");
            } else {
                stop("无法关闭奖励弹窗，请手动关闭后重试。");
            }
            return true;
        }
        if (action == DialogDismissPolicy.Action.CLICK_CENTERED) {
            // 文案被相邻内容粘住，但框落在居中单行按钮带内：按框中心点击。
            if (!allow(ActionGuard.Surface.DIALOG, DISMISS_LABEL)) {
                stop("奖励弹窗关闭按钮被安全策略拒绝，已停止。");
                return true;
            }
            dialogTapAt = now;
            dialogTappedThisFrame = true;
            int centerX = (target.left + target.right) / 2;
            int centerY = (target.top + target.bottom) / 2;
            popupCloses++;
            tap(centerX, centerY, centerX, centerY,
                    "已关闭奖励弹窗。", "关闭奖励弹窗被中断。");
            return true;
        }
        if (action == DialogDismissPolicy.Action.CLICK_EMBEDDED_CENTER) {
            // 整行被粘成一个框（宽 55%、中心偏左）：左右边界不可信，只取垂直中线，
            // 水平按屏幕中线点——真机干净帧的「知道了」正好在 533-661（中心 597≈600）。
            if (!allow(ActionGuard.Surface.DIALOG, DISMISS_LABEL)) {
                stop("奖励弹窗关闭按钮被安全策略拒绝，已停止。");
                return true;
            }
            dialogTapAt = now;
            dialogTappedThisFrame = true;
            popupCloses++;
            int centerX = imageWidth / 2;
            int centerY = (target.top + target.bottom) / 2;
            log("弹窗文案被粘连（" + target.text + "），按屏幕中线关闭。");
            tap(centerX, centerY, centerX, centerY,
                    "已关闭奖励弹窗。", "关闭奖励弹窗被中断。");
            return true;
        }
        if (!allow(ActionGuard.Surface.DIALOG, target.text)) {
            stop("奖励弹窗关闭按钮「" + target.text + "」被安全策略拒绝，已停止。");
            return true;
        }
        dialogTapAt = now;
        dialogTappedThisFrame = true;
        popupCloses++;
        tap(target.left, target.top, target.right, target.bottom,
                "已关闭奖励弹窗。", "关闭奖励弹窗被中断。");
        return true;
    }

    /**
     * stage 4 返回起点后屏幕仍停在广告页（真机 2026-11-13 08:36 BioGaia：前台已是起点、
     * 但广告 SDK 的详情页盖在上面，此前干等 30 秒后误报「未能确认返回后的奖励」整轮作废）。
     *
     * 2026-11-23 真机补测暴露了旧实现的致命点：判「返回是否成功」用的是
     * {@code host.env().back()}，而它只表示「返回键已派发」（performGlobalAction 的返回值），
     * 恒为 true。起点激励视频结束页（「恭喜获得奖励」+ 右上角 X）是独立 Activity，完全吞返回键，
     * 于是每支广告都停在「已按返回键退出」的假成功里空耗 33 秒，点 X 的兜底永远不可达。
     *
     * 现在按「页面是否变化」而不是「按键是否派发」判断：结束页直接点顶部角标 X；
     * 其他详情页先按一次返回，下一帧仍滞留就转去点 X；动作满额则清栈重启起点。
     */
    private boolean handleAdDetailResidue(UiTree tree, List<TextBlock> boxes,
                                          int imageWidth, int imageHeight) {
        if (!isAdDetailScreen(boxes)) {
            detailResidueFrames = 0;
            nodeStallFrames = 0;
            return false;
        }
        if (tree != null && !tree.findExact("点击退出关闭视频").isEmpty()) {
            // 常规视频广告：节点存在就交给 inspectReward 点它。
            // 但图文详情页上该节点可能「存在却点不动」——真机 11-18 08:55 腾讯视频、
            // 11-19 06:55/07:10 Apple 广告都是点完页面纹丝不动，随后干等 45s 超时。
            // 连续 4 帧（约 8s）仍停在详情页就认定节点无效，改走关闭兜底。
            if (++nodeStallFrames < NODE_STALL_FRAMES) {
                detailResidueFrames = 0;
                return false;
            }
            nodeStallFrames = 0;
            log("广告详情页滞留且关闭节点点击无效，改用角标/返回键退出。");
        } else {
            nodeStallFrames = 0;
            if (++detailResidueFrames < 2) return true; // 双帧确认，避免把过渡帧当成残留页
            detailResidueFrames = 0;
        }
        if (detailResidueActions >= MAX_DETAIL_RESIDUE_ACTIONS) {
            // 角标与返回键都关不掉：回桌面清栈重启起点，别把整轮丢给超时（真机贴片广告会吞返回键）。
            if (freshRestarts >= MAX_FRESH_RESTARTS) {
                stop("广告页无法关闭（角标、返回键与重启均无效），请手动处理。");
                return true;
            }
            freshRestarts++;
            detailResidueActions = 0;
            if (host.env().homeThenLaunch(QIDIAN, true)) {
                navigationAttempted = false;
                emptyScans = 0;
                scrollAttempts = 0;
                lastProgressAt = host.now();
                // 真机 11-28 08:04：清栈重启后落在书架页，stage 4 只会干等福利中心出现，
                // 直到超时报「未能确认返回后的奖励」。奖励结束页已证明奖励已发放，
                // 直接回导航阶段重新进福利中心接着做剩余任务。
                stage = 0;
                log("广告页无法关闭，已清栈重启起点（第 " + freshRestarts + " 次），重新导航福利中心。");
            } else {
                stop("无法重新打开起点，请手动切换后重试。");
            }
            return true;
        }
        detailResidueActions++;
        adTransitionDeadline = host.now() + 20000; // 退出详情页后还要走奖励确认，顺延本阶段时限
        lastProgressAt = host.now();
        TextBlock close = findTopCornerClose(boxes, imageWidth, imageHeight);
        boolean canTapClose = close != null && allow(ActionGuard.Surface.DIALOG, "点击退出关闭视频");
        // 结束页（顶部奖励角标）在起点里吞返回键，直接点角标；其他详情页先按一次返回再轮到角标
        // （详情页常在 WebView 里，OCR 读到的 X 可能是广告创意里的假按钮，返回键更稳）。
        boolean endCard = isRewardEndCard(boxes, imageHeight);
        if (canTapClose && (endCard || detailResidueActions > 1)) {
            tap(close.left, close.top, close.right, close.bottom,
                    "已点击广告页顶部角标关闭，等待回到福利中心。",
                    "关闭广告页被中断。");
            return true;
        }
        if (host.env().back()) {
            log("返回后仍停留在广告详情页，已按返回键退出，等待奖励提示。");
            return true;
        }
        if (canTapClose) {
            tap(close.left, close.top, close.right, close.bottom,
                    "返回后仍停留在广告详情页，已点击顶部角标关闭，等待奖励提示。",
                    "关闭广告详情页被中断。");
            return true;
        }
        stop("返回后停留在广告详情页且无法执行返回，请手动处理。");
        return true;
    }

    /** 激励视频结束页：顶部「恭喜…奖励」角标（容忍形近字误读），或轮播完成面板。这种页面在起点内是独立 Activity、吞返回键。 */
    private static boolean isRewardEndCard(List<TextBlock> boxes, int imageHeight) {
        if (boxes == null) return false;
        if (AdCarouselPolicy.isCompletion(boxes)) return true;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            if (!AdPromptMatcher.isRewardText(box.text)) continue;
            if (imageHeight > 0 && box.top >= imageHeight / 3) continue;
            return true;
        }
        return false;
    }

    private static TextBlock findTopCornerClose(List<TextBlock> boxes, int imageWidth, int imageHeight) {
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            String text = box.text.replace(" ", "");
            boolean mark = "X".equals(text) || "x".equals(text) || "×".equals(text);
            // 真机把左上角返回箭头和关闭键并读成「くX」（11-30 车险广告实测），
            // 允许 1~2 个前导字符，仍限定顶部角标几何，避免误点素材里的装饰性 X。
            // 12-27 轮播完成页的关闭键被读成「メ」（两秒后同位置读成「X」），一并当作角标。
            if (!mark && text.length() <= 3
                    && (text.endsWith("X") || text.endsWith("×") || text.endsWith("メ"))) mark = true;
            if (!mark) continue;
            if (!isTopCornerClose(box.left, box.right, box.bottom, imageWidth, imageHeight)) {
                continue; // 只认顶部角标（左上或右上）
            }
            return box;
        }
        return null;
    }

    /**
     * 顶部角标关闭按钮：X 可能在右上角也可能在左上角（真机 2026-11-17 京东/欧态广告样式
     * 的 X 在左上角，此前只认右上角导致「点击退出关闭视频」节点存在却永远过不了几何校验，
     * stage 4 干等 30s 超时）。判定：落在屏幕顶部 1/4 行内，且靠左或靠右边缘。
     */
    private static boolean isTopCornerClose(int left, int right, int bottom,
                                            int imageWidth, int imageHeight) {
        if (bottom > imageHeight / 4) return false;
        return left <= imageWidth / 4 || right >= imageWidth * 3 / 4;
    }

    /** 广告详情页特征：底部披露文案（OCR 会把「详情」误读成「详倩」，用公共后缀判定）或奖励角标。 */
    private static boolean isAdDetailScreen(List<TextBlock> boxes) {
        boolean detailFooter = false;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            String text = box.text.replace(" ", "");
            if (text.contains("页或第三方应用") || text.contains("广告继续计时")) detailFooter = true;
        }
        // 12-27 真机：轮播完成页「恭喜完成任务获得10点章节卡 / 领取奖励 / X」既无披露行也无
        // 「恭喜…奖励」角标，旧判据认不出，卡到 45 秒超时；按轮播完成面板纳入残留页关闭。
        return detailFooter || AdPromptMatcher.hasReward(boxes) || AdPromptMatcher.hasAdIncentive(boxes)
                || AdCarouselPolicy.isCompletion(boxes);
    }

    /**
     * 试玩任务页的「领取奖励」按钮（真机 2026-11-12 08:31「完成1个完成2个领取奖励@395」）：
     * 此前从不点击，全靠轮播完成时自动发奖兜底；改为双帧确认后主动点掉，奖励到账更直接。
     */
    private boolean handleRewardClaim(List<TextBlock> boxes) {
        // 轮播完成面板上的「领取奖励」是广告素材进度条的一部分，点击无响应；
        // 真机 12-27 连点 3 次白占约 10 秒并挡住关闭节点处理，交给残留页关闭。
        if (AdCarouselPolicy.isCompletion(boxes)) return false;
        TextBlock claim = null;
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            if (!box.text.replace(" ", "").contains("领取奖励")) continue;
            if (claim != null) return false; // 多处出现视为歧义，交给后续流程
            claim = box;
        }
        if (claim == null || rewardClaimTaps >= MAX_REWARD_CLAIMS) {
            rewardClaimFrames = 0;
            return false;
        }
        if (++rewardClaimFrames < 2) return true; // 双帧稳定再点
        rewardClaimFrames = 0;
        if (!allow(ActionGuard.Surface.CLAIM, "领取奖励")) return false;
        rewardClaimTaps++;
        tap(claim.left, claim.top, claim.right, claim.bottom,
                "已点击「领取奖励」，等待奖励弹窗。", "领取奖励点击被中断。");
        return true;
    }

    private void inspectReward(List<TextBlock> boxes, UiTree tree, int imageWidth, int imageHeight, long capturedAt) {
        AccessibilityNodeInfo root = tree.root;
        if (root == null) { rewardFrames = 0; return; }
        boolean carouselDone = AdCarouselPolicy.isCompletion(boxes);
        if (!adFlow.confirmReward() || (!AdPromptMatcher.hasReward(boxes) && !carouselDone)
                || host.now() - capturedAt > 5000) { rewardFrames = 0; return; }
        if (++rewardFrames < 2) return;
        List<AccessibilityNodeInfo> close = tree.findExact("点击退出关闭视频");
        if (close.size() != 1 || !close.get(0).isVisibleToUser()) return;
        Rect rect = new Rect();
        close.get(0).getBoundsInScreen(rect);
        if (rect.isEmpty() || !isTopCornerClose(rect.left, rect.right, rect.bottom,
                imageWidth, imageHeight)) {
            return;
        }
        String reason = carouselDone ? "广告轮播已完成，已关闭广告；" : "广告显示已获得奖励，已尝试关闭；";
        if (!allow(ActionGuard.Surface.DIALOG, "点击退出关闭视频")) return;
        nextTask(reason);
        tap(rect.left, rect.top, rect.right, rect.bottom,
                reason + "继续下一个任务。", "关闭广告被中断，请手动处理。");
    }

    private void tap(int left, int top, int right, int bottom, String success, String failure) {
        AtomicBoolean gestureDone = new AtomicBoolean();
        long dispatchedAt = host.now();
        // dispatchGesture 在后台线程调用（曾在主线程卡死且回调不返回）；回调经流程线程回流。
        host.handler().postDelayed(() -> {
            if (token.isCurrent() && !finished && !gestureDone.get())
                Diag.i(TAG, "gesture callback pending "
                        + (host.now() - dispatchedAt) + "ms; flow continues");
        }, 3000);
        host.gestures().tap(new Bounds(left, top, right, bottom), 80, new Gestures.Callback() {
            @Override public void onCompleted() {
                Diag.i(TAG, "gesture completed");
                gestureDone.set(true);
                if (token.isCurrent() && !finished) log(success);
            }
            @Override public void onCancelled() {
                Diag.i(TAG, "gesture cancelled");
                gestureDone.set(true);
                if (token.isCurrent() && !finished) stop(failure);
            }
            @Override public void onRejected() {
                Diag.i(TAG, "gesture rejected");
                if (token.isCurrent() && !finished) stop(failure);
            }
        });
    }

    private boolean openReadingCenterIfNeeded(UiTree tree) {
        if (navigationAttempted) return false;
        List<AccessibilityNodeInfo> entries = tree.findExact("福利中心");
        if (entries.size() != 1) return false;
        AccessibilityNodeInfo label = entries.get(0);
        AccessibilityNodeInfo item = label.getParent();
        Rect bounds = new Rect();
        if (item != null) item.getBoundsInScreen(bounds);
        boolean eligible = item != null && label.isVisibleToUser() && item.isVisibleToUser()
                && item.isEnabled() && item.isClickable() && !bounds.isEmpty()
                && "com.qidian.QDReader:id/layoutItem".equals(item.getViewIdResourceName());
        if (!ReadingNavigationPolicy.mayOpen(tree.packageName,
                tree.hasText("我的账户"), tree.hasText("活动中心"), entries.size(), eligible)) return false;
        if (!allow(ActionGuard.Surface.NAVIGATION, "福利中心")) return false;
        navigationAttempted = true;
        if (!item.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            stop("无法打开起点福利中心，请手动进入后重试。");
        } else {
            log("已尝试进入起点福利中心，等待任务页面。");
        }
        return true;
    }

    private String timeoutMessage() {
        switch (stage) {
            case 1: return "已进入广告页，但未确认可点击的浏览入口，已超时停止。";
            case 2: return "广告点击后未确认详情页打开，已超时停止。";
            case 3: return "广告停留期间未能确认返回时机，已超时停止。";
            case 4: return "返回起点后未确认奖励提示，已超时停止。";
            case 5: return "阅读解锁未完成，已超时停止。";
            case STAGE_SIGNIN: return "未在签到页找到「立即签到」，已超时停止。";
            default: return "未找到可执行的广告任务入口，已超时停止。";
        }
    }

    private void finish(String result) {
        if (finished) return;
        finished = true;
        // 「奖励未能确认」不再堵死串联链：收尾前已尽量退出广告页，后续森林会自行回桌面再唤起
        // 支付宝；否则一支关不掉的广告会让整条链停在森林之前（真机 11-19 06:56 实测）。
        chainBlocked = result != null && (result.contains("请手动") || result.contains("请检查"))
                && !result.contains("未能确认返回后的奖励");
        // stage 4 收尾往往意味着广告页还盖在前台（真机 2026-11-17 06:42 第三支广告超时，
        // 广告残页被丢给用户）。停止前 best-effort 关一次：能找到关闭节点就点，否则按返回。
        if (stage == 4 && !signinTask) bestEffortCloseAd();
        if (adFlow != null) adFlow.cancel();
        Diag.i(TAG, "finish stage=" + stage + " task=" + currentTaskTitle
                + " entries=" + entryBudget.entries(currentTaskTitle)
                + " stalled=" + entryBudget.stalled(currentTaskTitle)
                + " run=" + (host.now() - startedAtMs) / 1000 + "s"
                + " ads=" + adEntries + " popups=" + popupCloses
                + " fg=" + foregroundName() + " result=" + result);
        log(result);
        host.stopForeground();
    }

    /**
     * 停止前兜底关闭广告残页：只在起点前台时执行（第三方页面按返回可能误伤用户操作）。
     * 手势是异步的，失败不影响收尾流程——这只是尽力而为，不做重试。
     */
    private void bestEffortCloseAd() {
        try {
            if (!QIDIAN.equals(host.env().foreground())) return;
            UiTree tree = host.trees().capture();
            if (tree.root != null) {
                List<AccessibilityNodeInfo> close = tree.findExact("点击退出关闭视频");
                if (!close.isEmpty() && close.get(0).isVisibleToUser()) {
                    Rect rect = new Rect();
                    close.get(0).getBoundsInScreen(rect);
                    if (!rect.isEmpty()) {
                        host.gestures().tap(new Bounds(rect.left, rect.top, rect.right, rect.bottom),
                                80, new Gestures.Callback() {
                                    @Override public void onCompleted() { }
                                    @Override public void onCancelled() { }
                                    @Override public void onRejected() { }
                                });
                        log("停止前已尝试点击广告关闭按钮。");
                        return;
                    }
                }
            }
            if (host.env().back()) log("停止前已按返回键尝试关闭广告页。");
        } catch (RuntimeException ignored) {
            // 兜底动作失败不影响收尾，日志里已有失败原因。
        }
    }

    private void stop(String reason) {
        finish(reason);
    }

    private boolean allow(ActionGuard.Surface surface, String label) {
        return gate != null && gate.allow(surface, label);
    }

    private void log(String message) {
        host.log().save(message);
    }

    /** 携程行定位失败时的原始坐标诊断（输出标题整条带内的所有 OCR 框）。 */
    private static void logSigninGeometry(List<TextBlock> boxes) {
        TextBlock anchor = null;
        for (TextBlock box : boxes) {
            if (box != null && box.text != null && box.text.contains("携程") && box.text.contains("签到")) { anchor = box; break; }
        }
        if (anchor == null) return;
        StringBuilder sb = new StringBuilder("signin-geom");
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            if (Math.abs(box.top - anchor.top) > 120) continue;
            sb.append(' ').append(box.text).append('@').append(box.left).append(',').append(box.top)
                    .append('-').append(box.right).append(',').append(box.bottom);
        }
        Diag.i(TAG, sb.toString());
    }

    private static boolean hasOcrText(List<TextBlock> boxes, String expected) {
        for (TextBlock box : boxes) {
            if (box != null && expected.equals(box.text)) return true;
        }
        return false;
    }

    private static String boxSummary(TextBlock box) {
        return box == null ? "null" : box.text + "@" + box.left + "," + box.top + "-" + box.right + "," + box.bottom;
    }

    private static String allText(List<TextBlock> boxes) {
        StringBuilder sb = new StringBuilder();
        for (TextBlock box : boxes) {
            if (box == null || box.text == null) continue;
            if (sb.length() > 0) sb.append('|');
            sb.append(box.text).append('@').append(box.top);
        }
        return sb.toString();
    }
}
