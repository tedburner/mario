package com.mario.assistant.application.forest;

import android.view.accessibility.AccessibilityNodeInfo;
import com.mario.assistant.application.ActionGate;
import com.mario.assistant.application.RunHost;
import com.mario.assistant.application.RunToken;
import com.mario.assistant.application.TaskRunner;
import com.mario.assistant.domain.forest.AlipayEntryPolicy;
import com.mario.assistant.domain.forest.ManorPolicy;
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
 * 森林庄园（蚂蚁庄园）任务：饲料任务面板（小课堂答题、公益小视频、杂货铺浏览）+ 收鸡蛋 +
 * 喂食小鸡一次 + 捐 1 颗爱心蛋。
 *
 * 安全纪律：入口走首页精确节点；饲料面板只接白名单行（ CLAIM / 小课堂 / 小视频 / 杂货铺），
 * 其余限时小游戏跳过；子流程不点任何商品/去淘宝推广；捐蛋只走「去捐蛋 / 立即捐蛋」精确闸门。
 */
public final class ManorTaskRunner implements TaskRunner {
    private static final String TAG = "MarioAdDiag";
    private static final String ALIPAY = DeviceEnvironment.ALIPAY;
    private static final long TASK_BUDGET_MS = 9 * 60_000L;
    private static final long STALL_LIMIT_MS = 180_000L;
    private static final long VIDEO_TIMEOUT_MS = 35_000L;
    private static final long GROCERY_DURATION_MS = 18_000L;

    private static final int STAGE_ENTER = 0;
    private static final int STAGE_MAIN = 1;
    private static final int STAGE_QUIZ = 2;
    private static final int STAGE_VIDEO = 3;
    private static final int STAGE_GROCERY = 4;
    private static final int STAGE_DONATE = 5;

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

    // 进入庄园与异常退回计数
    private int navTaps;
    private int navBacks;
    private long lastNavBackAt;
    private boolean feedPanelDone;
    private int feedPanelOpenTries;
    private long manorHomeFirstSeenAt;

    // 饲料面板与行预算
    private final Map<String, Integer> feedTries = new HashMap<>();
    private boolean subflowLeftPanel;
    private String pendingClaimLabel = "";
    private long pendingClaimAt;
    private int panelCloseTaps;
    private int panelCloseBacks;
    private boolean panelScrolled;
    private long lastPanelSwipeAt;
    private int panelSwipes;
    private String lastActionSummary = "";

    // 主页 housekeeping 正面证据状态
    private int eggCollectTaps;
    private boolean feedDone;
    private boolean feedUnconfirmed;
    private String feedNote = "";
    private int feedAttempts;
    private int feedBagMisses;
    private int feedBeforeGrams = -1;
    private long lastFeedTapAt;
    private boolean donateDone;
    private boolean donateSkipped;
    private boolean donateConfirmedLogged;
    private int donateConfirmTaps;
    private int donateDetailTaps;
    private int donateListTaps;
    private int donateBacks;

    // 子流程状态
    private boolean quizPicked;
    private long quizPickedAt;
    private int quizClaimTaps;
    private int quizBacks;
    private int videoBacks;
    private long lastVideoBackAt;
    private int videoDoneLog;
    private long groceryStartedAt;
    private long lastGrocerySwipeAt;
    private int groceryBacks;
    private long lastGroceryBackAt;
    private long returnBackAt;
    private int returnBacks;

    // 统计与未确认项
    private int claimedFeeds;
    private int quizCompleted;
    private int videoCompleted;
    private int groceryCompleted;
    private int donatedEggs;
    private final StringBuilder unconfirmed = new StringBuilder();

