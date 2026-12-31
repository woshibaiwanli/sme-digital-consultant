package com.smeconsultant.ai;

import com.smeconsultant.config.AppProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 按 app.ai.provider 装配 Mock 或 OpenAI 兼容网关（实现类为普通类，由这里统一实例化）。
 */
@Configuration
public class GatewayConfig {

    @Bean
    public LlmGateway llmGateway(AppProperties props) {
        return props.ai().openai() ? new OpenAiLlmGateway(props) : new MockLlmGateway();
    }

    @Bean
    public AsrGateway asrGateway(AppProperties props) {
        return props.ai().asrOpenai() ? new OpenAiAsrGateway(props) : new MockAsrGateway();
    }
}
