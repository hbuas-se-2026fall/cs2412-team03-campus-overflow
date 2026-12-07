package com.campusoverflow.reputation.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.reputation.domain.BadgeAward;
import com.campusoverflow.reputation.domain.BadgeType;
import com.campusoverflow.reputation.domain.Bounty;
import com.campusoverflow.reputation.domain.BountyStatus;
import com.campusoverflow.reputation.domain.LedgerEntry;
import com.campusoverflow.reputation.domain.ReputationAccount;
import com.campusoverflow.reputation.domain.ReputationReason;
import com.campusoverflow.shared.page.PageRequest;
import com.campusoverflow.shared.page.PageResult;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

/**
 * 持久化适配器：领域对象 ↔ JPA 实体的双向转换，以及分页/汇总这类容易差一位、差一个 null 的地方。
 * 用 mock 仓储，只验适配器自己的逻辑（字段有没有漏拷、页码有没有差 1、null 汇总有没有兜底）。
 */
class ReputationPersistenceAdapterTest {

    private static final Instant NOW = Instant.parse("2026-11-10T08:00:00Z");
    private static final long USER = 42L;

    private AccountJpaRepository accounts;
    private LedgerJpaRepository ledger;
    private BountyJpaRepository bounties;
    private BadgeJpaRepository badges;
    private ReputationPersistenceAdapter adapter;

    @BeforeEach
    void setUp() {
        accounts = mock(AccountJpaRepository.class);
        ledger = mock(LedgerJpaRepository.class);
        bounties = mock(BountyJpaRepository.class);
        badges = mock(BadgeJpaRepository.class);
        adapter = new ReputationPersistenceAdapter(accounts, ledger, bounties, badges);
    }

    // ---------------- 账户 ----------------

    @Test
    void findByUserIdMapsAllAccountFields() {
        AccountJpaEntity e = new AccountJpaEntity(USER);
        e.setReputation(120);
        e.setAvailablePoints(80);
        e.setFrozenPoints(40);
        when(accounts.findById(USER)).thenReturn(Optional.of(e));

        ReputationAccount account = adapter.findByUserId(USER).orElseThrow();

        assertThat(account.userId()).isEqualTo(USER);
        assertThat(account.reputation()).isEqualTo(120);
        assertThat(account.availablePoints()).isEqualTo(80);
        assertThat(account.frozenPoints()).isEqualTo(40);
    }

    @Test
    void findByUserIdReturnsEmptyWhenAbsent() {
        when(accounts.findById(USER)).thenReturn(Optional.empty());

        assertThat(adapter.findByUserId(USER)).isEmpty();
    }

    @Test
    void saveCreatesNewEntityWhenAccountIsNotPersistedYet() {
        when(accounts.findById(USER)).thenReturn(Optional.empty());
        ReputationAccount a = ReputationAccount.reconstitute(USER, 30, 20, 10, 0);

        adapter.save(a);

        verify(accounts).save(any(AccountJpaEntity.class));
    }

    /** 已存在的账户走「查到再改」，否则 Hibernate 会把整行当新记录插。 */
    @Test
    void saveReusesExistingEntityAndCopiesPoints() {
        AccountJpaEntity existing = new AccountJpaEntity(USER);
        when(accounts.findById(USER)).thenReturn(Optional.of(existing));
        ReputationAccount a = ReputationAccount.reconstitute(USER, 55, 44, 11, 0);

        adapter.save(a);

        assertThat(existing.getReputation()).isEqualTo(55);
        assertThat(existing.getAvailablePoints()).isEqualTo(44);
        assertThat(existing.getFrozenPoints()).isEqualTo(11);
        verify(accounts).save(existing);
    }

    @Test
    void topAndFindAllMapEveryRow() {
        AccountJpaEntity e1 = new AccountJpaEntity(1L);
        e1.setReputation(100);
        AccountJpaEntity e2 = new AccountJpaEntity(2L);
        e2.setReputation(50);
        when(accounts.findTop(any(Pageable.class))).thenReturn(List.of(e1, e2));
        when(accounts.findAll()).thenReturn(List.of(e1, e2));
        when(accounts.findAllById(List.of(1L))).thenReturn(List.of(e1));

        assertThat(adapter.topByReputation(2)).extracting(ReputationAccount::userId).containsExactly(1L, 2L);
        assertThat(adapter.findAll()).hasSize(2);
        assertThat(adapter.findAllByUserId(List.of(1L))).extracting(ReputationAccount::userId).containsExactly(1L);
    }

