package com.smeconsultant.llm;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * OpenAI 兼容 Chat Completions 客户端（base_url / key / model / timeout 由 ModelRegistry 路由决定）。
 * 负责：请求封装、超时、错误码映射、剥离模型输出中的 markdown 代码围栏。
 */
public class OpenAiCompatibleClient {

    private static final Pattern JSON_BLOCK = Pattern.compile("```(?:json)?\\s*([\\s\\S]*?)```");

    private final String model;
    private final RestClient rest;

    public OpenAiCompatibleClient(String baseUrl, String apiKey, String model, int timeoutSeconds) {
        this.model = model;
        var factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(Math.max(5, timeoutSeconds)));
        this.rest = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader("Authorization", "Bearer " + apiKey)
                .build();
    }

    /** 返回模型输出的 JSON 文本（已剥离代码围栏）。 */
    public String completeJson(String systemPrompt, String userPrompt) {
        Map<String, Object> body = Map.of(
                "model", model,
                "temperature", 0.2,
                "messages", List.of(
                        Map.of("role", "system", "content", systemPrompt),
                        Map.of("role", "user", "content", userPrompt)
                )
        );
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> resp = rest.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(Map.class);
            if (resp == null) {
                throw new BizException(ErrorCodes.AI_OUTPUT_UNPARSABLE, "模型返回为空");
            }
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> choices = (List<Map<String, Object>>) resp.get("choices");
            if (choices == null || choices.isEmpty()) {
                throw new BizException(ErrorCodes.AI_OUTPUT_UNPARSABLE, "模型返回缺少 choices");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> message = (Map<String, Object>) choices.get(0).get("message");
            String content = message == null ? null : String.valueOf(message.get("content"));
            if (content == null || content.isBlank()) {
                throw new BizException(ErrorCodes.AI_OUTPUT_UNPARSABLE, "模型返回内容为空");
            }
            return stripFences(content);
        } catch (BizException e) {
            throw e;
        } catch (org.springframework.web.client.ResourceAccessException e) {
            throw new BizException(ErrorCodes.AI_GEN_TIMEOUT, "模型请求超时，请稍后重试");
        } catch (Exception e) {
            throw new BizException(ErrorCodes.AI_GEN_FAILED,
                    "模型调用失败：" + (e.getMessage() == null ? "未知错误" : e.getMessage()));
        }
    }

    private String stripFences(String s) {
        Matcher m = JSON_BLOCK.matcher(s);
        if (m.find()) {
            return m.group(1).trim();
        }
        return s.trim();
    }
}
