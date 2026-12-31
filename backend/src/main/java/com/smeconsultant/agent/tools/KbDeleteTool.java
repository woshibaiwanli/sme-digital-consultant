package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.agent.ToolSupport;
import com.smeconsultant.common.Json;
import com.smeconsultant.knowledge.KnowledgeService;
import com.smeconsultant.repo.Rows.KbDocumentRow;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工具：kb_delete —— 删除知识文档（连同切块）。不可逆，调用前需用户明确要求。
 */
@Component
public class KbDeleteTool implements AgentTool {

    private final KnowledgeService knowledge;

    public KbDeleteTool(KnowledgeService knowledge) {
        this.knowledge = knowledge;
    }

    @Override
    public String name() {
        return "kb_delete";
    }

    @Override
    public String description() {
        return "从知识库删除一篇文档（连同其切块，不可恢复）。用 documentId 或标题 title 指定；仅在用户明确要求删除时调用，否则先向用户确认。";
    }

    @Override
    public String argsSpec() {
        return "{\"documentId\":\"文档编号（来自 kb_list）\",\"title\":\"或传标题关键词（精确或包含匹配）\"}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        Long docId = ToolSupport.longOrNull(args, "documentId");
        String title = ToolSupport.strOr(args, "title", "");
        KbDocumentRow target = null;
        if (docId != null) {
            for (KbDocumentRow d : knowledge.list()) {
                if (d.id().equals(docId)) {
                    target = d;
                    break;
                }
            }
        } else if (!title.isEmpty()) {
            for (KbDocumentRow d : knowledge.list()) {
                if (d.title().equals(title)) {
                    target = d;
                    break;
                }
            }
            if (target == null) {
                for (KbDocumentRow d : knowledge.list()) {
                    if (d.title().contains(title)) {
                        target = d;
                        break;
                    }
                }
            }
        }
        if (target == null) {
            return "ERROR: 未找到匹配的知识文档，请先用 kb_list 查看现有文档";
        }
        String deletedTitle = target.title();
        long deletedId = target.id();
        knowledge.delete(deletedId, ctx.userId());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("deleted", true);
        out.put("documentId", deletedId);
        out.put("title", deletedTitle);
        return Json.write(out);
    }
}