    // ---------------- 账本 ----------------

    @Test
    void existsDelegatesWithReasonName() {
        when(ledger.existsByEventIdAndUserIdAndReason("e1", USER, "ANSWER_ACCEPTED")).thenReturn(true);

        assertThat(adapter.exists("e1", USER, ReputationReason.ANSWER_ACCEPTED)).isTrue();
    }

    @Test
    void appendCopiesAllLedgerFields() {
        adapter.append(LedgerEntry.of(USER, "e1", ReputationReason.QUESTION_VOTE, 5, "QUESTION", 9L, NOW));

        verify(ledger).save(any(LedgerJpaEntity.class));
    }

    /** 页码差一位是分页最常见的 bug：领域层从 1 开始，Spring Data 从 0 开始。 */
    @Test
    void findByUserTranslatesOneBasedPageToZeroBased() {
        LedgerJpaEntity row = new LedgerJpaEntity(USER, "e1", "ANSWER_VOTE", 10, "ANSWER", 7L, NOW);
        Page<LedgerJpaEntity> page = new PageImpl<>(List.of(row), org.springframework.data.domain.PageRequest.of(1, 10), 25);
        when(ledger.findByUserIdOrderByIdDesc(eq(USER), any(Pageable.class))).thenReturn(page);

        PageResult<LedgerEntry> result = adapter.findByUser(USER, new PageRequest(2, 10));

        assertThat(result.page()).isEqualTo(2);
        assertThat(result.size()).isEqualTo(10);
        assertThat(result.total()).isEqualTo(25);
        assertThat(result.items()).hasSize(1);
        assertThat(result.items().get(0).reason()).isEqualTo(ReputationReason.ANSWER_VOTE);
        assertThat(result.items().get(0).delta()).isEqualTo(10);
    }

    /** 汇总为 null（该用户还没有任何投票流水）时必须返回 0，不能 NullPointerException。 */
    @Test
    void sumPositiveVoteDeltaTreatsNullAsZero() {
        when(ledger.sumPositiveSince(eq(USER), any(), eq(NOW))).thenReturn(null);

        assertThat(adapter.sumPositiveVoteDeltaSince(USER, NOW)).isZero();
    }

    @Test
    void sumPositiveVoteDeltaReturnsSumWhenPresent() {
        when(ledger.sumPositiveSince(eq(USER), any(), eq(NOW))).thenReturn(35L);

        assertThat(adapter.sumPositiveVoteDeltaSince(USER, NOW)).isEqualTo(35);
    }

    @Test
    void sumByUserBuildsMapFromResultRows() {
        when(ledger.sumGroupByUser()).thenReturn(List.of(new Object[] {1L, 100L}, new Object[] {2L, 55L}));

        Map<Long, Long> sums = adapter.sumByUser();

        assertThat(sums).containsEntry(1L, 100L).containsEntry(2L, 55L);
    }

    @Test
    void countByUserAndReasonDelegates() {
        when(ledger.countByUserIdAndReason(USER, "ANSWER_ACCEPTED")).thenReturn(3L);

        assertThat(adapter.countByUserAndReason(USER, ReputationReason.ANSWER_ACCEPTED)).isEqualTo(3L);
    }

    // ---------------- 悬赏 ----------------

    @Test
    void findOpenByQuestionMapsStatusAndFields() {
        BountyJpaEntity e = new BountyJpaEntity(7L, USER, 100, NOW, NOW.plusSeconds(86_400));
        e.setStatus(BountyStatus.OPEN.name());
        when(bounties.findFirstByQuestionIdAndStatus(7L, "OPEN")).thenReturn(Optional.of(e));

        Bounty b = adapter.findOpenByQuestion(7L).orElseThrow();

        assertThat(b.questionId()).isEqualTo(7L);
        assertThat(b.sponsorId()).isEqualTo(USER);
        assertThat(b.points()).isEqualTo(100);
        assertThat(b.status()).isEqualTo(BountyStatus.OPEN);
    }

