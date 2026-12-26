package com.mario.assistant.domain.forest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 森林奖励页的任务台账：按标题记录「已完成 / 未确认 / 领取失败次数」。
 *
 * <p>替代原来用全局点击次数当进展代理的做法——一条浏览任务天然消耗「浏览 + 领取」两次点击，
 * 用总次数设上限会把「还没做完」误判成「做完了」。这里只回答两个问题：
 * 这条任务是否已经有结论、领取要不要再试一次。</p>
 */
public final class ForestTaskProgress {
    /** 领取点击后行仍可点，最多再试这么多次，超限按「未确认」收尾，不再空转。 */
    public static final int MAX_CLAIM_FAILURES = 2;
    /**
     * 浏览后行仍是「去看看」：玩一玩类小游戏允许再浏览这么多次。
     * 真机 11-25 首次浏览（默认 10 秒）不够、按钮没变；11-27 同一行第二次停留后变「去抽奖」完成。
     */
    public static final int MAX_BROWSE_FAILURES = 1;
    private static final int SUMMARY_TITLES = 3;

    private final Set<String> done = new LinkedHashSet<>();
    private final Set<String> stuck = new LinkedHashSet<>();
    private final Map<String, Integer> claimFailures = new HashMap<>();
    private final Map<String, Integer> browseFailures = new HashMap<>();
    /** 判完成时行上的按钮文案：用于识别同一标题后来换成了另一种可点任务。 */
    private final Map<String, String> doneCta = new HashMap<>();

    public void markDone(String title) {
        markDone(title, null);
    }

    public void markDone(String title, String cta) {
        if (isBlank(title)) return;
        stuck.remove(title);
        browseFailures.remove(title);
        done.add(title);
        if (isBlank(cta)) doneCta.remove(title);
        else doneCta.put(title, cta);
    }

    public void markStuck(String title) {
        if (isBlank(title)) return;
        done.remove(title);
        doneCta.remove(title);
        stuck.add(title);
    }

    /**
     * 已判完成的标题，行上却换成了另一种可点入口：同一行进入了新的任务阶段。
     * 真机 12-26：「森林广场」按「去看看」做完两轮记完成（ROUNDS_DONE），随后行上变成
     * 「去践行」新任务，台账只按标题结算，整行再也不会执行。同一入口（可重复任务仍挂
     * 「去看看」）返回 false，避免重复任务被反复重开。
     */
    public boolean doneWithDifferentCta(String title, String cta) {
        if (isBlank(title) || isBlank(cta) || !done.contains(title)) return false;
        String settled = doneCta.get(title);
        return settled != null && !settled.equals(cta);
    }

    public boolean isDone(String title) {
        return title != null && done.contains(title);
    }

    public boolean isStuck(String title) {
        return title != null && stuck.contains(title);
    }

    /** 行后来变成了「立即领取 / 去抽奖」：解除未确认，重新纳入执行。 */
    public void clearStuck(String title) {
        if (isBlank(title)) return;
        stuck.remove(title);
    }

    /**
     * 行变成「立即领取 / 去抽奖」等新入口时解除一切结论（含完成时的按钮文案），重新纳入执行。
     *
     * <p>「浏览完行消失」会被记成已完成，但奖励这时往往还没到手——过一会儿行会重新出现，
     * 按钮变成「立即领取」。如果只认 done 状态，这一行就再也不会被点，表现为
     * 「任务都完成了，奖励一直没领」。</p>
     */
    public void clearSettled(String title) {
        if (isBlank(title)) return;
        stuck.remove(title);
        done.remove(title);
        doneCta.remove(title);
        browseFailures.remove(title);
    }

    /** 已有结论的任务不再进入，避免在同一行上反复点击。 */
    public boolean isSettled(String title) {
        return isDone(title) || isStuck(title);
    }

    /** 记一次「点击领取后行仍可点」，返回累计失败次数。 */
    public int recordClaimFailure(String title) {
        if (isBlank(title)) return 0;
        int next = claimFailures.getOrDefault(title, 0) + 1;
        claimFailures.put(title, next);
        return next;
    }

    public int claimFailures(String title) {
        return title == null ? 0 : claimFailures.getOrDefault(title, 0);
    }

    public boolean canRetryClaim(String title) {
        return claimFailures(title) < MAX_CLAIM_FAILURES;
    }

    /** 记一次「浏览后行仍是『去看看』」，返回累计次数。 */
    public int recordBrowseFailure(String title) {
        if (isBlank(title)) return 0;
        int next = browseFailures.getOrDefault(title, 0) + 1;
        browseFailures.put(title, next);
        return next;
    }

    public int browseFailures(String title) {
        return title == null ? 0 : browseFailures.getOrDefault(title, 0);
    }

    public boolean canRetryBrowse(String title) {
        return browseFailures(title) < MAX_BROWSE_FAILURES;
    }

    public int doneCount() {
        return done.size();
    }

    public int stuckCount() {
        return stuck.size();
    }

    public List<String> doneTitles() {
        return new ArrayList<>(done);
    }

    public List<String> stuckTitles() {
        return new ArrayList<>(stuck);
    }

    /** 收尾文案：「完成 3 项；未确认 2 项：A、B」。 */
    public String summary() {
        StringBuilder sb = new StringBuilder("完成 ").append(done.size()).append(" 项");
        if (stuck.isEmpty()) return sb.toString();
        sb.append("；未确认 ").append(stuck.size()).append(" 项：");
        int index = 0;
        for (String title : stuck) {
            if (index >= SUMMARY_TITLES) {
                sb.append(" 等 ").append(stuck.size()).append(" 项");
                break;
            }
            if (index > 0) sb.append('、');
            sb.append(title);
            index++;
        }
        return sb.toString();
    }

    private static boolean isBlank(String text) {
        return text == null || text.trim().isEmpty();
    }
}
