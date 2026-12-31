package com.mario.assistant.application.forest;

import android.view.accessibility.AccessibilityNodeInfo;
import com.mario.assistant.application.ActionGate;
import com.mario.assistant.application.RunHost;
import com.mario.assistant.application.RunToken;
import com.mario.assistant.application.TaskRunner;
import com.mario.assistant.domain.forest.AlipayEntryPolicy;
import com.mario.assistant.domain.forest.FarmPolicy;
import com.mario.assistant.domain.model.Bounds;
import com.mario.assistant.domain.model.TextBlock;
import com.mario.assistant.domain.model.UiNode;
import com.mario.assistant.domain.safety.ActionGuard;
import com.mario.assistant.infrastructure.a11y.Gestures;
import com.mario.assistant.infrastructure.a11y.UiTree;
import com.mario.assistant.infrastructure.system.DeviceEnvironment;
import com.mario.assistant.infrastructure.ui.Diag;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 森林农场（芭芭农场）任务：树上里程碑施肥 →「立即领肥」→ 礼包领取闭环 + 「做任务集肥料」面板。
 *
 * 面板安全白名单：只直接点「领取」类奖励与标题白名单「逛好物 / 看精选商品」的 15s 浏览行；
 * 充值、下单、通关、招募、游戏与跳外部 App 一律跳过（ActionGuard.FARM_TASK 再兜底一次）。
 */
public final class FarmTaskRunner implements TaskRunner {
    private static final String TAG = "MarioAdDiag";
    private static final String ALIPAY = DeviceEnvironment.ALIPAY;
    private static final long TASK_BUDGET_MS = 10 * 60_000L;
    private static final long STALL_LIMIT_MS = 180_000L;
    private static final long BROWSE_DURATION_MS = 40_000L;
    private static final int MAX_FERTILIZE = 12;
    private static final int MAX_MILESTONE_CLAIMS = 4;
    private static final int MAX_BROWSE_ROUNDS = 5;

    private static final int STAGE_ENTER = 0;
    private static final int STAGE_MAIN = 1;
    private static final int STAGE_BROWSE = 2;

    private RunHost host;
    private RunToken token;
    private ActionGate gate;
    private boolean finished;

    private int stage = STAGE_ENTER;
    private long deadline;
    private long startedAtMs;
    private long lastProgressAt;
    private long nextActionAt;
    private long stageEnteredAt;
    private boolean actionInFlight;

    private List<TextBlock> boxes;
    private long boxesAt;
    private boolean ocrInFlight;
    private long lastOcrRequestAt;

    private int navTaps;
    private int navBacks;
    private long lastNavBackAt;
    private int reentries;
    private long returnBackAt;
    private int returnBacks;

    // 施肥与里程碑
    private int fertAttemptsTotal;
    private int fertConfirmedCount;
    private int pendingFertBefore = -1; // >=0 表示有一笔待核对施肥前的肥料余额
    private long lastFertTapAt;
    private int fertFailStreak;
    private boolean treePhaseDone;
    private int milestoneClaims;

    // 礼包弹窗
    private int giftClaimTaps;
    private long giftEnteredAt;
    private boolean giftClosedAfterClaim;
    private int giftCloseTaps;

    // 任务面板
    private final Map<String, Integer> rowTries = new HashMap<>();
    private boolean panelScrolled;
    private long lastPanelSwipeAt;
    private int panelOpens;
    private boolean panelDone;
    private long lastClaimTapAt;

    // 浏览落地页核对
    private String browseKey = "";
    private String browseBeforeSignature = "";
    private long landingEnteredAt;
    private boolean browseLeftFarm;
    private boolean landingRefreshed;
    private long landingRefreshedAt;
    private long lastBrowseSwipeAt;
    private int browseSwipeCompleted;
    private int browseSwipeCancelled;
    private int browseSwipeRejected;
    private final Gestures.Callback browseSwipeCallback = new Gestures.Callback() {
        @Override public void onCompleted() { browseSwipeCompleted++; }
        @Override public void onCancelled() { browseSwipeCancelled++; }
        @Override public void onRejected() { browseSwipeRejected++; }
    };
    private int landingBacks;
    private long lastLandingBackAt;

    // 统计
    private int claimRowsDone;
    private int browseReturnedCount;
    private int browseProgressedCount;
    private final StringBuilder unconfirmed = new StringBuilder();
    private final StringBuilder notes = new StringBuilder();

