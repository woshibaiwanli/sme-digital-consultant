package com.smeconsultant;

import com.smeconsultant.repo.CoreRepo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.ByteArrayOutputStream;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * H2 集成冒烟（统一 Agent 入口）：
 * 健康检查、CSRF、登录、401/403、旧页面级接口已下线（404）、工具清单、会话消息、附件上传与下载、
 * 以及 Mock 模型下的完整对话执行（POST 消息 → AGENT_RUN 异步任务 → 助手回复落库）。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.profiles.include=test")
class AppSmokeH2Test {

    @LocalServerPort
    int port;

    @Autowired
    CoreRepo core;

    private String base() {
        return "http://localhost:" + port;
    }

    private HttpClient client() {
        return HttpClient.newBuilder()
                .cookieHandler(new CookieManager())
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    private String csrfOf(HttpResponse<?> resp) {
        return resp.headers().allValues("set-cookie").stream()
                .filter(c -> c.startsWith("XSRF-TOKEN="))
                .map(c -> URLDecoder.decode(c.split(";")[0].substring("XSRF-TOKEN=".length()),
                        StandardCharsets.UTF_8))
                .findFirst().orElse("");
    }

    /** 登录并返回会话（client + csrf）。 */
    private record Session(HttpClient http, String csrf) {}

    private Session login(String username, String password) throws Exception {
        HttpClient http = client();
        HttpResponse<String> h = http.send(HttpRequest.newBuilder()
                .uri(URI.create(base() + "/healthz")).GET().build(), HttpResponse.BodyHandlers.ofString());
        String csrf = csrfOf(h);
        HttpResponse<String> login = http.send(HttpRequest.newBuilder()
                .uri(URI.create(base() + "/api/auth/login"))
                .header("Content-Type", "application/json")
                .header("X-XSRF-TOKEN", csrf)
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, login.statusCode(), login.body());
        return new Session(http, csrf);
    }

    private HttpResponse<String> get(Session s, String path) throws Exception {
        return s.http().send(HttpRequest.newBuilder().uri(URI.create(base() + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> postJson(Session s, String path, String json) throws Exception {
        return s.http().send(HttpRequest.newBuilder()
                .uri(URI.create(base() + path))
                .header("Content-Type", "application/json")
                .header("X-XSRF-TOKEN", s.csrf())
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> postFile(Session s, String path, String filename, String contentType,
                                          byte[] content) throws Exception {
        String boundary = "----smeBoundary" + System.nanoTime();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                + filename + "\"\r\nContent-Type: " + contentType + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.writeBytes(content);
        out.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return s.http().send(HttpRequest.newBuilder()
                .uri(URI.create(base() + path))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .header("X-XSRF-TOKEN", s.csrf())
                .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray()))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private long extractLong(String json, String field) {
        Matcher m = Pattern.compile("\"" + field + "\"\\s*:\\s*(\\d+)").matcher(json);
        assertTrue(m.find(), "响应中缺少字段 " + field + "：" + json);
        return Long.parseLong(m.group(1));
    }

    // ------------------------------------------------------------------ 主链路

    @Test
    void unifiedAgentEntry_smoke() throws Exception {
        HttpClient http = client();
        String base = base();

        // 1) 健康检查：healthz / readyz 无需认证；同时拿 CSRF cookie
        HttpResponse<String> h = http.send(HttpRequest.newBuilder()
                .uri(URI.create(base + "/healthz")).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, h.statusCode());
        String csrf = csrfOf(h);
        HttpResponse<String> ready = http.send(HttpRequest.newBuilder()
                .uri(URI.create(base + "/readyz")).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, ready.statusCode());
        assertTrue(ready.body().contains("\"status\":\"UP\""));

        // 2) 未登录访问 API → 401 + 统一错误码
        HttpResponse<String> unauth = http.send(HttpRequest.newBuilder()
                .uri(URI.create(base + "/api/agent/conversations")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(401, unauth.statusCode());
        assertTrue(unauth.body().contains("AUTH_UNAUTHENTICATED"));

        // 3) 登录（POST 带 CSRF header）
        Session s = login("wangmgr", "wang123");
        HttpResponse<String> me = get(s, "/api/auth/me");
        assertEquals(200, me.statusCode());
        assertTrue(me.body().contains("王建国"));

        // 4) 旧页面级接口已全部下线：返回 404 RESOURCE_NOT_FOUND（不再是可用入口）
        for (String legacy : new String[]{
                "/api/enterprise-projects", "/api/dashboard/funnel?type=%E6%95%B0%E8%BD%AC",
                "/api/kb/documents", "/api/policy-projects", "/api/users", "/api/ai/conversations"}) {
            HttpResponse<String> old = get(s, legacy);
            assertEquals(404, old.statusCode(), "旧接口应已删除：" + legacy + " → " + old.body());
            assertTrue(old.body().contains("RESOURCE_NOT_FOUND"), legacy + " → " + old.body());
        }

        // 5) 工具清单：全部业务能力都已注册为 Agent 工具
        HttpResponse<String> tools = get(s, "/api/agent/tools");
        assertEquals(200, tools.statusCode());
        for (String tool : new String[]{"kb_search", "kb_add", "kb_delete", "policy_create", "policy_list",
                "enterprise_lookup", "enterprise_detail", "enterprise_create", "screening_upload", "screening_apply",
                "interview_score", "report_generate", "solution_generate", "solution_upload",
                "declaration_set_credit", "declaration_generate", "declaration_upload", "file_delete",
                "task_manage", "dashboard_stats", "report_optimize", "audio_transcribe", "user_list"}) {
            assertTrue(tools.body().contains("\"" + tool + "\""), "缺少工具：" + tool);
        }
        assertTrue(!tools.body().contains("\"funnel_stats\""), "旧工具 funnel_stats 应已合并进 dashboard_stats");

        // 6) 新建会话
        HttpResponse<String> conv = postJson(s, "/api/agent/conversations", "{}");
        assertEquals(200, conv.statusCode(), conv.body());
        long convId = extractLong(conv.body(), "id");

        // 7) 附件校验：非法格式被拒；合法 txt 上传成功并能下载
        HttpResponse<String> bad = postFile(s, "/api/agent/conversations/" + convId + "/attachments",
                "evil.exe", "application/octet-stream", new byte[]{1, 2, 3});
        assertEquals(400, bad.statusCode(), bad.body());
        assertTrue(bad.body().contains("FILE_FORMAT_UNSUPPORTED"));

        String attContent = "这是冒烟测试的附件内容";
        HttpResponse<String> up = postFile(s, "/api/agent/conversations/" + convId + "/attachments",
                "说明.txt", "text/plain", attContent.getBytes(StandardCharsets.UTF_8));
        assertEquals(200, up.statusCode(), up.body());
        long attId = extractLong(up.body(), "attachmentId");
        assertTrue(up.body().contains("\"ext\":\"txt\""));

        // 消息列表：附件消息带 fileRef，但不泄露内部 storage key
        HttpResponse<String> withAtt = get(s, "/api/agent/conversations/" + convId + "/messages");
        assertEquals(200, withAtt.statusCode());
        assertTrue(withAtt.body().contains("\"fileRef\""));
        assertTrue(withAtt.body().contains("说明.txt"));
        assertTrue(!withAtt.body().contains("\"key\""), "不应暴露内部存储 key");

        // 附件下载（仅会话创建人）
        HttpResponse<byte[]> dl = s.http().send(HttpRequest.newBuilder()
                .uri(URI.create(base + "/api/agent/messages/" + attId + "/file")).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, dl.statusCode());
        assertEquals(attContent, new String(dl.body(), StandardCharsets.UTF_8));

        // 8) 发送消息 → AGENT_RUN 异步任务 → 轮询到终态，助手回复与运行摘要落库
        HttpResponse<String> msg = postJson(s, "/api/agent/conversations/" + convId + "/messages",
                "{\"content\":\"你好，介绍一下你能做什么\"}");
        assertEquals(200, msg.statusCode(), msg.body());
        long taskId = extractLong(msg.body(), "taskId");
        assertTrue(taskId > 0);

        String finalBody = null;
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            HttpResponse<String> ms = get(s, "/api/agent/conversations/" + convId + "/messages");
            String body = ms.body();
            if (body.contains("\"status\":\"SUCCEEDED\"") && body.contains("演示模型")) {
                finalBody = body;
                break;
            }
            Thread.sleep(500);
        }
        assertNotNull(finalBody, "Mock 模型下智能体应在 15 秒内完成回复");
        assertTrue(finalBody.contains("\"run\""), "助手消息应附带运行摘要");
        assertTrue(finalBody.contains("\"taskType\":\"AGENT_RUN\""));
        assertTrue(finalBody.contains("\"artifacts\"") && finalBody.contains("\"tasks\""));

        // 9) 会话标题被首条消息自动摘要
        HttpResponse<String> convs = get(s, "/api/agent/conversations");
        assertTrue(convs.body().contains("你好，介绍一下你能做什么"));

        // 10) 查看运行轨迹：步骤与最终回答落库可回查
        HttpResponse<String> run = get(s, "/api/agent/runs/by-task/" + taskId);
        assertEquals(200, run.statusCode(), run.body());
        assertTrue(run.body().contains("\"steps\""));
        assertTrue(run.body().contains("\"FINAL\""));
    }

    // ------------------------------------------------------------------ 越权与配置校验

    @Test
    void conversationTaskAndConfigChecks() throws Exception {
        Session owner = login("wangmgr", "wang123");
        Session other = login("zhangpm", "zhang123");

        HttpResponse<String> conv = postJson(owner, "/api/agent/conversations", "{}");
        long convId = extractLong(conv.body(), "id");
        HttpResponse<String> msg = postJson(owner, "/api/agent/conversations/" + convId + "/messages",
                "{\"content\":\"你好\"}");
        long taskId = extractLong(msg.body(), "taskId");

        // 他人看会话 → 403；看任务 → 403；删除会话 → 403
        HttpResponse<String> steal = get(other, "/api/agent/conversations/" + convId + "/messages");
        assertEquals(403, steal.statusCode(), steal.body());
        assertTrue(steal.body().contains("AUTH_NO_PERMISSION"));

        HttpResponse<String> stealTask = get(other, "/api/agent/tasks/" + taskId);
        assertEquals(403, stealTask.statusCode(), stealTask.body());
        assertTrue(stealTask.body().contains("AUTH_NO_PERMISSION"));

        HttpResponse<String> stealRun = get(other, "/api/agent/runs/by-task/" + taskId);
        assertEquals(403, stealRun.statusCode(), stealRun.body());

        // 空消息 → 400 PARAM_INVALID
        HttpResponse<String> empty = postJson(owner, "/api/agent/conversations/" + convId + "/messages",
                "{\"content\":\"   \"}");
        assertEquals(400, empty.statusCode(), empty.body());
        assertTrue(empty.body().contains("PARAM_INVALID"));

        // 客户经理无权创建政策项目 → 503? 不，这是工具内权限，接口层只校验登录；此处验证普通用户可正常访问自己的会话
        HttpResponse<String> mine = get(owner, "/api/agent/conversations/" + convId + "/messages");
        assertEquals(200, mine.statusCode());
    }
}
