package com.campusoverflow.reputation.application;

import com.campusoverflow.identity.api.IdentityApi;
import com.campusoverflow.identity.api.UserSummary;
import com.campusoverflow.reputation.api.event.ReputationChangedEvent;
import com.campusoverflow.reputation.domain.ReputationAccountRepository;
import com.campusoverflow.shared.event.ProcessedEventStore;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 排行榜：周/月/学期榜来自 Redis ZSET，总榜直接读账户表。 */
@Service
public class LeaderboardService {

    /** 消费端标识，写入 processed_event 的 consumer 列，用于重复投递去重。 */
    static final String CONSUMER = "leaderboard";

    private static final int MAX_LIMIT = 100;
    private static final int ACCOUNT_BATCH_SIZE = 500;
    private static final String UNKNOWN_USER = "未知用户";

    private final LeaderboardStore store;
    private final ReputationAccountRepository accounts;
    private final IdentityApi identity;
    private final ProcessedEventStore processed;
    private final Clock clock;

    public LeaderboardService(LeaderboardStore store, ReputationAccountRepository accounts, IdentityApi identity,
                              ProcessedEventStore processed, Clock clock) {
        this.store = store;
        this.accounts = accounts;
        this.identity = identity;
        this.processed = processed;
        this.clock = clock;
    }

    /**
     * 声誉变化事件 → 三个周期的 ZSET 各加一次增量。
     * 发件箱是<b>至少一次</b>语义，所以先用 {@link ProcessedEventStore} 去重：
     * 同一 eventId 第二次到达时直接跳过，否则改投/重试会把分数加两遍。
     */
    @EventListener
    @Transactional
    public void on(ReputationChangedEvent e) {
        if (!processed.markProcessed(e.eventId(), CONSUMER)) {
            return;
        }
        Instant at = e.occurredAt() == null ? clock.instant() : e.occurredAt();
        store.increment(e.userId(), e.delta(), at);
    }

    /**
     * 排行榜前 N 名。四个周期口径一致：
     * <ul>
     *   <li><b>包含活跃的 0 分用户</b>——只在有过声誉变化时才写 ZSET，若仅读 ZSET，
     *       从没赚过分的新用户会整块消失，榜单看起来像「没活跃过的人不存在」；</li>
     *   <li><b>0 分保留、负分隐藏</b>；</li>
     *   <li><b>同分按 userId 升序</b>，保证分页与断言稳定。</li>
     * </ul>
     * 名次在过滤之后重排，保证「第 1 名」一定是可见的第一条。
     *
     * <p>周期榜仍以 {@code limit} 为上界（{@code ALL} 返回全部活跃用户），
     * 但补齐 0 分用户不能先截断——否则 ZSET 里的前 N 名会挤掉本该上榜的 0 分用户。
     */
    @Transactional(readOnly = true)
    public List<LeaderboardEntryView> top(LeaderboardPeriod period, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        int size = period == LeaderboardPeriod.ALL ? Integer.MAX_VALUE : Math.min(limit, MAX_LIMIT);
        List<UserSummary> activeUsers = identity.findActiveUsers();

        List<LeaderboardStore.Entry> ranked = period == LeaderboardPeriod.ALL
                ? totalBoard(size, activeUsers)
                : periodBoard(period, size, activeUsers).stream()
                        .filter(e -> e.score() >= 0)
                        .sorted(BY_SCORE_DESC_THEN_USER_ID)
                        .limit(size)
                        .toList();
        if (ranked.isEmpty()) {
            return List.of();
        }

        Map<Long, UserSummary> users = activeUsers.stream().collect(java.util.stream.Collectors.toMap(
                UserSummary::id, user -> user, (first, ignored) -> first));
        users.putAll(identity.findUsers(ranked.stream().map(LeaderboardStore.Entry::userId).distinct().toList()));
        List<LeaderboardEntryView> views = new ArrayList<>(ranked.size());
        for (int i = 0; i < ranked.size(); i++) {
            LeaderboardStore.Entry entry = ranked.get(i);
            UserSummary user = users.get(entry.userId());
            views.add(new LeaderboardEntryView(i + 1, entry.userId(),
                    user == null ? UNKNOWN_USER : user.displayName(),
                    user != null && user.verified(),
                    entry.score()));
        }
        return List.copyOf(views);
    }

    /** 同分按 userId 升序，避免依赖 ZSET/Map 的遍历顺序。 */
    private static final Comparator<LeaderboardStore.Entry> BY_SCORE_DESC_THEN_USER_ID =
            Comparator.comparingLong(LeaderboardStore.Entry::score).reversed()
                    .thenComparingLong(LeaderboardStore.Entry::userId);

    /**
     * 周期榜 = ZSET 里有过声誉变化的用户 ∪ 全部活跃用户（缺省 0 分）。
     *
     * <p>ZSET 只存「发生过事件」的人，所以必须并上活跃用户集合才能让 0 分新用户上榜。
     * 但也不能为了补齐就 {@code ZRANGE 0 -1} 全量扫——这里只需要「能进前 size 名」的
     * ZSET 成员：0 分用户全部排在正分之后，因此 ZSET 里取前 size 个正分成员就足够；
     * 取不到那么多说明已覆盖所有会排进榜内的正分条目。
     */
    private List<LeaderboardStore.Entry> periodBoard(LeaderboardPeriod period, int size,
                                                     List<UserSummary> activeUsers) {
        Map<Long, Long> scores = new HashMap<>();
        for (UserSummary user : activeUsers) {
            scores.put(user.id(), 0L);
        }
        // ZSET 里可能还有已注销/禁用用户：他们按真实分数照常参与排名。
        for (LeaderboardStore.Entry entry : store.top(period, clock.instant(), size)) {
            scores.put(entry.userId(), entry.score());
        }
        return scores.entrySet().stream()
                .map(e -> new LeaderboardStore.Entry(e.getKey(), e.getValue()))
                .toList();
    }

    /**
     * 总榜：返回所有活跃用户；分批读取账户分数，无账户记录者按 0 分参与稳定排序。
     * 0 分保留、负分隐藏——负分同样不能因为「账户存在」就混进榜单。
     */
    private List<LeaderboardStore.Entry> totalBoard(int size, List<UserSummary> activeUsers) {
        List<Long> userIds = activeUsers.stream().map(UserSummary::id).toList();
        Map<Long, Integer> scores = new HashMap<>();
        for (int start = 0; start < userIds.size(); start += ACCOUNT_BATCH_SIZE) {
            List<Long> batch = userIds.subList(start, Math.min(start + ACCOUNT_BATCH_SIZE, userIds.size()));
            accounts.findAllByUserId(batch).forEach(account ->
                    scores.putIfAbsent(account.userId(), account.reputation()));
        }
        return activeUsers.stream()
                .map(user -> new LeaderboardStore.Entry(user.id(), scores.getOrDefault(user.id(), 0)))
                .filter(e -> e.score() >= 0)
                .sorted(BY_SCORE_DESC_THEN_USER_ID)
                .limit(size)
                .toList();
    }
}