    @Override public String id() { return "forest-farm"; }

    @Override public long tickIntervalMs() { return 2000; }

    @Override public long initialDelayMs() { return 800; }

    @Override public boolean isFinished() { return finished; }

    @Override public void onStart(RunHost host, RunToken token) {
        this.host = host;
        this.token = token;
        this.gate = new ActionGate(host.log(), token);
        startedAtMs = host.now();
        deadline = startedAtMs + TASK_BUDGET_MS;
        lastProgressAt = startedAtMs;
        stageEnteredAt = startedAtMs;
        nextActionAt = startedAtMs + 800;
        host.env().resetForeground();
        Diag.i(TAG, "run start id=forest-farm");
        host.log().save("开始森林农场（芭芭农场）任务：施肥领里程碑与任务列表。");
    }

    @Override public void onStop() { finished = true; }

    @Override public void onTick(long now) {
        if (finished || !token.isCurrent()) return;
        if (now >= deadline) {
            finish("森林农场超时（已达 10 分钟预算）。结果：" + summaryBody() + partialNote());
            return;
        }
        if (now - lastProgressAt >= STALL_LIMIT_MS) {
            finish("森林农场连续 3 分钟无进展已停止（stage=" + stage + "）。结果："
                    + summaryBody() + partialNote());
            return;
        }

        UiTree tree = host.trees().capture();
        String pkg = host.trees().activePackage();
        if (pkg.isEmpty()) pkg = tree.packageName;
        requestOcrIfIdle(now);

        if (stage != STAGE_ENTER) {
            if (ALIPAY.equals(pkg) && AlipayEntryPolicy.isAlipayHome(tree.nodes)
                    && !FarmPolicy.isInFarmPackage(tree.nodes)) {
                // 意外退出芭芭农场回到支付宝首页：还能重进则重进一次补完剩余阶段。
                if (treePhaseDone && panelDone) {
                    finish("森林农场结束（已回支付宝首页）：" + summaryBody() + partialNote());
                    return;
                }
                if (reentries >= 2) {
                    finish("多次意外退出芭芭农场，已停止。结果：" + summaryBody() + partialNote());
                    return;
                }
                reentries++;
                switchStage(STAGE_ENTER, now);
            } else if (!ALIPAY.equals(pkg)) {
                if (actionInFlight || now < nextActionAt) return;
                Diag.i(TAG, "farm off-alipay pkg=" + pkg + " -> relaunch");
                host.env().homeThenLaunch(ALIPAY, false);
                switchStage(STAGE_ENTER, now);
                nextActionAt = now + 5000;
                return;
            }
        }

        switch (stage) {
            case STAGE_ENTER:
                tickEnter(tree, pkg, now);
                break;
            case STAGE_MAIN:
                tickMain(tree, now);
                break;
            case STAGE_BROWSE:
                tickBrowse(tree, now);
                break;
            default:
                break;
        }
    }

    // ---------------- 入口 ----------------

    private void tickEnter(UiTree tree, String pkg, long now) {
        if (FarmPolicy.isInFarmPackage(tree.nodes)) {
            switchStage(STAGE_MAIN, now);
            return;
        }
        if (!ALIPAY.equals(pkg)) {
            if (actionInFlight || now < nextActionAt) return;
            host.env().homeThenLaunch(ALIPAY, false);
            nextActionAt = now + 4000;
            lastProgressAt = now;
            return;
        }
        if (actionInFlight || now < nextActionAt) return;

        if (AlipayEntryPolicy.isAlipayHome(tree.nodes)) {
            UiNode icon = AlipayEntryPolicy.findHomeIcon(tree.nodes, "芭芭农场", tree.height);
            if (icon == null) {
                navTaps++;
                if (navTaps >= 8) finish("支付宝首页未找到「芭芭农场」宫格入口，已停止。");
                nextActionAt = now + 3000;
                return;
            }
            if (!allow(ActionGuard.Surface.NAVIGATION, "芭芭农场")) return;
            navTaps++;
            lastProgressAt = now;
            Diag.i(TAG, "farm entry click 芭芭农场 bounds=" + icon.left + "," + icon.top);
            clickNodeOrTap(tree, icon, (icon.left + icon.right) / 2, icon.centerY());
            nextActionAt = now + 5000;
            return;
        }

        if (navBacks < 4) {
            navBacks++;
            Diag.i(TAG, "farm nav back #" + navBacks);
            host.env().back();
            lastNavBackAt = now;
            nextActionAt = now + 2800;
        } else if (now - lastNavBackAt > 8000 && navBacks < 7) {
            navBacks++;
            host.env().homeThenLaunch(ALIPAY, false);
            lastNavBackAt = now;
            nextActionAt = now + 5000;
        } else if (navBacks >= 7 && now - lastNavBackAt > 12000) {
            finish("无法回到支付宝首页进入芭芭农场，已停止。");
        }
    }

