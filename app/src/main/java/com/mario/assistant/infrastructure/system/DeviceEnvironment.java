package com.mario.assistant.infrastructure.system;

import com.mario.assistant.infrastructure.ui.Diag;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.util.DisplayMetrics;
import android.os.Handler;
import android.view.accessibility.AccessibilityEvent;

/** 设备环境：前台包名、已安装应用、启动应用、屏幕尺寸、系统返回/主页。 */
public final class DeviceEnvironment {
    public static final String ALIPAY = "com.eg.android.AlipayGphone";
    public static final String QIDIAN = "com.qidian.QDReader";
    /**
     * 回桌面后隔多久再拉起目标应用。实测（小米 15 / HyperOS）：startActivity 紧跟在
     * GLOBAL_ACTION_HOME 之后发出会被系统静默丢弃——真机 12-03 起森林恢复 81 次「已唤起」里
     * 21 次支付宝没到前台，只能等 8 秒后的兜底再唤起一次；起点恢复同样在桌面停留 12 秒，
     * 而桌面稳定后的第二次唤起 0.35 秒就到前台。留出桌面动画时间再启动。
     */
    public static final long HOME_LAUNCH_DELAY_MS = 1500;

    private final AccessibilityService service;
    private final Handler handler;
    private volatile String foregroundPkg;

    public DeviceEnvironment(AccessibilityService service, Handler handler) {
        this.service = service;
        this.handler = handler;
    }

    public void onWindowEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence pkg = event.getPackageName();
        if (pkg == null || pkg.length() == 0) return;
        String next = pkg.toString();
        if (isSystemOverlay(next)) {
            // 通知栏/音量面板等系统浮层不是广告落地页，不能覆盖真正的应用前台记录。
            Diag.i("MarioAdDiag", "overlay=" + next + " cls=" + event.getClassName());
            return;
        }
        if (!next.equals(foregroundPkg)) {
            Diag.i("MarioAdDiag", "foreground=" + next + " cls=" + event.getClassName());
        }
        foregroundPkg = next;
    }

    public String foreground() {
        return foregroundPkg == null ? "" : foregroundPkg;
    }

    public void resetForeground() {
        foregroundPkg = null;
    }

    public boolean isInstalled(String pkg) {
        try {
            service.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    public boolean launch(String pkg, boolean fresh) {
        Intent intent = service.getPackageManager().getLaunchIntentForPackage(pkg);
        if (intent == null) return false;
        try {
            int flags = Intent.FLAG_ACTIVITY_NEW_TASK;
            flags |= fresh ? Intent.FLAG_ACTIVITY_CLEAR_TASK : Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED;
            intent.addFlags(flags);
            service.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 把已有任务栈唤到前台，不改动栈内页面（广告返回起点时使用）。 */
    public boolean reopen(String pkg) {
        Intent intent = service.getPackageManager().getLaunchIntentForPackage(pkg);
        if (intent == null) return false;
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            service.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 回桌面，桌面动画结束后再按 {@link #launch} 的语义拉起应用；见 {@link #HOME_LAUNCH_DELAY_MS}。 */
    public boolean homeThenLaunch(String pkg, boolean fresh) {
        Intent intent = service.getPackageManager().getLaunchIntentForPackage(pkg);
        if (intent == null) return false;
        int flags = Intent.FLAG_ACTIVITY_NEW_TASK;
        flags |= fresh ? Intent.FLAG_ACTIVITY_CLEAR_TASK : Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED;
        intent.addFlags(flags);
        return homeThenStart(intent, pkg);
    }

    /** 回桌面，桌面动画结束后再按 {@link #reopen} 的语义唤起已有任务栈。 */
    public boolean homeThenReopen(String pkg) {
        Intent intent = service.getPackageManager().getLaunchIntentForPackage(pkg);
        if (intent == null) return false;
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return homeThenStart(intent, pkg);
    }

    /**
     * 返回值只表示「有启动入口、已回桌面、已安排启动」；应用是否真到前台由调用方按前台包名确认，
     * 延迟启动失败时原有的「未到前台则再唤起」兜底照常生效。
     */
    private boolean homeThenStart(Intent intent, String pkg) {
        // 与原调用点一致：Home 的返回值不作为失败条件（它为 false 时旧代码也照样拉起）。
        home();
        handler.postDelayed(() -> {
            try {
                service.startActivity(intent);
            } catch (RuntimeException e) {
                Diag.i("MarioAdDiag", "home-then-launch failed pkg=" + pkg + ": " + e.getMessage());
            }
        }, HOME_LAUNCH_DELAY_MS);
        Diag.i("MarioAdDiag", "home-then-launch pkg=" + pkg + " in " + HOME_LAUNCH_DELAY_MS + "ms");
        return true;
    }

    public boolean canDrawOverlays() {
        return android.provider.Settings.canDrawOverlays(service);
    }

    public int screenWidth() {
        DisplayMetrics metrics = service.getResources().getDisplayMetrics();
        return metrics.widthPixels;
    }

    public int screenHeight() {
        DisplayMetrics metrics = service.getResources().getDisplayMetrics();
        return metrics.heightPixels;
    }

    public boolean back() {
        return service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
    }

    public boolean home() {
        return service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
    }

    public static boolean isSystemOverlay(String pkg) {
        return "com.android.systemui".equals(pkg) || "miui.systemui.plugin".equals(pkg);
    }

    public static boolean isAppMarket(String pkg) {
        return "com.xiaomi.market".equals(pkg) || "com.android.vending".equals(pkg)
                || "com.huawei.appmarket".equals(pkg) || "com.oppo.market".equals(pkg)
                || "com.vivo.appstore".equals(pkg) || "com.tencent.android.qqdownloader".equals(pkg)
                || "com.qihoo.appstore".equals(pkg) || "com.baidu.appsearch".equals(pkg)
                || "com.wandoujia.phoenix2".equals(pkg);
    }
}
