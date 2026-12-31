package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.Json;
import com.smeconsultant.repo.AgentRepo;
import com.smeconsultant.repo.AiRepo;
import com.smeconsultant.repo.Rows.AgentRunRow;
import com.smeconsultant.repo.Rows.TaskRow;
import com.smeconsultant.repo.TaskRepo;
import com.smeconsultant.workflow.TaskService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工具：task_manage —— 查询后台任务进度 / 重试失败任务（仅限当前对话提交的任务）。
 */
@Component
public class TaskManageTool implements AgentTool {

    private final TaskService taskService;
    private final TaskRepo taskRepo;
    private final AgentRepo agentRepo;
    private final AiRepo aiRepo;

    public TaskManageTool(TaskService taskService, TaskRepo taskRepo, AgentRepo agentRepo, AiRepo aiRepo) {
        this.taskService = taskService;
        this.taskRepo = taskRepo;
        this.agentRepo = agentRepo;
        this.aiRepo = aiRepo;
    }

    @Override
    public String name() {
        return "task_manage";
    }

    @Override
    public String description() {
        return "查询或重试后台任务（taskId 来自工具返回或对话中的任务卡片）。action=status 查看进度/结果/失败原因；action=retry 重试失败且可重试的任务。";
    }

    @Override
    public String argsSpec() {
        return "{\"action\":\"status | retry\",\"taskId\":\"任务编号（必填）\"}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        String action = ToolSupport.strOr(args, "action", "status");
        long taskId = ToolSupport.reqLong(args, "taskId", "任务编号");
        try {
            TaskRow t = taskService.get(taskId);
            if (!ownedByCurrentUser(taskId, ctx.userId())) {
                return "ERROR: 无权操作该任务（只能查询或重试当前对话提交的任务）";
            }
            if ("retry".equalsIgnoreCase(action)) {
                long newId = taskService.retry(taskId, ctx.userId());
                if ("AGENT_RUN".equals(t.taskType())) {
                    Long runId = taskRepo.agentRunIdOf(taskId);
                    if (runId != null) {
                        agentRepo.updateTaskId(runId, newId);
                        agentRepo.findRun(runId).ifPresent(run -> {
                            if (run.replyMessageId() != null) {
                                aiRepo.updateMessageTaskAndContent(run.replyMessageId(), newId, "正在重试…");
                            }
                        });
                    }
                }
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("retried", true);
                out.put("oldTaskId", taskId);
                out.put("newTaskId", newId);
                out.put("note", "已重新提交，稍后可用 task_manage(action=status) 查看进度");
                return Json.write(out);
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("taskId", t.id());
            out.put("taskType", t.taskType());
            out.put("enterpriseProjectId", t.enterpriseProjectId());
            out.put("status", t.status());
            out.put("progress", t.progress());
            out.put("stage", t.stage());
            out.put("errorCode", t.errorCode());
            out.put("errorMsg", t.errorMsg());
            out.put("retryable", t.retryable());
            out.put("createdAt", t.createdAt() == null ? null : t.createdAt().toString());
            out.put("finishedAt", t.finishedAt() == null ? null : t.finishedAt().toString());
            if (t.resultJson() != null && !t.resultJson().isBlank()) {
                out.put("result", Json.readMap(t.resultJson()));
            }
            return Json.write(out);
        } catch (BizException e) {
            return "ERROR: " + e.getMessage();
        }
    }

    private boolean ownedByCurrentUser(long taskId, Long userId) {
        if (userId == null) return false;
        Long runId = taskRepo.agentRunIdOf(taskId);
        if (runId == null) return false;
        AgentRunRow run = agentRepo.findRun(runId).orElse(null);
        return run != null && run.userId() != null && run.userId().equals(userId);
    }
}
