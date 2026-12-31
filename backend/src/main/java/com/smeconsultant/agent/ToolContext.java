package com.smeconsultant.agent;

/**
 * 工具执行上下文：告诉工具"这次调用属于哪次运行 / 哪个会话 / 哪个用户"（便于鉴权与审计）。
 */
public record ToolContext(long runId, Long conversationId, Long userId) {
}
