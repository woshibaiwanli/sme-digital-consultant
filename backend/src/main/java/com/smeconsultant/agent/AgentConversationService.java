package com.smeconsultant.agent;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.common.Json;
import com.smeconsultant.repo.AgentRepo;
import com.smeconsultant.repo.AiRepo;
import com.smeconsultant.repo.Rows.AgentRunRow;
import com.smeconsultant.repo.Rows.AgentTaskView;
import com.smeconsultant.repo.Rows.ConversationRow;
import com.smeconsultant.repo.Rows.MessageRow;
import com.smeconsultant.repo.Rows.TaskRow;
import com.smeconsultant.repo.TaskRepo;
import com.smeconsultant.workflow.TaskService;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 智能体会话服务（统一对话入口）：
 * <ul>
 *   <li>会话：列表/新建/删除（仅创建人可见，软删除保留生成文件与任务记录）；</li>
 *   <li>消息：用户消息 → 占位助手消息 + AGENT_RUN 异步任务（后台由 TaskWorker 执行 ReAct）；</li>
 *   <li>消息详情：附带关联任务状态、智能体运行摘要（含本次运行提交的后台任务与生成产物）；</li>
 *   <li>任务：查看/重试（校验归属，供前端任务卡片使用）。</li>
 * </ul>
 */
@Service
public class AgentConversationService {

    private final AiRepo aiRepo;
    private final AgentRepo agentRepo;
    private final TaskRepo taskRepo;
    private final TaskService taskService;
    private final AgentAttachmentService attachmentService;
    private final AgentRunService runService;

    public AgentConversationService(AiRepo aiRepo, AgentRepo agentRepo, TaskRepo taskRepo,
                                    TaskService taskService, AgentAttachmentService attachmentService,
                                    AgentRunService runService) {
        this.aiRepo = aiRepo;
        this.agentRepo = agentRepo;
        this.taskRepo = taskRepo;
        this.taskService = taskService;
        this.attachmentService = attachmentService;
        this.runService = runService;
    }

    // ---------------------------------------------------------------- 会话

    public long createConversation(Long epId, Long userId, String title) {
        String t = (title == null || title.isBlank())
                ? "新对话 " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
                : title.trim();
        return aiRepo.insertConversation(epId, userId, t);
    }

    public List<ConversationRow> listConversations(long userId) {
        return aiRepo.listConversations(userId);
    }

    public void deleteConversation(long id, long userId) {
        requireOwner(id, userId);
        aiRepo.softDeleteConversation(id, userId);
    }

    // ---------------------------------------------------------------- 消息

    /**
     * 发送一条用户消息 → 创建占位助手消息 + AGENT_RUN 任务（异步 ReAct）。
     * 首条文本消息会把默认会话标题改成问题摘要。
     */
    public Map<String, Object> postMessage(long convId, long userId, String content) {
        requireOwner(convId, userId);
        String text = content == null ? "" : content.trim();
        if (text.isEmpty()) {
            throw new BizException(ErrorCodes.PARAM_INVALID, "请输入要发送的内容");
        }
        List<MessageRow> existing = aiRepo.listMessages(convId);
        boolean firstUserText = existing.stream()
                .noneMatch(m -> "USER".equals(m.role()) && m.content() != null && !m.content().isBlank());

        long userMsgId = aiRepo.insertMessage(convId, "USER", text, null, null);
        if (firstUserText) {
            String title = text.length() > 30 ? text.substring(0, 30) + "…" : text;
            aiRepo.updateConversationTitle(convId, title);
        }

        long replyId = aiRepo.insertMessage(convId, "ASSISTANT", "正在思考…", null, null);
        long runId = runService.startRun(convId, userId, text, replyId);
        long taskId = taskService.create("AGENT_RUN", null, null, null, userId);
        taskRepo.updateBizRef(taskId, String.valueOf(runId));
        taskRepo.bindAgentRunIfAbsent(taskId, runId);
        agentRepo.updateTaskId(runId, taskId);
        aiRepo.updateMessageTask(replyId, taskId);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("messageId", userMsgId);
        out.put("replyId", replyId);
        out.put("taskId", taskId);
        out.put("runId", runId);
        return out;
    }

    /** 消息列表（含附件引用、任务状态、运行摘要、本次运行提交的后台任务与产物）。 */
    public List<Map<String, Object>> messages(long convId, long userId) {
        requireOwner(convId, userId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (MessageRow m : aiRepo.listMessages(convId)) {
            out.add(toView(m));
        }
        return out;
    }

    private Map<String, Object> toView(MessageRow m) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", m.id());
        row.put("role", m.role());
        row.put("content", m.content());
        row.put("createdAt", m.createdAt());

        Map<String, Object> ref = Json.readMap(m.fileRef());
        if (ref.get("key") != null) {
            Map<String, Object> file = new LinkedHashMap<>();
            file.put("name", ref.get("name"));
            file.put("size", ref.get("size"));
            file.put("ext", ref.get("ext"));
            file.put("audio", ref.get("audio"));
            row.put("fileRef", file);
        }

        if (m.taskId() != null) {
            taskRepo.find(m.taskId()).ifPresent(task -> {
                row.put("task", taskView(task));
                if ("AGENT_RUN".equals(task.taskType())) {
                    agentRepo.findRunByTask(task.id()).ifPresent(run -> row.put("run", runSummary(run)));
                }
            });
        }
        return row;
    }

