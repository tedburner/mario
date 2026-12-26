package com.mario.assistant;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.mario.assistant.domain.checkin.CheckinApp;
import com.mario.assistant.domain.checkin.CheckinApps;
import com.mario.assistant.domain.checkin.CheckinPolicy;
import com.mario.assistant.domain.model.TextBlock;
import com.mario.assistant.domain.model.UiNode;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class CheckinPolicyTest {
    private static final int W = 1080;
    private static final int H = 2400;

    private static TextBlock box(String text, int left, int top, int right, int bottom) {
        return new TextBlock(text, left, top, right, bottom);
    }

    @Test public void homeEntryRequiresUniqueExactMatch() {
        TextBlock entry = box("签到福利", 100, 800, 400, 880);
        assertEquals(entry, CheckinPolicy.findHomeEntry(Arrays.asList(entry), "签到福利"));
        TextBlock spaced = box("签到 福利", 100, 800, 400, 880);
        assertEquals(spaced, CheckinPolicy.findHomeEntry(Arrays.asList(spaced), "签到福利"));
        assertNull(CheckinPolicy.findHomeEntry(Arrays.asList(entry,
                box("签到福利", 100, 1200, 400, 1280)), "签到福利"));
        assertNull(CheckinPolicy.findHomeEntry(Arrays.asList(box("签到福利中心", 100, 800, 400, 880)), "签到福利"));
        assertNull(CheckinPolicy.findHomeEntry(null, "签到福利"));
    }

    @Test public void popupActionPrefersLongerLabelInMiddleBand() {
        TextBlock title = box("签到", 400, 700, 680, 780);
        TextBlock button = box("立即签到", 340, 1300, 740, 1400);
        assertEquals(button, CheckinPolicy.findPopupAction(Arrays.asList(title, button), W, H));
        // 顶部状态栏/底部导航里的文案不算弹窗按钮
        assertNull(CheckinPolicy.findPopupAction(Arrays.asList(box("立即签到", 340, 100, 740, 200)), W, H));
        assertNull(CheckinPolicy.findPopupAction(Arrays.asList(box("立即签到", 340, 2300, 740, 2390)), W, H));
        assertNull(CheckinPolicy.findPopupAction(new ArrayList<>(), W, H));
    }

    @Test public void popupActionReachesBottomOfEchargePopup() {
        // 真机 E充站 1200x2670：弹窗「立即签到」bounds 124,2442-1076,2592，底边在 97.1%
        TextBlock bottom = box("立即签到", 124, 2442, 1076, 2592);
        assertEquals(bottom, CheckinPolicy.findPopupAction(Arrays.asList(bottom), 1200, 2670));
        // 但首页右上角「签到」入口在 15% 以上，仍不能被当成弹窗按钮
        assertNull(CheckinPolicy.findPopupAction(Arrays.asList(box("签到", 1010, 200, 1130, 300)), 1200, 2670));
    }

    @Test public void todayCellIsOnlyMiddleBandAndUnique() {
        TextBlock today = box("今天", 405, 1303, 503, 1348);
        assertEquals(today, CheckinPolicy.findTodaySign(Arrays.asList(today), 1200, 2670));
        // 顶栏标题/底部广告里的「今天」不算签到格
        assertNull(CheckinPolicy.findTodaySign(Arrays.asList(box("今天", 100, 100, 200, 180)), 1200, 2670));
        // 同屏两个「今天」→ 歧义放弃
        assertNull(CheckinPolicy.findTodaySign(Arrays.asList(today,
                box("今天", 600, 1303, 700, 1348)), 1200, 2670));
        assertNull(CheckinPolicy.findTodaySign(Arrays.asList(box("明天", 405, 1303, 503, 1348)), 1200, 2670));
        assertNull(CheckinPolicy.findTodaySign(null, 1200, 2670));
    }

    @Test public void popupActionAmbiguousLabelFallsThrough() {
        // 两个「签到」（标题+图标）歧义：没有更长文案时放弃，交由标签路径
        assertNull(CheckinPolicy.findPopupAction(Arrays.asList(
                box("签到", 400, 700, 680, 780),
                box("签到", 400, 1300, 680, 1380)), W, H));
        // 但同屏有唯一「立即签到」时仍优先它
        TextBlock button = box("立即签到", 340, 1500, 740, 1600);
        assertEquals(button, CheckinPolicy.findPopupAction(Arrays.asList(
                box("签到", 400, 700, 680, 780),
                box("签到", 400, 1300, 680, 1380), button), W, H));
    }

    @Test public void tabOnlyInBottomBand() {
        TextBlock tab = box("我", 900, 2280, 980, 2360);
        assertEquals(tab, CheckinPolicy.findTab(Arrays.asList(tab), "我", W, H));
        assertNull(CheckinPolicy.findTab(Arrays.asList(box("我", 900, 1000, 980, 1080)), "我", W, H));
        assertNull(CheckinPolicy.findTab(Arrays.asList(tab, box("我", 100, 2280, 180, 2360)), "我", W, H));
        assertNull(CheckinPolicy.findTab(Arrays.asList(tab), null, W, H));
    }

    @Test public void tabEntryOnlyTopRight() {
        TextBlock entry = box("签到", 950, 120, 1050, 200);
        assertEquals(entry, CheckinPolicy.findTabEntry(Arrays.asList(entry), "签到", W, H));
        // 左半屏不算右上角入口
        assertNull(CheckinPolicy.findTabEntry(Arrays.asList(box("签到", 100, 120, 200, 200)), "签到", W, H));
        // 超出顶栏带不算
        assertNull(CheckinPolicy.findTabEntry(Arrays.asList(box("签到", 950, 600, 1050, 680)), "签到", W, H));
        assertNull(CheckinPolicy.findTabEntry(Arrays.asList(entry,
                box("签到", 800, 120, 900, 200)), "签到", W, H));
    }

    @Test public void tabEntryToleratesIconPrefixButNotPromoSuffix() {
        // 真机比亚迪把日历图标 OCR 成前缀「6签到」，应容忍
        TextBlock icon = box("6签到", 950, 120, 1050, 200);
        assertEquals(icon, CheckinPolicy.findTabEntry(Arrays.asList(icon), "签到", W, H));
        // 但推广后缀不能靠去噪混进来：「签到VIP」不是签到入口
        assertNull(CheckinPolicy.findTabEntry(Arrays.asList(box("签到VIP", 950, 120, 1050, 200)), "签到", W, H));
        assertNull(CheckinPolicy.findTabEntry(Arrays.asList(box("签到领红包", 950, 120, 1050, 200)), "签到", W, H));
        // 图标前缀 + 裸文案同屏 → 歧义放弃
        assertNull(CheckinPolicy.findTabEntry(Arrays.asList(icon, box("签到", 800, 120, 900, 200)), "签到", W, H));
        assertNull(CheckinPolicy.findTabEntry(Arrays.asList(box("6", 950, 120, 1050, 200)), "签到", W, H));
    }

    @Test public void tabEntryToleratesCjkMisreadPrefix() {
        // 真机比亚迪 11-16~12-02 的入口 OCR 从未读成精确「签到」：
        // 白签到 35 帧、日签到 35 帧、自签到 31 帧、自已签到 2 帧，全部要能点到。
        for (String text : new String[]{"白签到", "日签到", "自签到", "自已签到", "6签到"}) {
            TextBlock entry = box(text, 951, 382, 1109, 427);
            assertEquals(text, entry, CheckinPolicy.findTabEntry(Arrays.asList(entry), "签到", 1200, 2670));
        }
        // 前导超过两个字仍不匹配，避免把整句话当入口
        assertNull(CheckinPolicy.findTabEntry(Arrays.asList(
                box("今日已签到", 951, 382, 1109, 427)), "签到", 1200, 2670));
        // 同带内出现两个变体 → 歧义放弃
        assertNull(CheckinPolicy.findTabEntry(Arrays.asList(
                box("白签到", 951, 382, 1109, 427),
                box("日签到", 800, 382, 900, 427)), "签到", 1200, 2670));
    }

    @Test public void actionPrefersPriorityOrderAndUniqueness() {
        TextBlock go = box("去签到", 340, 1300, 740, 1400);
        TextBlock plain = box("签到", 340, 1600, 740, 1700);
        assertEquals(go, CheckinPolicy.findAction(Arrays.asList(plain, go)));
        TextBlock immediate = box("立即签到", 340, 1300, 740, 1400);
        assertEquals(immediate, CheckinPolicy.findAction(Arrays.asList(plain, go, immediate)));
        // 同一文案两个候选 → 歧义，落到下一优先级
        assertEquals(plain, CheckinPolicy.findAction(Arrays.asList(plain, go,
                box("去签到", 340, 1800, 740, 1900))));
        assertNull(CheckinPolicy.findAction(Arrays.asList(box("签到领红包", 340, 1300, 740, 1400))));
        assertNull(CheckinPolicy.findAction(null));
    }

    @Test public void doneMarkersAreContainsMatch() {
        assertTrue(CheckinPolicy.isDone(Arrays.asList(box("今日已签到", 100, 100, 400, 180))));
        assertTrue(CheckinPolicy.isDone(Arrays.asList(box("签到成功", 100, 100, 400, 180))));
        // 真机 OCR 形近字误读：签到戌功 仍应认作完成
        assertTrue(CheckinPolicy.isDone(Arrays.asList(box("签到戌功", 100, 100, 400, 180))));
        assertFalse(CheckinPolicy.isDone(Arrays.asList(box("签到领红包", 100, 100, 400, 180))));
        assertTrue(CheckinPolicy.isDone(Arrays.asList(box("明日再来", 100, 100, 400, 180))));
        assertTrue(CheckinPolicy.isDone(Arrays.asList(box("明天再来", 100, 100, 400, 180))));
        assertFalse(CheckinPolicy.isDone(Arrays.asList(box("签到", 100, 100, 400, 180))));
        assertFalse(CheckinPolicy.isDone(Arrays.asList(box("立即签到", 100, 100, 400, 180))));
        assertFalse(CheckinPolicy.isDone(null));
        List<TextBlock> withNull = new ArrayList<>();
        withNull.add(null);
        withNull.add(box("已签到", 100, 100, 400, 180));
        assertTrue(CheckinPolicy.isDone(withNull));
    }

    /** 真机 12-11 RQrun：成功页被 OCR 读成繁体「簽到成功」「已簽到」，只认简体会把签成的报成未确认。 */
    @Test public void doneMarkersTolerateTraditionalGlyphs() {
        assertTrue(CheckinPolicy.isDone(Arrays.asList(box("簽到成功", 487, 1395, 704, 1456))));
        assertTrue(CheckinPolicy.isDone(Arrays.asList(box("已簽到", 100, 100, 400, 180))));
        assertTrue(CheckinPolicy.isDone(Arrays.asList(box("簽到戌功", 100, 100, 400, 180))));
        assertFalse(CheckinPolicy.isDone(Arrays.asList(box("簽到领红包", 100, 100, 400, 180))));
    }

    /**
     * 真机 12-14 E充站：点「立即签到」后直接弹「恭喜您获得: 3点充电服务费抵用券」，没有「签到成功」字样。
     * 这是「点过动作之后」的完成证据，但不能单独算作「今日已签到」。
     */
    @Test public void rewardPopupCountsOnlyAfterTap() {
        List<TextBlock> popup = Arrays.asList(box("恭喜您获得:", 106, 927, 647, 1024),
                box("3点充电服务费抵用券*1张", 394, 1507, 807, 1541), box("好的", 550, 1943, 655, 1992));
        assertFalse(CheckinPolicy.isDone(popup));
        assertTrue(CheckinPolicy.isRewardAfterTap(popup));
        assertFalse(CheckinPolicy.isRewardAfterTap(Arrays.asList(box("今日已签到", 100, 100, 400, 180))));
        assertFalse(CheckinPolicy.isRewardAfterTap(null));
    }

    /**
     * 真机 12-26 比亚迪新年主题：底栏只有图标，5 个可点区域既无 text 也无 content-desc（bounds 取自当天的树），
     * 文字找不到时按结构兜底点最右一个（「我的」，真机点击 (1038,2491) 进入「我的」页）。
     * 不是一排相邻的标签就不点。
     */
    @Test public void unlabeledTabBarFallsBackToRightmostTab() {
        int w = 1200, h = 2670;
        int[] xs = {52, 271, 490, 710, 929};
        List<UiNode> tabs = new ArrayList<>();
        for (int i = 0; i < xs.length; i++) {
            tabs.add(new UiNode(i + 1, "", xs[i], 2391, xs[i] + 219, 2592, true, true));
        }
        // 同一屏带内的其他可点区域：带文字的、宽度超过标签的，都不参与
        tabs.add(new UiNode(6, "充电服务", 52, 2379, 581, 2574, true, true));
        tabs.add(new UiNode(7, "", 52, 2613, 581, 2670, true, true));
        TextBlock last = CheckinPolicy.unlabeledLastTab(tabs, "我的", w, h);
        assertEquals("我的", last.text);
        assertEquals(929, last.left);
        assertEquals(2391, last.top);
        assertEquals(1148, last.right);
        assertEquals(2592, last.bottom);

        // 不足 3 个相邻标签：不点
        assertNull(CheckinPolicy.unlabeledLastTab(tabs.subList(0, 2), "我的", w, h));
        // 抽掉中间两个：左右两段之间断开一大截，不是同一条底栏
        tabs.remove(3);
        tabs.remove(2);
        assertNull(CheckinPolicy.unlabeledLastTab(tabs, "我的", w, h));
        assertNull(CheckinPolicy.unlabeledLastTab(null, "我的", w, h));
    }

    @Test public void registryOrderAndSpecs() {
        List<CheckinApp> apps = CheckinApps.all();
        assertEquals(3, apps.size());
        assertEquals("RQrun", apps.get(0).name);
        assertEquals("cn.runningquotient.rq", apps.get(0).packageName);
        assertEquals("签到福利", apps.get(0).homeEntry);
        assertFalse(apps.get(0).popupFirst);
        assertNull(apps.get(0).tab);

        assertEquals("E充站", apps.get(1).name);
        assertEquals("cn.charge", apps.get(1).packageName);
        assertTrue(apps.get(1).popupFirst);
        assertEquals("签到", apps.get(1).homeEntry);
        assertNull(apps.get(1).tab);
        assertTrue(apps.get(1).tapToday);

        assertEquals("比亚迪", apps.get(2).name);
        assertEquals("com.byd.aeri.caranywhere", apps.get(2).packageName);
        assertFalse(apps.get(2).popupFirst);
        assertEquals("我的", apps.get(2).tab);
        assertEquals("签到", apps.get(2).tabEntry);
        assertFalse(apps.get(2).tapToday);
    }
}