    // ---------------- 庄园主体（农场主页与面板） ----------------

    private void tickMain(UiTree tree, long now) {
        // 0. 丰收礼包弹窗覆盖时优先处理（无论面板开关）
        if (handleGiftPopup(tree, now)) return;

        // 1. 任务面板优先
        if (FarmPolicy.isTaskPanel(tree.nodes)) {
            handlePanel(tree, now);
            return;
        }

        if (!FarmPolicy.isFarmMain(tree.nodes)) {
            // 农场内其它子页（如详情页/过渡页）：有界按 BACK 回主页
            if (actionInFlight || now < nextActionAt) return;
            if (returnBacks < 5) {
                returnBacks++;
                Diag.i(TAG, "farm stray subpage back #" + returnBacks);
                host.env().back();
                nextActionAt = now + 3000;
                return;
            }
            finish("芭芭农场内未能回到主页（可能停在子页面），已停止。结果：" + summaryBody() + partialNote());
        }
        returnBacks = 0;
        // 主页操作依赖 OCR 判礼包/施肥按钮：只用 6 秒内的帧，避免按旧帧点进刚弹出的礼包浮层。
        if (boxes == null || now - boxesAt > 6000) {
            nextActionAt = Math.max(nextActionAt, now + 1200);
            return;
        }

        // 2. 主页树上施肥 ↔ 立即领肥闭环
        if (!treePhaseDone) {
            tickTreeCycle(tree, now);
            return;
        }

        // 3. 树阶段完成后开一次「任务列表」面板；面板做完关闭即收尾
        if (!panelDone) {
            if (actionInFlight || now < nextActionAt) return;
            UiNode open = FarmPolicy.findOpenPanelButton(tree.nodes);
            if (open != null && panelOpens < 4) {
                panelOpens++;
                panelScrolled = false;
                lastProgressAt = now;
                Diag.i(TAG, "farm open task list #" + panelOpens);
                clickNodeOrTap(tree, open, (open.left + open.right) / 2, (open.top + open.bottom) / 2);
                nextActionAt = now + 4000;
                return;
            }
            panelDone = true;
            if (panelOpens >= 4) appendUnconfirmed("芭芭农场任务列表未能打开");
            return;
        }

        finish("森林农场本轮结束：" + summaryBody() + partialNote());
    }

