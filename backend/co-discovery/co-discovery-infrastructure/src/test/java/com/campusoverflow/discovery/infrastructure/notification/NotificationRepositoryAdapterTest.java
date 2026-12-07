package com.campusoverflow.discovery.infrastructure.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.discovery.domain.notification.Notification;
import com.campusoverflow.discovery.domain.notification.NotificationType;
import com.campusoverflow.shared.page.PageRequest;
import com.campusoverflow.shared.page.PageResult;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

/**
 * 通知仓储适配器：幂等去重、已读状态维护、未读数统计、分页换算。
 *
 * <p>通知是「至少送达一次」的语义，所以 {@code exists(sourceEventId, recipientId)}
 * 这条幂等判断是整个消息链路的兜底——重复消费时靠它挡住重复通知。
 */
class NotificationRepositoryAdapterTest {

    private static final Instant NOW = Instant.parse("2026-11-10T08:00:00Z");

    private NotificationJpaRepository jpa;
    private NotificationRepositoryAdapter adapter;

    @BeforeEach
    void setUp() {
        jpa = mock(NotificationJpaRepository.class);
        adapter = new NotificationRepositoryAdapter(jpa);
    }

    private static Notification notification() {
        return Notification.create(42L, NotificationType.ANSWER_RECEIVED, "有人回答了你的问题",
                "/questions/7", "evt-1", NOW);
    }

    private static void setId(Object target, long id) {
        try {
            var f = target.getClass().getDeclaredField("id");
            f.setAccessible(true);
            f.set(target, id);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static NotificationJpaEntity entity(long id, boolean read) {
        NotificationJpaEntity e = new NotificationJpaEntity(42L, NotificationType.ANSWER_RECEIVED.name(),
                "有人回答了你的问题", "/questions/7", "evt-1", NOW);
        e.setRead(read);
        setId(e, id);
        return e;
    }

    // ---------------- 幂等 ----------------

    @Test
    void existsDelegatesWithEventIdAndRecipient() {
        when(jpa.existsBySourceEventIdAndRecipientId("evt-1", 42L)).thenReturn(true);

        assertThat(adapter.exists("evt-1", 42L)).isTrue();
    }

    // ---------------- 保存 ----------------

    @Test
    void saveNewNotificationAssignsGeneratedId() throws Exception {
        when(jpa.save(any(NotificationJpaEntity.class))).thenAnswer(inv -> {
            NotificationJpaEntity arg = inv.getArgument(0);
            setId(arg, 88L);
            return arg;
        });
        Notification n = notification();

        adapter.save(n);

        assertThat(n.id()).isEqualTo(88L);
    }

    /** 已存在的通知再保存时只能改已读状态，不能覆盖标题/链接（内容已发出，不可变）。 */
    @Test
    void saveExistingNotificationOnlyTouchesReadFlag() {
        NotificationJpaEntity existing = entity(88L, false);
        when(jpa.findById(88L)).thenReturn(Optional.of(existing));
        when(jpa.save(existing)).thenReturn(existing);
        Notification n = Notification.reconstitute(88L, 42L, NotificationType.ANSWER_RECEIVED, "原始标题",
                "/questions/7", "evt-1", true, NOW);

        adapter.save(n);

        assertThat(existing.isRead()).isTrue();
        assertThat(existing.getTitle()).isEqualTo("有人回答了你的问题"); // 未被覆盖
        verify(jpa).save(existing);
    }

    // ---------------- 查询 ----------------

    @Test
    void findByIdMapsAllFields() {
        when(jpa.findById(88L)).thenReturn(Optional.of(entity(88L, true)));

        Notification n = adapter.findById(88L).orElseThrow();

        assertThat(n.id()).isEqualTo(88L);
        assertThat(n.recipientId()).isEqualTo(42L);
        assertThat(n.type()).isEqualTo(NotificationType.ANSWER_RECEIVED);
        assertThat(n.title()).isEqualTo("有人回答了你的问题");
        assertThat(n.link()).isEqualTo("/questions/7");
        assertThat(n.sourceEventId()).isEqualTo("evt-1");
        assertThat(n.read()).isTrue();
    }

    @Test
    void findByIdReturnsEmptyWhenAbsent() {
        when(jpa.findById(404L)).thenReturn(Optional.empty());

        assertThat(adapter.findById(404L)).isEmpty();
    }

    /** 领域层页码从 1 开始，Spring Data 从 0 开始，必然差一位。 */
    @Test
    void findByRecipientTranslatesPageNumber() {
        Page<NotificationJpaEntity> page = new PageImpl<>(List.of(entity(1L, false), entity(2L, true)),
                org.springframework.data.domain.PageRequest.of(1, 20), 41);
        when(jpa.findByRecipientIdOrderByIdDesc(any(Long.class), any(Pageable.class))).thenReturn(page);

        PageResult<Notification> result = adapter.findByRecipient(42L, new PageRequest(2, 20));

        assertThat(result.page()).isEqualTo(2);
        assertThat(result.size()).isEqualTo(20);
        assertThat(result.total()).isEqualTo(41);
        assertThat(result.items()).hasSize(2);
    }

    @Test
    void countUnreadAndMarkAllReadDelegate() {
        when(jpa.countByRecipientIdAndReadFalse(42L)).thenReturn(7L);
        when(jpa.markAllRead(42L)).thenReturn(7);

        assertThat(adapter.countUnread(42L)).isEqualTo(7L);
        assertThat(adapter.markAllRead(42L)).isEqualTo(7);
    }
}
