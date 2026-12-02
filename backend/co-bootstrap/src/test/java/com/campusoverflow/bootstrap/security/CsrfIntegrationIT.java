package com.campusoverflow.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
class CsrfIntegrationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void csrfEndpointReturnsTokenMatchingCookie() throws Exception {
        // 1. 发起真实的 /auth/csrf 请求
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
        assertThat(cookie).isNotNull();
        assertThat(bodyToken).isEqualTo(cookie.getValue());
    }
}
