package com.campusoverflow.qa.interfaces;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.qa.application.command.QuestionCommandService;
import com.campusoverflow.qa.application.query.QuestionQueryService;
import com.campusoverflow.shared.page.PageRequest;
import com.campusoverflow.shared.page.PageResult;
import com.campusoverflow.shared.security.Actor;
import com.campusoverflow.shared.security.Role;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * 问题接口层：路由参数装配、分页边界、身份传递、返回码，以及接口校验与领域约束是否一致。
 *
 * <p>直接实例化 Controller（不启动 Spring 容器）——要验的是「Controller 有没有把参数
 * 正确交给应用层」，容器行为由集成测试覆盖。
 */
class QuestionControllerTest {

    private QuestionCommandService commands;
    private QuestionQueryService queries;
    private QuestionController controller;
    private final Actor actor = new Actor(42L, "Ryan Liu", Role.STUDENT);

    @BeforeEach
    void setUp() {
        commands = mock(QuestionCommandService.class);
        queries = mock(QuestionQueryService.class);
        controller = new QuestionController(commands, queries);
    }

    // ---------------- 路由与参数装配 ----------------

    @Test
    void listBuildsPageRequestAndPassesCourseId() {
        when(queries.list(eq(7L), any(PageRequest.class)))
                .thenReturn(new PageResult<>(List.of(), 0, 1, 20));

        controller.list(7L, 1, 20);

        verify(queries).list(eq(7L), any(PageRequest.class));
    }

    /** PageRequest 会把非法分页参数夹回合法区间（page≥1、1≤size≤50）。 */
    @Test
    void listSendsSanitisedPagingToTheService() {
        when(queries.list(any(), any(PageRequest.class))).thenAnswer(inv -> {
            PageRequest p = inv.getArgument(1);
            assertThat(p.page()).isGreaterThanOrEqualTo(1);
            assertThat(p.size()).isBetween(1, PageRequest.MAX_SIZE);
            return new PageResult<>(List.of(), 0, p.page(), p.size());
        });

        controller.list(null, 0, 999);

        verify(queries).list(eq(null), any(PageRequest.class));
    }

    @Test
    void postReturnsCreatedWithNewId() {
        when(commands.post(eq(actor), any())).thenReturn(99L);

        var res = controller.post(actor,
                new QuestionController.QuestionRequest(7L, "如何正确配置 Redis 缓存", "正文内容", List.of("redis")));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(res.getBody()).containsEntry("id", 99L);
    }

    @Test
    void detailPassesActorWhenPresent() {
        when(queries.detail(eq(5L), any())).thenReturn(null);

        controller.detail(5L, Optional.of(actor));

        verify(queries).detail(5L, actor);
    }

    /** 匿名访问时要把 null 传下去，而不是伪造一个 Actor——否则「我的投票」会算错人。 */
    @Test
    void detailPassesNullForAnonymousVisitor() {
        when(queries.detail(eq(5L), any())).thenReturn(null);

        controller.detail(5L, Optional.empty());

        verify(queries).detail(5L, null);
    }

    @Test
    void editReturnsNoContent() {
        var res = controller.edit(actor, 5L,
                new QuestionController.QuestionRequest(null, "改后的问题标题内容", "新正文", List.of("java")));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(commands).edit(eq(actor), eq(5L), any());
    }

    @Test
    void deleteReturnsNoContent() {
        var res = controller.delete(actor, 5L);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(commands).delete(actor, 5L);
    }

    // ---------------- 接口校验与领域约束的一致性 ----------------

    /**
     * 契约不一致（记录现状，钉住不让人无意中改坏）：
     * 领域层 {@code Title} 要求 10–150 字符，但接口层 {@code QuestionRequest.title}
     * 只声明了 {@code @NotBlank @Size(max = 150)}，<b>没有最小长度</b>。
     *
     * <p>后果：用户提交 2 个字的标题能通过 Bean Validation，一路走到领域层才抛业务异常，
     * 用户看到的错误提示和表单校验不是同一套。要不要补 {@code min = 10} 是产品决策，
     * 所以这里只钉现状，不擅自改生产代码。
     */
    @Test
    void titleConstraintCurrentlyHasNoMinimumOnTheInterfaceLayer() throws Exception {
        var size = titleAnnotation(jakarta.validation.constraints.Size.class);

        assertThat(size.max()).isEqualTo(150);
        assertThat(size.min()).isZero(); // 现状：接口层没有最小长度约束（领域层是 10）
    }

    @Test
    void titleMustNotBeBlank() throws Exception {
        assertThat(titleAnnotation(jakarta.validation.constraints.NotBlank.class)).isNotNull();
    }

    @Test
    void tagsConstraintLimitsToOneThroughFive() throws Exception {
        Method accessor = QuestionController.QuestionRequest.class.getDeclaredMethod("tags");
        var size = accessor.getAnnotation(jakarta.validation.constraints.Size.class);

        assertThat(size).isNotNull();
        assertThat(size.min()).isEqualTo(1);
        assertThat(size.max()).isEqualTo(5);
    }

    @Test
    void tagsMustNotBeNull() throws Exception {
        Method accessor = QuestionController.QuestionRequest.class.getDeclaredMethod("tags");
        assertThat(accessor.getAnnotation(jakarta.validation.constraints.NotNull.class)).isNotNull();
    }

    // ---------------- helper ----------------

    private static <A extends java.lang.annotation.Annotation> A titleAnnotation(Class<A> type) throws Exception {
        Method accessor = QuestionController.QuestionRequest.class.getDeclaredMethod("title");
        A a = accessor.getAnnotation(type);
        assertThat(a).as("title 上应存在 %s", type.getSimpleName()).isNotNull();
        return a;
    }
}