    /** @return true 表示礼包弹窗已处理或需等待，调用方本 tick 不再做其它事。 */
    private boolean handleGiftPopup(UiTree tree, long now) {
        boolean pending = boxes != null && FarmPolicy.isGiftPackPending(boxes);
        boolean claimed = boxes != null && FarmPolicy.isGiftPackClaimed(boxes);
        boolean hasClaimBtn = boxes != null && FarmPolicy.findGiftClaimButton(boxes) != null;
        if (!pending && !claimed && !hasClaimBtn) {
            // 若上轮已领取证据消散，重置标志供下一次礼包使用
            if (giftClosedAfterClaim) giftClosedAfterClaim = false;
            return false;
        }

        if (claimed) {
            giftClosedAfterClaim = true;
            if (actionInFlight || now < nextActionAt) return true;
            if (giftCloseTaps < 3) {
                giftCloseTaps++;
                lastProgressAt = now;
                int[] pt = FarmPolicy.giftClosePoint(tree.width, tree.height);
                Diag.i(TAG, "farm gift claimed -> close X at " + pt[0] + "," + pt[1]);
                if (allow(ActionGuard.Surface.DIALOG, "关闭")) tapGesture(pt[0], pt[1]);
                nextActionAt = now + 3200;
            } else {
                // 点 X 无效时按一次返回兜底（仅礼包已领完状态）
                giftCloseTaps = 0;
                giftClosedAfterClaim = false;
                boxes = null;
                appendNote("礼包弹窗多次点 X 未关，已忽略");
                host.env().back();
                nextActionAt = now + 3500;
            }
            return true;
        }

        // 待领取礼包弹窗：点橙色「立即领取」按钮（只点礼包按钮，不点下面的推广逛一逛）
        if (actionInFlight || now < nextActionAt) return true;
        if (giftEnteredAt == 0) giftEnteredAt = now;
        TextBlock claimBtn = FarmPolicy.findGiftClaimButton(boxes);
        if (claimBtn != null && giftClaimTaps < 2) {
            if (!allow(ActionGuard.Surface.FARM_TASK, "立即领取")) return true;
            giftClaimTaps++;
            lastProgressAt = now;
            Diag.i(TAG, "farm gift claim tap #" + giftClaimTaps);
            tapGesture(claimBtn.centerX(), claimBtn.centerY());
            nextActionAt = now + 3500;
            return true;
        }
        if (now - giftEnteredAt > 18000 || giftClaimTaps >= 2) {
            // 一直没出领取结果：关闭弹窗防卡死（点 X 圆钮）
            giftEnteredAt = now;
            giftClaimTaps = 0;
            giftCloseTaps = 0;
            int[] pt = FarmPolicy.giftClosePoint(tree.width, tree.height);
            Diag.i(TAG, "farm gift pending timeout -> close X");
            if (allow(ActionGuard.Surface.DIALOG, "关闭")) tapGesture(pt[0], pt[1]);
            appendUnconfirmed("芭芭农场礼包领取未确认");
            nextActionAt = now + 3500;
        }
        return true;
    }

    private void tickTreeCycle(UiTree tree, long now) {
        if (actionInFlight || now < nextActionAt) return;

        // 核对上一笔施肥是否让肥料余额下降（正面证据）
        if (pendingFertBefore >= 0) {
            int balNow = FarmPolicy.fertilizerBalance(boxes, tree.height);
            if (balNow >= 0 && balNow < pendingFertBefore) {
                fertConfirmedCount++;
                fertFailStreak = 0;
                lastProgressAt = now;
                Diag.i(TAG, "farm fertilize confirmed balance " + pendingFertBefore + "->" + balNow);
                pendingFertBefore = -1;
                nextActionAt = now + 1200;
                return;
            }
            if (now - lastFertTapAt < 4200) return;
            // 余额没降：重试一次；连续两轮都没降就停止树阶段，改做任务面板
            fertFailStreak++;
            pendingFertBefore = -1;
            if (fertFailStreak >= 2) {
                treePhaseDone = true;
                appendUnconfirmed("芭芭农场施肥后余额未下降");
                Diag.i(TAG, "farm tree phase stop by unconfirmed");
                return;
            }
        }

        // 里程碑满：优先点树上「立即领肥」节点
        UiNode milestone = FarmPolicy.findMilestoneClaimButton(tree.nodes);
        if (milestone != null && milestoneClaims < MAX_MILESTONE_CLAIMS) {
            if (!allow(ActionGuard.Surface.FARM_TASK, "立即领肥")) return;
            milestoneClaims++;
            giftClaimTaps = 0;
            giftEnteredAt = 0;
            giftCloseTaps = 0;
            lastProgressAt = now;
            Diag.i(TAG, "farm milestone claim 立即领肥 #" + milestoneClaims);
            clickNodeOrTap(tree, milestone, (milestone.left + milestone.right) / 2,
                    (milestone.top + milestone.bottom) / 2);
            nextActionAt = now + 3500;
            return;
        }

        int bal = FarmPolicy.fertilizerBalance(boxes, tree.height);
        // 单次施肥实测耗 600 肥；余额低于 600 或达到次数上限即结束树阶段。
        if ((bal >= 0 && bal < 600) || fertAttemptsTotal >= MAX_FERTILIZE
                || milestoneClaims >= MAX_MILESTONE_CLAIMS) {
            treePhaseDone = true;
            Diag.i(TAG, "farm tree phase done bal=" + bal + " fertTaps=" + fertAttemptsTotal);
            return;
        }

        TextBlock fert = FarmPolicy.findFertilizeLabel(boxes, tree.height);
        if (fert == null) {
            if (boxes != null && now - stageEnteredAt > 10000) {
                treePhaseDone = true;
                appendUnconfirmed("芭芭农场未识别到施肥按钮");
            } else {
                nextActionAt = now + 2000;
            }
            return;
        }
        if (!allow(ActionGuard.Surface.FARM_TASK, "施肥")) return;
        fertAttemptsTotal++;
        pendingFertBefore = bal > 0 ? bal : -1;
        lastFertTapAt = now;
        lastProgressAt = now;
        Diag.i(TAG, "farm fertilize tap #" + fertAttemptsTotal + " bal=" + bal);
        tapGesture(fert.centerX(), fert.centerY());
        nextActionAt = now + 4000;
        if (pendingFertBefore < 0) {
            // 没读到余额时无法靠数值核对，不进入 pending 状态死等，靠次数上限约束
            pendingFertBefore = -1;
        }
    }