    @Override public String id() { return "forest-manor"; }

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
        Diag.i(TAG, "run start id=forest-manor");
        host.log().save("开始森林庄园任务：饲料任务、收蛋、喂食与捐蛋。");
    }

    @Override public void onStop() {
        finished = true;
    }

    @Override public void onTick(long now) {
        if (finished || !token.isCurrent()) return;
        if (now >= deadline) {
            finish("森林庄园超时（已达 9 分钟预算），已做：" + summaryBody() + partialNote());
            return;
        }
        if (now - lastProgressAt >= STALL_LIMIT_MS) {
            finish("森林庄园连续 3 分钟无进展已停止（stage=" + stage + "）。已做：" + summaryBody() + partialNote());
            return;
        }

        UiTree tree = host.trees().capture();
        String pkg = host.trees().activePackage();
        if (pkg.isEmpty()) pkg = tree.packageName;
        requestOcrIfIdle(now);

        if (stage != STAGE_ENTER) {
            // 若掉回支付宝首页：主流程（饲料面板）已做过就干净收尾，否则统一交回 STAGE_ENTER 导航重进。
            if (ALIPAY.equals(pkg) && AlipayEntryPolicy.isAlipayHome(tree.nodes)
                    && !ManorPolicy.isManorHome(tree.nodes, boxes, tree.height)
                    && !ManorPolicy.isFeedPanel(tree.nodes, boxes, tree.height)) {
                if (feedPanelDone) {
                    finish("森林庄园结束（落点支付宝首页）：" + summaryBody() + partialNote());
                    return;
                }
                Diag.i(TAG, "manor landed on alipay home unexpectedly -> STAGE_ENTER");
                navBacks = 0;
                switchStage(STAGE_ENTER, now);
                return;
            } else if (!ALIPAY.equals(pkg)) {
                // 浏览/广告外链把前台切到第三方：直接回庄园路径（重启支付宝首页）。
                if (actionInFlight || now < nextActionAt) return;
                Diag.i(TAG, "manor off-alipay pkg=" + pkg + " -> relaunch");
                host.env().homeThenLaunch(ALIPAY, false);
                nextActionAt = now + 4500;
                switchStage(STAGE_ENTER, now);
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
            case STAGE_QUIZ:
                tickQuiz(tree, now);
                break;
            case STAGE_VIDEO:
                tickVideo(tree, now);
                break;
            case STAGE_GROCERY:
                tickGrocery(tree, now);
                break;
            case STAGE_DONATE:
                tickDonate(tree, now);
                break;
            default:
                break;
        }
    }

    // ---------------- 入口与回庄园 ----------------

    private void tickEnter(UiTree tree, String pkg, long now) {
        if (!ALIPAY.equals(pkg)) {
            if (actionInFlight || now < nextActionAt) return;
            host.env().homeThenLaunch(ALIPAY, false);
            nextActionAt = now + 4000;
            lastProgressAt = now;
            return;
        }
        // 已进庄园（面板或主页或答题页）
        if (ManorPolicy.isManorHome(tree.nodes, boxes, tree.height)
                || ManorPolicy.isFeedPanel(tree.nodes, boxes, tree.height)
                || isManorTitle(tree)) {
            switchStage(STAGE_MAIN, now);
            return;
        }
        if (actionInFlight || now < nextActionAt) return;

        if (AlipayEntryPolicy.isAlipayHome(tree.nodes)) {
            UiNode icon = AlipayEntryPolicy.findHomeIcon(tree.nodes, "蚂蚁庄园", tree.height);
            if (icon == null) {
                if (navTaps >= 6) {
                    finish("支付宝首页未找到「蚂蚁庄园」宫格入口，已停止。");
                    return;
                }
                navTaps++;
                nextActionAt = now + 3000;
                return;
            }
            if (!allow(ActionGuard.Surface.NAVIGATION, "蚂蚁庄园")) return;
            navTaps++;
            lastProgressAt = now;
            Diag.i(TAG, "manor entry click 蚂蚁庄园 bounds=" + icon.left + "," + icon.top);
            clickNodeOrTap(tree, icon, (icon.left + icon.right) / 2, icon.centerY());
            nextActionAt = now + 5000;
            return;
        }

        // 支付宝内页：按一次 BACK 回首页（有界），多次无效再重启支付宝首页任务栈。
        if (navBacks < 4) {
            navBacks++;
            Diag.i(TAG, "manor nav back #" + navBacks);
            host.env().back();
            lastNavBackAt = now;
            nextActionAt = now + 2800;
        } else if (now - lastNavBackAt > 8000 && navBacks < 7) {
            navBacks++;
            host.env().homeThenLaunch(ALIPAY, false);
            nextActionAt = now + 5000;
        } else if (navBacks >= 7 && now - lastNavBackAt > 12000) {
            finish("无法从支付宝内页回到首页进入蚂蚁庄园，已停止。");
        }
    }

    private boolean isManorTitle(UiTree tree) {
        for (UiNode n : tree.nodes) {
            if (n != null && n.visible && n.top < 320 && n.text != null
                    && n.text.replace(" ", "").equals("蚂蚁庄园")) return true;
        }
        return false;
    }

    // ---------------- 庄园主体：饲料面板或主页收尾 ----------------

    private void tickMain(UiTree tree, long now) {
        List<ManorPolicy.FeedTask> panelTasks =
                ManorPolicy.parseFeedTasks(tree.nodes, boxes, tree.width, tree.height);
        if (ManorPolicy.isFeedPanel(tree.nodes, boxes, tree.height)) {
            handleFeedPanel(tree, panelTasks, now);
            return;
        }

        if (ManorPolicy.isManorHome(tree.nodes, boxes, tree.height)) {
            handleManorHousekeeping(tree, now);
            return;
        }

        // 庄园内其它弹窗/过渡页：有界按 BACK 回面板或主页
        if (actionInFlight || now < nextActionAt) return;
        if (returnBacks < 5) {
            returnBacks++;
            Diag.i(TAG, "manor stray page back #" + returnBacks);
            host.env().back();
            nextActionAt = now + 3000;
            return;
        }
        finish("庄园内未能回到饲料任务面板或主页（可能停在子页面），已停止。已做：" + summaryBody() + partialNote());
    }

    private void handleFeedPanel(UiTree tree, List<ManorPolicy.FeedTask> tasks, long now) {
        returnBacks = 0;
        if (actionInFlight || now < nextActionAt) return;

        // 核对上一笔领取：按钮文案从面板消失才算落袋（防 ACTION_CLICK/未生效时的假完成）
        if (pendingClaimLabel.length() > 0) {
            boolean stillThere = false;
            for (ManorPolicy.FeedTask t : tasks) {
                if (t.kind == ManorPolicy.FeedKind.CLAIM && t.buttonText.equals(pendingClaimLabel)) {
                    stillThere = true;
                    break;
                }
            }
            if (!stillThere) {
                claimedFeeds++;
                lastProgressAt = now;
                Diag.i(TAG, "manor claim confirmed gone: " + pendingClaimLabel);
                pendingClaimLabel = "";
            } else if (now - pendingClaimAt > 4000) {
                Diag.i(TAG, "manor claim not yet gone: " + pendingClaimLabel);
                pendingClaimLabel = "";
            } else {
                return; // 等该按钮状态刷新
            }
        }

        // 1. 优先领「领取…饲料」按钮（答题/浏览奖励落袋）
        for (ManorPolicy.FeedTask t : tasks) {
            if (claimedFeeds >= 20) break;
            if (t.kind == ManorPolicy.FeedKind.CLAIM && tries(t) < 2) {
                if (!allow(ActionGuard.Surface.MANOR_TASK, t.buttonText)) continue;
                bumpTry(t.key);
                lastProgressAt = now;
                pendingClaimLabel = t.buttonText;
                pendingClaimAt = now;
                Diag.i(TAG, "manor panel claim tap button=" + t.buttonText + " title=" + t.title);
                tapGesture((t.button.left + t.button.right) / 2, (t.button.top + t.button.bottom) / 2);
                nextActionAt = now + 4000; // 行上移后下一 tick 重新取节点，绝不沿用旧坐标
                return;
            }
        }

        // 2. 白名单子流程：小课堂 / 小视频 / 杂货铺
        for (ManorPolicy.FeedTask t : tasks) {
            if (t.kind == ManorPolicy.FeedKind.SKIP) continue;
            if (t.kind != ManorPolicy.FeedKind.QUIZ && t.kind != ManorPolicy.FeedKind.CLAIM
                    && boxes == null) continue; // 需要 OCR 标题的行等 OCR 首帧
            if (tries(t) >= 1) continue; // 非领取子流程行每轮最多进一次，做完后交给领取按钮或换其它行
            String gateLabel = t.kind == ManorPolicy.FeedKind.QUIZ && "去答题".equals(t.buttonText)
                    ? "去答题" : t.buttonText;
            if (!allow(ActionGuard.Surface.MANOR_TASK, gateLabel)) continue;
            bumpTry(t.key);
            subflowLeftPanel = false;
            lastProgressAt = now;
            Diag.i(TAG, "manor panel enter kind=" + t.kind + " title=" + t.title + " btn=" + t.buttonText);
            tapGesture((t.button.left + t.button.right) / 2, (t.button.top + t.button.bottom) / 2);
            if (t.kind == ManorPolicy.FeedKind.QUIZ) {
                quizPicked = false;
                quizClaimTaps = 0;
                quizBacks = 0;
                switchStage(STAGE_QUIZ, now);
            } else if (t.kind == ManorPolicy.FeedKind.VIDEO) {
                videoBacks = 0;
                switchStage(STAGE_VIDEO, now);
            } else {
                groceryStartedAt = now + 1500; // 扣除跳转动画约 1.5s
                lastGrocerySwipeAt = now + 3000;
                groceryBacks = 0;
                switchStage(STAGE_GROCERY, now);
            }
            nextActionAt = now + 4000;
            return;
        }

        // 3. 当前没有可做行：先上滑一次面板看看下面还有没有，否则关闭面板
        if (panelSwipes < 1 && !panelScrolled && now - lastPanelSwipeAt >= 3500) {
            panelScrolled = true;
            panelSwipes++;
            lastPanelSwipeAt = now;
            nextActionAt = now + 3500;
            Diag.i(TAG, "manor panel swipe once");
            host.gestures().swipe(tree.width / 2, tree.height * 76 / 100,
                    tree.width / 2, tree.height * 52 / 100, 360, NO_OP);
            return;
        }

        feedPanelDone = true;
        UiNode close = ManorPolicy.findCloseFeedPanel(tree.nodes);
        if (close != null && panelCloseTaps < 3) {
            panelCloseTaps++;
            Diag.i(TAG, "manor close feed panel #" + panelCloseTaps);
            clickNodeOrTap(tree, close, (close.left + close.right) / 2, (close.top + close.bottom) / 2);
            lastProgressAt = now;
            nextActionAt = now + 3500;
            return;
        }
        // 关闭按钮点了 3 次面板还在：有界按 BACK 关面板（最多 3 次，防关面板变成退出小程序）
        if (panelCloseBacks < 3) {
            panelCloseBacks++;
            Diag.i(TAG, "manor close feed panel via back #" + panelCloseBacks);
            host.env().back();
            nextActionAt = now + 3500;
            return;
        }
        finish("庄园饲料任务面板未能关闭，已停止。已做：" + summaryBody() + partialNote());
    }

    private void handleManorHousekeeping(UiTree tree, long now) {
        if (manorHomeFirstSeenAt == 0) manorHomeFirstSeenAt = now;
        if (actionInFlight || now < nextActionAt) return;

        // 0. 先主动打开「领饲料」任务面板（重进庄园时不自动弹面板）：有界打开 3 次。
        if (!feedPanelDone) {
            if (now - manorHomeFirstSeenAt < 2500) {
                nextActionAt = now + 1500; // 等自动弹出面板窗口期先过去
                return;
            }
            if (feedPanelOpenTries < 3) {
                feedPanelOpenTries++;
                lastProgressAt = now;
                int[] pt = ManorPolicy.feedEntryPoint(tree.width, tree.height);
                Diag.i(TAG, "manor open feed panel #" + feedPanelOpenTries + " at " + pt[0] + "," + pt[1]);
                tapGesture(pt[0], pt[1]);
                nextActionAt = now + 4500;
                return;
            }
            feedPanelDone = true;
            appendUnconfirmed("庄园饲料任务面板未能打开");
        }

        // 1. 收地上可收取的鸡蛋（最多收 2 次防持续产蛋循环）
        if (eggCollectTaps < 2 && boxes != null) {
            TextBlock egg = ManorPolicy.findEggCollectLabel(boxes, tree.height);
            if (egg != null) {
                eggCollectTaps++;
                lastProgressAt = now;
                Diag.i(TAG, "manor collect egg tap #" + eggCollectTaps);
                tapGesture(egg.centerX(), egg.centerY() - tree.height * 13 / 1000);
                nextActionAt = now + 3500;
                return;
            }
        }

        // 2. 喂食小鸡一次（饲料 ≥ 180g）
        if (!feedDone) {
            TextBlock bag = ManorPolicy.findFeedBag(boxes, tree.width, tree.height);
            int grams = ManorPolicy.feedGrams(bag);
            if (feedBeforeGrams > 0 && grams >= 0) {
                if (grams < feedBeforeGrams) {
                    feedDone = true;
                    feedNote = "喂食成功（饲料 " + feedBeforeGrams + "→" + grams + "g）";
                    feedBeforeGrams = -1;
                    lastProgressAt = now;
                    Diag.i(TAG, "manor feed confirmed " + feedNote);
                    return;
                } else if (now - lastFeedTapAt < 5000) {
                    return; // 等动画与 OCR 更新
                }
            }
            if (grams >= 0 && grams < ManorPolicy.FEED_PER_MEAL) {
                feedDone = true;
                feedNote = "饲料不足180g（剩 " + grams + "g）未喂";
                Diag.i(TAG, "manor feed skip " + feedNote);
                return;
            }
            if (bag == null) {
                feedBagMisses++;
                if (feedBagMisses < 5 && boxes != null) {
                    nextActionAt = now + 2000;
                    return;
                }
                feedDone = true;
                feedUnconfirmed = true;
                feedNote = "未读到饲料袋余额，跳过喂食";
                appendUnconfirmed("庄园喂食：" + feedNote);
                return;
            }
            if (feedAttempts < 1) {
                feedAttempts++;
                feedBeforeGrams = grams;
                lastFeedTapAt = now;
                int[] pt = ManorPolicy.feedTapPoint(bag, tree.height);
                Diag.i(TAG, "manor feed tap #" + feedAttempts + " at " + pt[0] + "," + pt[1] + " grams=" + grams);
                tapGesture(pt[0], pt[1]);
                nextActionAt = now + 4500;
                return;
            }
            feedDone = true;
            feedNote = "小鸡已在进食中（袋内余量未减少，未重复喂）";
        }

        // 3. 捐 1 颗爱心蛋
        if (!donateDone) {
            donateConfirmedLogged = false;
            donateConfirmTaps = 0;
            donateDetailTaps = 0;
            donateListTaps = 0;
            donateBacks = 0;
            lastProgressAt = now;
            int[] pt = ManorPolicy.donateEntryPoint(tree.width, tree.height);
            Diag.i(TAG, "manor open donate panel at " + pt[0] + "," + pt[1]);
            tapGesture(pt[0], pt[1]);
            switchStage(STAGE_DONATE, now);
            nextActionAt = now + 4000;
            return;
        }

        finish("森林庄园本轮结束：" + summaryBody() + partialNote());
    }

    // ---------------- 答题子流程 ----------------

    private void tickQuiz(UiTree tree, long now) {
        if (!ManorPolicy.isFeedPanel(tree.nodes, boxes, tree.height)
                && !ManorPolicy.isManorHome(tree.nodes, boxes, tree.height)) {
            subflowLeftPanel = true;
        } else {
            if (subflowLeftPanel && quizClaimTaps > 0) {
                quizCompleted++;
            } else if (!subflowLeftPanel && now - stageEnteredAt > 9000) {
                appendUnconfirmed("庄园小课堂点击后未离开面板");
                switchStage(STAGE_MAIN, now);
            }
            if (subflowLeftPanel) switchStage(STAGE_MAIN, now);
            return;
        }
        if (actionInFlight || now < nextActionAt) return;

        UiNode claim = ManorPolicy.findQuizClaimButton(tree.nodes);
        if (claim != null || ManorPolicy.isQuizResult(tree.nodes)) {
            if (claim != null && quizClaimTaps < 3) {
                if (!allow(ActionGuard.Surface.MANOR_TASK, "去领取饲料")) return;
                quizClaimTaps++;
                lastProgressAt = now;
                Diag.i(TAG, "manor quiz claim tap #" + quizClaimTaps);
                clickNodeOrTap(tree, claim, (claim.left + claim.right) / 2, (claim.top + claim.bottom) / 2);
                nextActionAt = now + 3500;
                return;
            }
            // 结果页已出但没识别到按钮，最多按一次返回回面板
            if (quizBacks < 2) {
                quizBacks++;
                host.env().back();
                nextActionAt = now + 3000;
            } else {
                appendUnconfirmed("庄园小课堂未领取奖励");
                switchStage(STAGE_MAIN, now);
            }
            return;
        }

        if (!quizPicked) {
            List<UiNode> options = ManorPolicy.findQuizOptions(tree.nodes, tree.height);
            if (options.size() >= 2) {
                if (!allow(ActionGuard.Surface.MANOR_TASK, "答题选项")) return;
                UiNode opt = options.get(0);
                quizPicked = true;
                quizPickedAt = now;
                lastProgressAt = now;
                Diag.i(TAG, "manor quiz pick option=" + opt.text);
                tapGesture((opt.left + opt.right) / 2, (opt.top + opt.bottom) / 2);
                nextActionAt = now + 3000;
                return;
            }
            if (now - stageEnteredAt > 20000) {
                appendUnconfirmed("庄园小课堂页面未识别到选项");
                leaveSubflowToMain(tree, now);
            }
            return;
        }

        // 已选选项但迟迟未出结果
        if (now - quizPickedAt > 12000) {
            if (quizBacks < 2) {
                quizBacks++;
                appendUnconfirmed("庄园小课堂答题结果未出现");
                host.env().back();
                nextActionAt = now + 3000;
            } else {
                switchStage(STAGE_MAIN, now);
            }
        }
    }

    // ---------------- 视频子流程 ----------------

    private void tickVideo(UiTree tree, long now) {
        if (ManorPolicy.isFeedPanel(tree.nodes, boxes, tree.height)
                || ManorPolicy.isManorHome(tree.nodes, boxes, tree.height)) {
            if (subflowLeftPanel) {
                videoCompleted++;
                Diag.i(TAG, "manor video returned from subflow, done");
                switchStage(STAGE_MAIN, now);
            } else if (now - stageEnteredAt > 10000) {
                appendUnconfirmed("庄园小视频点击后未离开面板");
                switchStage(STAGE_MAIN, now);
            }
            return;
        }
        subflowLeftPanel = true;
        if (actionInFlight || now < nextActionAt) return;

        boolean doneByText = boxes != null && now - boxesAt < 6000
                && ManorPolicy.isVideoTaskDone(boxes, tree.height);
        if (doneByText && videoDoneLog == 0) {
            videoDoneLog = 1;
            Diag.i(TAG, "manor video 任务已完成 observed");
        }
        if (doneByText || now - stageEnteredAt >= VIDEO_TIMEOUT_MS || videoBacks > 0) {
            if (videoBacks < 2) {
                videoBacks++;
                lastVideoBackAt = now;
                Diag.i(TAG, "manor video back #" + videoBacks + " doneByText=" + doneByText);
                host.env().back();
                nextActionAt = now + 4000;
            } else if (now - lastVideoBackAt > 8000) {
                appendUnconfirmed("庄园小视频返回未回庄园");
                switchStage(STAGE_ENTER, now);
            }
        } else {
            nextActionAt = now + 2000;
        }
    }

    // ---------------- 杂货铺浏览子流程 ----------------

    private void tickGrocery(UiTree tree, long now) {
        if (ManorPolicy.isFeedPanel(tree.nodes, boxes, tree.height)
                || ManorPolicy.isManorHome(tree.nodes, boxes, tree.height)) {
            if (subflowLeftPanel) {
                groceryCompleted++;
                Diag.i(TAG, "manor grocery returned from subflow");
                switchStage(STAGE_MAIN, now);
            } else if (now - stageEnteredAt > 10000) {
                appendUnconfirmed("庄园杂货铺点击后未离开面板");
                switchStage(STAGE_MAIN, now);
            }
            return;
        }
        subflowLeftPanel = true;
        if (actionInFlight || now < nextActionAt) return;

        long elapsed = now - groceryStartedAt;
        if (elapsed >= GROCERY_DURATION_MS || groceryBacks > 0) {
            if (groceryBacks < 2) {
                groceryBacks++;
                lastGroceryBackAt = now;
                Diag.i(TAG, "manor grocery back #" + groceryBacks);
                host.env().back();
                nextActionAt = now + 4000;
            } else if (now - lastGroceryBackAt > 8000) {
                appendUnconfirmed("庄园杂货铺返回未回庄园");
                switchStage(STAGE_ENTER, now);
            }
            return;
        }
        if (now - lastGrocerySwipeAt >= 4000) {
            lastGrocerySwipeAt = now;
            host.gestures().swipe(tree.width / 2, tree.height * 71 / 100,
                    tree.width / 2, tree.height * 41 / 100, 350, NO_OP);
            lastProgressAt = now;
        }
        nextActionAt = now + 1000;
    }

    // ---------------- 捐蛋子流程 ----------------

    private void tickDonate(UiTree tree, long now) {
        if (!donateConfirmedLogged && ManorPolicy.isDonateSuccess(tree.nodes)) {
            donateConfirmedLogged = true;
            donateDone = true;
            donatedEggs++;
            lastProgressAt = now;
            Diag.i(TAG, "manor donate success observed");
            return; // 下一帧走 donateDone 分支按一次 BACK 退回
        }
        if (donateDone || donateSkipped) {
            if (ManorPolicy.isFeedPanel(tree.nodes, boxes, tree.height)
                    || ManorPolicy.isManorHome(tree.nodes, boxes, tree.height)
                    || ManorPolicy.isManorHomeShell(tree.nodes)) {
                switchStage(STAGE_MAIN, now);
                return;
            }
            if (actionInFlight || now < nextActionAt) return;
            if (donateBacks < 5) {
                donateBacks++;
                Diag.i(TAG, "manor donate return back #" + donateBacks);
                host.env().back();
                nextActionAt = now + 3200;
            } else if (now - nextActionAt > 6000) {
                finish("森林庄园捐蛋流程后未能确认回到主页（请核对当前页面）。已做："
                        + summaryBody() + partialNote());
            } else {
                nextActionAt = now + 1000;
            }
            return;
        }

        if (actionInFlight || now < nextActionAt) return;
        UiNode modalBtn = ManorPolicy.findDonateModalConfirmButton(tree.nodes, tree.height);

        if (modalBtn != null) {
            // 数量确认弹窗已真实打开（有非退化的弹窗按钮 2414-2499）：只确认捐 1 颗，绝不重复捐
            int eggsLeft = ManorPolicy.donateModalEggsLeft(tree.nodes);
            if (eggsLeft == 0) {
                donateSkipped = true;
                donateDone = true;
                appendNote("爱心蛋余额为 0，未捐蛋");
                Diag.i(TAG, "manor donate 0 eggs left -> close");
                return;
            }
            if (donateConfirmTaps == 0) {
                if (!allow(ActionGuard.Surface.MANOR_DONATE, "立即捐蛋")) return;
                donateConfirmTaps++;
                lastProgressAt = now;
                Diag.i(TAG, "manor donate modal confirm tap at "
                        + ((modalBtn.left + modalBtn.right) / 2) + "," + ((modalBtn.top + modalBtn.bottom) / 2)
                        + " bounds=" + modalBtn.left + "," + modalBtn.top + "-" + modalBtn.right + "," + modalBtn.bottom);
                clickNodeOrTap(tree, modalBtn, (modalBtn.left + modalBtn.right) / 2,
                        (modalBtn.top + modalBtn.bottom) / 2);
                nextActionAt = now + 4000;
                return;
            }
            markDonateSkipped("庄园捐蛋确认后仍未出成功页");
            host.env().back();
            nextActionAt = now + 3500;
            return;
        }

        UiNode immediate = ManorPolicy.findImmediateDonateButton(tree.nodes);
        if (immediate != null) {
            // 详情页底部「立即捐蛋」：打开数量弹窗
            if (donateDetailTaps < 2) {
                donateDetailTaps++;
                lastProgressAt = now;
                Diag.i(TAG, "manor donate detail open modal #" + donateDetailTaps + " at "
                        + ((immediate.left + immediate.right) / 2) + "," + ((immediate.top + immediate.bottom) / 2));
                clickNodeOrTap(tree, immediate, (immediate.left + immediate.right) / 2,
                        (immediate.top + immediate.bottom) / 2);
                nextActionAt = now + 3500;
            } else {
                markDonateSkipped("庄园捐蛋详情页未能打开数量弹窗");
                host.env().back();
                nextActionAt = now + 3500;
            }
            return;
        }

        UiNode listBtn = ManorPolicy.findDonateListFirstButton(tree.nodes);
        if (listBtn != null) {
            if (donateListTaps < 2) {
                donateListTaps++;
                lastProgressAt = now;
                Diag.i(TAG, "manor donate list pick project #" + donateListTaps);
                clickNodeOrTap(tree, listBtn, (listBtn.left + listBtn.right) / 2,
                        (listBtn.top + listBtn.bottom) / 2);
                nextActionAt = now + 3500;
            } else {
                markDonateSkipped("庄园捐蛋列表未进入详情页");
                switchStage(STAGE_MAIN, now);
            }
            return;
        }

        // 跳转/加载过渡中：最多等 14s 再退回
        if (now - stageEnteredAt > 14000) {
            markDonateSkipped("庄园捐蛋页面加载超时");
            host.env().back();
            nextActionAt = now + 3500;
        }
    }

    private void markDonateSkipped(String reason) {
        donateSkipped = true;
        donateDone = true; // 一轮最多进入一次捐蛋流程，绝不回主页后重开
        appendUnconfirmed(reason);
    }

    private void leaveSubflowToMain(UiTree tree, long now) {
        if (ManorPolicy.isFeedPanel(tree.nodes, boxes, tree.height)
                || ManorPolicy.isManorHome(tree.nodes, boxes, tree.height)) {
            switchStage(STAGE_MAIN, now);
            return;
        }
        if (now - returnBackAt >= 3000) {
            returnBackAt = now;
            host.env().back();
            nextActionAt = now + 3000;
        }
    }

    // ---------------- 基础工具 ----------------

    private void switchStage(int next, long now) {
        stage = next;
        stageEnteredAt = now;
        boxes = null;
        boxesAt = 0;
        lastProgressAt = now;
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
            Diag.i(TAG, "manor ocr error=" + error);
        });
    }

    private void clickNodeOrTap(UiTree tree, UiNode node, int tapX, int tapY) {
        // 实测 12-31：庄园 XRiver 节点标 clickable 但 ACTION_CLICK 不触发 H5 业务，必须按实时框中心坐标手势。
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
                Diag.i(TAG, "manor tap rejected");
            }
        });
    }

    private boolean allow(ActionGuard.Surface surface, String label) {
        return gate != null && gate.allow(surface, label);
    }

    private int tries(ManorPolicy.FeedTask t) {
        Integer v = feedTries.get(t.key);
        return v == null ? 0 : v;
    }

    private void bumpTry(String key) {
        Integer v = feedTries.get(key);
        feedTries.put(key, (v == null ? 0 : v) + 1);
    }

    private boolean feedGramsKnownDone() {
        return feedDone || feedAttempts > 0 || feedNote.length() > 0;
    }

    private void appendUnconfirmed(String item) {
        if (unconfirmed.indexOf(item) < 0) {
            if (unconfirmed.length() > 0) unconfirmed.append("；");
            unconfirmed.append(item);
        }
    }

    private void appendNote(String note) {
        if (lastActionSummary.indexOf(note) < 0) {
            if (lastActionSummary.length() > 0) lastActionSummary += "；";
            lastActionSummary += note;
        }
    }

    private String summaryBody() {
        StringBuilder sb = new StringBuilder();
        sb.append("领饲料 ").append(claimedFeeds).append(" 次");
        if (quizCompleted > 0) sb.append("、小课堂完成 ").append(quizCompleted).append(" 项");
        if (videoCompleted > 0) sb.append("、小视频完成 ").append(videoCompleted).append(" 项");
        if (groceryCompleted > 0) sb.append("、杂货铺返回 ").append(groceryCompleted).append(" 次");
        if (feedDone) sb.append("、").append(feedNote.isEmpty() ? "已处理喂食" : feedNote);
        if (donatedEggs > 0) sb.append("、捐爱心蛋 ").append(donatedEggs).append(" 颗");
        if (!lastActionSummary.isEmpty()) sb.append("（").append(lastActionSummary).append("）");
        return sb.toString();
    }

    private String partialNote() {
        return unconfirmed.length() == 0 ? "。" : "；未确认项：" + unconfirmed + "。";
    }

    private void finish(String message) {
        if (finished) return;
        finished = true;
        Diag.i(TAG, "finish id=forest-manor run=" + (host.now() - startedAtMs) / 1000 + "s "
                + "claims=" + claimedFeeds + " eggs=" + donatedEggs + " result=" + message);
        host.log().save(message);
        host.stopForeground();
    }

    private final Gestures.Callback NO_OP = new Gestures.Callback() {
        @Override public void onCompleted() { }
        @Override public void onCancelled() { }
        @Override public void onRejected() { }
    };
}
