package com.smeconsultant.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

/**
 * 应用配置（环境变量映射见 backend/.env.example）。
 */
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        String templatesDir,
        String storageDir,
        Ai ai,
        Task task
) {

    public record Ai(String provider, String asrProvider, String baseUrl, String apiKey, String model,
                     String asrModel, int timeoutSeconds) {
        public boolean openai() {
            return "openai".equalsIgnoreCase(provider);
        }

        /** ASR 独立开关：未配置时跟随 provider（网关不支持 audio 接口时可单独保持 mock）。 */
        public boolean asrOpenai() {
            String p = (asrProvider == null || asrProvider.isBlank()) ? provider : asrProvider;
            return "openai".equalsIgnoreCase(p);
        }
    }

    public record Task(int concurrency, long pollIntervalMs) {}

    public Map<String, String> templatePaths() {
        return Map.of(
                "diagnosis", "diagnosis/诊断报告模板-v1.docx",
                "solutionERP", "solution/解决方案-已有ERP系统-v1.docx",
                "solutionFINANCE", "solution/解决方案-已有财务系统-v1.docx",
                "solutionNONE", "solution/解决方案-无系统-v1.docx",
                "declaration", "declaration/申报书模板-v1.docx"
        );
    }
}
