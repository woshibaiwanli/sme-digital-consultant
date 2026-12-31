package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentAttachmentService;
import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.Json;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.workflow.SolutionService;
import com.smeconsultant.workflow.StatusService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 工具：solution_upload —— 人工上传解决方案（doc/docx/pdf，≤20MB）。
 */
@Component
public class SolutionUploadTool implements AgentTool {

    private static final Set<String> EXTS = Set.of("doc", "docx", "pdf");

    private final SolutionService solution;
    private final AgentAttachmentService attachments;
    private final CoreRepo core;
    private final StatusService status;

    public SolutionUploadTool(SolutionService solution, AgentAttachmentService attachments,
                              CoreRepo core, StatusService status) {
        this.solution = solution;
        this.attachments = attachments;
        this.core = core;
        this.status = status;
    }

    @Override
    public String name() {
        return "solution_upload";
    }

    @Override
    public String description() {
        return "把当前对话中的附件（doc/docx/pdf，≤20MB）作为企业-项目（epId）的解决方案保存（适用于二级及以上不能智能生成、或服务商已出方案的情况）。需已有诊断报告。attachmentId 不传时用最近附件。";
    }

    @Override
    public String argsSpec() {
        return "{\"epId\":\"企业-项目编号（必填）\",\"attachmentId\":\"方案附件编号（可选，默认最近附件）\"}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        long epId = ToolSupport.reqLong(args, "epId", "企业-项目编号");
        if (core.getEp(epId).isEmpty()) {
            return "ERROR: 企业项目不存在（epId=" + epId + "）";
        }
        try {
            status.requireCanEnterSolution(epId);
        } catch (BizException e) {
            return "ERROR: " + e.getMessage();
        }
        Long attId = ToolSupport.longOrNull(args, "attachmentId");
        AgentAttachmentService.Attachment att = attachments.resolve(ctx.conversationId(), attId, ctx.userId());
        if (!EXTS.contains(att.ext())) {
            return "ERROR: 解决方案仅支持 doc / docx / pdf 文件，当前附件是 ." + att.ext();
        }
        if (att.size() > 20L * 1024 * 1024) {
            return "ERROR: 解决方案文件不能超过 20MB，当前附件 " + AgentAttachmentService.humanSize(att.size());
        }
        try {
            Map<String, Object> r = solution.upload(epId, att.multipart(), ctx.userId());
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("saved", true);
            out.put("epId", epId);
            out.put("fileId", r.get("fileId"));
            out.put("file", att.name());
            out.put("note", "解决方案已保存；接下来可用 declaration_set_credit 设置统一社会信用代码并生成申报书");
            return Json.write(out);
        } catch (BizException e) {
            return "ERROR: " + e.getMessage();
        }
    }
}
