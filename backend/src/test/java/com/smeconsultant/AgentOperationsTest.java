package com.smeconsultant;

import com.smeconsultant.agent.AgentArtifactService;
import com.smeconsultant.agent.AgentAttachmentService;
import com.smeconsultant.agent.AgentConversationService;
import com.smeconsultant.agent.AgentRunService;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolRegistry;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.repo.AgentRepo;
import com.smeconsultant.repo.AiRepo;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.FileRepo;
import com.smeconsultant.repo.Rows.EpRow;
import com.smeconsultant.repo.Rows.SurveyRow;
import com.smeconsultant.repo.Rows.TaskRow;
import com.smeconsultant.repo.TaskRepo;
import com.smeconsultant.workflow.FileService;
import com.smeconsultant.workflow.ScreeningService;
import com.smeconsultant.workflow.StatusService;
import com.smeconsultant.workflow.TaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 统一 Agent 入口的操作型工具集成测试（真实 H2 + Flyway V1~V3）：
 * 工具注册完整性、政策/企业/初筛/评分/任务工具、知识库与用户工具、报告改写与语音/删除工具、
 * 以及任务重试保留业务引用与智能体归属。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.profiles.include=test")
class AgentOperationsTest {

    private static final Path TEMPLATES = Paths.get("..", "templates").toAbsolutePath().normalize();

    @Autowired ToolRegistry tools;
    @Autowired CoreRepo core;
    @Autowired AiRepo aiRepo;
    @Autowired FileRepo fileRepo;
    @Autowired FileService fileService;
    @Autowired TaskRepo taskRepo;
    @Autowired TaskService taskService;
    @Autowired AgentRepo agentRepo;
    @Autowired AgentAttachmentService attachmentService;
    @Autowired AgentArtifactService artifactService;
    @Autowired AgentConversationService conversations;
    @Autowired AgentRunService runService;
    @Autowired ScreeningService screening;
    @Autowired StatusService statusService;

    // ------------------------------------------------------------------ helpers

    private long uid(String username) {
        return core.findUser(username).orElseThrow().id();
    }

    private long newConv(long userId) {
        return conversations.createConversation(null, userId, null);
    }

    private long newRun(long convId, long userId) {
        return agentRepo.insertRun(convId, null, userId, "测试运行", 8, "mock");
    }

    private long newEp(String name, long userId) {
        String code = "P-" + System.nanoTime();
        long policyId = core.insertPolicy(code, "测试政策-" + code, "数转", "测试区域", null, null, null, userId);
        long entId = core.insertEnterprise(name, null, null, userId);
        return core.insertEp(entId, policyId, null, userId);
    }

    private ToolRegistry.ToolResult call(String tool, Map<String, Object> args, long runId, long convId, long userId) {
        return tools.execute(tool, args, new ToolContext(runId, convId, userId));
    }

    private long extractLong(String text, String field) {
        Matcher m = Pattern.compile("\"" + field + "\"\\s*:\\s*(\\d+)").matcher(text);
        assertTrue(m.find(), "缺少字段 " + field + "：" + text);
        return Long.parseLong(m.group(1));
    }

    private byte[] template(String relative) throws Exception {
        return Files.readAllBytes(TEMPLATES.resolve(relative));
    }

    private long uploadAttachment(long convId, long userId, String filename, String mime, byte[] bytes) {
        Map<String, Object> r = conversations.uploadAttachment(convId,
                new MockMultipartFile("file", filename, mime, bytes), userId);
        return ((Number) r.get("attachmentId")).longValue();
    }

    // ------------------------------------------------------------------ tests

    @Test
    void allToolsRegistered_exactlyUnifiedOperations() {
        Set<String> names = tools.listForUi().stream().map(m -> m.get("name")).collect(Collectors.toSet());
        Set<String> expected = Set.of(
                "kb_search", "kb_list", "kb_add", "kb_delete",
                "policy_list", "policy_create",
                "enterprise_lookup", "enterprise_detail", "enterprise_create",
                "screening_upload", "screening_apply", "interview_score",
                "report_generate", "solution_generate", "solution_upload",
                "declaration_set_credit", "declaration_generate", "declaration_upload",
                "file_delete", "task_manage", "dashboard_stats",
                "report_optimize", "audio_transcribe", "user_list");
        assertEquals(expected, names);
        // 工具描述与参数说明必须完整（会进入系统提示词）
        for (Map<String, String> t : tools.listForUi()) {
            assertFalse(t.get("description") == null || t.get("description").isBlank(), t.get("name"));
            assertFalse(t.get("argsSpec") == null || t.get("argsSpec").isBlank(), t.get("name"));
        }
    }

