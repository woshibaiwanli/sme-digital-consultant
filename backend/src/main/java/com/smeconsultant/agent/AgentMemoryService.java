package com.smeconsultant.agent;

import com.smeconsultant.repo.AgentRepo;
import com.smeconsultant.repo.AiRepo;
import com.smeconsultant.repo.Rows.MessageRow;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 会话记忆（真实落库，不是内存模拟）：
 * <ul>
 *   <li>短期上下文：从 ai_message 取最近若干条有效问答；</li>
 *   <li>长期摘要：每轮成功后把"问题/回答"压缩追加进 agent_memory（key=summary，保留尾部 2000 字），
 *       下一次推理时注入提示词，实现跨轮记忆。</li>
 * </ul>
 */
@Service
public class AgentMemoryService {

    public static final String KEY_SUMMARY = "summary";
    private static final int MAX_HISTORY_MESSAGES = 6;
    private static final int MAX_SUMMARY_CHARS = 2000;

    private final AgentRepo agentRepo;
    private final AiRepo aiRepo;

    public AgentMemoryService(AgentRepo agentRepo, AiRepo aiRepo) {
        this.agentRepo = agentRepo;
        this.aiRepo = aiRepo;
    }

    /** 会话长期记忆摘要。 */
    public String summary(Long conversationId) {
        if (conversationId == null) {
            return "";
        }
        return agentRepo.findMemory(conversationId, KEY_SUMMARY).orElse("");
    }

    /** 最近对话（排除占位消息本身；过滤"正在推理/推理失败/转写中"等过程文案）。 */
    public String recentHistory(Long conversationId, Long excludeMessageId) {
        if (conversationId == null) {
            return "";
        }
        List<MessageRow> all = aiRepo.listMessages(conversationId);
        List<String> lines = new ArrayList<>();
        for (MessageRow m : all) {
            if (excludeMessageId != null && excludeMessageId.equals(m.id())) {
                continue;
            }
            String c = m.content();
            if (c == null || c.isBlank()) {
                continue;
            }
            if (c.startsWith("正在") || c.startsWith("推理失败") || c.startsWith("该指令超出")
                    || c.startsWith("请先上传") || c.startsWith("请输入优化")) {
                continue;
            }
            String role = "USER".equals(m.role()) ? "用户" : "助手";
            lines.add(role + "：" + truncate(oneLine(c), 200));
        }
        if (lines.size() > MAX_HISTORY_MESSAGES) {
            lines = lines.subList(lines.size() - MAX_HISTORY_MESSAGES, lines.size());
        }
        return String.join("\n", lines);
    }

    /** 记录一轮成功问答到长期记忆（尾部保留，防止无限增长）。 */
    public void appendExchange(Long conversationId, String question, String answer) {
        if (conversationId == null) {
            return;
        }
        String prev = agentRepo.findMemory(conversationId, KEY_SUMMARY).orElse("");
        String line = "- 用户：" + truncate(oneLine(question), 100)
                + "\n  助手：" + truncate(oneLine(answer), 160) + "\n";
        String next = prev + line;
        if (next.length() > MAX_SUMMARY_CHARS) {
            next = next.substring(next.length() - MAX_SUMMARY_CHARS);
            int nl = next.indexOf('\n');
            if (nl >= 0 && nl < next.length() - 1) {
                next = next.substring(nl + 1);
            }
        }
        agentRepo.upsertMemory(conversationId, KEY_SUMMARY, next);
    }

    private static String oneLine(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").trim();
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
