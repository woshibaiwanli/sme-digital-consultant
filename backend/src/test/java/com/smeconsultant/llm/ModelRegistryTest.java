package com.smeconsultant.llm;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 模型注册表配置校验（纯单测，不启 Spring）。
 */
class ModelRegistryTest {

    private static final String VALID_YAML = """
            version: 1
            providers:
              - id: maas
                type: openai-compatible
                baseUrl: https://example.com/v1
                apiKeyEnv: TEST_AI_KEY
              - id: mockp
                type: mock
            models:
              - id: qwen-flash
                provider: maas
                name: qwen-flash-2025-07-28
                timeoutSeconds: 90
              - id: mock-m
                provider: mockp
                name: mock
            roles:
              default: qwen-flash
              agent: mock-m
            """;

    @Test
    void resolvesRolesAndFallsBackToDefault() {
        ModelRegistry reg = ModelRegistry.fromYaml(VALID_YAML, k -> "TEST_AI_KEY".equals(k) ? "sk-test-key" : null);
        ResolvedModel d = reg.resolve("default");
        assertEquals("qwen-flash", d.modelId());
        assertEquals("qwen-flash-2025-07-28", d.modelName());
        assertEquals("https://example.com/v1", d.baseUrl());
        assertEquals("sk-test-key", d.apiKey());
        assertEquals(90, d.timeoutSeconds());
        // 未显式配置的角色回落到 default
        assertEquals("qwen-flash", reg.resolve("extract").modelId());
        assertEquals("qwen-flash", reg.resolve("optimize").modelId());
        // 显式指向 mock 的角色走 mock 客户端
        assertTrue(reg.resolve("agent").mock());
        // 描述里不泄露密钥明文
        assertTrue(reg.describe().stream().noneMatch(line -> line.contains("sk-test-key")));
    }

    @Test
    void modelReferencesUnknownProvider() {
        String yaml = """
                providers:
                  - id: maas
                    type: mock
                models:
                  - id: m1
                    provider: nope
                    name: x
                roles:
                  default: m1
                """;
        var ex = assertThrows(IllegalStateException.class, () -> ModelRegistry.fromYaml(yaml, k -> null));
        assertTrue(ex.getMessage().contains("m1") && ex.getMessage().contains("nope"), ex.getMessage());
    }

    @Test
    void missingApiKeyEnvFailsFast() {
        var ex = assertThrows(IllegalStateException.class,
                () -> ModelRegistry.fromYaml(VALID_YAML, k -> null));
        assertTrue(ex.getMessage().contains("TEST_AI_KEY"), ex.getMessage());
    }

    @Test
    void roleReferencesUnknownModel() {
        String yaml = """
                providers:
                  - id: mockp
                    type: mock
                models:
                  - id: m1
                    provider: mockp
                    name: mock
                roles:
                  default: m1
                  agent: ghost
                """;
        var ex = assertThrows(IllegalStateException.class, () -> ModelRegistry.fromYaml(yaml, k -> null));
        assertTrue(ex.getMessage().contains("ghost"), ex.getMessage());
    }

    @Test
    void missingDefaultRoleFails() {
        String yaml = """
                providers:
                  - id: mockp
                    type: mock
                models:
                  - id: m1
                    provider: mockp
                    name: mock
                roles:
                  agent: m1
                """;
        var ex = assertThrows(IllegalStateException.class, () -> ModelRegistry.fromYaml(yaml, k -> null));
        assertTrue(ex.getMessage().contains("default"), ex.getMessage());
    }

    @Test
    void providerTypeMustBeSupported() {
        String yaml = """
                providers:
                  - id: weird
                    type: anthropic-native
                models:
                  - id: m1
                    provider: weird
                    name: x
                roles:
                  default: m1
                """;
        var ex = assertThrows(IllegalStateException.class, () -> ModelRegistry.fromYaml(yaml, k -> null));
        assertTrue(ex.getMessage().contains("anthropic-native"), ex.getMessage());
    }

    @Test
    void mockModeRegistryRoutesEverythingToMock() {
        ModelRegistry reg = ModelRegistry.mock();
        assertTrue(reg.mockMode());
        for (String role : ModelRegistry.ROLES) {
            assertTrue(reg.resolve(role).mock());
            assertEquals("mock", reg.resolve(role).modelName());
        }
        Map<String, ResolvedModel> routes = reg.routes();
        assertEquals(ModelRegistry.ROLES.size(), routes.size());
    }
}
