package com.smeconsultant.llm;

/**
 * 统一 LLM 客户端抽象：业务代码只依赖本接口，不感知具体供应商。
 * 实现：LlmRouter（按角色路由到 OpenAI 兼容客户端或 Mock 客户端）。
 */
public interface LlmClient {

    /**
     * 结构化补全（返回可解析的 JSON 字符串）。
     *
     * @param role         业务角色：extract / generate / optimize / agent（缺省回落 default）
     * @param systemPrompt 系统提示词
     * @param userPrompt   用户提示词（首行 TASK=<type> 约定见各服务）
     */
    String completeJson(String role, String systemPrompt, String userPrompt);

    boolean isMock();

    /** 该角色实际使用的模型标识（写入运行记录/日志；Mock 模式返回 "mock"）。 */
    String modelInfo(String role);
}
