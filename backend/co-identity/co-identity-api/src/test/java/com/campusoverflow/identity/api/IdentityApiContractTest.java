package com.campusoverflow.identity.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.campusoverflow.identity.api.event.UserRegisteredEvent;
import com.campusoverflow.shared.security.Role;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 身份模块对外契约（api）：跨模块传输对象的结构与默认行为。
 *
 * <p>这些 record 是模块之间的公共契约，改动会波及下游所有模块。
 * 这里钉住「字段齐全、事件 ID 原样保留」，防止有人在重构时悄悄改签名。
 */
class IdentityApiContractTest {

    private static final Instant NOW = Instant.parse("2026-11-10T08:00:00Z");

    @Test
    void userSummaryCarriesVerificationAndCollege() {
        var s = new UserSummary(42L, "Ryan Liu", Role.STUDENT, true, "计算机工程学院");

        assertThat(s.id()).isEqualTo(42L);
        assertThat(s.displayName()).isEqualTo("Ryan Liu");
        assertThat(s.role()).isEqualTo(Role.STUDENT);
        assertThat(s.verified()).isTrue();
        assertThat(s.college()).isEqualTo("计算机工程学院");
    }

    @Test
    void courseSummaryCarriesTeacherId() {
        var c = new CourseSummary(5L, "CS2412", "软件工程实践", "2026-FALL", 9L);

        assertThat(c.id()).isEqualTo(5L);
        assertThat(c.code()).isEqualTo("CS2412");
        assertThat(c.teacherId()).isEqualTo(9L);
    }

    /** 事件类必须原样保留 eventId 与 occurredAt——幂等消费和审计都依赖它们。 */
    @Test
    void userRegisteredEventIsValued() {
        var e1 = new UserRegisteredEvent("evt-1", NOW, 42L, "Ryan Liu", Role.STUDENT);
        var e2 = new UserRegisteredEvent("evt-1", NOW, 42L, "Ryan Liu", Role.STUDENT);
        var e3 = new UserRegisteredEvent("evt-2", NOW, 42L, "Ryan Liu", Role.STUDENT);

        assertThat(e1.eventId()).isEqualTo("evt-1");
        assertThat(e1.occurredAt()).isEqualTo(NOW);
        assertThat(e1.userId()).isEqualTo(42L);
        // record 的 equals 基于全部字段：同内容相等，不同事件 ID 不等
        assertThat(e1).isEqualTo(e2).isNotEqualTo(e3);
    }

    @Test
    void identityApiExposesTheExpectedPortMethods() {
        var names = List.of(IdentityApi.class.getDeclaredMethods()).stream()
                .map(java.lang.reflect.Method::getName)
                .toList();

        // 端口方法是跨模块契约，增删都必须显式改这条测试
        assertThat(names).containsExactlyInAnyOrder(
                "findUser", "findUsers", "findByDisplayName", "findCourse", "canManageCourse");
    }
}