    private void handlePanel(UiTree tree, long now) {
        if (actionInFlight || now < nextActionAt) return;
        List<FarmPolicy.TaskRow> rows = FarmPolicy.parseTaskRows(tree.nodes, tree.width, tree.height);

        // 1. 直接「领取」行优先（如蚂蚁庄园小鸡肥料，即时到账）
        for (FarmPolicy.TaskRow r : rows) {
            if (r.kind != FarmPolicy.RowKind.CLAIM) continue;
            if (tries(r.key) >= 2) continue;
            if (!allow(ActionGuard.Surface.FARM_TASK, r.buttonText)) continue;
            bumpTry(r.key);
            claimRowsDone++;
            lastProgressAt = now;
            lastClaimTapAt = now;
            Diag.i(TAG, "farm panel claim title=" + r.title);
            clickRowButton(tree, r);
            nextActionAt = now + 3500;
            return;
        }

        // 2. 白名单 15s 浏览行（逛好物 / 看精选商品），累计浏览轮数封顶防无限
        if (browsesEntered < MAX_BROWSE_ROUNDS) {
            for (FarmPolicy.TaskRow r : rows) {
                if (r.kind != FarmPolicy.RowKind.BROWSE || tries(r.key) >= 2) continue;
                if (!allow(ActionGuard.Surface.FARM_TASK, r.buttonText)) continue;
                bumpTry(r.key);
                browsesEntered++;
                lastProgressAt = now;
                browseKey = r.key;
                browseBeforeSignature = rowSignature(r);
                browseLeftFarm = false;
                landingRefreshed = false;
                landingRefreshedAt = 0;
                lastBrowseSwipeAt = 0;
                browseSwipeCompleted = 0;
                browseSwipeCancelled = 0;
                browseSwipeRejected = 0;
                landingBacks = 0;
                Diag.i(TAG, "farm panel browse enter title=" + r.title + " key=" + r.key);
                clickRowButton(tree, r);
                switchStage(STAGE_BROWSE, now);
                nextActionAt = now + 4000;
                return;
            }
        }

        // 3. 没有可做行：先上滑一次面板找下面的「领取 / 浏览」行，再关闭面板
        if (!panelScrolled && now - lastPanelSwipeAt >= 3500) {
            panelScrolled = true;
            lastPanelSwipeAt = now;
            Diag.i(TAG, "farm panel swipe once");
            host.gestures().swipe(tree.width / 2, tree.height * 76 / 100,
                    tree.width / 2, tree.height * 50 / 100, 380, NO_OP);
            nextActionAt = now + 3500;
            return;
        }

        UiNode close = FarmPolicy.findClosePanel(tree.nodes);
        if (close != null) {
            lastProgressAt = now;
            panelDone = true;
            Diag.i(TAG, "farm panel done -> close");
            clickNodeOrTap(tree, close, (close.left + close.right) / 2, (close.top + close.bottom) / 2);
            nextActionAt = now + 3500;
        } else {
            panelDone = true;
        }
    }

    private int browsesEntered;

    // ---------------- 浏览落地页子流程 ----------------

