package com.smeconsultant.llm;

import com.smeconsultant.config.AppProperties;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * 模型注册表：统一配置"用哪个模型、走哪个供应商、哪个角色用什么模型"。
 *
 * <p>配置来源（优先级从高到低）：</p>
 * <ol>
 *   <li>app.ai.provider=mock：全部角色走 Mock（离线演示/测试）；</li>
 *   <li>模型注册表 YAML（app.ai.config-file，默认 config/models.yaml）：按 role 路由到任意模型；</li>
 *   <li>环境变量回退（AI_BASE_URL / AI_API_KEY / AI_MODEL）：仅当 YAML 不存在时生效。</li>
 * </ol>
 *
 * <p>加载即校验：角色引用的模型必须存在、模型引用的供应商必须存在、openai-compatible
 * 供应商必须有 baseUrl 且能解析到 API Key，否则启动立即失败并给出可操作的错误信息。</p>
 */
public class ModelRegistry {

    /** 业务角色（其余角色缺省回落到 default）。 */
    public static final List<String> ROLES = List.of("default", "extract", "generate", "optimize", "agent");

    private final Map<String, ResolvedModel> routes;
    private final boolean mockMode;
    private final String source;

    private ModelRegistry(Map<String, ResolvedModel> routes, boolean mockMode, String source) {
        this.routes = routes;
        this.mockMode = mockMode;
        this.source = source;
    }

    // ------------------------------------------------------------------ 工厂

    public static ModelRegistry mock() {
        Map<String, ResolvedModel> m = new LinkedHashMap<>();
        for (String r : ROLES) {
            m.put(r, new ResolvedModel(r, "mock", "mock", "mock", "", "", "mock", 5));
        }
        return new ModelRegistry(m, true, "app.ai.provider=mock");
    }

    /** 按 AppProperties 加载：mock 模式 / YAML 文件 / 环境变量回退。 */
    public static ModelRegistry load(AppProperties props) {
        if (!props.ai().openai()) { // provider=mock（默认）
            return mock();
        }
        String file = props.ai().configFile() == null || props.ai().configFile().isBlank()
                ? "config/models.yaml" : props.ai().configFile();
        Path path = Path.of(file);
        if (Files.exists(path)) {
            try {
                return fromYaml(Files.readString(path), System::getenv);
            } catch (IOException e) {
                throw new IllegalStateException("模型注册表读取失败：" + path.toAbsolutePath(), e);
            }
        }
        return fromEnvFallback(props);
    }

    /** 解析 YAML 并做完整校验（可测试入口）。 */
    @SuppressWarnings("unchecked")
    public static ModelRegistry fromYaml(String yamlText, Function<String, String> envLookup) {
        Object rootObj;
        try {
            rootObj = new Yaml().load(yamlText);
        } catch (Exception e) {
            throw new IllegalStateException("模型注册表不是合法 YAML：" + e.getMessage(), e);
        }
        if (!(rootObj instanceof Map)) {
            throw new IllegalStateException("模型注册表格式错误：顶层必须是 map");
        }
        Map<String, Object> root = (Map<String, Object>) rootObj;

        // 1) 供应商
        Map<String, Map<String, Object>> providers = new LinkedHashMap<>();
        Object providersObj = root.get("providers");
        if (!(providersObj instanceof List) || ((List<?>) providersObj).isEmpty()) {
            throw new IllegalStateException("模型注册表缺少 providers 列表");
        }
        for (Object o : (List<Object>) providersObj) {
            if (!(o instanceof Map)) throw new IllegalStateException("providers 项必须是 map");
            Map<String, Object> p = (Map<String, Object>) o;
            String id = str(p.get("id"));
            if (id == null) throw new IllegalStateException("provider 缺少 id");
            if (providers.containsKey(id)) throw new IllegalStateException("provider id 重复：" + id);
            providers.put(id, p);
        }

        // 2) 模型
        Map<String, Map<String, Object>> models = new LinkedHashMap<>();
        Object modelsObj = root.get("models");
        if (!(modelsObj instanceof List) || ((List<?>) modelsObj).isEmpty()) {
            throw new IllegalStateException("模型注册表缺少 models 列表");
        }
        for (Object o : (List<Object>) modelsObj) {
            if (!(o instanceof Map)) throw new IllegalStateException("models 项必须是 map");
            Map<String, Object> m = (Map<String, Object>) o;
            String id = str(m.get("id"));
            if (id == null) throw new IllegalStateException("model 缺少 id");
            if (models.containsKey(id)) throw new IllegalStateException("model id 重复：" + id);
            String provider = str(m.get("provider"));
            if (provider == null || !providers.containsKey(provider)) {
                throw new IllegalStateException("模型 '" + id + "' 引用了不存在的 provider：" + provider);
            }
            if (str(m.get("name")) == null) {
                throw new IllegalStateException("模型 '" + id + "' 缺少 name（实际模型名）");
            }
            models.put(id, m);
        }

        // 3) 角色路由
        Map<String, Object> roles = root.get("roles") instanceof Map
                ? (Map<String, Object>) root.get("roles") : Map.of();
        String defaultModelId = str(roles.get("default"));
        if (defaultModelId == null) {
            throw new IllegalStateException("模型注册表 roles 缺少 default（默认角色路由）");
        }
        if (!models.containsKey(defaultModelId)) {
            throw new IllegalStateException("roles.default 引用了不存在的模型：" + defaultModelId);
        }
        Set<String> routeRoles = new LinkedHashSet<>(ROLES);
        for (String k : roles.keySet()) {
            routeRoles.add(k);
        }
        Map<String, ResolvedModel> resolved = new LinkedHashMap<>();
        for (String role : routeRoles) {
            String modelId = str(roles.get(role));
            if (modelId == null) {
                modelId = defaultModelId; // 未显式配置的角色回落到 default
            }
            if (!models.containsKey(modelId)) {
                throw new IllegalStateException("角色 '" + role + "' 引用了不存在的模型：" + modelId);
            }
            resolved.put(role, resolve(modelId, role, models, providers, envLookup));
        }
        return new ModelRegistry(resolved, false, "models.yaml");
    }

