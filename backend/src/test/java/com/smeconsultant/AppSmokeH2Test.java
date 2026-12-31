package com.smeconsultant;

import com.smeconsultant.repo.CoreRepo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * H2 集成冒烟：健康检查、CSRF、登录、401、企业-项目创建与状态推导（待初筛）。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.profiles.include=test")
class AppSmokeH2Test {

    @LocalServerPort
    int port;

    @Autowired
    CoreRepo core;

    private HttpClient client() {
        return HttpClient.newBuilder()
                .cookieHandler(new CookieManager())
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    private String csrfOf(HttpResponse<?> resp) {
        return resp.headers().allValues("set-cookie").stream()
                .filter(c -> c.startsWith("XSRF-TOKEN="))
                .map(c -> java.net.URLDecoder.decode(
                        c.split(";")[0].substring("XSRF-TOKEN=".length()),
                        java.nio.charset.StandardCharsets.UTF_8))
                .findFirst().orElse("");
    }

    @Test
    void loginAndCreateFlow() throws Exception {
        HttpClient http = client();
        String base = "http://localhost:" + port;

        // 1) healthz：无需认证，同时获取 CSRF cookie
        HttpResponse<String> h = http.send(HttpRequest.newBuilder()
                .uri(URI.create(base + "/healthz")).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, h.statusCode());
        String csrf = csrfOf(h);

        // 2) 未登录访问 API → 401 + 统一错误码
        HttpResponse<String> unauth = http.send(HttpRequest.newBuilder()
                .uri(URI.create(base + "/api/auth/me")).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(401, unauth.statusCode());
        assertTrue(unauth.body().contains("AUTH_UNAUTHENTICATED"));

        // 3) 登录（POST 带 CSRF header）
        HttpResponse<String> login = http.send(HttpRequest.newBuilder()
                .uri(URI.create(base + "/api/auth/login"))
                .header("Content-Type", "application/json")
                .header("X-XSRF-TOKEN", csrf)
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"username\":\"wangmgr\",\"password\":\"wang123\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, login.statusCode(), login.body());
        assertTrue(login.body().contains("王建国"));

        // 4) 客户经理创建政策项目 → 403
        HttpResponse<String> denied = http.send(HttpRequest.newBuilder()
                .uri(URI.create(base + "/api/policy-projects"))
                .header("Content-Type", "application/json")
                .header("X-XSRF-TOKEN", csrf)
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"code\":\"P-TEST-1\",\"name\":\"测试政策项目\",\"type\":\"数转\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(403, denied.statusCode());
        assertTrue(denied.body().contains("AUTH_NO_PERMISSION"));

        // 5) 底层造数：企业-项目 → 详情应返回 待初筛
        long entId = core.insertEnterprise("测试企业A（冒烟）", "装备制造", "测试地址1", 1L);
        long epId = core.insertEp(entId, core.insertPolicy("P-TEST-2", "测试政策项目2", "数转", null, null, null, null, 1L), null, 1L);
        HttpResponse<String> detail = http.send(HttpRequest.newBuilder()
                .uri(URI.create(base + "/api/enterprise-projects/" + epId)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, detail.statusCode());
        assertTrue(detail.body().contains("TO_SCREENING"));
        assertTrue(detail.body().contains("conclusionEffective"));

        // 6) 列表
        HttpResponse<String> list = http.send(HttpRequest.newBuilder()
                .uri(URI.create(base + "/api/enterprise-projects?size=5")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, list.statusCode());
        assertTrue(list.body().contains("测试企业A"));

        // 7) 看板漏斗（默认当年区间）
        HttpResponse<String> funnel = http.send(HttpRequest.newBuilder()
                .uri(URI.create(base + "/api/dashboard/funnel?type=数转")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, funnel.statusCode());
        assertTrue(funnel.body().contains("screening"));
    }
}
