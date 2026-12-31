package com.smeconsultant.config;

import com.smeconsultant.llm.ModelRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;

/**
 * 启动配置校验与摘要日志（fail-fast + 可观测）：
 * <ul>
 *   <li>模型注册表：已在 {@link ModelRegistry} 构造时完成严格校验（角色/模型/供应商/密钥），此处只输出脱敏路由表；</li>
 *   <li>模板目录：不存在则报错中断（生成类功能不可用时应尽早暴露）；</li>
 *   <li>存储目录：必须可创建、可写；</li>
 *   <li>数据库：打印实际连接的产品名与地址（口令不打印）。</li>
 * </ul>
 */
@Component
@Order(0)
public class StartupValidator implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(StartupValidator.class);

    private final AppProperties props;
    private final ModelRegistry registry;
    private final DataSource dataSource;
    private final JdbcClient jdbc;

    public StartupValidator(AppProperties props, ModelRegistry registry,
                            DataSource dataSource, JdbcClient jdbc) {
        this.props = props;
        this.registry = registry;
        this.dataSource = dataSource;
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) {
        StringBuilder sb = new StringBuilder("\n================ 配置校验与运行摘要 ================\n");

        // 1) 存储目录
        Path storage = Path.of(props.storageDir()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(storage);
        } catch (Exception e) {
            throw new IllegalStateException("存储目录不可创建：" + storage, e);
        }
        if (!Files.isWritable(storage)) {
            throw new IllegalStateException("存储目录不可写：" + storage);
        }
        sb.append("存储目录 : ").append(storage).append(" (可写)\n");

        // 2) 模板目录（缺失直接报错，避免生成功能运行期才发现）
        Path templates = Path.of(props.templatesDir()).toAbsolutePath().normalize();
        if (!Files.isDirectory(templates)) {
            throw new IllegalStateException("模板目录不存在：" + templates
                    + "（请检查 templatesDir / TEMPLATES_DIR 配置）");
        }
        long docxCount;
        try (var stream = Files.walk(templates)) {
            docxCount = stream.filter(p -> p.toString().endsWith(".docx")).count();
        } catch (Exception e) {
            throw new IllegalStateException("模板目录读取失败：" + templates, e);
        }
        sb.append("模板目录 : ").append(templates).append(" (").append(docxCount).append(" 个 docx)\n");

        // 3) 数据库
        try (Connection conn = dataSource.getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            String url = conn.getMetaData().getURL();
            sb.append("数据库   : ").append(product).append(" | ").append(maskUrl(url)).append('\n');
        } catch (Exception e) {
            throw new IllegalStateException("数据库连接校验失败：" + e.getMessage(), e);
        }
        Long users = jdbc.sql("SELECT COUNT(*) FROM sys_user").query(Long.class).single();

        // 4) 模型路由（密钥脱敏，仅尾 4 位）
        sb.append("AI 模式  : ").append(registry.mockMode() ? "mock（本地演示模型，不调用外部接口）"
                : "openai（来源：" + registry.source() + "）").append('\n');
        for (String line : registry.describe()) {
            sb.append("  ").append(line).append('\n');
        }
        sb.append("用户数   : ").append(users == null ? 0 : users).append('\n');
        sb.append("==================================================");
        log.info(sb.toString());
    }

    private static String maskUrl(String url) {
        if (url == null) {
            return "";
        }
        return url.replaceAll("(?i)(password=)[^&]+", "$1***");
    }
}
