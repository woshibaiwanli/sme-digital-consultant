package com.smeconsultant.llm;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;

/**
 * OpenAI 兼容 ASR 客户端（POST /audio/transcriptions，multipart）。
 * 注意：部分 MaaS 网关未提供该接口（实测 404），此时应在配置中把 asr-provider 设为 mock。
 */
public class OpenAiCompatibleAsrClient implements AsrClient {

    private final String model;
    private final RestClient rest;

    public OpenAiCompatibleAsrClient(String baseUrl, String apiKey, String model, int timeoutSeconds) {
        this.model = model;
        var factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(Math.max(10, timeoutSeconds)));
        this.rest = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader("Authorization", "Bearer " + apiKey)
                .build();
    }

    @Override
    public String transcribe(String profile, byte[] audio, String fileName, String mime) {
        try {
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("file", new ByteArrayResource(audio) {
                @Override
                public String getFilename() {
                    return fileName;
                }
            });
            body.add("model", model);
            @SuppressWarnings("unchecked")
            Map<String, Object> resp = rest.post()
                    .uri("/audio/transcriptions")
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(body)
                    .retrieve()
                    .body(Map.class);
            Object text = resp == null ? null : resp.get("text");
            if (text == null || String.valueOf(text).isBlank()) {
                throw new BizException(ErrorCodes.ASR_FAILED, "语音转写返回为空");
            }
            return String.valueOf(text);
        } catch (BizException e) {
            throw e;
        } catch (org.springframework.web.client.ResourceAccessException e) {
            throw new BizException(ErrorCodes.AI_GEN_TIMEOUT, "语音转写请求超时，请稍后重试");
        } catch (Exception e) {
            throw new BizException(ErrorCodes.ASR_FAILED,
                    "语音转写失败：" + (e.getMessage() == null ? "未知错误" : e.getMessage()));
        }
    }

    @Override
    public boolean isMock() {
        return false;
    }
}
