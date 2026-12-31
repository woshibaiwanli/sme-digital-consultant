package com.smeconsultant.ai;

import com.smeconsultant.common.BizException;
import com.smeconsultant.common.ErrorCodes;
import com.smeconsultant.config.AppProperties;
import java.util.Map;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * OpenAI 兼容 ASR（POST /audio/transcriptions，multipart）。
 */
public class OpenAiAsrGateway implements AsrGateway {

    private final AppProperties.Ai cfg;
    private final RestClient rest;

    public OpenAiAsrGateway(AppProperties props) {
        this.cfg = props.ai();
        this.rest = RestClient.builder()
                .baseUrl(cfg.baseUrl())
                .defaultHeader("Authorization", "Bearer " + cfg.apiKey())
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
            body.add("model", cfg.asrModel());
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
