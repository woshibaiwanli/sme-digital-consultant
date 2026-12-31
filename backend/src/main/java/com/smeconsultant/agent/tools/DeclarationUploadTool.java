package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentAttachmentService;
import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.Json;
import com.smeconsultant.repo.CoreRepo;
import com.smeconsultant.workflow.DeclarationService;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 工具：declaration_upload —— 上传申报书附件（pdf/doc/docx/ppt/pptx，单个≤50MB，合计≤5 个，不含生成稿）。
 */
@Component
public class DeclarationUploadTool implements AgentTool {

    private static final Set<String> EXTS = Set.of("pdf", "doc", "docx", "ppt", "pptx");
    private static final int MAX_COUNT = 5;

    private final DeclarationService declaration;
    private final AgentAttachmentService attachments;
    private final CoreRepo core;

    public DeclarationUploadTool(DeclarationService declaration, AgentAttachmentService attachments, CoreRepo core) {
        this.declaration = declaration;
        this.attachments = attachments;
        this.core = core;
    }

    @Override
    public String name() {
        return "declaration_upload";
    }

    @Override
    public String description() {
        return "把当前对话中的附件作为企业-项目（epId）的申报书附件保存（支持 pdf/doc/docx/ppt/pptx，单个≤50MB，最多 5 个，生成稿不占额度）。attachmentIds 可传一个或多个附件编号；都不传时使用最近上传的一个附件。";
    }

    @Override
    public String argsSpec() {
        return "{\"epId\":\"企业-项目编号（必填）\",\"attachmentIds\":\"附件编号数组（可选，如 [12,13]；不传=最近一个附件）\"}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        long epId = ToolSupport.reqLong(args, "epId", "企业-项目编号");
        if (core.getEp(epId).isEmpty()) {
            return "ERROR: 企业项目不存在（epId=" + epId + "）";
        }
        List<Long> ids = ToolSupport.longList(args, "attachmentIds");
        Long single = ToolSupport.longOrNull(args, "attachmentId");
        if (ids.isEmpty() && single != null) {
            ids = List.of(single);
        }
        List<MultipartFile> files = new ArrayList<>();
        List<String> names = new ArrayList<>();
        try {
            if (ids.isEmpty()) {
                AgentAttachmentService.Attachment att = attachments.resolve(ctx.conversationId(), null, ctx.userId());
                validate(att);
                files.add(att.multipart());
                names.add(att.name());
            } else {
                for (Long id : ids) {
                    AgentAttachmentService.Attachment att = attachments.resolve(ctx.conversationId(), id, ctx.userId());
                    validate(att);
                    files.add(att.multipart());
                    names.add(att.name());
                }
            }
            long existing = declaration.countCurrentAttachments(epId);
            if (existing + files.size() > MAX_COUNT) {
                return "ERROR: 文件数量已达上限，不可再传（最多 " + MAX_COUNT + " 个附件，当前已有 " + existing + " 个）";
            }
            List<Long> fileIds = declaration.uploadAttachments(epId, files, ctx.userId());
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("uploaded", true);
            out.put("epId", epId);
            out.put("fileIds", fileIds);
            out.put("files", names);
            out.put("remainingQuota", MAX_COUNT - declaration.countCurrentAttachments(epId));
            return Json.write(out);
        } catch (BizException e) {
            return "ERROR: " + e.getMessage();
        }
    }

    private void validate(AgentAttachmentService.Attachment att) {
        if (!EXTS.contains(att.ext())) {
            throw new BizException(com.smeconsultant.common.ErrorCodes.FILE_FORMAT_UNSUPPORTED,
                    "申报书附件仅支持 pdf/doc/docx/ppt/pptx，当前附件是 ." + att.ext());
        }
        if (att.size() > AgentAttachmentService.MAX_BYTES) {
            throw new BizException(com.smeconsultant.common.ErrorCodes.FILE_SIZE_EXCEEDED,
                    "单个附件不能超过 50MB，当前文件 " + AgentAttachmentService.humanSize(att.size()));
        }
    }
}