    private void tickBrowse(UiTree tree, long now) {
        // 已回到芭芭农场面板或主页：只有确实离开过才算一轮返回，再核对行是否推进
        if (FarmPolicy.isTaskPanel(tree.nodes) || FarmPolicy.isFarmMain(tree.nodes)) {
            if (browseLeftFarm) {
                returnFromBrowse(tree, now);
            } else if (now - stageEnteredAt > 10000) {
                appendUnconfirmed("芭芭农场浏览点击后未离开面板（" + browseKey + "）");
                switchStage(STAGE_MAIN, now);
            }
            return;
        }
        browseLeftFarm = true;
        if (actionInFlight || now < nextActionAt) return;

        long elapsed = now - landingEnteredAt;
        if (landingBacks > 0) {
            if (now - lastLandingBackAt >= 4000) {
                if (landingBacks >= 3) {
                    appendUnconfirmed("芭芭农场浏览落地页返回失败（" + browseKey + "）");
                    switchStage(STAGE_ENTER, now);
                } else {
                    pressLandingBack(now);
                }
            }
            return;
        }

        FarmPolicy.LandingState state = FarmPolicy.classifyLanding(boxes, tree.height);
        if (state == FarmPolicy.LandingState.CONGESTED) {
            TextBlock refresh = FarmPolicy.findRefreshButton(boxes);
            if (!landingRefreshed && elapsed >= 4000 && refresh != null) {
                if (!allow(ActionGuard.Surface.FARM_TASK, "刷新试试")) return;
                landingRefreshed = true;
                landingRefreshedAt = now;
                lastProgressAt = now;
                Diag.i(TAG, "farm browse congested -> 刷新试试 once");
                tapGesture(refresh.centerX(), refresh.centerY());
                nextActionAt = now + 3000;
                return;
            }
            if (landingRefreshed && now - landingRefreshedAt >= 6000) {
                Diag.i(TAG, "farm browse still congested after refresh -> back");
                pressLandingBack(now);
                return;
            }
            nextActionAt = now + 1500;
            return;
        }

        boolean earned = boxes != null && now - boxesAt < 6000
                && FarmPolicy.isBrowseRewardEarned(boxes, tree.height);
        if (earned || state == FarmPolicy.LandingState.COMPLETED || elapsed >= BROWSE_DURATION_MS
                || elapsed > 75000) {
            StringBuilder board = new StringBuilder();
            if (boxes != null) {
                for (TextBlock b : boxes) {
                    if (b != null && b.top < tree.height * 16 / 100 && b.text != null
                            && (b.text.contains("肥料") || b.text.contains("计时") || b.text.contains("浏览"))) {
                        board.append(b.text).append(" ");
                    }
                }
            }
            Diag.i(TAG, "farm browse finish back earned=" + earned + " elapsedMs=" + elapsed
                    + " swipes ok/can/rej=" + browseSwipeCompleted + "/" + browseSwipeCancelled + "/"
                    + browseSwipeRejected + " board=[" + board + "]");
            pressLandingBack(now);
            return;
        }
        // 「滑动以计时」：约每 2 秒上滑一次商品流推进计时牌，绝不点商品/优惠券气泡。
        if (now - lastBrowseSwipeAt >= 1500) {
            lastBrowseSwipeAt = now;
            lastProgressAt = now;
            host.gestures().swipe(tree.width / 2, tree.height * 73 / 100,
                    tree.width / 2, tree.height * 39 / 100, 350, browseSwipeCallback);
        }
        nextActionAt = now + 1200;
    }

    private void returnFromBrowse(UiTree tree, long now) {
        browseReturnedCount++;
        boolean progressed = false;
        if (FarmPolicy.isTaskPanel(tree.nodes)) {
            List<FarmPolicy.TaskRow> rows = FarmPolicy.parseTaskRows(tree.nodes, tree.width, tree.height);
            FarmPolicy.TaskRow match = null;
            for (FarmPolicy.TaskRow r : rows) {
                if (r.key.equals(browseKey)) { match = r; break; }
            }
            if (match == null || !rowSignature(match).equals(browseBeforeSignature)) progressed = true;
        }
        Diag.i(TAG, "farm browse returned key=" + browseKey + " progressed=" + progressed);
        if (progressed) {
            browseProgressedCount++;
            lastProgressAt = now;
        } else {
            appendUnconfirmed("芭芭农场浏览「" + browseKey + "」返回后行状态未推进");
        }
        switchStage(STAGE_MAIN, now);
    }

    private void pressLandingBack(long now) {
        landingBacks++;
        lastLandingBackAt = now;
        lastProgressAt = now;
        Diag.i(TAG, "farm browse back #" + landingBacks);
        host.env().back();
        nextActionAt = now + 4000;
    }