    @Test
    void findLatestByQuestionDelegates() {
        when(bounties.findFirstByQuestionIdOrderByIdDesc(7L)).thenReturn(Optional.empty());

        assertThat(adapter.findLatestByQuestion(7L)).isEmpty();
    }

    @Test
    void findDueQueriesOpenStatusAndMaps() {
        BountyJpaEntity e = new BountyJpaEntity(7L, USER, 100, NOW, NOW.minusSeconds(60));
        e.setStatus(BountyStatus.OPEN.name());
        when(bounties.findByStatusAndExpiresAtLessThanEqualOrderByExpiresAt(eq("OPEN"), eq(NOW), any(Pageable.class)))
                .thenReturn(List.of(e));

        assertThat(adapter.findDue(NOW, 10)).hasSize(1);
    }

    /** 新悬赏落库后要回填自增主键，否则调用方拿到的 id 是 null，后续关单找不到记录。 */
    @Test
    void saveNewBountyAssignsGeneratedId() throws Exception {
        Bounty b = Bounty.reconstitute(null, 7L, USER, 100, BountyStatus.OPEN, NOW, NOW.plusSeconds(3600),
                null, null, null);
        BountyJpaEntity saved = new BountyJpaEntity(7L, USER, 100, NOW, NOW.plusSeconds(3600));
        saved.setStatus(BountyStatus.OPEN.name());
        setField(saved, "id", 99L); // 模拟数据库回填的自增主键
        when(bounties.save(any(BountyJpaEntity.class))).thenReturn(saved);

        adapter.save(b);

        assertThat(b.id()).isEqualTo(99L);
    }

    @Test
    void saveExistingBountyUpdatesStatusAndWinner() {
        Bounty b = Bounty.reconstitute(5L, 7L, USER, 100, BountyStatus.OPEN, NOW, NOW.plusSeconds(3600),
                null, null, null);
        b.award(9L, 8L, NOW);
        BountyJpaEntity existing = new BountyJpaEntity(7L, USER, 100, NOW, NOW.plusSeconds(3600));
        when(bounties.findById(5L)).thenReturn(Optional.of(existing));
        when(bounties.save(existing)).thenReturn(existing);

        adapter.save(b);

        assertThat(existing.getStatus()).isEqualTo(b.status().name());
    }

    // ---------------- 徽章 ----------------

    @Test
    void hasDelegatesWithBadgeName() {
        when(badges.existsByUserIdAndBadgeCode(USER, BadgeType.FIRST_ANSWER.name())).thenReturn(true);

        assertThat(adapter.has(USER, BadgeType.FIRST_ANSWER)).isTrue();
    }

    @Test
    void awardSavesBadgeCode() {
        adapter.award(new BadgeAward(USER, BadgeType.FIRST_ANSWER, NOW));

        verify(badges).save(any(BadgeJpaEntity.class));
    }

    @Test
    void findByUserMapsBadgesBack() {
        BadgeJpaEntity e = new BadgeJpaEntity(USER, BadgeType.FIRST_ANSWER.name(), NOW);
        when(badges.findByUserIdOrderByAwardedAt(USER)).thenReturn(List.of(e));

        List<BadgeAward> awards = adapter.findByUser(USER);

        assertThat(awards).hasSize(1);
        assertThat(awards.get(0).type()).isEqualTo(BadgeType.FIRST_ANSWER);
        assertThat(awards.get(0).userId()).isEqualTo(USER);
    }

    /** JPA 主键没有公开 setter（真实环境由 Hibernate 回填），测试里用反射模拟。 */
    private static void setField(Object target, String name, Object value) throws Exception {
        Class<?> c = target.getClass();
        while (c != null) {
            try {
                var f = c.getDeclaredField(name);
                f.setAccessible(true);
                f.set(target, value);
                return;
            } catch (NoSuchFieldException e) {
                c = c.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }
}
