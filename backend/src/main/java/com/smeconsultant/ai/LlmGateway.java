package com.smeconsultant.ai;

/**
 * LLM 网关：业务只经此一层（可换供应商 / Mock 优先 / 记录成本）。
 */
public interface LlmGateway {

    /**
     * 结构化抽取/生成：profile 决定走哪个模型配置（extract/generate/optimize）。
     * 返回 JSON 字符串；实现方保证输出可被 ObjectMapper 解析。
     */
    String completeJson(String profile, String systemPrompt, String userPrompt);

    boolean isMock();
}
