package com.mario.assistant;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.mario.assistant.domain.safety.ActionGuard;

import org.junit.Test;

public class ActionGuardTest {
    @Test public void taskRowAllowsBrowseAndClaim() {
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.TASK_ROW, "逛一逛").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.TASK_ROW, "立即领取").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.TASK_ROW, "去完成").allowed);
    }

    @Test public void taskRowRejectsTradeAndInstall() {
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.TASK_ROW, "去购买").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.TASK_ROW, "立即下单").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.TASK_ROW, "确认支付").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.TASK_ROW, "下载APP").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.TASK_ROW, "安装应用").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.TASK_ROW, "投保领保障").allowed);
    }

    @Test public void adPromptAllowsAnyCopyExceptInstall() {
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.AD_PROMPT, "立即抢购").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.AD_PROMPT, "了解详情").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.AD_PROMPT, "立即下载").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.AD_PROMPT, "安装应用").allowed);
    }

    @Test public void signinOnlyAllowsSigninButton() {
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.SIGNIN, "立即签到").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.SIGNIN, "立即预订").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.SIGNIN, "领取优惠券").allowed);
    }

    @Test public void energyPageOnlyAllowsCollectAll() {
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.ENERGY_PAGE, "一键收").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.ENERGY_PAGE, "一键浇水").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.ENERGY_PAGE, "送道具").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.ENERGY_PAGE, "留言").allowed);
    }

    @Test public void dialogOnlyAllowsKnownButtons() {
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.DIALOG, "知道了").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.DIALOG, "关闭").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.DIALOG, "立即抽奖").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.DIALOG, "收下奖励").allowed);
        // 真机 11-28：寻宝页「消耗活力值兑抽奖机会」确认弹窗的确认按钮。
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.DIALOG, "确认兑换").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.DIALOG, "去购买").allowed);
        // 真机 OCR 把相邻文案并进按钮行时必须拒绝，交由节点精确文本兜底（见 DialogDismissPolicy）。
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.DIALOG, "10(0知道了8)8点").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.DIALOG, "10t0知道了8)8点").allowed);
    }

    @Test public void taskRowAllowsTreasureExchangeEntry() {
        // 寻宝页「消耗活力值得机会」行的入口按钮：兑换不在交易禁止清单（不下单/不支付，只花活力值换抽奖机会）。
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.TASK_ROW, "去兑换").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.TASK_ROW, "去逛逛").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.TASK_ROW, "马上玩").allowed);
    }

    @Test public void claimSurfaceOnlyAllowsClaimLabels() {
        // 签到完成后起点把任务行按钮换成「领奖励」，只允许这类领取入口。
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.CLAIM, "领奖励").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.CLAIM, "领取奖励").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.CLAIM, "去完成").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.CLAIM, "领积分").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.CLAIM, "去购买").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.CLAIM, "").allowed);
    }

    @Test public void manorDonateOnlyAllowsEggDonationNeverMoney() {
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.MANOR_DONATE, "去捐蛋").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.MANOR_DONATE, "立即捐蛋").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.MANOR_DONATE, "去捐款").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.MANOR_DONATE, "立即捐款").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.MANOR_DONATE, "确认支付").allowed);
    }

    @Test public void manorTaskAndFarmTaskWhitelists() {
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.MANOR_TASK, "去答题").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.MANOR_TASK, "去完成").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.MANOR_TASK, "领取90克饲料").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.MANOR_TASK, "去领取饲料").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.MANOR_TASK, "答题选项").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.MANOR_TASK, "去看看").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.MANOR_TASK, "立即购买").allowed);

        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.FARM_TASK, "去完成").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.FARM_TASK, "领取").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.FARM_TASK, "立即领肥").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.FARM_TASK, "立即领取").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.FARM_TASK, "施肥").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.FARM_TASK, "刷新试试").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.FARM_TASK, "一键施肥5次").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.FARM_TASK, "一键施肥").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.FARM_TASK, "去下单").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.FARM_TASK, "任意充值").allowed);
    }

    @Test public void navigationRejectsTradeAndAcceptsEntry() {
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.NAVIGATION, "蚂蚁森林").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.NAVIGATION, "福利中心").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.NAVIGATION, "开通会员").allowed);
    }

    @Test public void checkinOnlyAllowsKnownExactLabels() {
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.CHECKIN, "签到").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.CHECKIN, "立即签到").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.CHECKIN, "去签到").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.CHECKIN, "签到福利").allowed);
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.CHECKIN, "立即 签到").allowed);
        // 日历型签到页（E充站）只放行「今天」格
        assertTrue(ActionGuard.evaluate(ActionGuard.Surface.CHECKIN, "今天").allowed);
        // 同屏推广与交易类文案一律拒绝
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.CHECKIN, "签到领红包").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.CHECKIN, "签到充值").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.CHECKIN, "今天充值").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.CHECKIN, "明日再来").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.CHECKIN, "下载").allowed);
        assertFalse(ActionGuard.evaluate(ActionGuard.Surface.CHECKIN, "").allowed);
    }
}
