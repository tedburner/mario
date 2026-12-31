package com.mario.assistant;

import com.mario.assistant.application.RunCoordinator;
import com.mario.assistant.application.RunHost;
import com.mario.assistant.application.checkin.DailyCheckinRunner;
import com.mario.assistant.application.forest.ForestEnergyRunner;
import com.mario.assistant.application.forest.ForestTaskRunner;
import com.mario.assistant.application.welfare.WelfareTaskRunner;

import com.mario.assistant.infrastructure.a11y.A11yScreenshot;
import com.mario.assistant.infrastructure.a11y.Gestures;
import com.mario.assistant.infrastructure.a11y.UiActions;
import com.mario.assistant.infrastructure.a11y.UiTreeSource;
import com.mario.assistant.infrastructure.ocr.MlKitTextReader;
import com.mario.assistant.infrastructure.system.DeviceEnvironment;
import com.mario.assistant.infrastructure.ui.Diag;
import com.mario.assistant.infrastructure.ui.RunLog;
import com.mario.assistant.infrastructure.ui.StatusNotifier;

import android.accessibilityservice.AccessibilityService;
import android.app.Notification;
import android.content.pm.ServiceInfo;
import android.view.Display;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;

/**
 * 组合根：把无障碍/截图/手势/OCR 能力装配给任务运行器，并保证同一时刻只跑一个任务。
 * 所有流程都跑在独立工作线程 scanThread——实测（HyperOS/Android 16）主线程会在
 * 跨应用手势切换后静默停摆，流程逻辑全部迁出主线程后不再受其影响。
 */
public final class TaskService extends AccessibilityService implements RunHost {
    private static volatile TaskService instance;
    private HandlerThread scanThread;
    private Handler scanHandler;
    private UiTreeSource trees;
    private UiActions uiActions;
    private Gestures gestures;
    private MlKitTextReader ocr;
    private DeviceEnvironment env;
    private RunLog runLog;
    private StatusNotifier notifier;
    private RunCoordinator coordinator;
    private volatile boolean foregroundActive;

