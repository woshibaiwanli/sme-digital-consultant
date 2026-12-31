package com.smeconsultant.llm;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * OpenAI 兼容 Chat Completions 客户端（base_url / key / model / timeout 由 ModelRegistry 路由决定）。
 * 负责：请求封装、超时、失败重试（429 限流 / 5xx 指数退避）、错误码映射、剥离代码围栏。
 */
public class OpenAiCompatibleClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleClient.class);
    private static final Pattern JSON_BLOCK = Pattern.compile("```(?:json)?\\s*([\\s\\S]*?)```");
    private static final int MAX_ATTEMPTS = 4;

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
        for (int attempt = 1; ; attempt++) {
            try {
                return call(body);
            } catch (HttpStatusCodeException e) {
                int status = e.getStatusCode().value();
                boolean retryable = status == 429 || status >= 500;
                if (!retryable || attempt >= MAX_ATTEMPTS) {
                    if (status == 429) {
                        throw new BizException(ErrorCodes.AI_QUEUE_FULL, "模型服务限流，请稍后重试");
                    }
                    throw new BizException(ErrorCodes.AI_GEN_FAILED,
                            "模型调用失败：HTTP " + status);
                }
                long waitMs = switch (attempt) {
                    case 1 -> 3000L;
                    case 2 -> 8000L;
                    default -> 15000L;
                };
                log.warn("LLM gateway status={} attempt={}/{}，{}ms 后重试", status, attempt, MAX_ATTEMPTS, waitMs);
                sleep(waitMs);
            } catch (org.springframework.web.client.ResourceAccessException e) {
                if (attempt >= MAX_ATTEMPTS) {
                    throw new BizException(ErrorCodes.AI_GEN_TIMEOUT, "模型请求超时，请稍后重试");
                }
                long waitMs = switch (attempt) {
                    case 1 -> 2000L;
                    case 2 -> 5000L;
                    default -> 8000L;
                };
                log.warn("LLM gateway 网络异常 attempt={}/{}，{}ms 后重试：{}", attempt, MAX_ATTEMPTS, waitMs,
                        e.getMessage());
                sleep(waitMs);
            } catch (BizException e) {
                throw e;
            } catch (Exception e) {
                throw new BizException(ErrorCodes.AI_GEN_FAILED,
                        "模型调用失败：" + (e.getMessage() == null ? "未知错误" : e.getMessage()));
            }
        }
    }

    @SuppressWarnings("unchecked")
    private String call(Map<String, Object> body) {
        Map<String, Object> resp = rest.post()
                .uri("/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(Map.class);
        if (resp == null) {
            throw new BizException(ErrorCodes.AI_OUTPUT_UNPARSABLE, "模型返回为空");
        }
        List<Map<String, Object>> choices = (List<Map<String, Object>>) resp.get("choices");
        if (choices == null || choices.isEmpty()) {
            throw new BizException(ErrorCodes.AI_OUTPUT_UNPARSABLE, "模型返回缺少 choices");
        }
        Map<String, Object> message = (Map<String, Object>) choices.get(0).get("message");
        String content = message == null ? null : String.valueOf(message.get("content"));
        if (content == null || content.isBlank()) {
            throw new BizException(ErrorCodes.AI_OUTPUT_UNPARSABLE, "模型返回内容为空");
        }
        return stripFences(content);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException(ErrorCodes.AI_GEN_TIMEOUT, "模型调用被中断，请重试");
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
