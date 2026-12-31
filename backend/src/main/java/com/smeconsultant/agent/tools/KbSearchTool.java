package com.smeconsultant.agent.tools;

import com.smeconsultant.agent.AgentTool;
import com.smeconsultant.agent.ToolContext;
import com.smeconsultant.common.Json;
import com.smeconsultant.knowledge.KnowledgeService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具：kb_search —— 在知识库（kb_document / kb_chunk）中检索相关片段（BM25，真实落库）。
 */
@Component
public class KbSearchTool implements AgentTool {

    private final KnowledgeService knowledge;

    public KbSearchTool(KnowledgeService knowledge) {
        this.knowledge = knowledge;
    }

    @Override
    public String name() {
        return "kb_search";
    }

    @Override
    public String description() {
        return "在知识库（政策文件、评测指标说明、申报流程文档）中检索与关键词相关的片段，回答政策/指标/流程类问题前先调用它。";
    }

    @Override
    public String argsSpec() {
        return "{\"query\":\"检索关键词（必填）\",\"topK\":\"可选，1-8，默认 4\"}";
    }

    @Override
    public String execute(Map<String, Object> args, ToolContext ctx) {
        String q = args.get("query") == null ? "" : String.valueOf(args.get("query")).trim();
        if (q.isEmpty()) {
            return "ERROR: query 不能为空";
        }
        int topK = intArg(args.get("topK"), 4);
        List<Map<String, Object>> hits = knowledge.search(q, topK);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("query", q);
        if (hits.isEmpty()) {
            out.put("hits", List.of());
            out.put("note", "知识库未检索到相关内容，可更换关键词重试或如实告知用户暂无资料");
            return Json.write(out);
        }
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> h : hits) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("title", h.get("title"));
            item.put("category", h.get("category"));
            item.put("score", h.get("score"));
            item.put("snippet", h.get("snippet"));
            items.add(item);
        }
        out.put("hits", items);
        return Json.write(out);
    }

    private int intArg(Object v, int def) {
        if (v instanceof Number n) {
            return Math.max(1, Math.min(8, n.intValue()));
        }
        if (v != null) {
            try {
                return Math.max(1, Math.min(8, Integer.parseInt(String.valueOf(v).trim())));
            } catch (NumberFormatException ignore) {
                return def;
            }
        }
        return def;
    }
}
