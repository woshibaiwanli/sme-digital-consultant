package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentAttachmentService;
import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.Json;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.workflow.InterviewService;
import com.smeconsultant.workflow.StatusService;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 工具：interview_score —— 解析评测调研表（xlsx，≤20MB）并按 rules-v1 确定性重算得分与等级。
 * 同步完成（无 LLM，秒级）；要求初筛已完成且结论为“约深度访谈”。
 */
@Component
public class InterviewScoreTool implements AgentTool {

    private final InterviewService interview;
    private final AgentAttachmentService attachments;
    private final CoreRepo core;
    private final StatusService status;

    public InterviewScoreTool(InterviewService interview, AgentAttachmentService attachments,
                              CoreRepo core, StatusService status) {
        this.interview = interview;
        this.attachments = attachments;
        this.core = core;
        this.status = status;
    }

    @Override
    public String name() {
        return "interview_score";
    }

    @Override
    public String description() {
        return "处理深度访谈评测调研表：把当前对话中的附件（xlsx，≤20MB）保存到企业-项目（epId）并立即按 rules-v1 确定性解析、重算得分与诊断等级（不调模型，结果可信）。attachmentId 不传时使用最近上传的附件。";
    }

    @Override
    public String argsSpec() {
        return "{\"epId\":\"企业-项目编号（必填）\",\"attachmentId\":\"评测调研表 xlsx 附件编号（可选，默认最近附件）\"}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        long epId = ToolSupport.reqLong(args, "epId", "企业-项目编号");
        if (core.getEp(epId).isEmpty()) {
            return "ERROR: 企业项目不存在（epId=" + epId + "）";
        }
        try {
            status.requireCanEnterInterview(epId);
        } catch (BizException e) {
            return "ERROR: " + e.getMessage() + "（需先上传初筛调研表并保存结论为“约深度访谈”）";
        }
        Long attId = ToolSupport.longOrNull(args, "attachmentId");
        AgentAttachmentService.Attachment att = attachments.resolve(ctx.conversationId(), attId, ctx.userId());
        if (!"xlsx".equals(att.ext())) {
            return "ERROR: 评测调研表仅支持 .xlsx 文件，当前附件是 ." + att.ext();
        }
        try {
            Map<String, Object> out = interview.scoreNow(epId, att.multipart(), ctx.userId());
            return Json.write(out);
        } catch (BizException e) {
            return "ERROR: " + e.getMessage();
        }
    }
}
