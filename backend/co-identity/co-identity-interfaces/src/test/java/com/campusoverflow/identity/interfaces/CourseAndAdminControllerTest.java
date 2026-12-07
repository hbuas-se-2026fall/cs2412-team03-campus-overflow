package com.campusoverflow.identity.interfaces;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.identity.application.AdminUserService;
import com.campusoverflow.identity.application.CourseService;
import com.campusoverflow.identity.application.CourseView;
import com.campusoverflow.identity.application.UserView;
import com.campusoverflow.shared.page.PageRequest;
import com.campusoverflow.shared.page.PageResult;
import com.campusoverflow.shared.security.Actor;
import com.campusoverflow.shared.security.Role;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * 课程与管理接口：路由装配、返回码、身份透传。
 *
 * <p>管理端接口的权限由 SecurityConfig 在 URL 层拦一次、领域层再校验一次；
 * 这里验的是「Controller 没有把 actor 吞掉或替换」，因为第二道防线依赖它。
 */
class CourseAndAdminControllerTest {

    private final Actor admin = new Actor(1L, "管理员", Role.ADMIN);
    private final Actor student = new Actor(42L, "Ryan Liu", Role.STUDENT);

    // ---------------- 课程 ----------------

    @Test
    void listPassesNullForAnonymousAndActorForLoggedIn() {
        CourseService courses = mock(CourseService.class);
        when(courses.listAll(any())).thenReturn(List.of());
        var controller = new CourseController(courses);

        controller.list(Optional.empty());
        controller.list(Optional.of(student));

        verify(courses).listAll(null);
        verify(courses).listAll(student);
    }

    @Test
    void mineUsesActorUserId() {
        CourseService courses = mock(CourseService.class);
        when(courses.myCourses(42L)).thenReturn(List.of());
        var controller = new CourseController(courses);

        controller.mine(student);

        verify(courses).myCourses(42L);
    }

    @Test
    void createReturnsCreatedWithId() {
        CourseService courses = mock(CourseService.class);
        when(courses.create(eq(admin), any())).thenReturn(5L);
        var controller = new CourseController(courses);

        var res = controller.create(admin,
                new CourseController.CreateCourseRequest("CS2412", "软件工程实践", "2026-FALL"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(res.getBody()).containsEntry("id", 5L);
    }

    @Test
    void joinReturnsNoContent() {
        CourseService courses = mock(CourseService.class);
        var controller = new CourseController(courses);

        var res = controller.join(student, 5L);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(courses).join(student, 5L);
    }

    @Test
    void membersAndAssignRole() {
        CourseService courses = mock(CourseService.class);
        when(courses.members(5L)).thenReturn(List.of());
        var controller = new CourseController(courses);

        assertThat(controller.members(5L)).isEmpty();
        var res = controller.assignRole(admin, 5L, 42L,
                new CourseController.AssignRoleRequest(
                        com.campusoverflow.identity.domain.CourseRole.TEACHER));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(courses).assignRole(eq(admin), eq(5L), eq(42L),
                eq(com.campusoverflow.identity.domain.CourseRole.TEACHER));
    }

    // ---------------- 管理端 ----------------

    @Test
    void adminListUsesVerificationFlagAndPaging() {
        AdminUserService adminUserService = mock(AdminUserService.class);
        when(adminUserService.listByVerification(eq(admin), eq(false), any(PageRequest.class)))
                .thenReturn(new PageResult<>(List.of(), 0, 1, 20));
        var controller = new AdminUserController(adminUserService);

        controller.list(admin, false, 1, 20);

        verify(adminUserService).listByVerification(eq(admin), eq(false), any(PageRequest.class));
    }

    @Test
    void verifyReturnsNoContent() {
        AdminUserService adminUserService = mock(AdminUserService.class);
        var controller = new AdminUserController(adminUserService);

        var res = controller.verify(admin, 42L);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(adminUserService).verify(admin, 42L);
    }

    @Test
    void createStaffReturnsCreatedWithId() {
        AdminUserService adminUserService = mock(AdminUserService.class);
        when(adminUserService.createStaff(eq(admin), any())).thenReturn(9L);
        var controller = new AdminUserController(adminUserService);

        var res = controller.createStaff(admin, new AdminUserController.CreateStaffRequest(
                "teacher01", "张老师", "t@example.edu.cn", "Passw0rd!", Role.TEACHER, "计算机工程学院"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(res.getBody()).containsEntry("id", 9L);
    }

    @Test
    void changeRoleReturnsNoContent() {
        AdminUserService adminUserService = mock(AdminUserService.class);
        var controller = new AdminUserController(adminUserService);

        var res = controller.changeRole(admin, 42L, new AdminUserController.ChangeRoleRequest(Role.TEACHER));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(adminUserService).changeRole(admin, 42L, Role.TEACHER);
    }

    /** 记录现状：管理端入参只校验非空，长度约束在领域层。钉住以防被无意放宽。 */
    @Test
    void changeRoleRequiresNonNullRole() throws Exception {
        var accessor = AdminUserController.ChangeRoleRequest.class.getDeclaredMethod("role");
        assertThat(accessor.getAnnotation(jakarta.validation.constraints.NotNull.class)).isNotNull();
    }

    @Test
    void createCourseRequiresCodeNameAndTerm() throws Exception {
        for (String name : List.of("code", "name", "term")) {
            var accessor = CourseController.CreateCourseRequest.class.getDeclaredMethod(name);
            assertThat(accessor.getAnnotation(jakarta.validation.constraints.NotBlank.class))
                    .as("%s 应标注 @NotBlank", name)
                    .isNotNull();
        }
    }

    @Test
    void userViewIsReturnedAsIs() {
        AdminUserService adminUserService = mock(AdminUserService.class);
        var view = mock(UserView.class);
        when(adminUserService.listByVerification(eq(admin), eq(true), any(PageRequest.class)))
                .thenReturn(new PageResult<>(List.of(view), 1, 1, 20));
        var controller = new AdminUserController(adminUserService);

        assertThat(controller.list(admin, true, 1, 20).items()).containsExactly(view);
    }
}