    @Test
    void policyAndEnterpriseLifecycle_throughTools() {
        long pm = uid("zhangpm");
        long cm = uid("wangmgr");
        long runId = newRun(newConv(cm), cm);

        // 客户经理不能创建政策项目
        var denied = call("policy_create", Map.of("code", "P-DENY-" + System.nanoTime(), "name", "越权政策"), runId, 0, cm);
        assertFalse(denied.success());
        assertTrue(denied.observation().contains("仅系统管理员或项目经理"), denied.observation());

        // 项目经理创建政策项目
        String code = "P-AUTO-" + System.nanoTime();
        String policyName = "数转专项-" + code;
        var created = call("policy_create", Map.of("code", code, "name", policyName, "region", "随州市"), runId, 0, pm);
        assertTrue(created.success(), created.observation());
        long policyId = extractLong(created.observation(), "id");

        var policies = call("policy_list", Map.of(), runId, 0, cm);
        assertTrue(policies.success());
        assertTrue(policies.observation().contains(code), policies.observation());

        // 新建企业-项目
        String entName = "智能体测试企业-" + code;
        var ep = call("enterprise_create", Map.of("enterpriseName", entName, "policyProjectId", policyId), runId, 0, cm);
        assertTrue(ep.success(), ep.observation());
        long epId = extractLong(ep.observation(), "epId");
        assertEquals(StatusService.TO_SCREENING, statusService.statusOf(epId));

        // 查询列表与详情
        var lookup = call("enterprise_lookup", Map.of("name", entName), runId, 0, cm);
        assertTrue(lookup.success());
        assertTrue(lookup.observation().contains(entName) && lookup.observation().contains("待初筛"), lookup.observation());

        var detail = call("enterprise_detail", Map.of("epId", epId), runId, 0, cm);
        assertTrue(detail.success(), detail.observation());
        assertTrue(detail.observation().contains("待初筛"));
        assertTrue(detail.observation().contains(entName));

        // 不存在的政策项目 → 友好错误（提示先创建）
        var noPolicy = call("enterprise_create", Map.of("enterpriseName", "无政策企业-" + code), runId, 0, cm);
        // 若平台里有多个政策项目 → 提示指定；否则成功/失败都应有可读原因，不允许 500
        assertNotNull(noPolicy);
        if (!noPolicy.success()) {
            assertTrue(noPolicy.observation().contains("政策项目"), noPolicy.observation());
        }
    }

    @Test
    void screeningApply_mergesFieldsAndRequiresConclusion() {
        long cm = uid("wangmgr");
        long epId = newEp("初筛保存测试-" + System.nanoTime(), cm);
        long runId = newRun(newConv(cm), cm);

        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("name", "初筛保存测试企业-改名");
        fields.put("address", "测试地址 1 号");
        fields.put("industry", "装备制造");
        fields.put("employees", "86 人");
        fields.put("yearOutput", "2000万-5000万");
        fields.put("digitalStage", "单点系统（孤岛）");
        fields.put("willingness", "高（主动想做）");
        fields.put("systems", "无系统");
        fields.put("priority", "A 优先跟进");
        fields.put("surveyDate", "2027-01-12");
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("epId", epId);
        args.put("conclusion", "约深度访谈");
        args.put("fields", fields);

        var r = call("screening_apply", args, runId, 0, cm);
        assertTrue(r.success(), r.observation());
        assertTrue(r.observation().contains("已保存"));
        EpRow ep = core.getEp(epId).orElseThrow();
        assertEquals("INTERVIEW", ep.screeningConclusion());
        assertEquals("单点系统（孤岛）", ep.digitalStage());
        assertEquals("初筛保存测试企业-改名", core.getEnterprise(ep.enterpriseId()).orElseThrow().name());

        // 新项目没有结论 → 拒绝保存并提示需要向用户确认
        long ep2 = newEp("初筛无结论测试-" + System.nanoTime(), cm);
        var r2 = call("screening_apply", Map.of("epId", ep2, "industry", "装备制造"), runId, 0, cm);
        assertFalse(r2.success());
        assertTrue(r2.observation().contains("缺少初筛结论"), r2.observation());

        // 非法结论 → 拒绝
        var r3 = call("screening_apply", Map.of("epId", ep2, "conclusion", "随便写"), runId, 0, cm);
        assertFalse(r3.success(), r3.observation());
    }

