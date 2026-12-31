package com.smeconsultant.agent;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.common.Json;
import com.smeconsultant.llm.LlmClient;
import com.smeconsultant.repo.AgentRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * ReAct（Reasoning + Acting）执行器：思考 → 行动 → 观察 → 再思考，直到给出最终答案。
 *
 * <p>每一步都落库到 agent_step（THOUGHT / ACTION / OBSERVATION / FINAL / ERROR），
 * 运行结束写入 agent_run 状态（SUCCEEDED / MAX_STEPS），异常向上抛出由 AgentRunService 标记 FAILED。</p>
 */
@Component
public class ReActRunner {

    private static final Logger log = LoggerFactory.getLogger(ReActRunner.class);
    private static final int MAX_PARSE_FAILURES = 2;
    private static final int MAX_OBS_IN_SCRATCHPAD = 1500;

    private final LlmClient llm;
    private final ToolRegistry tools;
    private final AgentRepo repo;

    public ReActRunner(LlmClient llm, ToolRegistry tools, AgentRepo repo) {
        this.llm = llm;
        this.tools = tools;
        this.repo = repo;
    }

    public record Outcome(String status, String answer, int steps) {}

    /**
     * @param runId        运行记录 id（步骤落库用）
     * @param question     用户问题
     * @param history      最近对话上下文（来自数据库 ai_message）
     * @param memory       会话长期记忆摘要（来自数据库 agent_memory）
     * @param maxSteps     最大推理步数
     */
    public Outcome run(long runId, String question, String history, String memory,
                       int maxSteps, ToolContext ctx) {
        List<String> scratchpad = new ArrayList<>();
        int seq = 0;
        int parseFailures = 0;
        int max = Math.max(1, maxSteps);

        for (int step = 1; step <= max; step++) {
            String prompt = buildUserPrompt(question, history, memory, scratchpad);
            String raw;
            try {
                raw = llm.completeJson("agent", buildSystemPrompt(max), prompt);
            } catch (BizException e) {
                seq++;
                repo.insertStep(runId, seq, "ERROR", null, null, null,
                        "模型调用失败：" + e.code() + " " + e.getMessage(), false, null);
                throw e;
            }

            JsonNode node = Json.readTree(raw);
            if (node == null || !node.isObject()) {
                parseFailures++;
                seq++;
                repo.insertStep(runId, seq, "ERROR", null, null, null,
                        "模型输出不是合法 JSON：" + truncate(raw, 300), false, null);
                if (parseFailures >= MAX_PARSE_FAILURES) {
                    throw new BizException(ErrorCodes.AI_OUTPUT_UNPARSABLE,
                            "模型输出无法解析为 JSON，请重试");
                }
                scratchpad.add("第 " + step + " 步输出无法解析为 JSON，请严格按 {\"thought\",\"action\",\"action_input\"} 或 {\"thought\",\"final_answer\"} 格式输出。");
                continue;
            }

            String thought = textOf(node, "thought");
            String finalAnswer = textOf(node, "final_answer");
            String action = textOf(node, "action");

            if (!finalAnswer.isBlank()) {
                seq++;
                repo.insertStep(runId, seq, "FINAL", thought, null, null, finalAnswer, true, null);
                repo.finishRun(runId, "SUCCEEDED", finalAnswer, null, null, seq);
                log.info("agent run {} finished: SUCCEEDED steps={}", runId, seq);
                return new Outcome("SUCCEEDED", finalAnswer, seq);
            }
            if (action.isBlank()) {
                parseFailures++;
                seq++;
                repo.insertStep(runId, seq, "ERROR", thought, null, null,
                        "缺少 action 或 final_answer 字段", false, null);
                if (parseFailures >= MAX_PARSE_FAILURES) {
                    throw new BizException(ErrorCodes.AI_OUTPUT_UNPARSABLE,
                            "模型输出缺少 action/final_answer 字段，请重试");
                }
                scratchpad.add("第 " + step + " 步缺少 action 或 final_answer 字段，请修正输出格式。");
                continue;
            }
            parseFailures = 0;

            if (!thought.isBlank()) {
                seq++;
                repo.insertStep(runId, seq, "THOUGHT", thought, null, null, null, null, null);
            }
            Map<String, Object> args = argsOf(node.path("action_input"));
            seq++;
            repo.insertStep(runId, seq, "ACTION", null, action, Json.write(args), null, null, null);

            long t0 = System.currentTimeMillis();
            ToolRegistry.ToolResult result = tools.execute(action, args, ctx);
            long cost = System.currentTimeMillis() - t0;
            seq++;
            repo.insertStep(runId, seq, "OBSERVATION", null, action, null,
                    result.observation(), result.success(), cost);
            log.info("agent run {} step {} action={} success={} cost={}ms",
                    runId, step, action, result.success(), cost);

            scratchpad.add("Step " + step + " thought: " + thought
                    + "\nAction: " + action + " " + Json.write(args)
                    + "\nObservation: " + truncate(result.observation(), MAX_OBS_IN_SCRATCHPAD));
        }

        String answer = "已达到最大推理步数（" + max + "），未能得出最终结论。可以尝试把问题问得更具体，或稍后重试。";
        seq++;
        repo.insertStep(runId, seq, "ERROR", null, null, null, answer, false, null);
        repo.finishRun(runId, "MAX_STEPS", answer, ErrorCodes.AGENT_MAX_STEPS_EXCEEDED, answer, seq);
        log.warn("agent run {} reached max steps ({})", runId, max);
        return new Outcome("MAX_STEPS", answer, seq);
    }

