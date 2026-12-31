package com.smeconsultant.agent;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.common.Json;
import com.smeconsultant.llm.LlmClient;
import com.smeconsultant.repo.AgentRepo;
import com.smeconsultant.repo.AiRepo;
import com.smeconsultant.repo.Rows.AgentRunRow;
import com.smeconsultant.repo.Rows.AgentStepRow;
import com.smeconsultant.repo.Rows.AgentTaskView;
import com.smeconsultant.repo.TaskRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 智能体运行服务（状态机 + 记忆 + 轨迹查询）：
 *
 * <pre>
 *   PENDING ──(任务开始执行)──▶ RUNNING ──┬─▶ SUCCEEDED（有最终回答，回填会话消息与记忆）
 *                                         ├─▶ MAX_STEPS（达到最大步数，给出说明）
 *                                         └─▶ FAILED（模型错误/解析失败等，错误码落库；任务置 failed 可重试）
 * </pre>
 * 每次执行（含失败后重试）都先 reset：清旧步骤、状态回 RUNNING，并把占位消息重新绑定到新任务。
 */
@Service
public class AgentRunService {

    private static final Logger log = LoggerFactory.getLogger(AgentRunService.class);
    /** 允许较多步骤：一次对话可能串联“查企业 → 保存初筛 → 生成报告 → 查状态”等操作。 */
    public static final int DEFAULT_MAX_STEPS = 8;

    private final AgentRepo repo;
    private final AiRepo aiRepo;
    private final TaskRepo tasks;
    private final LlmClient llm;
    private final ReActRunner runner;
    private final AgentMemoryService memory;
    private final AgentAttachmentService attachments;
    private final AgentArtifactService artifacts;

    public AgentRunService(AgentRepo repo, AiRepo aiRepo, TaskRepo tasks, LlmClient llm,
                           ReActRunner runner, AgentMemoryService memory,
                           AgentAttachmentService attachments, AgentArtifactService artifacts) {
        this.repo = repo;
        this.aiRepo = aiRepo;
        this.tasks = tasks;
        this.llm = llm;
        this.runner = runner;
        this.memory = memory;
        this.attachments = attachments;
        this.artifacts = artifacts;
    }

    /** 创建一次智能体运行（PENDING），返回运行 id。 */
    public long startRun(long conversationId, Long userId, String question, long replyMessageId) {
        String modelInfo = llm.modelInfo("agent");
        long runId = repo.insertRun(conversationId, replyMessageId, userId, question,
                DEFAULT_MAX_STEPS, modelInfo);
        log.info("agent run {} created (conv={}, model={})", runId, conversationId, modelInfo);
        return runId;
    }

    /**
     * 执行一次运行（由 Worker 的 AGENT_RUN 任务调用；手动/测试可直接调用）。
     *
     * @param taskId 当前 ai_task id（可为 null，例如测试场景）
     */
    public void execute(long runId, Long taskId) {
        AgentRunRow run = repo.findRun(runId)
                .orElseThrow(() -> new BizException(ErrorCodes.TASK_NOT_FOUND, "智能体运行记录不存在"));
        repo.resetForRun(runId);
        if (taskId != null) {
            repo.updateTaskId(runId, taskId);
            tasks.setProgress(taskId, 30, "智能体推理中");
            if (run.replyMessageId() != null) {
                aiRepo.updateMessageTaskAndContent(run.replyMessageId(), taskId, "正在思考…");
            }
        }
        int maxSteps = run.maxSteps() == null ? DEFAULT_MAX_STEPS : run.maxSteps();
        try {
            String memorySummary = memory.summary(run.conversationId());
            String history = memory.recentHistory(run.conversationId(), run.replyMessageId());
            String attachmentContext = attachments.contextText(run.conversationId(), run.replyMessageId());
            ReActRunner.Outcome outcome = runner.run(runId, run.question(), history, memorySummary,
                    attachmentContext, maxSteps,
                    new ToolContext(runId, run.conversationId(), run.userId()));
            if (run.replyMessageId() != null) {
                aiRepo.updateMessageContent(run.replyMessageId(), outcome.answer());
            }
            memory.appendExchange(run.conversationId(), run.question(), outcome.answer());
            if (taskId != null) {
                // 任务成功标记（ReAct 已把运行状态与步骤写入 agent_run/agent_step）
                tasks.success(taskId, Json.write(java.util.Map.of("runId", runId, "status", outcome.status())),
                        String.valueOf(runId));
            }
        } catch (BizException e) {
            repo.failRun(runId, e.code(), e.getMessage(), repo.countSteps(runId));
            if (run.replyMessageId() != null) {
                aiRepo.updateMessageContent(run.replyMessageId(), "推理失败：" + e.getMessage());
            }
            log.warn("agent run {} failed code={} msg={}", runId, e.code(), e.getMessage());
            throw e;
        } catch (RuntimeException e) {
            repo.failRun(runId, ErrorCodes.INTERNAL_ERROR, "智能体内部错误", repo.countSteps(runId));
            if (run.replyMessageId() != null) {
                aiRepo.updateMessageContent(run.replyMessageId(), "推理失败：服务内部错误，请重试");
            }
            log.error("agent run {} crashed", runId, e);
            throw e;
        }
    }

    /** 运行记录 + 完整步骤时间线 + 本次运行提交的后台任务与产物。 */
    public Map<String, Object> runWithSteps(long runId) {
        AgentRunRow run = repo.findRun(runId)
                .orElseThrow(() -> new BizException(ErrorCodes.TASK_NOT_FOUND, "智能体运行记录不存在"));
        return assemble(run);
    }

    /** 按任务 id 查运行（会话消息上只有 taskId，前端用它拉步骤）。 */
    public Map<String, Object> runByTask(long taskId) {
        AgentRunRow run = repo.findRunByTask(taskId)
                .orElseThrow(() -> new BizException(ErrorCodes.TASK_NOT_FOUND, "该任务没有关联的智能体运行记录"));
        return assemble(run);
    }

    public List<Map<String, Object>> artifacts(long runId) {
        return artifacts.listByRun(runId);
    }

    private Map<String, Object> assemble(AgentRunRow run) {
        List<AgentStepRow> steps = repo.listSteps(run.id());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("run", run);
        out.put("steps", steps);
        out.put("artifacts", artifacts.listByRun(run.id()));

        // 本次运行通过工具提交的后台任务（重试后仅保留同类型同企业的最新一条；排除 AGENT_RUN 自身）
        Map<String, AgentTaskView> latest = new LinkedHashMap<>();
        for (AgentTaskView t : tasks.findByAgentRun(run.id())) {
            if ("AGENT_RUN".equals(t.taskType())) continue;
            latest.put(t.taskType() + "|" + t.enterpriseProjectId(), t);
        }
        out.put("tasks", new ArrayList<>(latest.values()));
        return out;
    }
}
