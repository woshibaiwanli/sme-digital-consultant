package com.smeconsultant;

import com.smeconsultant.agent.AgentRunService;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.knowledge.KnowledgeService;
import com.smeconsultant.llm.LlmClient;
import com.smeconsultant.repo.AgentRepo;
import com.smeconsultant.repo.AiRepo;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.TaskRepo;
import com.smeconsultant.repo.Rows.AgentRunRow;
import com.smeconsultant.repo.Rows.AgentStepRow;
import com.smeconsultant.repo.Rows.KbDocumentRow;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真实数据库（H2 MySQL 模式，Flyway 全量迁移）上的知识库 + 智能体 ReAct 全流程集成测试。
 * 模型层用脚本化 LLM（@Primary LlmClient）精确驱动 ReAct 分支：多步工具调用 / 未知工具 / 最大步数 / 解析失败 / 记忆。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.profiles.include=test")
@Import(AgentKnowledgeFlowTest.ScriptedConfig.class)
class AgentKnowledgeFlowTest {

    // ------------------------------------------------------------------ 脚本化 LLM

    static class ScriptedLlm implements LlmClient {
        private final Deque<String> queue = new ArrayDeque<>();
        volatile String lastRole = "";
        volatile String lastSystemPrompt = "";
        volatile String lastUserPrompt = "";

        void reset(String... responses) {
            queue.clear();
            queue.addAll(Arrays.asList(responses));
            lastRole = "";
            lastSystemPrompt = "";
            lastUserPrompt = "";
        }

        @Override
        public String completeJson(String role, String systemPrompt, String userPrompt) {
            lastRole = role;
            lastSystemPrompt = systemPrompt;
            lastUserPrompt = userPrompt;
            String r = queue.poll();
            if (r == null) {
                throw new BizException(ErrorCodes.AI_GEN_FAILED, "脚本响应已用尽");
            }
            return r;
        }

        @Override
        public boolean isMock() {
            return true;
        }

        @Override
        public String modelInfo(String role) {
            return "scripted/test-model";
        }
    }

    @TestConfiguration
    static class ScriptedConfig {
        @Bean
        @Primary
        ScriptedLlm scriptedLlm() {
            return new ScriptedLlm();
        }
    }

    @Autowired
    ScriptedLlm scripted;
    @Autowired
    AgentRunService agentRunService;
    @Autowired
    AgentRepo agentRepo;
    @Autowired
    AiRepo aiRepo;
    @Autowired
    CoreRepo core;
    @Autowired
    KnowledgeService knowledge;
    @Autowired
    TaskRepo taskRepo;

    // ------------------------------------------------------------------ 知识库

    @Test
    void knowledgeIngestSearchDelete_usesRealDb() {
        String unique = "量子加密专线带宽升级方案";
        KbDocumentRow doc = knowledge.addText("测试知识文档-" + System.nanoTime(), "测试", """
                这是一篇测试文档。
                核心要求：%s，要求企业在本年度内完成专线带宽升级。
                其他内容：台账、巡检、备份。
                """.formatted(unique), 7L);
        assertTrue(doc.chunkCount() >= 1);
        assertNotNull(doc.id());

        // 检索命中（走数据库切块 + BM25）
        List<Map<String, Object>> hits = knowledge.search("量子加密专线", 3);
        assertFalse(hits.isEmpty());
        assertEquals(doc.id(), ((Number) hits.get(0).get("documentId")).longValue());
        assertEquals(doc.title(), hits.get(0).get("title"));
        assertTrue(String.valueOf(hits.get(0).get("snippet")).contains("量子加密"));

        // 删除后：切块与文档一起消失，检索不再命中
        knowledge.delete(doc.id(), 7L);
        List<Map<String, Object>> after = knowledge.search("量子加密专线", 3);
        assertTrue(after.stream().noneMatch(h -> ((Number) h.get("documentId")).longValue() == doc.id()));
    }

    @Test
    void seededKnowledgeSearchable() {
        // SeedRunner 启动时写入 3 篇演示知识文档
        assertTrue(knowledge.count() >= 3);
        List<Map<String, Object>> hits = knowledge.search("设备联网率 网络设施", 3);
        assertFalse(hits.isEmpty());
        assertTrue(hits.stream().anyMatch(h -> String.valueOf(h.get("title")).contains("设备联网")));
    }

    // ------------------------------------------------------------------ ReAct

    private record RunSeed(long runId, long convId, long placeholderId) {}

    private RunSeed newRun(String question, int maxSteps) {
        long convId = aiRepo.insertConversation(null, 7L, "t-" + System.nanoTime());
        long placeholder = aiRepo.insertMessage(convId, "ASSISTANT", "正在推理…", null, null);
        long runId = agentRepo.insertRun(convId, placeholder, 7L, question, maxSteps, "scripted/test-model");
        return new RunSeed(runId, convId, placeholder);
    }