    @Override protected void onServiceConnected() {
        Diag.init(this);
        Diag.i("MarioAdDiag", "onServiceConnected");
        if (scanThread == null) {
            scanThread = new HandlerThread("mario-scan");
            scanThread.start();
            scanHandler = new Handler(scanThread.getLooper());
        }
        instance = this;
        env = new DeviceEnvironment(this, scanHandler);
        notifier = new StatusNotifier(this);
        runLog = new RunLog(this, notifier, () -> foregroundActive);
        trees = new UiTreeSource(this);
        uiActions = new UiActions(this);
        gestures = new Gestures((gesture, callback, handler) ->
                dispatchGesture(gesture, callback, handler), scanHandler);
        ocr = new MlKitTextReader(new A11yScreenshot(
                (executor, callback) -> takeScreenshot(Display.DEFAULT_DISPLAY, executor, callback),
                scanHandler), scanHandler);
        coordinator = new RunCoordinator(this);
    }
    static TaskService connected() { return instance; }
    void arm() {
        if (scanHandler == null || coordinator == null) { save("识别线程未就绪，请稍后重试。"); return; }
        scanHandler.post(() -> coordinator.start(new ForestTaskRunner(ForestTaskRunner.Mode.NORMAL)));
    }
    /** 森林能量：收自己树上/边上的气泡，再逐个好友「一键收」。 */
    void armEnergy() {
        if (scanHandler == null || coordinator == null) { save("识别线程未就绪，请稍后重试。"); return; }
        scanHandler.post(() -> coordinator.start(new ForestEnergyRunner()));
    }
    /** 森林庄园（蚂蚁庄园）：饲料任务、收蛋、喂食与捐蛋，单独按钮与调试桥触发。 */
    void armForestManor() {
        if (scanHandler == null || coordinator == null) { save("识别线程未就绪，请稍后重试。"); return; }
        scanHandler.post(() -> coordinator.start(
                new com.mario.assistant.application.forest.ManorTaskRunner()));
    }
    /** 森林农场（芭芭农场）：施肥领里程碑与任务列表白名单，单独按钮与调试桥触发。 */
    void armForestFarm() {
        if (scanHandler == null || coordinator == null) { save("识别线程未就绪，请稍后重试。"); return; }
        scanHandler.post(() -> coordinator.start(
                new com.mario.assistant.application.forest.FarmTaskRunner()));
    }
    void inspectReading() {
        if (scanHandler == null || coordinator == null) { save("识别线程未就绪，请稍后重试。"); return; }
        save("准备识别起点福利中心。");
        scanHandler.post(() -> {
            // 只停森林流程；前台服务保持（识别流程自身的冻结豁免依赖它）
            coordinator.detach();
            coordinator.start(new WelfareTaskRunner());
        });
    }
    /** 每日签到：按名单逐个 APP 自动签到，单个失败跳过继续。 */
    void armCheckin() {
        if (scanHandler == null || coordinator == null) { save("识别线程未就绪，请稍后重试。"); return; }
        scanHandler.post(() -> coordinator.start(new DailyCheckinRunner()));
    }
    /** 一键自动化：每日签到 → 起点任务 → 森林能量 → 森林任务，前一个收尾后自动接续。 */
    void armAutomation() {
        if (scanHandler == null || coordinator == null) { save("识别线程未就绪，请稍后重试。"); return; }
        save("一键自动化：每日签到 → 起点任务 → 森林能量 → 森林任务。");
        scanHandler.post(() -> coordinator.startChain(
                new DailyCheckinRunner(),
                new WelfareTaskRunner(),
                new ForestEnergyRunner(),
                new ForestTaskRunner(ForestTaskRunner.Mode.NORMAL)));
    }
    void cancel() {
        if (scanHandler != null) scanHandler.post(() -> coordinator.stop("已停止。"));
        else save("已停止。");
    }
    /** 主界面 HUD：是否有试运行在进行。 */
    boolean busy() { return coordinator != null && coordinator.busy(); }
    /**
     * 实测（HyperOS/Android 16）：点击广告跳转第三方应用后，本进程会被 MIUI Daemon
     * 直接通过 cgroup v2 冻结（/sys/fs/cgroup/.../cgroup.freeze=1，AOSP 的
     * dumpsys isFrozen 仍显示 false），扫描循环、回调、落盘全部停摆。
     * 用户启动试运行时升级为前台服务（带实时状态通知），使进程获得冻结豁免。
     */
    private void startRunForeground() {
        notifier.ensureChannel();
        Notification notification = notifier.build("任务试运行进行中");
        try {
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                startForeground(StatusNotifier.NOTIFICATION_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(StatusNotifier.NOTIFICATION_ID, notification);
            }
            foregroundActive = true;
            Diag.i("MarioAdDiag", "startForeground ok");
        } catch (RuntimeException e) {
            Diag.i("MarioAdDiag", "startForeground failed: " + e.getMessage());
        }
    }
    private void stopRunForeground() {
        if (!foregroundActive) return;
        foregroundActive = false;
        stopForeground(true);
        Diag.i("MarioAdDiag", "stopForeground");
    }
    /** 仅调试桥使用：直接进入恢复流程，验证从支付宝内页/背包回到奖励页。 */
    boolean debugForestRecover() {
        if (scanHandler == null || coordinator == null) return false;
        scanHandler.post(() -> coordinator.start(new ForestTaskRunner(ForestTaskRunner.Mode.DEBUG_RECOVER)));
        return true;
    }
    /** 仅调试桥使用：模拟进入「找能量」页后的浏览阶段，验证「一键收」识别。 */
    boolean debugForestCollect() {
        if (scanHandler == null || coordinator == null) return false;
        scanHandler.post(() -> coordinator.start(new ForestTaskRunner(ForestTaskRunner.Mode.DEBUG_COLLECT)));
        return true;
    }
    /** 仅调试桥使用：停在森林寻宝页时直接验证签到/逛逛/抽奖子流程。 */
    boolean debugForestTreasure() {
        if (scanHandler == null || coordinator == null) return false;
        scanHandler.post(() -> coordinator.start(new ForestTaskRunner(ForestTaskRunner.Mode.DEBUG_TREASURE)));
        return true;
    }
    /** 仅调试桥使用：在扫描线程抓取当前窗口无障碍节点与 OCR 行写入 logcat（取证用，不执行点击）。 */
    boolean debugDumpScreen() {
        if (scanHandler == null) return false;
        scanHandler.post(() -> {
            com.mario.assistant.infrastructure.a11y.UiTree tree = trees.capture();
            Diag.i("MarioAdDiag", "dump begin pkg=" + tree.packageName + " w=" + tree.width + " h=" + tree.height
                    + " nodes=" + tree.nodes.size());
            for (com.mario.assistant.domain.model.UiNode n : tree.nodes) {
                if (!n.visible || !n.hasBounds()) continue;
                String text = n.text == null ? "" : n.text.replace("\n", " ").trim();
                if (text.isEmpty() && !n.clickable && !n.scrollable) continue;
                Diag.i("MarioAdDiag", "dump-node " + text + " [" + n.left + "," + n.top + "-" + n.right + "," + n.bottom
                        + "]" + (n.clickable ? " click" : "") + (n.scrollable ? " scroll" : "")
                        + " clip=" + n.clipTop + ".." + n.clipBottom);
            }
            if (ocr.busy()) { Diag.i("MarioAdDiag", "dump ocr busy"); return; }
            ocr.recognize(boxes -> {
                StringBuilder sb = new StringBuilder("dump-ocr count=" + (boxes == null ? -1 : boxes.size()));
                if (boxes != null) {
                    for (com.mario.assistant.domain.model.TextBlock b : boxes) {
                        sb.append(" | ").append(b.text).append("@").append(b.left).append(",").append(b.top)
                                .append("-").append(b.right).append(",").append(b.bottom);
                    }
                }
                Diag.i("MarioAdDiag", sb.toString());
            }, error -> Diag.i("MarioAdDiag", "dump ocr fail=" + error));
        });
        return true;
    }
    @Override public long now() { return SystemClock.elapsedRealtime(); }
    @Override public Handler handler() { return scanHandler; }
    @Override public DeviceEnvironment env() { return env; }
    @Override public UiTreeSource trees() { return trees; }
    @Override public UiActions uiActions() { return uiActions; }
    @Override public Gestures gestures() { return gestures; }
    @Override public MlKitTextReader ocr() { return ocr; }
    @Override public RunLog log() { return runLog; }
    @Override public void startForeground() { startRunForeground(); }
    @Override public void stopForeground() { stopRunForeground(); }
    private void save(String result) {
        runLog.save(result);
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        // 服务不按包名过滤事件：只记录前台窗口切换的包名（不读取任何窗口内容），
        // 供广告详情/第三方应用阶段判断前台，无需同步遍历陌生应用的窗口树。
        env.onWindowEvent(event);
    }
    @Override public void onInterrupt() {
        // 该回调可能在手势跨应用窗口切换时由系统触发且不代表能力被收回；
        // 只记录不停机，真实能力丧失由后续截图/手势失败的兜底路径如实停止。
        Diag.i("MarioAdDiag", "onInterrupt");
    }
    @Override public void onDestroy() {
        Diag.i("MarioAdDiag", "onDestroy");
        if (scanHandler != null) {
            if (coordinator != null) coordinator.detach();
        }
        if (ocr != null) ocr.close();
        if (scanThread != null) scanThread.quitSafely();
        if (instance == this) instance = null;
        super.onDestroy();
    }
}
