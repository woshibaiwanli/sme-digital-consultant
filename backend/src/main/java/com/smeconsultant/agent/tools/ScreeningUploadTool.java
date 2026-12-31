package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentAttachmentService;
import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.common.Json;
import com.smeconsultant.infra.StorageService;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.repo.Rows.StageFileRow;
import com.smeconsultant.repo.Rows.TaskRow;
import com.smeconsultant.repo.TaskRepo;
import com.smeconsultant.workflow.ScreeningService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 工具：screening_upload —— 把当前对话上传的初筛调研表（doc/docx，≤20MB）挂到企业-项目上，
 * 提交异步识别任务（SCREEN_EXTRACT：提取字段 + 校验错误清单）。
 */
@Component
public class ScreeningUploadTool implements AgentTool {

    private static final Set<String> EXTS = Set.of("doc", "docx");

    private final ScreeningService screening;
    private final AgentAttachmentService attachments;
    private final CoreRepo core;
    private final TaskRepo tasks;

    public ScreeningUploadTool(ScreeningService screening, AgentAttachmentService attachments,
                               CoreRepo core, TaskRepo tasks) {
        this.screening = screening;
        this.attachments = attachments;
        this.core = core;
        this.tasks = tasks;
    }

    @Override
    public String name() {
        return "screening_upload";
    }

    @Override
    public String description() {
        return "上传/处理初筛调研表：把当前对话中的附件（doc/docx，≤20MB）作为指定企业-项目（epId）的初筛调研表，提交后台识别任务（提取 10+ 字段并给出校验错误清单）。attachmentId 不传时使用最近上传的附件。";
    }

    @Override
    public String argsSpec() {
        return "{\"epId\":\"企业-项目编号（必填）\",\"attachmentId\":\"初筛调研表附件编号（可选，默认最近上传的附件）\"}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        long epId = ToolSupport.reqLong(args, "epId", "企业-项目编号");
        if (core.getEp(epId).isEmpty()) {
            return "ERROR: 企业项目不存在（epId=" + epId + "），请先用 enterprise_lookup 或 enterprise_create 确认";
        }
        Long attId = ToolSupport.longOrNull(args, "attachmentId");
        AgentAttachmentService.Attachment att = attachments.resolve(ctx.conversationId(), attId, ctx.userId());
        if (!EXTS.contains(att.ext())) {
            return "ERROR: 初筛调研表仅支持 doc / docx 文件，当前附件是 ." + att.ext();
        }
        if (att.size() > 20L * 1024 * 1024) {
            // 20MB 上限在 ScreeningService 中也会二次校验
            return "ERROR: 初筛调研表大小不能超过 20MB，当前附件 " + AgentAttachmentService.humanSize(att.size());
        }
        try {
            Map<String, Object> r = screening.upload(epId, att.multipart(), ctx.userId());
            long taskId = ((Number) r.get("taskId")).longValue();
            tasks.bindAgentRunIfAbsent(taskId, ctx.runId());
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("taskId", taskId);
            out.put("fileId", r.get("fileId"));
            out.put("epId", epId);
            out.put("file", att.name());
            out.put("note", "初筛识别任务已提交（后台执行），完成后可调用 enterprise_detail 查看抽取字段与错误，再调用 screening_apply 保存确认结果");
            return Json.write(out);
        } catch (BizException e) {
            return "ERROR: " + e.getMessage();
        }
    }
}