    @Test
    void interviewScore_deterministicThenGateAndTaskBinding() throws Exception {
        long cm = uid("wangmgr");
        long epId = newEp("评分链路测试-" + System.nanoTime(), cm);
        long convId = newConv(cm);
        long runId = newRun(convId, cm);

        // 初筛表已上传 + 结论=约深度访谈（深度访谈前置条件）
        fileService.saveUpload(epId, "screening", "form", true,
                new MockMultipartFile("file", "初筛调研表.docx", "application/octet-stream",
                        template("samples/样例A-初筛调研表-已填写.docx")),
                FileService.DOC_DOCX, 20 * FileService.MB, cm);
        call("screening_apply", Map.of("epId", epId, "conclusion", "约深度访谈", "fields",
                Map.of("name", "评分链路测试企业", "industry", "装备制造")), runId, 0, cm);

        // 上传评测表并评分（样例 A 期望 32 分一级）
        long attId = uploadAttachment(convId, cm, "样例A-评测调研表-已填写.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                template("samples/样例A-评测调研表-已填写.xlsx"));
        var scored = call("interview_score", Map.of("epId", epId, "attachmentId", attId), runId, convId, cm);
        assertTrue(scored.success(), scored.observation());
        assertTrue(scored.observation().contains("\"totalScore\":32"), scored.observation());
        assertTrue(scored.observation().contains("\"level\":\"一级\""), scored.observation());
        SurveyRow survey = aiRepo.latestSurvey(epId).orElseThrow();
        assertEquals(32, survey.totalScore());
        assertEquals("一级", survey.level());

        var detail = call("enterprise_detail", Map.of("epId", epId), runId, 0, cm);
        assertTrue(detail.observation().contains("\"totalScore\":32"), detail.observation());

        // 尚无诊断报告 → 方案智能生成被准入 gate 拒绝
        var blocked = call("solution_generate", Map.of("epId", epId), runId, 0, cm);
        assertFalse(blocked.success(), blocked.observation());
        assertTrue(blocked.observation().contains("诊断报告"), blocked.observation());

        // 提交诊断报告生成任务 → 任务绑定到本次 agent_run，可在运行轨迹中查到
        var reportTask = call("report_generate", Map.of("epId", epId), runId, 0, cm);
        assertTrue(reportTask.success(), reportTask.observation());
        long taskId = extractLong(reportTask.observation(), "taskId");
        assertEquals(runId, taskRepo.agentRunIdOf(taskId));
        @SuppressWarnings("unchecked")
        List<Object> runTasks = (List<Object>) runService.runWithSteps(runId).get("tasks");
        assertFalse(runTasks.isEmpty(), "运行轨迹应包含本次运行提交的后台任务");
    }

    @Test
    void kbAndUserTools() {
        long admin = uid("admin");
        long cm = uid("wangmgr");
        long runId = newRun(newConv(admin), admin);

        String keyword = "量子星链专线-Agent-" + System.nanoTime();
        String title = "测试知识文档-" + keyword;
        var added = call("kb_add", Map.of("title", title, "category", "测试",
                "content", "本文档说明：" + keyword + " 的申报要求与改造路径。"), runId, 0, admin);
        assertTrue(added.success(), added.observation());
        long docId = extractLong(added.observation(), "documentId");
        assertTrue(added.observation().contains("\"chunkCount\""));

        var search = call("kb_search", Map.of("query", keyword, "topK", 3), runId, 0, admin);
        assertTrue(search.success());
        assertTrue(search.observation().contains(keyword), search.observation());

        var listed = call("kb_list", Map.of(), runId, 0, admin);
        assertTrue(listed.observation().contains(title));

        var deleted = call("kb_delete", Map.of("documentId", docId), runId, 0, admin);
        assertTrue(deleted.success(), deleted.observation());

        var searchAfter = call("kb_search", Map.of("query", keyword, "topK", 3), runId, 0, admin);
        assertFalse(searchAfter.observation().contains(title), "删除后不应再检索到该文档");

        // 用户列表：仅管理员
        var denied = call("user_list", Map.of(), runId, 0, cm);
        assertFalse(denied.success());
        assertTrue(denied.observation().contains("仅系统管理员"), denied.observation());
        var ok = call("user_list", Map.of(), runId, 0, admin);
        assertTrue(ok.success(), ok.observation());
        assertTrue(ok.observation().contains("系统管理员") && ok.observation().contains("zhangpm"));
    }

    @Test
    void reportOptimize_audioTranscribe_fileDelete_createArtifactsAndAudit() throws Exception {
        long cm = uid("wangmgr");
        long convId = newConv(cm);
        long runId = newRun(convId, cm);

        // 1) 报告改写：上传报告模板 → 改写 → 生成产物（不覆盖原文件）
        byte[] report = template("diagnosis/诊断报告模板-v1.docx");
        uploadAttachment(convId, cm, "诊断报告-测试.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", report);
        var opt = call("report_optimize", Map.of("instruction", "把这部分总结一下"), runId, convId, cm);
        assertTrue(opt.success(), opt.observation());
        long artifactId = extractLong(opt.observation(), "artifactId");
        assertFalse(artifactService.listByRun(runId).isEmpty());
        var art = artifactService.read(artifactId, cm);
        assertTrue(art.bytes().length > 100);
        // 他人不可下载该产物
        long other = uid("zhangpm");
        assertThrows(BizException.class, () -> artifactService.read(artifactId, other));

        // 2) 语音转文字：上传 wav → 转写文本（Mock ASR）
        uploadAttachment(convId, cm, "访谈录音.wav", "audio/wav", new byte[]{'R', 'I', 'F', 'F', 0, 0, 0, 0});
        var asr = call("audio_transcribe", Map.of(), runId, convId, cm);
        assertTrue(asr.success(), asr.observation());
        assertTrue(asr.observation().contains("\"text\""), asr.observation());

        // 3) 删除环节文件
        long epId = newEp("文件删除测试-" + System.nanoTime(), cm);
        long fileId = fileService.saveGenerated(epId, "solution", "plan", "测试方案.docx", report, cm).id();
        var del = call("file_delete", Map.of("fileId", fileId), runId, convId, cm);
        assertTrue(del.success(), del.observation());
        assertTrue(fileRepo.getFile(fileId).isEmpty());
    }

    @Test
    void taskRetry_preservesBizRefAndRunBinding() {
        long cm = uid("wangmgr");
        long convId = newConv(cm);
        long runId = newRun(convId, cm);
        long epId = newEp("重试测试-" + System.nanoTime(), cm);

        // 用 REPORT_GENERATE 模拟失败任务：重试后即使被 Worker 领取，也只会因缺少评测结果得到可读失败，不产生崩溃日志
        long taskId = taskService.create("REPORT_GENERATE", epId, "interview", "hash-" + System.nanoTime(), cm);
        taskRepo.updateBizRef(taskId, "12345");
        taskRepo.bindAgentRunIfAbsent(taskId, runId);
        taskRepo.fail(taskId, ErrorCodes.AI_GEN_FAILED, "模拟模型失败", true);

        long newId = taskService.retry(taskId, cm);
        TaskRow retried = taskRepo.find(newId).orElseThrow();
        assertEquals("pending", retried.status());
        assertEquals("12345", retried.bizRef(), "重试必须保留原任务的业务引用");
        assertEquals(runId, taskRepo.agentRunIdOf(newId), "重试任务必须保留智能体归属");
        assertEquals("failed", taskRepo.find(taskId).orElseThrow().status(), "旧任务保留作审计");

        // 任务工具：本人可查状态；他人视角被拒绝
        var statusOk = call("task_manage", Map.of("action", "status", "taskId", newId), runId, convId, cm);
        assertTrue(statusOk.success(), statusOk.observation());
        assertTrue(statusOk.observation().contains("\"status\":\"pending\""), statusOk.observation());

        long other = uid("lisol");
        var denied = call("task_manage", Map.of("action", "status", "taskId", newId), runId, convId, other);
        assertFalse(denied.success());
        assertTrue(denied.observation().contains("无权操作该任务"), denied.observation());
    }
}
