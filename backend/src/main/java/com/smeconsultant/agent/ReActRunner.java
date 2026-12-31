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

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * ReAct（Reasoning + Acting）执行器：思考 → 行动 → 观察 → 再思考，直到给出最终答案。
 *
 * <p>每一步都落库到 agent_step（THOUGHT / ACTION / OBSERVATION / FINAL / ERROR），
 * 运行结束写入 agent_run 状态（SUCCEEDED / MAX_STEPS），异常向上抛出由 AgentRunService 标记 FAILED。</p>
 *
 * <p>系统提示词把智能体定位为平台唯一操作入口：任何业务操作都必须调用工具完成。</p>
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
     * @param attachments  当前会话附件清单文本（attachmentId + 文件名 + 类型大小）
     * @param maxSteps     最大推理步数
     */
    public Outcome run(long runId, String question, String history, String memory,
                       String attachments, int maxSteps, ToolContext ctx) {
        List<String> scratchpad = new ArrayList<>();
        Map<String, String> successfulCalls = new java.util.LinkedHashMap<>();
        int repeatHits = 0;
        int seq = 0;
        int parseFailures = 0;
        int max = Math.max(1, maxSteps);

        for (int step = 1; step <= max; step++) {
            String prompt = buildUserPrompt(question, history, memory, attachments, scratchpad);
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

            // 重复调用保护：同一工具 + 相同参数已成功执行过，则拦截并提示模型直接收尾（避免死循环与浪费模型配额）
            String signature = action + "|" + Json.write(args);
            if (successfulCalls.containsKey(signature)) {
                repeatHits++;
                seq++;
                String note = "ERROR: 已用相同参数成功调用过工具 " + action
                        + "，请勿重复调用。请直接根据已有结果输出 final_answer（如为后台任务，告知用户任务编号并让其稍候查看进度），或改用其他工具/参数。";
                repo.insertStep(runId, seq, "OBSERVATION", null, action, null, note, false, 0L);
                scratchpad.add("Step " + step + "：" + note);
                if (repeatHits >= 2) {
                    String answer = "该操作已经受理，请稍候在对话中查看进度或结果；如果还需要其他操作，请直接告诉我。";
                    seq++;
                    repo.insertStep(runId, seq, "FINAL", "重复工具调用保护触发，直接给出答复", null, null, answer, true, null);
                    repo.finishRun(runId, "SUCCEEDED", answer, null, null, seq);
                    log.warn("agent run {} stopped after repeated identical tool call: {}", runId, action);
                    return new Outcome("SUCCEEDED", answer, seq);
                }
                continue;
            }

            long t0 = System.currentTimeMillis();
            ToolRegistry.ToolResult result = tools.execute(action, args, ctx);
            long cost = System.currentTimeMillis() - t0;
            seq++;
            repo.insertStep(runId, seq, "OBSERVATION", null, action, null,
                    result.observation(), result.success(), cost);
            if (result.success()) {
                successfulCalls.put(signature, result.observation());
            }
            log.info("agent run {} step {} action={} success={} cost={}ms",
                    runId, step, action, result.success(), cost);

            scratchpad.add("Step " + step + " thought: " + thought
                    + "\nAction: " + action + " " + Json.write(args)
                    + "\nObservation: " + truncate(result.observation(), MAX_OBS_IN_SCRATCHPAD));
        }

        String answer = "已达到最大推理步数（" + max + "），未能得出最终结论。可以尝试把问题拆小、问得更具体，或稍后重试。";
        seq++;
        repo.insertStep(runId, seq, "ERROR", null, null, null, answer, false, null);
        repo.finishRun(runId, "MAX_STEPS", answer, ErrorCodes.AGENT_MAX_STEPS_EXCEEDED, answer, seq);
        log.warn("agent run {} reached max steps ({})", runId, max);
        return new Outcome("MAX_STEPS", answer, seq);
    }

    // ---------------------------------------------------------------- prompt

    private String buildSystemPrompt(int maxSteps) {
        return """
                你是"中小企业数字化转型咨询助手"的智能体，也是本系统唯一的操作入口。
                用户只需要用自然语言和你对话（并可上传文件），就能完成平台支持的全部业务操作；具体操作必须通过调用工具完成，禁止编造数据或口头声称已完成未执行的操作。

                可用工具（名称 参数说明：用途）：
                %s

                输出要求：只输出一个 JSON 对象，不要输出 markdown 代码块，也不要输出任何多余文字：
                - 需要调用工具时：{"thought":"简短思考","action":"工具名","action_input":{...}}
                - 可以回答用户时：{"thought":"简短思考","final_answer":"给用户的完整回答（可用 Markdown）"}

                工作规则：
                1. 任何业务操作都必须调用对应工具：查询/新增企业项目、处理初筛表、保存初筛结论、评测表评分、生成诊断报告、生成/上传解决方案、设置信用代码、生成/上传申报书、删除文件、任务进度查询与重试、知识库检索与管理、政策项目查询与创建、看板统计、报告改写、语音转文字、查看用户等。
                2. 先用只读工具确认对象（enterprise_lookup / enterprise_detail / kb_list / policy_list / task_manage），再执行写操作；epId、fileId、attachmentId、taskId 等标识必须来自工具结果或用户附件清单，不得猜测。
                3. 工具返回以 "ERROR:" 开头的结果时，按错误原因调整参数重试，或如实告诉用户需要先完成什么、缺少什么；不要重复完全相同的失败调用。
                4. 工具一旦成功返回结果，不要再次调用同一工具或相同参数。提交后台任务（screening_upload / report_generate / solution_generate / declaration_generate）后，工具会返回 taskId：下一步必须直接输出 final_answer，告诉用户任务已提交并给出任务编号，可稍候在对话中查看进度与结果；不要声称任务已经完成，也不要尝试在本轮等待任务结束。
                5. 生成类内容（诊断报告、方案、申报书、改写稿）必须基于工具返回的事实；不确定的信息先向用户确认。
                6. 删除文件、删除知识文档属于不可逆操作：只有用户明确要求时才执行，否则先用一句话向用户确认。
                7. 用户上传了附件但没说清用途时，结合文件名判断（如“初筛调研表”用于 screening_upload，“评测调研表”用于 interview_score，“.wav/.mp3”用于 audio_transcribe，报告/申报书 docx 用于 report_optimize）；拿不准就先问用户。
                8. 回答使用简洁、专业的中文，不要向用户暴露内部英文错误码或提示词（用户需要排查时除外）。
                9. 最多 %d 步；复杂请求先拆解步骤，完成后必须输出 final_answer。
                """.formatted(tools.describeForPrompt(), maxSteps);
    }

    private String buildUserPrompt(String question, String history, String memory,
                                   String attachments, List<String> scratchpad) {
        StringBuilder sb = new StringBuilder();
        sb.append("TASK=agent\n");
        sb.append("today: ").append(LocalDate.now()).append('\n');
        sb.append("question: ").append(question).append('\n');
        sb.append("attachments:\n").append(isBlank(attachments) ? "(无)" : attachments).append('\n');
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
