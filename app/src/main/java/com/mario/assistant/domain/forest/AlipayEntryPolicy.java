package com.mario.assistant.domain.forest;

import com.mario.assistant.domain.model.UiNode;
import java.util.List;

/** 支付宝首页宫格小程序入口定位（纯 JVM）：避开消息流里的同名文本行。 */
public final class AlipayEntryPolicy {
    private AlipayEntryPolicy() { }

    public static boolean isAlipayHome(List<UiNode> nodes) {
        boolean scan = false, pay = false;
        if (nodes == null) return false;
        for (UiNode n : nodes) {
            if (n == null || !n.visible || n.text == null) continue;
            if (n.text.contains("扫一扫")) scan = true;
            if (n.text.contains("收付款")) pay = true;
        }
        return scan && pay;
    }

    /**
     * 找宫格里的精确同名入口节点。真机 2026-12-31：宫格「芭芭农场」随顶部横幅高度在
     * y=1093～1314 间移动，而消息盒子里的「芭芭农场」在 y≈2066，用 <65% 屏高隔离。
     */
    public static UiNode findHomeIcon(List<UiNode> nodes, String label, int height) {
        if (nodes == null || height <= 0) return null;
        UiNode best = null;
        for (UiNode n : nodes) {
            if (n == null || !n.visible || !n.hasBounds() || n.text == null) continue;
            if (!label.equals(n.text.replace(" ", "").trim())) continue;
            if (n.centerY() >= height * 65 / 100) continue;
            if (best == null || n.centerY() < best.centerY()) best = n;
        }
        return best;
    }
}