    // ---------------- 基础工具 ----------------

    private static String rowSignature(FarmPolicy.TaskRow r) {
        // 行签名：标题（含 (n/m) 计数）+ CTA 文案；计数推进或按钮变化都会改变签名
        return r.title.replace(" ", "") + "#" + r.buttonText;
    }

    private void switchStage(int next, long now) {
        stage = next;
        stageEnteredAt = now;
        lastProgressAt = now;
        if (next == STAGE_BROWSE) landingEnteredAt = now + 1200; // 扣掉落地跳转动画约 1.2s
    }

    private void requestOcrIfIdle(long now) {
        if (ocrInFlight || now - lastOcrRequestAt < 1500 || host.ocr().busy()) return;
        lastOcrRequestAt = now;
        ocrInFlight = true;
        host.ocr().recognize(list -> {
            ocrInFlight = false;
            if (finished || list == null) return;
            boxes = list;
            boxesAt = host.now();
        }, error -> {
            ocrInFlight = false;
            Diag.i(TAG, "farm ocr error=" + error);
        });
    }

    private void clickRowButton(UiTree tree, FarmPolicy.TaskRow r) {
        UiNode b = r.button;
        clickNodeOrTap(tree, b, (b.left + b.right) / 2, (b.top + b.bottom) / 2);
    }

    private void clickNodeOrTap(UiTree tree, UiNode node, int tapX, int tapY) {
        // 实测 12-31：芭芭农场同为 XRiver 容器，ACTION_CLICK 不触发业务，必须按节点实时框中心坐标手势。
        lastProgressAt = host.now();
        tapGesture(tapX, tapY);
    }

    private void tapGesture(int x, int y) {
        actionInFlight = true;
        host.gestures().tap(new Bounds(x - 4, y - 4, x + 4, y + 4), 80, new Gestures.Callback() {
            @Override public void onCompleted() { actionInFlight = false; }
            @Override public void onCancelled() { actionInFlight = false; }
            @Override public void onRejected() {
                actionInFlight = false;
                Diag.i(TAG, "farm tap rejected");
            }
        });
    }

    private boolean allow(ActionGuard.Surface surface, String label) {
        return gate != null && gate.allow(surface, label);
    }

    private int tries(String key) {
        Integer v = rowTries.get(key);
        return v == null ? 0 : v;
    }

    private void bumpTry(String key) {
        rowTries.put(key, tries(key) + 1);
    }

    private void appendUnconfirmed(String item) {
        if (unconfirmed.indexOf(item) < 0) {
            if (unconfirmed.length() > 0) unconfirmed.append("；");
            unconfirmed.append(item);
        }
    }

    private void appendNote(String note) {
        if (notes.indexOf(note) < 0) {
            if (notes.length() > 0) notes.append("；");
            notes.append(note);
        }
    }

    private String summaryBody() {
        StringBuilder sb = new StringBuilder();
        sb.append("确认施肥 ").append(fertConfirmedCount).append(" 次（共点 ").append(fertAttemptsTotal).append(" 次）")
                .append("、里程碑领肥 ").append(milestoneClaims).append(" 次")
                .append("、面板领取 ").append(claimRowsDone).append(" 项");
        sb.append("、浏览返回 ").append(browseReturnedCount).append(" 轮（确认推进 ").append(browseProgressedCount).append(" 轮）");
        if (notes.length() > 0) sb.append("（").append(notes).append("）");
        return sb.toString();
    }

    private String partialNote() {
        return unconfirmed.length() == 0 ? "。" : "；未确认项：" + unconfirmed + "。";
    }

    private void finish(String message) {
        if (finished) return;
        finished = true;
        Diag.i(TAG, "finish id=forest-farm run=" + (host.now() - startedAtMs) / 1000 + "s "
                + "fert=" + fertConfirmedCount + " claims=" + milestoneClaims + " panelClaims=" + claimRowsDone
                + " browseProg=" + browseProgressedCount + " result=" + message);
        host.log().save(message);
        host.stopForeground();
    }

    private final Gestures.Callback NO_OP = new Gestures.Callback() {
        @Override public void onCompleted() { }
        @Override public void onCancelled() { }
        @Override public void onRejected() { }
    };
}
