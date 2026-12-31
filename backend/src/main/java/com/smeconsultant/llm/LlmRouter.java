package com.smeconsultant.llm;

import java.time.Duration;

/**
 * 模型调用：按角色解析路由 → OpenAI 兼容远程调用 或 本地 Mock。
 */
public class LlmRouter implements LlmClient {

    private final ModelRegistry registry;
    private final MockLlmClient mock;
    private final java.util.Map<String, OpenAiCompatibleClient> remoteCache =
            new java.util.concurrent.ConcurrentHashMap<>();

    public LlmRouter(ModelRegistry registry) {
        this.registry = registry;
        this.mock = new MockLlmClient();
    }

    public ModelRegistry registry() {
        return registry;
    }

    @Override
    public String completeJson(String role, String systemPrompt, String userPrompt) {
        ResolvedModel m = registry.resolve(role);
        if (m.mock()) {
            return mock.completeJson(role, systemPrompt, userPrompt);
        }
        OpenAiCompatibleClient client = remoteCache.computeIfAbsent(
                m.providerId() + "|" + m.modelId() + "|" + m.baseUrl() + "|" + m.modelName(),
                k -> new OpenAiCompatibleClient(m.baseUrl(), m.apiKey(), m.modelName(), m.timeoutSeconds()));
        return client.completeJson(systemPrompt, userPrompt);
    }

    @Override
    public boolean isMock() {
        return registry.resolve("default").mock();
    }

    @Override
    public String modelInfo(String role) {
        ResolvedModel m = registry.resolve(role);
        return m.mock() ? "mock" : m.modelId() + "/" + m.modelName();
    }

    /** 调试用：当前路由摘要（不含密钥）。 */
    public java.util.List<String> describeRoutes() {
        return registry.describe();
    }

    @SuppressWarnings("unused")
    private static Duration seconds(int s) {
        return Duration.ofSeconds(s);
    }
}