    private static String action(String thought, String tool, String argsJson) {
        return "{\"thought\":\"" + thought + "\",\"action\":\"" + tool + "\",\"action_input\":" + argsJson + "}";
    }

    private static String finalJson(String thought, String answer) {
        return "{\"thought\":\"" + thought + "\",\"final_answer\":\"" + answer + "\"}";
    }

    @Test
    void reactLoop_kbSearchThenFinal_persistsStepsAnswerAndMemory() {
        RunSeed seed = newRun("知识库里设备联网改造有什么要求？", 5);
        scripted.reset(
                action("先查知识库", "kb_search", "{\"query\":\"设备联网改造\",\"topK\":3}"),
                finalJson("根据知识库回答", "根据知识库，设备联网改造要求包括：关键设备联网并采集数据、划分办公与生产网络、定期备份。")
        );
        agentRunService.execute(seed.runId(), null);

        AgentRunRow run = agentRepo.findRun(seed.runId()).orElseThrow();
        assertEquals("SUCCEEDED", run.status());
        assertTrue(run.answer().contains("设备联网改造要求"));
        assertTrue(run.stepsCount() >= 4);

        List<AgentStepRow> steps = agentRepo.listSteps(seed.runId());
        List<String> types = steps.stream().map(AgentStepRow::type).toList();
        assertEquals(List.of("THOUGHT", "ACTION", "OBSERVATION", "FINAL"), types);
        AgentStepRow actionStep = steps.get(1);
        assertEquals("kb_search", actionStep.toolName());
        assertTrue(actionStep.toolArgs().contains("设备联网改造"));
        AgentStepRow obs = steps.get(2);
        assertTrue(Boolean.TRUE.equals(obs.success()));
        assertTrue(obs.observation().contains("\"hits\""));
        assertTrue(obs.observation().contains("设备联网"), "观察结果应来自真实知识库命中：" + obs.observation());
        assertNotNull(obs.latencyMs());

        // 占位消息被回填为最终答案
        String msgContent = aiRepo.findMessage(seed.placeholderId()).orElseThrow().content();
        assertEquals("根据知识库，设备联网改造要求包括：关键设备联网并采集数据、划分办公与生产网络、定期备份。", msgContent);

        // 会话记忆落库（agent_memory）
        String memory = agentRepo.findMemory(seed.convId(), "summary").orElse("");
        assertTrue(memory.contains("设备联网改造有什么要求"), memory);

        // 第二轮：提示词里应带上记忆与历史（真实来自数据库）
        scripted.reset(finalJson("继续回答", "这是第二轮回答"));
        long run2 = agentRepo.insertRun(seed.convId(), seed.placeholderId(), 7L, "它对企业备查有什么建议？", 5, "scripted");
        agentRunService.execute(run2, null);
        assertEquals("agent", scripted.lastRole);
        assertTrue(scripted.lastSystemPrompt.contains("kb_search"), "系统提示词应包含工具清单");
        assertTrue(scripted.lastUserPrompt.contains("conversation_memory:") ,
                "提示词应包含记忆段落：" + scripted.lastUserPrompt);
        assertTrue(scripted.lastUserPrompt.contains("设备联网改造有什么要求"),
                "记忆内容应注入第二轮提示词：" + scripted.lastUserPrompt);
    }

    @Test
    void reactLoop_enterpriseLookupAndFunnelStats_useRealBusinessData() {
        long entId = core.insertEnterprise("测试企业-智造" + System.nanoTime(), "装备制造", "测试地址", 1L);
        long polId = core.insertPolicy("P-AGENT-" + System.nanoTime(), "智能体测试政策", "数转", "测试市", null, null, null, 1L);
        core.insertEp(entId, polId, null, 1L);

        RunSeed seed = newRun("测试企业-智造现在进度到哪了？再看下整体漏斗数据。", 5);
        scripted.reset(
                action("查企业进度", "enterprise_lookup", "{\"name\":\"测试企业-智造\"}"),
                action("查看板漏斗", "dashboard_stats", "{}"),
                finalJson("汇总回答", "该企业当前处于待初筛阶段，整体漏斗已为你查询。")
        );
        agentRunService.execute(seed.runId(), null);

        AgentRunRow run = agentRepo.findRun(seed.runId()).orElseThrow();
        assertEquals("SUCCEEDED", run.status());
        List<AgentStepRow> steps = agentRepo.listSteps(seed.runId());
        List<String> obs = steps.stream().filter(s -> "OBSERVATION".equals(s.type()))
                .map(AgentStepRow::observation).toList();
        assertEquals(2, obs.size());
        assertTrue(obs.get(0).contains("待初筛"), "企业查询应来自真实库状态：" + obs.get(0));
        assertTrue(obs.get(0).contains("测试企业-智造"));
        assertTrue(obs.get(1).contains("\"funnel\"") && obs.get(1).contains("screening"), "漏斗应来自真实看板查询：" + obs.get(1));
    }