    private Map<String, Object> runSummary(AgentRunRow run) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("runId", run.id());
        r.put("status", run.status());
        r.put("errorCode", run.errorCode());
        r.put("errorMsg", run.errorMsg());
        r.put("stepsCount", run.stepsCount());
        r.put("modelId", run.modelId());
        r.put("startedAt", run.startedAt());
        r.put("finishedAt", run.finishedAt());
        r.put("artifacts", runService.artifacts(run.id()));
        r.put("tasks", runTasks(run.id()));
        return r;
    }

    /** 同类型同企业的任务经重试后可能有旧失败行，仅展示最新一条；排除 AGENT_RUN 自身。 */
    private List<Map<String, Object>> runTasks(long runId) {
        Map<String, AgentTaskView> latest = new LinkedHashMap<>();
        for (AgentTaskView t : taskRepo.findByAgentRun(runId)) {
            if ("AGENT_RUN".equals(t.taskType())) continue;
            latest.put(t.taskType() + "|" + t.enterpriseProjectId(), t);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (AgentTaskView t : latest.values()) {
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("id", t.id());
            v.put("taskType", t.taskType());
            v.put("enterpriseProjectId", t.enterpriseProjectId());
            v.put("status", t.status());
            v.put("progress", t.progress());
            v.put("stage", t.stage());
            v.put("errorCode", t.errorCode());
            v.put("errorMsg", t.errorMsg());
            v.put("retryable", t.retryable());
            v.put("createdAt", t.createdAt());
            v.put("finishedAt", t.finishedAt());
            if (t.resultJson() != null && !t.resultJson().isBlank()) {
                v.put("result", Json.readMap(t.resultJson()));
            }
            out.add(v);
        }
        return out;
    }

    private Map<String, Object> taskView(TaskRow t) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", t.id());
        v.put("taskType", t.taskType());
        v.put("enterpriseProjectId", t.enterpriseProjectId());
        v.put("status", t.status());
        v.put("progress", t.progress());
        v.put("stage", t.stage());
        v.put("errorCode", t.errorCode());
        v.put("errorMsg", t.errorMsg());
        v.put("retryable", t.retryable());
        v.put("createdAt", t.createdAt());
        v.put("startedAt", t.startedAt());
        v.put("finishedAt", t.finishedAt());
        return v;
    }

    // ---------------------------------------------------------------- 附件 / 产物

    public Map<String, Object> uploadAttachment(long convId, MultipartFile file, Long userId) {
        return attachmentService.upload(convId, file, userId);
    }

    public AgentAttachmentService.Attachment readMessageFile(long messageId, long userId) {
        return attachmentService.resolveMessage(messageId, userId);
    }

    // ---------------------------------------------------------------- 任务

    public Map<String, Object> task(long taskId, long userId) {
        TaskRow t = taskService.get(taskId);
        requireTaskAccess(t, userId);
        return taskView(t);
    }

    public long retryTask(long taskId, long userId) {
        TaskRow t = taskService.get(taskId);
        requireTaskAccess(t, userId);
        long newId = taskService.retry(taskId, userId);
        // AGENT_RUN：立即把运行/占位消息重新指向新任务，避免前端轮询旧失败任务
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
        return newId;
    }

    // ---------------------------------------------------------------- 运行轨迹

    public Map<String, Object> runTrace(long runId, long userId) {
        AgentRunRow run = agentRepo.findRun(runId)
                .orElseThrow(() -> new BizException(ErrorCodes.TASK_NOT_FOUND, "智能体运行记录不存在"));
        if (run.userId() == null || run.userId() != userId) {
            throw new BizException(ErrorCodes.AUTH_NO_PERMISSION, "无权查看该运行记录");
        }
        return runService.runWithSteps(runId);
    }

    public Map<String, Object> runTraceByTask(long taskId, long userId) {
        AgentRunRow run = agentRepo.findRunByTask(taskId)
                .orElseThrow(() -> new BizException(ErrorCodes.TASK_NOT_FOUND, "该任务没有关联的智能体运行记录"));
        if (run.userId() == null || run.userId() != userId) {
            throw new BizException(ErrorCodes.AUTH_NO_PERMISSION, "无权查看该运行记录");
        }
        return runService.runWithSteps(run.id());
    }

    // ---------------------------------------------------------------- 归属校验

    private ConversationRow requireOwner(long convId, long userId) {
        ConversationRow c = aiRepo.findConversation(convId)
                .orElseThrow(() -> new BizException(ErrorCodes.TASK_NOT_FOUND, "会话不存在或已删除"));
        if (c.ownerId() == null || c.ownerId() != userId) {
            throw new BizException(ErrorCodes.AUTH_NO_PERMISSION, "会话仅创建人可见");
        }
        return c;
    }

    private void requireTaskAccess(TaskRow t, long userId) {
        Long runId = taskRepo.agentRunIdOf(t.id());
        if (runId == null) {
            throw new BizException(ErrorCodes.AUTH_NO_PERMISSION, "该任务不属于当前用户");
        }
        AgentRunRow run = agentRepo.findRun(runId)
                .orElseThrow(() -> new BizException(ErrorCodes.AUTH_NO_PERMISSION, "该任务不属于当前用户"));
        if (run.userId() == null || run.userId() != userId) {
            throw new BizException(ErrorCodes.AUTH_NO_PERMISSION, "该任务不属于当前用户");
        }
    }
}
