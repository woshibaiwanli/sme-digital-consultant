package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.common.Json;
import com.smeconsultant.knowledge.KnowledgeService;
import com.smeconsultant.repo.Rows.KbDocumentRow;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具：kb_list —— 列出知识库文档（id / 标题 / 分类 / 来源 / 切块数）。
 */
@Component
public class KbListTool implements AgentTool {

    private final KnowledgeService knowledge;

    public KbListTool(KnowledgeService knowledge) {
        this.knowledge = knowledge;
    }

    @Override
    public String name() {
        return "kb_list";
    }

    @Override
    public String description() {
        return "列出知识库中的全部文档（编号、标题、分类、来源、切块数）。查看/删除知识文档前先调用它。";
    }

    @Override
    public String argsSpec() {
        return "{}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        List<KbDocumentRow> docs = knowledge.list();
        List<Map<String, Object>> items = new ArrayList<>();
        for (KbDocumentRow d : docs) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("documentId", d.id());
            m.put("title", d.title());
            m.put("category", d.category());
            m.put("source", "FILE".equals(d.source()) ? "文件" : "录入");
            m.put("chunkCount", d.chunkCount());
            m.put("createdAt", d.createdAt() == null ? null : d.createdAt().toString());
            items.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", items.size());
        out.put("items", items);
        return Json.write(out);
    }
}
