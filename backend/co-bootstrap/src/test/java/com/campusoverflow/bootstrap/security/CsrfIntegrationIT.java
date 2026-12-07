package com.campusoverflow.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campusoverflow.identity.application.AuthenticationAuditService;
import com.campusoverflow.identity.application.LoginThrottle;
import com.campusoverflow.identity.application.UserQueryService;
import com.campusoverflow.identity.application.UserRegistrationService;
import com.campusoverflow.identity.interfaces.AuthController;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * #185 的回归保护：走真实的 Spring Security 过滤链（{@link SecurityConfig} 里的
 * {@link SpaCsrfTokenRequestHandler} + {@link CsrfCookieFilter}）和真实的
 * {@link AuthController}，断言 {@code GET /api/v1/auth/csrf} 响应体里的 token
 * 与 {@code XSRF-TOKEN} Cookie 原值完全一致。
 *
 * <p>用 {@code @WebMvcTest} 切片而不是 {@code @SpringBootTest}：本用例只关心
 * web + security 这层契约，不需要 MySQL/Redis。原先的全上下文版本必须连上数据
 * 库才能启动，而 CI runner 上 Testcontainers 起不了 MySQL 容器时会以
 * “ApplicationContext 加载失败”红掉——那是环境问题，不是契约被破坏。</p>
 */
@WebMvcTest(controllers = AuthController.class)
@Import(SecurityConfig.class)
class CsrfIntegrationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private UserRegistrationService registration;

    @MockBean
    private UserQueryService userQuery;

    @MockBean
    private AuthenticationManager authenticationManager;

    @MockBean
    private LoginThrottle throttle;

    @MockBean
    private AuthenticationAuditService authAudit;

    @Test
    void csrfEndpointReturnsTokenMatchingCookie() throws Exception {
        // 1. 发起真实的 /auth/csrf 请求（经过 SecurityConfig 的真实过滤链）
        MvcResult result = mockMvc.perform(get("/api/v1/auth/csrf"))
            .andExpect(status().isOk())
            .andReturn();

        // 2. 解析 JSON body 里的 token
        String responseBody = result.getResponse().getContentAsString();
        JsonNode rootNode = objectMapper.readTree(responseBody);
        String bodyToken = rootNode.path("token").asText();

        // 3. 获取响应头 Set-Cookie 里的 XSRF-TOKEN
        Cookie cookie = result.getResponse().getCookie("XSRF-TOKEN");

        // 4. 核心契约断言：body 里的 token 必须与 Cookie 的原值完全一致！
        //    若把 SpaCsrfTokenRequestHandler.handle() 改回 XOR 掩码，
        //    bodyToken 与 cookie.getValue() 不再相等，这条立刻失败。
        assertThat(cookie).isNotNull();
        assertThat(bodyToken).isEqualTo(cookie.getValue());
    }
}
