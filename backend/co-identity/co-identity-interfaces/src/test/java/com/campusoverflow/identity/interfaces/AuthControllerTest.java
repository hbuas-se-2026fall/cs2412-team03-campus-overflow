package com.campusoverflow.identity.interfaces;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.campusoverflow.identity.application.AuthenticationAuditService;
import com.campusoverflow.identity.application.LoginThrottle;
import com.campusoverflow.identity.application.MeView;
import com.campusoverflow.identity.application.UserQueryService;
import com.campusoverflow.identity.application.UserRegistrationService;
import com.campusoverflow.shared.security.Actor;
import com.campusoverflow.shared.security.ActorAware;
import com.campusoverflow.shared.security.Role;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;

/**
 * 认证接口：登录成功/失败/限流三条分支，以及会话固定攻击防护。
 *
 * <p>登录是最值得盯的一个端点，这里的每个断言都对应一条真实的安全要求：
 * 失败必须计数、成功必须清零、被限流时不能去验密码、认证成功后必须换会话 ID。
 */
class AuthControllerTest {

    private UserRegistrationService registration;
    private UserQueryService userQuery;
    private AuthenticationManager authenticationManager;
    private SecurityContextRepository securityContextRepository;
    private LoginThrottle throttle;
    private AuthenticationAuditService authAudit;
    private AuthController controller;

    private HttpServletRequest request;
    private HttpServletResponse response;
    private final MeView me = new MeView(42L, "230593641", "Ryan Liu", "student@example.edu.cn",
            Role.STUDENT, true, "计算机工程学院", "软件工程 2401", java.util.List.of());

    @BeforeEach
    void setUp() {
        registration = mock(UserRegistrationService.class);
        userQuery = mock(UserQueryService.class);
        authenticationManager = mock(AuthenticationManager.class);
        securityContextRepository = mock(SecurityContextRepository.class);
        throttle = mock(LoginThrottle.class);
        authAudit = mock(AuthenticationAuditService.class);
        request = mock(HttpServletRequest.class);
        response = mock(HttpServletResponse.class);
        controller = new AuthController(registration, userQuery, authenticationManager,
                securityContextRepository, throttle, authAudit);
        when(userQuery.me(42L)).thenReturn(me);
    }

    @AfterEach
    void tearDown() {
        // 登录会往 ThreadLocal 里写 SecurityContext，测试之间不清会互相污染
        SecurityContextHolder.clearContext();
    }

    /**
     * 认证主体只需要满足 ActorAware（共享内核里的接口）就能被登录流程消费。
     * 这里用测试桩而不是 SecurityUser——接口层本来就不该依赖 infrastructure 层的具体实现，
     * 用桩能同时验证「登录流程只依赖抽象」这一点。
     */
    private Authentication authenticatedPrincipal() {
        ActorAware principal = () -> new Actor(42L, "Ryan Liu", Role.STUDENT);
        return UsernamePasswordAuthenticationToken.authenticated(
                principal, null, java.util.List.of());
    }

    // ---------------- 登录成功 ----------------

    @Test
    void successfulLoginReturnsMeAndSavesContext() {
        when(throttle.isBlocked("230593641")).thenReturn(false);
        when(authenticationManager.authenticate(any())).thenReturn(authenticatedPrincipal());

        MeView out = controller.login(new AuthController.LoginRequest("230593641", "Passw0rd!"), request, response);

        assertThat(out).isEqualTo(me);
        verify(throttle).reset("230593641");                       // 成功要清零计数
        verify(authAudit).loginSucceeded(42L, "230593641");
        verify(securityContextRepository).saveContext(any(SecurityContext.class), eq(request), eq(response));
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
    }

    /** 防御会话固定攻击：已存在会话时，认证成功必须换一个新的 session id。 */
    @Test
    void successfulLoginRotatesExistingSessionId() {
        when(throttle.isBlocked("230593641")).thenReturn(false);
        when(authenticationManager.authenticate(any())).thenReturn(authenticatedPrincipal());
        HttpSession session = mock(HttpSession.class);
        when(request.getSession(false)).thenReturn(session);

        controller.login(new AuthController.LoginRequest("230593641", "Passw0rd!"), request, response);

        verify(request).changeSessionId();
    }

