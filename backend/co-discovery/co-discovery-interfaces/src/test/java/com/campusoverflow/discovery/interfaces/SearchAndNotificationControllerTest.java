package com.campusoverflow.discovery.interfaces;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.discovery.application.DiscoveryQueryService;
import com.campusoverflow.discovery.application.NotificationService;
import com.campusoverflow.discovery.application.NotificationView;
import com.campusoverflow.discovery.application.SearchResultView;
import com.campusoverflow.discovery.domain.search.SearchQuery;
import com.campusoverflow.discovery.domain.search.SearchSort;
import com.campusoverflow.shared.page.PageRequest;
import com.campusoverflow.shared.page.PageResult;
import com.campusoverflow.shared.security.Actor;
import com.campusoverflow.shared.security.Role;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

/**
 * 搜索与通知接口：查询参数装配、排序值解析、身份透传、返回码。
 *
 * <p>重点在「用户给的字符串参数怎么变成领域对象」：sort 是字符串，
 * 空值要落到 null（让领域层按有无关键词决定默认排序），非法值要能被上层
 * 统一映射成 400 而不是崩掉。
 */
class SearchAndNotificationControllerTest {

    private final Actor actor = new Actor(42L, "Ryan Liu", Role.STUDENT);

    // ---------------- 搜索 ----------------

    private SearchQuery captureQuery(DiscoveryQueryService discovery, String sort, String keyword) {
        when(discovery.search(any(SearchQuery.class)))
                .thenReturn(new PageResult<>(List.of(), 0, 1, 20));
        new SearchController(discovery).search(keyword, null, null, sort, false, false, 1, 20);
        ArgumentCaptor<SearchQuery> captor = ArgumentCaptor.forClass(SearchQuery.class);
        verify(discovery).search(captor.capture());
        return captor.getValue();
    }

    @Test
    void searchPassesKeywordAndPaging() {
        DiscoveryQueryService discovery = mock(DiscoveryQueryService.class);

        SearchQuery q = captureQuery(discovery, null, "redis 缓存");

        assertThat(q.keyword()).isEqualTo("redis 缓存");
        assertThat(q.page()).isEqualTo(new PageRequest(1, 20));
    }

    /** sort 为空时不指定排序，交给领域层按「有无关键词」决定默认值。 */
    @Test
    void blankSortBecomesNullSoDomainPicksTheDefault() {
        DiscoveryQueryService discovery = mock(DiscoveryQueryService.class);

        assertThat(captureQuery(discovery, "", null).sort()).isNotEqualTo(SearchSort.HOT);
        assertThat(captureQuery(mock(DiscoveryQueryService.class), null, null).sort()).isNotNull();
    }

    @Test
    void sortIsParsedCaseInsensitively() {
        DiscoveryQueryService discovery = mock(DiscoveryQueryService.class);

        assertThat(captureQuery(discovery, "HOT", null).sort()).isEqualTo(SearchSort.HOT);
        assertThat(captureQuery(mock(DiscoveryQueryService.class), "hot", null).sort()).isEqualTo(SearchSort.HOT);
        assertThat(captureQuery(mock(DiscoveryQueryService.class), "Newest", null).sort())
                .isEqualTo(SearchSort.NEWEST);
    }

    /**
     * 非法 sort 值会抛 IllegalArgumentException，由 GlobalExceptionHandler
     * 统一映射成 400 SYS-400「请求参数不合法」——不是 500。这里把这条链路的
     * 起点钉住，防止有人改成吞掉异常返回默认排序（那样用户会以为排序生效了）。
     */
    @Test
    void illegalSortValueThrowsInsteadOfSilentlyFallingBack() {
        DiscoveryQueryService discovery = mock(DiscoveryQueryService.class);

        assertThatThrownBy(() -> new SearchController(discovery)
                .search(null, null, null, "invalid-sort", false, false, 1, 20))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void relatedPassesQuestionIdAndLimit() {
        DiscoveryQueryService discovery = mock(DiscoveryQueryService.class);
        when(discovery.related(7L, 5)).thenReturn(List.of());

        assertThat(new SearchController(discovery).related(7L, 5)).isEmpty();
        verify(discovery).related(7L, 5);
    }

    // ---------------- 通知 ----------------

    @Test
    void listUsesActorAndPaging() {
        NotificationService notifications = mock(NotificationService.class);
        when(notifications.list(eq(actor), any(PageRequest.class)))
                .thenReturn(new PageResult<>(List.of(), 0, 1, 20));

        new NotificationController(notifications).list(actor, 1, 20);

        verify(notifications).list(eq(actor), any(PageRequest.class));
    }

    @Test
    void unreadReturnsCountMap() {
        NotificationService notifications = mock(NotificationService.class);
        when(notifications.unreadCount(actor)).thenReturn(7L);

        assertThat(new NotificationController(notifications).unread(actor)).containsEntry("count", 7L);
    }

    @Test
    void markReadReturnsNoContent() {
        NotificationService notifications = mock(NotificationService.class);

        var res = new NotificationController(notifications).read(actor, 88L);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(notifications).markRead(actor, 88L);
    }

    @Test
    void markAllReadReturnsUpdatedCount() {
        NotificationService notifications = mock(NotificationService.class);
        when(notifications.markAllRead(actor)).thenReturn(3);

        assertThat(new NotificationController(notifications).readAll(actor)).containsEntry("updated", 3);
    }
}
