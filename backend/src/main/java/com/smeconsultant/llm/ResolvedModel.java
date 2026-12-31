package com.smeconsultant.llm;

/**
 * 解析后的模型路由项：某个业务角色（role）最终落到哪个供应商/模型/密钥。
 *
 * @param role         业务角色：default / extract / generate / optimize / agent
 * @param modelId      模型注册表中的逻辑 id（如 qwen-flash）
 * @param providerId   供应商标识（如 maas）
 * @param type         供应商类型：openai-compatible / mock
 * @param baseUrl      OpenAI 兼容网关地址
 * @param apiKey       API Key（来自环境变量或配置，日志中必须脱敏）
 * @param modelName    实际模型名（如 qwen-flash-2025-07-28）
 * @param timeoutSeconds 超时时间
 */
public record ResolvedModel(String role, String modelId, String providerId, String type,
                            String baseUrl, String apiKey, String modelName, int timeoutSeconds) {

    public boolean mock() {
        return "mock".equalsIgnoreCase(type);
    }

    /** 日志安全展示：绝不包含密钥。 */
    public String describe() {
        if (mock()) {
            return role + " -> mock";
        }
        return role + " -> " + modelId + " (" + modelName + " @ " + baseUrl + ", key=**" + maskTail(apiKey) + ")";
    }

    private static String maskTail(String key) {
        if (key == null || key.isBlank()) {
            return "";
        }
        return key.length() <= 4 ? "**" : key.substring(key.length() - 4);
    }
}