    // ---------------------------------------------------------------- prompt

    private String buildSystemPrompt(int maxSteps) {
        return """
                你是"中小企业数字化转型咨询助手"的智能体，按 ReAct（推理-行动）方式工作：每一步先思考，再决定调用一个工具或给出最终回答。
                可用工具：
                %s
                输出要求：只输出一个 JSON 对象，不要输出 markdown 代码块，也不要输出任何多余文字：
                - 需要查资料 / 查数据时：{"thought":"简短思考","action":"工具名","action_input":{...}}
                - 可以回答时：{"thought":"简短思考","final_answer":"给用户的完整回答"}
                工作规则：
                1. 涉及政策、指标、流程等知识先调用 kb_search；涉及具体企业的进度/等级调用 enterprise_lookup；涉及整体数据/漏斗调用 funnel_stats。
                2. 只能基于工具返回的事实回答，禁止编造数据；工具报错时可根据错误信息调整参数重试或如实告知用户。
                3. 最多 %d 步，请尽快收敛给出 final_answer；回答使用简洁中文。
                """.formatted(tools.describeForPrompt(), maxSteps);
    }

    private String buildUserPrompt(String question, String history, String memory, List<String> scratchpad) {
        StringBuilder sb = new StringBuilder();
        sb.append("TASK=agent\n");
        sb.append("question: ").append(question).append('\n');
        sb.append("conversation_memory: ").append(isBlank(memory) ? "(无)" : memory).append('\n');
        sb.append("recent_messages: ").append(isBlank(history) ? "(无)" : history).append('\n');
        sb.append("scratchpad:\n");
        if (scratchpad.isEmpty()) {
            sb.append("(空)\n");
        } else {
            for (String s : scratchpad) {
                sb.append(s).append('\n');
            }
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- helpers

    private String textOf(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isMissingNode() || v.isNull() ? "" : v.asText("").trim();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> argsOf(JsonNode actionInput) {
        if (actionInput == null || actionInput.isMissingNode() || actionInput.isNull()) {
            return Map.of();
        }
        if (!actionInput.isObject()) {
            return Map.of();
        }
        try {
            return Json.mapper().convertValue(actionInput, Map.class);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
