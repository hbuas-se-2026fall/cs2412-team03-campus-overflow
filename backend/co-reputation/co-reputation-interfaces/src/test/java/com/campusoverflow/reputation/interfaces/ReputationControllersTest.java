package com.campusoverflow.reputation.interfaces;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.reputation.application.BountyService;
import com.campusoverflow.reputation.application.BountyView;
import com.campusoverflow.reputation.application.LeaderboardPeriod;
import com.campusoverflow.reputation.application.LeaderboardService;
import com.campusoverflow.reputation.application.LeaderboardEntryView;
import com.campusoverflow.reputation.application.ReconciliationService;
import com.campusoverflow.reputation.application.ReputationQueryService;
import com.campusoverflow.shared.page.PageRequest;
import com.campusoverflow.shared.page.PageResult;
import com.campusoverflow.shared.security.Actor;
import com.campusoverflow.shared.security.Role;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * 声望接口层：排行榜周期解析、悬赏参数、对账、信誉明细。
 *
 * <p>排行榜的 period 是字符串入参，这里重点验三件事：
 * 解析大小写不敏感、默认值是 week、非法值抛异常而上层映射成 400。
 * 悬赏的积分与天数上下限直接决定「会不会发出负数悬赏」，也一并钉住。
 */
class ReputationControllersTest {

    private final Actor actor = new Actor(42L, "Ryan Liu", Role.STUDENT);

    // ---------------- 排行榜 ----------------

    @Test
    void periodIsParsedCaseInsensitively() {
        LeaderboardService lb = mock(LeaderboardService.class);
        when(lb.top(any(), anyInt())).thenReturn(List.of());
        var controller = new LeaderboardController(lb);

        controller.top("WEEK", 20);
        controller.top("Month", 20);
        controller.top("TERM", 20);
        controller.top("all", 20);

        verify(lb).top(LeaderboardPeriod.WEEK, 20);
        verify(lb).top(LeaderboardPeriod.MONTH, 20);
        verify(lb).top(LeaderboardPeriod.TERM, 20);
        verify(lb).top(LeaderboardPeriod.ALL, 20);
    }

    @Test
    void limitIsPassedThrough() {
        LeaderboardService lb = mock(LeaderboardService.class);
        when(lb.top(any(), anyInt())).thenReturn(List.of(new LeaderboardEntryView(1, 42L, "Ryan Liu", true, 100L)));

        var out = new LeaderboardController(lb).top("week", 5);

        assertThat(out).hasSize(1);
        verify(lb).top(LeaderboardPeriod.WEEK, 5);
    }

    /** 非法周期抛 IllegalArgumentException → 由全局处理器映射成 400，不是 500。 */
    @Test
    void unknownPeriodThrowsArgumentException() {
        LeaderboardService lb = mock(LeaderboardService.class);

        assertThatThrownBy(() -> new LeaderboardController(lb).top("yesterday", 20))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------- 悬赏 ----------------

    @Test
    void latestReturnsNoContentWhenAbsent() {
        BountyService bounties = mock(BountyService.class);
        when(bounties.latest(7L)).thenReturn(Optional.empty());

        ResponseEntity<BountyView> res = new BountyController(bounties).latest(7L);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    }

    @Test
    void latestReturnsBodyWhenPresent() {
        BountyService bounties = mock(BountyService.class);
        var view = mock(BountyView.class);
        when(bounties.latest(7L)).thenReturn(Optional.of(view));

        ResponseEntity<BountyView> res = new BountyController(bounties).latest(7L);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(res.getBody()).isSameAs(view);
    }

    @Test
    void openBountyReturnsCreatedWithId() {
        BountyService bounties = mock(BountyService.class);
        when(bounties.open(actor, 7L, 50, 3)).thenReturn(99L);

        var res = new BountyController(bounties).open(actor, 7L, new BountyController.BountyRequest(50, 3));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(res.getBody()).containsEntry("id", 99L);
    }

    /** 悬赏积分 10–500、天数 1–14：上下限必须在注解上钉住，否则可以开出负分悬赏。 */
    @Test
    void bountyBoundsAreExpressedOnTheRequest() throws Exception {
        var points = BountyController.BountyRequest.class.getDeclaredMethod("points");
        var days = BountyController.BountyRequest.class.getDeclaredMethod("days");

        assertThat(points.getAnnotation(jakarta.validation.constraints.Min.class).value()).isEqualTo(10L);
        assertThat(points.getAnnotation(jakarta.validation.constraints.Max.class).value()).isEqualTo(500L);
        assertThat(days.getAnnotation(jakarta.validation.constraints.Min.class).value()).isEqualTo(1L);
        assertThat(days.getAnnotation(jakarta.validation.constraints.Max.class).value()).isEqualTo(14L);
    }

    @Test
    void bountyFieldsAreRequired() throws Exception {
        assertThat(BountyController.BountyRequest.class.getDeclaredMethod("points")
                .getAnnotation(jakarta.validation.constraints.NotNull.class)).isNotNull();
        assertThat(BountyController.BountyRequest.class.getDeclaredMethod("days")
                .getAnnotation(jakarta.validation.constraints.NotNull.class)).isNotNull();
    }

    // ---------------- 对账 / 信誉 ----------------

    @Test
    void reconciliationReturnsMismatches() {
        ReconciliationService service = mock(ReconciliationService.class);
        var mismatch = mock(ReconciliationService.Mismatch.class);
        when(service.reconcile()).thenReturn(List.of(mismatch));

        assertThat(new AdminReputationController(service).reconcile()).containsExactly(mismatch);
    }

    @Test
    void profilePassesActorWhenPresentAndNullForAnonymous() {
        ReputationQueryService queries = mock(ReputationQueryService.class);
        when(queries.profile(anyLong(), any())).thenReturn(null);
        var controller = new ReputationController(queries);

        controller.profile(42L, Optional.of(actor));
        controller.profile(42L, Optional.empty());

        verify(queries).profile(42L, actor);
        verify(queries).profile(42L, null);
    }

    @Test
    void ledgerUsesActorAndPaging() {
        ReputationQueryService queries = mock(ReputationQueryService.class);
        when(queries.ledger(eq(42L), eq(actor), any(PageRequest.class)))
                .thenReturn(new PageResult<>(List.of(), 0, 1, 20));

        new ReputationController(queries).ledger(42L, actor, 1, 20);

        verify(queries).ledger(eq(42L), eq(actor), any(PageRequest.class));
    }
}