    /** 未提供 YAML 时的兼容回退：环境变量 AI_BASE_URL / AI_API_KEY / AI_MODEL。 */
    public static ModelRegistry fromEnvFallback(AppProperties props) {
        AppProperties.Ai ai = props.ai();
        if (blank(ai.baseUrl()) || blank(ai.apiKey()) || blank(ai.model())) {
            throw new IllegalStateException("未找到模型注册表 " + ai.configFile()
                    + "，且环境变量 AI_BASE_URL / AI_API_KEY / AI_MODEL 不完整；"
                    + "请提供 backend/config/models.yaml 或完整设置以上环境变量");
        }
        int timeout = ai.timeoutSeconds() > 0 ? ai.timeoutSeconds() : 120;
        Map<String, ResolvedModel> m = new LinkedHashMap<>();
        for (String r : ROLES) {
            m.put(r, new ResolvedModel(r, "env-default", "env", "openai-compatible",
                    ai.baseUrl(), ai.apiKey(), ai.model(), timeout));
        }
        return new ModelRegistry(m, false, "env fallback");
    }

    @SuppressWarnings("unchecked")
    private static ResolvedModel resolve(String modelId, String role, Map<String, Map<String, Object>> models,
                                         Map<String, Map<String, Object>> providers,
                                         Function<String, String> envLookup) {
        Map<String, Object> m = models.get(modelId);
        Map<String, Object> p = providers.get(str(m.get("provider")));
        String ptype = str(p.get("type"));
        if (ptype == null) {
            throw new IllegalStateException("provider '" + p.get("id") + "' 缺少 type（openai-compatible | mock）");
        }
        if ("mock".equalsIgnoreCase(ptype)) {
            return new ResolvedModel(role, modelId, str(p.get("id")), "mock", "", "", str(m.get("name")), 5);
        }
        if (!"openai-compatible".equalsIgnoreCase(ptype)) {
            throw new IllegalStateException("provider '" + p.get("id") + "' 的 type 不支持：" + ptype);
        }
        String baseUrl = str(p.get("baseUrl"));
        if (baseUrl == null) {
            throw new IllegalStateException("provider '" + p.get("id") + "' 缺少 baseUrl");
        }
        String apiKey = str(p.get("apiKey")); // 允许直接写（不推荐）
        if (apiKey == null) {
            String envName = str(p.get("apiKeyEnv"));
            if (envName != null) {
                apiKey = envLookup.apply(envName);
                if (apiKey == null || apiKey.isBlank()) {
                    throw new IllegalStateException("provider '" + p.get("id") + "' 需要 API Key：请设置环境变量 "
                            + envName + "（backend/.env.local 或部署环境变量）");
                }
            }
        }
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("provider '" + p.get("id") + "' 缺少 API Key（apiKeyEnv 或 apiKey）");
        }
        int timeout = 120;
        if (rootHasNumber(m.get("timeoutSeconds"))) {
            timeout = ((Number) m.get("timeoutSeconds")).intValue();
        }
        return new ResolvedModel(role, modelId, str(p.get("id")), "openai-compatible",
                baseUrl, apiKey, str(m.get("name")), timeout);
    }

    // ------------------------------------------------------------------ 查询

    public ResolvedModel resolve(String role) {
        ResolvedModel m = routes.get(role);
        if (m == null) {
            m = routes.get("default");
        }
        if (m == null) {
            throw new IllegalStateException("模型路由缺失：role=" + role);
        }
        return m;
    }

    public Map<String, ResolvedModel> routes() {
        return routes;
    }

    public boolean mockMode() {
        return mockMode;
    }

    public String source() {
        return source;
    }

    /** 启动日志用：逐行输出当前路由（密钥脱敏）。 */
    public List<String> describe() {
        List<String> lines = new ArrayList<>();
        for (Map.Entry<String, ResolvedModel> e : routes.entrySet()) {
            lines.add(e.getValue().describe());
        }
        return lines;
    }

    private static boolean rootHasNumber(Object o) {
        return o instanceof Number;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String str(Object o) {
        if (o == null) return null;
        String s = String.valueOf(o).trim();
        return s.isEmpty() ? null : s;
    }
}
