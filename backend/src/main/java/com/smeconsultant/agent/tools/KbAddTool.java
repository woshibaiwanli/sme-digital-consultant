package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentAttachmentService;
import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.common.Json;
import com.smeconsultant.knowledge.KnowledgeService;
import com.smeconsultant.repo.Rows.KbDocumentRow;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 工具：kb_add —— 知识文档入库。
 * 两种输入：① 直接给 content 文本；② 用当前对话上传的附件（txt / md / docx，≤10MB）。
 * 入库后自动切块持久化，可被 kb_search（及后续对话）检索到。
 */
@Component
public class KbAddTool implements AgentTool {

    private static final Set<String> KB_EXTS = Set.of("txt", "md", "docx");
    private static final long KB_MAX_BYTES = 10L * 1024 * 1024;

    private final KnowledgeService knowledge;
    private final AgentAttachmentService attachments;

    public KbAddTool(KnowledgeService knowledge, AgentAttachmentService attachments) {
        this.knowledge = knowledge;
        this.attachments = attachments;
    }

    @Override
    public String name() {
        return "kb_add";
    }

    @Override
    public String description() {
        return "向知识库新增一篇文档（自动切块入库，之后可被检索）。可传 content 文本，或指定当前对话里的附件（txt/md/docx，≤10MB）入库；title 在附件模式下可留空（默认用文件名）。";
    }

    @Override
    public String argsSpec() {
        return "{\"title\":\"文档标题（文本模式必填）\",\"category\":\"分类，可选（如 政策/指标/流程）\",\"content\":\"文档正文（文本模式）\",\"attachmentId\":\"可选，当前对话中附件的编号（file 模式）\"}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        String title = ToolSupport.str(args, "title");
        String category = ToolSupport.str(args, "category");
        String content = ToolSupport.str(args, "content");
        Long attachmentId = ToolSupport.longOrNull(args, "attachmentId");
        KbDocumentRow doc;
        if (content != null && !content.isBlank()) {
            doc = knowledge.addText(title, category, content, ctx.userId());
        } else {
            if (ctx.conversationId() == null) {
                return "ERROR: 文本入库需要提供 content；文件入库只能在对话中进行";
            }
            AgentAttachmentService.Attachment att = attachments.resolve(ctx.conversationId(), attachmentId, ctx.userId());
            if (!KB_EXTS.contains(att.ext())) {
                return "ERROR: 知识库仅支持 txt / md / docx 文件，当前附件是 ." + att.ext();
            }
            if (att.size() > KB_MAX_BYTES) {
                return "ERROR: 知识库文件大小不能超过 10MB，当前附件 " + AgentAttachmentService.humanSize(att.size());
            }
            try {
                doc = knowledge.addFile(att.multipart(), title, category, ctx.userId());
            } catch (BizException e) {
                return "ERROR: " + e.getMessage();
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("documentId", doc.id());
        out.put("title", doc.title());
        out.put("category", doc.category());
        out.put("chunkCount", doc.chunkCount());
        out.put("note", "已入库并完成切块，后续可用 kb_search 检索");
        return Json.write(out);
    }
}
