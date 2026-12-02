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
     * 周/月/学期榜返回前 N 名；{@code ALL} 返回全部活跃用户并将缺省声誉补为 0 分。
     * 负分不展示，名次在过滤之后重排，保证「第 1 名」一定是可见的第一条。
     */
    @Transactional(readOnly = true)
    public List<LeaderboardEntryView> top(LeaderboardPeriod period, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        int size = period == LeaderboardPeriod.ALL ? Integer.MAX_VALUE : Math.min(limit, MAX_LIMIT);
        List<UserSummary> activeUsers = period == LeaderboardPeriod.ALL ? identity.findActiveUsers() : List.of();
        List<LeaderboardStore.Entry> entries = period == LeaderboardPeriod.ALL
                ? totalBoard(size, activeUsers)
                : store.top(period, clock.instant(), size);

        List<LeaderboardStore.Entry> ranked = entries.stream()
                .filter(e -> e.score() > 0 || (period == LeaderboardPeriod.ALL && e.score() == 0))
                .toList();
        if (ranked.isEmpty()) {
            return List.of();
        }

        Map<Long, UserSummary> users = period == LeaderboardPeriod.ALL
                ? activeUsers.stream().collect(java.util.stream.Collectors.toMap(
                        UserSummary::id, user -> user, (first, ignored) -> first))
                : identity.findUsers(ranked.stream().map(LeaderboardStore.Entry::userId).distinct().toList());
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

    /** 总榜：返回所有活跃用户；分批读取账户分数，无账户记录者按 0 分参与稳定排序。 */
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
                .sorted(Comparator.comparingLong(LeaderboardStore.Entry::score).reversed()
                        .thenComparingLong(LeaderboardStore.Entry::userId))
                .limit(size)
                .toList();
    }
}