    /** 本来就没有会话时不该凭空造一个（getSession(true)），否则固定会话防护会被绕过。 */
    @Test
    void loginWithoutExistingSessionDoesNotRotateId() {
        when(throttle.isBlocked("230593641")).thenReturn(false);
        when(authenticationManager.authenticate(any())).thenReturn(authenticatedPrincipal());
        when(request.getSession(false)).thenReturn(null);

        controller.login(new AuthController.LoginRequest("230593641", "Passw0rd!"), request, response);

        verify(request, never()).changeSessionId();
    }

    // ---------------- 登录失败 ----------------

    @Test
    void wrongPasswordCountsFailureAndReportsGenericMessage() {
        when(throttle.isBlocked("230593641")).thenReturn(false);
        when(authenticationManager.authenticate(any()))
                .thenThrow(new BadCredentialsException("bad credentials"));

        assertThatThrownBy(() -> controller.login(
                new AuthController.LoginRequest("230593641", "wrong"), request, response))
                .isInstanceOf(BadCredentialsException.class)
                // 不能把「用户不存在」和「密码错误」区分开，否则可枚举账号
                .hasMessage("账号或密码错误");

        verify(throttle).recordFailure("230593641");
        verify(throttle, never()).reset(any());
        verify(authAudit).loginFailed("230593641", "BadCredentialsException");
        verify(securityContextRepository, never()).saveContext(any(), any(), any());
    }

    /** 被限流时必须在验密码之前就拒绝，不能白白花一次 BCrypt 的开销。 */
    @Test
    void throttledLoginIsRejectedBeforePasswordCheck() {
        when(throttle.isBlocked("230593641")).thenReturn(true);

        assertThatThrownBy(() -> controller.login(
                new AuthController.LoginRequest("230593641", "Passw0rd!"), request, response))
                .isInstanceOf(LockedException.class);

        verifyNoInteractions(authenticationManager);
        verifyNoInteractions(securityContextRepository);
        verify(authAudit).loginFailed("230593641", "THROTTLED");
        // 被限流时不应再累加计数（已经是锁定状态了）
        verify(throttle, never()).recordFailure(any());
    }

    /**
     * 限流按用户名字符串计数，与账号是否真实存在无关：
     * 不存在的用户名同样会被 isBlocked 拦住，因此 429 不会泄露「这个账号存在」。
     * 这里用同一个 isBlocked 断言把这条性质钉住。
     */
    @Test
    void throttleIsKeyedByUsernameRegardlessOfExistence() {
        when(throttle.isBlocked("no-such-user")).thenReturn(true);

        assertThatThrownBy(() -> controller.login(
                new AuthController.LoginRequest("no-such-user", "x"), request, response))
                .isInstanceOf(LockedException.class);
    }

    // ---------------- 注册 / 当前用户 / CSRF ----------------

    @Test
    void registerReturnsCreatedWithId() {
        when(registration.register(any())).thenReturn(7L);

        var res = controller.register(new AuthController.RegisterRequest(
                "230593641", "Ryan Liu", "student@example.edu.cn", "Passw0rd!", "计算机工程学院", "软件工程 2401"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(res.getBody()).containsEntry("id", 7L);
    }

    @Test
    void meUsesActorUserIdNotUsername() {
        assertThat(controller.me(new Actor(42L, "Ryan Liu", Role.STUDENT))).isEqualTo(me);
        verify(userQuery).me(42L);
    }

    @Test
    void csrfExposesHeaderNameAndToken() {
        var token = mock(org.springframework.security.web.csrf.CsrfToken.class);
        when(token.getHeaderName()).thenReturn("X-XSRF-TOKEN");
        when(token.getToken()).thenReturn("abc");

        var out = controller.csrf(token);

        assertThat(out).containsEntry("headerName", "X-XSRF-TOKEN").containsEntry("token", "abc");
    }

    // ---------------- 注册参数约束 ----------------

    @Test
    void passwordMustBeAtLeastEightChars() throws Exception {
        var accessor = AuthController.RegisterRequest.class.getDeclaredMethod("password");
        var size = accessor.getAnnotation(jakarta.validation.constraints.Size.class);

        assertThat(size).isNotNull();
        assertThat(size.min()).isEqualTo(8);
        assertThat(size.max()).isEqualTo(64);
    }

    @Test
    void usernameLengthIsBounded() throws Exception {
        var accessor = AuthController.RegisterRequest.class.getDeclaredMethod("username");
        var size = accessor.getAnnotation(jakarta.validation.constraints.Size.class);

        assertThat(size.min()).isEqualTo(4);
        assertThat(size.max()).isEqualTo(20);
    }
}
