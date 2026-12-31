package com.smeconsultant.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

/**
 * 应用强类型配置（环境变量映射见 backend/.env.example）。
 * 模型相关配置由 {@code app.ai.*} 与模型注册表文件（默认 backend/config/models.yaml）共同决定，
 * 详见 {@link com.smeconsultant.llm.ModelRegistry}。
 */
@ConfigurationProperties(prefix = "app")
public record AppProperties(
        String templatesDir,
        String storageDir,
        Ai ai,
        Task task
) {

    /**
     * @param provider     mock | openai（mock=全部走本地确定性模型；openai=按 models.yaml 路由）
     * @param asrProvider  mock | openai；留空跟随 provider
     * @param configFile   模型注册表 YAML 路径（默认 config/models.yaml）
     * @param baseUrl      【兼容回退】未提供 models.yaml 时使用
     * @param apiKey       【兼容回退】未提供 models.yaml 时使用
     * @param model        【兼容回退】未提供 models.yaml 时使用
     * @param asrModel     ASR 模型名（provider/asr-provider=openai 时）
     * @param timeoutSeconds 模型调用默认超时
     */
    public record Ai(String provider, String asrProvider, String configFile,
                     String baseUrl, String apiKey, String model, String asrModel,
                     int timeoutSeconds) {
        public boolean openai() {
            return "openai".equalsIgnoreCase(provider);
        }

        /** ASR 独立开关：未配置时跟随 provider。 */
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
