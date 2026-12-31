package com.smeconsultant.llm;

import com.smeconsultant.config.AppProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 模型层统一装配：
 * <ul>
 *   <li>{@link ModelRegistry}：加载/校验模型注册表（mock 模式或 models.yaml / 环境变量回退）；</li>
 *   <li>{@link LlmClient}：按角色路由的客户端（业务只注入它）；</li>
 *   <li>{@link AsrClient}：语音转写客户端（网关不支持 audio 接口时单独保持 Mock）。</li>
 * </ul>
 */
@Configuration
public class LlmConfiguration {

    @Bean
    public ModelRegistry modelRegistry(AppProperties props) {
        return ModelRegistry.load(props);
    }

    @Bean
    public LlmClient llmClient(ModelRegistry registry) {
        return new LlmRouter(registry);
    }

    @Bean
    public AsrClient asrClient(AppProperties props, ModelRegistry registry) {
        if (!props.ai().asrOpenai()) {
            return new MockAsrClient();
        }
        ResolvedModel d = registry.resolve("default");
        String asrModel = (props.ai().asrModel() == null || props.ai().asrModel().isBlank())
                ? "whisper-1" : props.ai().asrModel();
        return new OpenAiCompatibleAsrClient(d.baseUrl(), d.apiKey(), asrModel,
                props.ai().timeoutSeconds() > 0 ? props.ai().timeoutSeconds() : 300);
    }
}