    @Test
    void reactLoop_unknownToolReturnsErrorObservationAndContinues() {
        RunSeed seed = newRun("试试未知工具", 5);
        scripted.reset(
                action("调用不存在的工具", "no_such_tool", "{}"),
                finalJson("如实回答", "没有这个工具，我直接回答。")
        );
        agentRunService.execute(seed.runId(), null);

        assertEquals("SUCCEEDED", agentRepo.findRun(seed.runId()).orElseThrow().status());
        AgentStepRow obs = agentRepo.listSteps(seed.runId()).stream()
                .filter(s -> "OBSERVATION".equals(s.type())).findFirst().orElseThrow();
        assertFalse(Boolean.TRUE.equals(obs.success()));
        assertTrue(obs.observation().contains("未知工具"));
    }

    @Test
    void reactLoop_maxStepsExceeded_marksRunAndAnswersGracefully() {
        RunSeed seed = newRun("无限工具循环", 2);
        scripted.reset(
                action("再查一次1", "kb_search", "{\"query\":\"设备联网\"}"),
                action("再查一次2", "kb_search", "{\"query\":\"设备联网\"}")
        );
        agentRunService.execute(seed.runId(), null);

        AgentRunRow run = agentRepo.findRun(seed.runId()).orElseThrow();
        assertEquals("MAX_STEPS", run.status());
        assertEquals(ErrorCodes.AGENT_MAX_STEPS_EXCEEDED, run.errorCode());
        assertTrue(run.answer().contains("最大推理步数"));
    }

    @Test
    void reactLoop_withTaskId_marksTaskSucceeded() {
        // 回归：Worker 通过 taskId 执行时，必须把 ai_task 标记为 succeeded（否则前端轮询永远不结束）
        RunSeed seed = newRun("带任务的智能体运行", 5);
        scripted.reset(finalJson("直接回答", "这是带任务的成功回答。"));
        long taskId = taskRepo.insert("AGENT_RUN", null, null, null, 7L);
        taskRepo.updateBizRef(taskId, String.valueOf(seed.runId()));
        agentRunService.execute(seed.runId(), taskId);

        var task = taskRepo.find(taskId).orElseThrow();
        assertEquals("succeeded", task.status());
        assertEquals(100, task.progress());
        assertEquals(String.valueOf(seed.runId()), task.bizRef());
        assertTrue(task.resultJson().contains("SUCCEEDED"));
        assertEquals("SUCCEEDED", agentRepo.findRun(seed.runId()).orElseThrow().status());
    }

    @Test
    void reactLoop_parseFailureTwice_failsRunAndMessageShowsError() {
        RunSeed seed = newRun("让模型输出坏 JSON", 5);
        scripted.reset("这不是 JSON", "依然不是 JSON");
        BizException ex = assertThrows(BizException.class,
                () -> agentRunService.execute(seed.runId(), null));
        assertEquals(ErrorCodes.AI_OUTPUT_UNPARSABLE, ex.code());

        AgentRunRow run = agentRepo.findRun(seed.runId()).orElseThrow();
        assertEquals("FAILED", run.status());
        assertEquals(ErrorCodes.AI_OUTPUT_UNPARSABLE, run.errorCode());
        long errorSteps = agentRepo.listSteps(seed.runId()).stream().filter(s -> "ERROR".equals(s.type())).count();
        assertEquals(2, errorSteps);
        String msg = aiRepo.findMessage(seed.placeholderId()).orElseThrow().content();
        assertTrue(msg.startsWith("推理失败"), msg);
    }

    @Test
    void reactLoop_duplicateIdenticalToolCall_isBlockedAndRunFinishes() {
        RunSeed seed = newRun("重复调用同一工具", 6);
        scripted.reset(
                action("第一次查询", "kb_search", "{\"query\":\"设备联网\"}"),
                action("重复查询", "kb_search", "{\"query\":\"设备联网\"}"),
                finalJson("直接收尾", "已根据知识库给出回答。")
        );
        agentRunService.execute(seed.runId(), null);

        assertEquals("SUCCEEDED", agentRepo.findRun(seed.runId()).orElseThrow().status());
        List<AgentStepRow> obs = agentRepo.listSteps(seed.runId()).stream()
                .filter(s -> "OBSERVATION".equals(s.type())).toList();
        assertEquals(2, obs.size());
        assertTrue(Boolean.TRUE.equals(obs.get(0).success()));
        assertFalse(Boolean.TRUE.equals(obs.get(1).success()));
        assertTrue(obs.get(1).observation().contains("请勿重复调用"), obs.get(1).observation());
        // 最终回答仍写回占位消息
        assertEquals("已根据知识库给出回答。",
                aiRepo.findMessage(seed.placeholderId()).orElseThrow().content());
    }
}
