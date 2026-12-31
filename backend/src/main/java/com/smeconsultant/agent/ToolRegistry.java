package com.smeconsultant.agent;

import com.smeconsultant.common.BizException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 工具注册表：收集所有 {@link AgentTool} Bean，提供：
 * <ul>
 *   <li>describeForPrompt()：渲染给模型的工具清单（名称 + 说明 + 参数示例）；</li>
 *   <li>execute()：按名字执行工具，统一兜底异常（工具炸了不会拖垮智能体，返回错误观察让模型自行调整）；</li>
 *   <li>listForUi()：给前端展示可用工具。</li>
 * </ul>
 */
@Component
public class ToolRegistry {

    private static final int MAX_OBSERVATION_CHARS = 4000;

    public record ToolResult(String observation, boolean success) {}

    private final Map<String, AgentTool> tools = new LinkedHashMap<>();

    public ToolRegistry(List<AgentTool> all) {
        for (AgentTool t : all) {
            tools.put(t.name(), t);
        }
    }

    public Optional<AgentTool> find(String name) {
        return Optional.ofNullable(tools.get(name));
    }

    public String describeForPrompt() {
        StringBuilder sb = new StringBuilder();
        for (AgentTool t : tools.values()) {
            sb.append("- ").append(t.name()).append(" ").append(t.argsSpec())
                    .append("：").append(t.description()).append('\n');
        }
        return sb.toString().trim();
    }

    public ToolResult execute(String name, Map<String, Object> args, ToolContext ctx) {
        AgentTool tool = tools.get(name);
        if (tool == null) {
            return new ToolResult("ERROR: 未知工具 '" + name + "'，可用工具：" + tools.keySet(), false);
        }
        try {
            String obs = tool.execute(args == null ? Map.of() : args, ctx);
            if (obs == null || obs.isBlank()) {
                obs = "（工具执行成功，无返回内容）";
            }
            boolean ok = !obs.startsWith("ERROR:");
            return new ToolResult(truncate(obs), ok);
        } catch (BizException e) {
            return new ToolResult(truncate("ERROR: " + e.code() + " " + e.getMessage()), false);
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return new ToolResult(truncate("ERROR: 工具执行失败：" + msg), false);
        }
    }

    public List<Map<String, String>> listForUi() {
        List<Map<String, String>> out = new ArrayList<>();
        for (AgentTool t : tools.values()) {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("name", t.name());
            m.put("description", t.description());
            m.put("argsSpec", t.argsSpec());
            out.add(m);
        }
        return out;
    }

    private String truncate(String s) {
        return s.length() <= MAX_OBSERVATION_CHARS ? s : s.substring(0, MAX_OBSERVATION_CHARS) + "…(已截断)";
    }
}
