package com.campusoverflow.reputation.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.campusoverflow.identity.api.CourseSummary;
import com.campusoverflow.identity.api.IdentityApi;
import com.campusoverflow.identity.api.UserSummary;
import com.campusoverflow.reputation.api.event.ReputationChangedEvent;
import com.campusoverflow.reputation.domain.ReputationAccount;
import com.campusoverflow.reputation.domain.ReputationAccountRepository;
import com.campusoverflow.shared.event.ProcessedEventStore;
import com.campusoverflow.shared.security.Role;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** 排行榜：事件增量必须「每事件一次」，榜单必须按分数给名次并对齐用户信息。 */
class LeaderboardServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-10T08:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private static ReputationChangedEvent event(String id, long userId, int delta) {
        return new ReputationChangedEvent(id, NOW, userId, delta, 15, "ANSWER_ACCEPTED");
    }

    @Test
    void incrementsStoreOncePerEventAndSkipsDuplicateDelivery() {
        var store = new FakeStore();
        var processed = new FakeProcessed();
        var service = new LeaderboardService(store, new FakeAccounts(Map.of()), new FakeIdentity(Map.of()), processed, CLOCK);

        service.on(event("e1", 7, 15));
        service.on(event("e1", 7, 15)); // 至少一次投递的重复
        service.on(event("e2", 7, -2));

        assertThat(store.increments).containsExactly(new FakeStore.Call(7, 15, NOW), new FakeStore.Call(7, -2, NOW));
        assertThat(processed.marked).containsExactly("e1", "e2");
    }

    @Test
    void weeklyBoardRanksEntriesAndResolvesDisplayNames() {
        var store = new FakeStore();
        store.weekEntries = List.of(new LeaderboardStore.Entry(7, 150), new LeaderboardStore.Entry(8, 90));
        var identity = new FakeIdentity(Map.of(
                7L, new UserSummary(7, "小红", Role.STUDENT, true, "计算机工程学院"),
                8L, new UserSummary(8, "小刚", Role.STUDENT, false, "计算机工程学院")));
        var service = new LeaderboardService(store, new FakeAccounts(Map.of()), identity, new FakeProcessed(), CLOCK);

        List<LeaderboardEntryView> top = service.top(LeaderboardPeriod.WEEK, 10);

        assertThat(top).hasSize(2);
        assertThat(top.get(0)).isEqualTo(new LeaderboardEntryView(1, 7, "小红", true, 150));
        assertThat(top.get(1)).isEqualTo(new LeaderboardEntryView(2, 8, "小刚", false, 90));
    }

    @Test
    void allBoardIncludesActiveZeroUsersFiltersNegativeScoresAndSortsTiesDeterministically() {
        var accounts = new FakeAccounts(new LinkedHashMap<>(Map.of(3L, 40, 4L, 0, 5L, 120, 6L, -5, 7L, 0)));
        var identity = new FakeIdentity(Map.of(
                3L, new UserSummary(3, "甲", Role.STUDENT, false, "计算机工程学院"),
                4L, new UserSummary(4, "乙", Role.STUDENT, false, "计算机工程学院"),
                5L, new UserSummary(5, "王老师", Role.TEACHER, true, "计算机工程学院"),
                6L, new UserSummary(6, "丙", Role.STUDENT, false, "计算机工程学院"),
                7L, new UserSummary(7, "丁", Role.STUDENT, false, "计算机工程学院"),
                8L, new UserSummary(8, "戊", Role.STUDENT, false, "计算机工程学院")));
        var service = new LeaderboardService(new FakeStore(), accounts, identity, new FakeProcessed(), CLOCK);

        List<LeaderboardEntryView> top = service.top(LeaderboardPeriod.ALL, 10);

        assertThat(top).extracting(LeaderboardEntryView::userId).containsExactly(5L, 3L, 4L, 7L, 8L);
        assertThat(top).extracting(LeaderboardEntryView::rank).containsExactly(1, 2, 3, 4, 5);
        assertThat(top).extracting(LeaderboardEntryView::score).containsExactly(120L, 40L, 0L, 0L, 0L);
        assertThat(top).extracting(LeaderboardEntryView::userId).doesNotHaveDuplicates();
    }

    @Test
    void unknownUsersAreShownWithFallbackNameAndNonPositiveLimitReturnsEmpty() {
        var store = new FakeStore();
        store.weekEntries = List.of(new LeaderboardStore.Entry(99, 30));
        var service = new LeaderboardService(store, new FakeAccounts(Map.of()), new FakeIdentity(Map.of()), new FakeProcessed(), CLOCK);

        assertThat(service.top(LeaderboardPeriod.WEEK, 5))
                .containsExactly(new LeaderboardEntryView(1, 99, "未知用户", false, 30));
        assertThat(service.top(LeaderboardPeriod.WEEK, 0)).isEmpty();
        assertThat(service.top(LeaderboardPeriod.WEEK, -1)).isEmpty();
    }

    // ---------- PO 验收口径：week / month / term / all 四个周期行为一致 ----------

    @Test
    void everyPeriodIncludesActiveZeroScoreUsersKeepsZeroAndHidesNegative() {
        for (LeaderboardPeriod period : List.of(LeaderboardPeriod.WEEK, LeaderboardPeriod.MONTH,
                LeaderboardPeriod.TERM, LeaderboardPeriod.ALL)) {
            var store = new FakeStore();
            store.entries = List.of(
                    new LeaderboardStore.Entry(2, 150),   // 高分
                    new LeaderboardStore.Entry(3, 0),     // ZSET 里显式的 0 分
                    new LeaderboardStore.Entry(4, -20),   // 负分必须隐藏
                    new LeaderboardStore.Entry(5, 90));
            var accounts = new FakeAccounts(new LinkedHashMap<>(Map.of(2L, 150, 3L, 0, 4L, -20, 5L, 90, 6L, 0)));
            var identity = new FakeIdentity(new LinkedHashMap<>(Map.of(
                    2L, new UserSummary(2, "乙", Role.STUDENT, false, "计算机工程学院"),
                    3L, new UserSummary(3, "丙", Role.STUDENT, false, "计算机工程学院"),
                    4L, new UserSummary(4, "丁", Role.STUDENT, false, "计算机工程学院"),
                    5L, new UserSummary(5, "戊", Role.STUDENT, false, "计算机工程学院"),
                    // 6 号从没产生过声誉变化，只存在于活跃用户表
                    6L, new UserSummary(6, "己", Role.STUDENT, false, "计算机工程学院"))));
            var service = new LeaderboardService(store, accounts, identity, new FakeProcessed(), CLOCK);

            List<LeaderboardEntryView> top = service.top(period, 10);

            assertThat(top).as("period=%s", period)
                    .extracting(LeaderboardEntryView::userId)
                    .containsExactly(2L, 5L, 3L, 6L);
            assertThat(top).as("period=%s 的分数", period)
                    .extracting(LeaderboardEntryView::score)
                    .containsExactly(150L, 90L, 0L, 0L);
            assertThat(top).as("period=%s 的名次", period)
                    .extracting(LeaderboardEntryView::rank)
                    .containsExactly(1, 2, 3, 4);
        }
    }

    @Test
    void defaultWeeklyBoardShowsZeroReputationUser() {
        // 对应 PO 原话：默认周榜也要能看到 0 声誉用户
        var store = new FakeStore();
        store.entries = List.of();
        var identity = new FakeIdentity(new LinkedHashMap<>(Map.of(
                11L, new UserSummary(11, "新同学", Role.STUDENT, false, "计算机工程学院"))));
        var service = new LeaderboardService(store, new FakeAccounts(Map.of()), identity, new FakeProcessed(), CLOCK);

        assertThat(service.top(LeaderboardPeriod.WEEK, 10))
                .containsExactly(new LeaderboardEntryView(1, 11, "新同学", false, 0));
    }

    @Test
    void tiesAreBrokenByUserIdSoOrderingIsStableAcrossRedraws() {
        var store = new FakeStore();
        store.entries = List.of(
                new LeaderboardStore.Entry(30, 50),
                new LeaderboardStore.Entry(10, 50),
                new LeaderboardStore.Entry(20, 50));
        var identity = new FakeIdentity(mapUsers(10, 20, 30));
        var service = new LeaderboardService(store, new FakeAccounts(Map.of()), identity, new FakeProcessed(), CLOCK);

        assertThat(service.top(LeaderboardPeriod.MONTH, 10))
                .extracting(LeaderboardEntryView::userId)
                .containsExactly(10L, 20L, 30L);
        // 再跑一次必须完全一致，不能依赖 HashMap/ZSET 的遍历顺序
        assertThat(service.top(LeaderboardPeriod.MONTH, 10))
                .extracting(LeaderboardEntryView::userId)
                .containsExactly(10L, 20L, 30L);
    }

    @Test
    void periodBoardStillRespectsLimitAfterAddingZeroUsers() {
        var store = new FakeStore();
        store.entries = List.of(new LeaderboardStore.Entry(1, 300), new LeaderboardStore.Entry(2, 200));
        var identity = new FakeIdentity(mapUsers(1, 2, 3, 4, 5, 6, 7));
        var service = new LeaderboardService(store, new FakeAccounts(Map.of()), identity, new FakeProcessed(), CLOCK);

        List<LeaderboardEntryView> top = service.top(LeaderboardPeriod.TERM, 3);

        // 前两名正分 + 一个 0 分（同分按 userId 升序，取 3 号）
        assertThat(top).extracting(LeaderboardEntryView::userId).containsExactly(1L, 2L, 3L);
        assertThat(top).extracting(LeaderboardEntryView::rank).containsExactly(1, 2, 3);
    }

    @Test
    void inactiveUserWithScoreStaysVisibleButInactiveZeroUsersAreNotInvented() {
        var store = new FakeStore();
        // 99 号已不在活跃表里，但有真实分数；不应因为不活跃就被抹掉
        store.entries = List.of(new LeaderboardStore.Entry(99, 80));
        var identity = new FakeIdentity(mapUsers(1));
        var service = new LeaderboardService(store, new FakeAccounts(Map.of()), identity, new FakeProcessed(), CLOCK);

        assertThat(service.top(LeaderboardPeriod.WEEK, 10))
                .extracting(LeaderboardEntryView::userId)
                .containsExactly(99L, 1L);
        assertThat(service.top(LeaderboardPeriod.WEEK, 10).get(0).displayName()).isEqualTo("未知用户");
    }

    private static Map<Long, UserSummary> mapUsers(long... ids) {
        Map<Long, UserSummary> users = new LinkedHashMap<>();
        for (long id : ids) {
            users.put(id, new UserSummary(id, "用户" + id, Role.STUDENT, false, "计算机工程学院"));
        }
        return users;
    }

    @Test
    void limitIsCappedSoACallerCannotAskForUnboundedScan() {
        var store = new FakeStore();
        store.weekEntries = List.of();
        var service = new LeaderboardService(store, new FakeAccounts(Map.of()), new FakeIdentity(Map.of()), new FakeProcessed(), CLOCK);

        service.top(LeaderboardPeriod.WEEK, 10_000);

        assertThat(store.lastLimit).isEqualTo(100);
    }

    @Test
    void allBoardReturnsEveryActiveUserBeyondLimitAndBatchesAccountReads() {
        Map<Long, UserSummary> users = new LinkedHashMap<>();
        List<Long> expectedIds = new ArrayList<>();
        for (long id = 1; id <= 501; id++) {
            users.put(id, new UserSummary(id, "用户" + id, Role.STUDENT, false, "计算机工程学院"));
            expectedIds.add(id);
        }
        var accounts = new FakeAccounts(Map.of(1L, 100));
        var service = new LeaderboardService(new FakeStore(), accounts, new FakeIdentity(users),
                new FakeProcessed(), CLOCK);

        List<LeaderboardEntryView> top = service.top(LeaderboardPeriod.ALL, 20);

        assertThat(top).hasSize(501);
        assertThat(top).extracting(LeaderboardEntryView::userId).containsExactlyElementsOf(expectedIds);
        assertThat(accounts.requestedBatchSizes).containsExactly(500, 1);
    }

    // ---------------- fakes ----------------

    private static final class FakeStore implements LeaderboardStore {
        record Call(long userId, int delta, Instant at) {
        }

        final List<Call> increments = new ArrayList<>();
        List<Entry> weekEntries = List.of();
        /** 任意周期的 ZSET 内容；未单独设置时回退到 weekEntries。 */
        List<Entry> entries = null;
        int lastLimit = -1;

        @Override
        public void increment(long userId, int delta, Instant at) {
            increments.add(new Call(userId, delta, at));
        }

        @Override
        public List<Entry> top(LeaderboardPeriod period, Instant at, int limit) {
            lastLimit = limit;
            return entries != null ? entries : weekEntries;
        }
    }

    private static final class FakeProcessed implements ProcessedEventStore {
        final Set<String> marked = new HashSet<>();

        @Override
        public boolean markProcessed(String eventId, String consumer) {
            return marked.add(eventId);
        }
    }

    private static final class FakeAccounts implements ReputationAccountRepository {
        final Map<Long, Integer> reputations = new LinkedHashMap<>();
        final List<Integer> requestedBatchSizes = new ArrayList<>();

        FakeAccounts(Map<Long, Integer> seed) {
            reputations.putAll(seed);
        }

        @Override
        public Optional<ReputationAccount> findByUserId(long userId) {
            return Optional.ofNullable(reputations.get(userId))
                    .map(r -> ReputationAccount.reconstitute(userId, r, 0, 0, 0));
        }

        @Override
        public List<ReputationAccount> findAllByUserId(Collection<Long> userIds) {
            requestedBatchSizes.add(userIds.size());
            List<ReputationAccount> result = new ArrayList<>();
            userIds.forEach(id -> findByUserId(id).ifPresent(result::add));
            return result;
        }

        @Override
        public List<ReputationAccount> topByReputation(int limit) {
            return findAll().stream().limit(limit).toList();
        }

        @Override
        public List<ReputationAccount> findAll() {
            return reputations.entrySet().stream()
                    .map(e -> ReputationAccount.reconstitute(e.getKey(), e.getValue(), 0, 0, 0))
                    .toList();
        }

        @Override
        public ReputationAccount save(ReputationAccount account) {
            reputations.put(account.userId(), account.reputation());
            return account;
        }
    }

    private static final class FakeIdentity implements IdentityApi {
        private final Map<Long, UserSummary> users;

        FakeIdentity(Map<Long, UserSummary> users) {
            this.users = users;
        }

        @Override
        public Optional<UserSummary> findUser(long userId) {
            return Optional.ofNullable(users.get(userId));
        }

        @Override
        public Map<Long, UserSummary> findUsers(Collection<Long> userIds) {
            Map<Long, UserSummary> result = new LinkedHashMap<>();
            userIds.forEach(id -> findUser(id).ifPresent(u -> result.put(id, u)));
            return result;
        }

        @Override
        public List<UserSummary> findActiveUsers() {
            return List.copyOf(users.values());
        }

        @Override
        public Optional<UserSummary> findByDisplayName(String displayName) {
            return users.values().stream().filter(u -> u.displayName().equals(displayName)).findFirst();
        }

        @Override
        public Optional<CourseSummary> findCourse(long courseId) {
            return Optional.empty();
        }

        @Override
        public boolean canManageCourse(long userId, Long courseId) {
            return false;
        }
    }
}
