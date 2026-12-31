# ADR-0001：技术栈版本基线锁定

- 状态：已接受
- 日期：2026-12-31
- 决策人：开发者本人（练手项目）
- 影响范围：全项目构建、依赖与后续升级路径

## 背景

规划 v2.0 已选定技术路线（见 `docs/00-项目规划.md` 第 2 章与第 10 章）。M1 开工前需要把版本从“版本线”落到“具体补丁版本”，避免依赖漂移；同时 Spring Boot 3.5 已于 2026-06 结束开源支持，4.2.0 发布时间过短，4.1.x 是当前支持期内的稳定选择。

## 决策

| 层 | 锁定基线 | 说明 |
| --- | --- | --- |
| 语言 | Java 21 LTS（本机 21.0.7，`D:/Java/jdk21`） | 不升 25：生态与资料更成熟；升级路径保留 |
| 后端框架 | Spring Boot **4.1.x**（M1 按 Maven Central 当日最新 4.1 补丁锁定，已知 4.1.3） | 3.5 EOL 不选；4.2.0 过新；Maven Enforcer 校验 Java ≥21 |
| AI 框架 | Spring AI **2.0.x**（OpenAI 兼容 starter；已知 2.0.x 与 Boot 4.1 对齐） | 只经自研 `LlmGateway`/`AsrGateway` 暴露，框架可替换 |
| 数据访问 | Spring JDBC `JdbcClient` + Flyway（随 Boot BOM） | 不引入 JPA/MyBatis-Plus（见规划 §2.4） |
| 数据库 | MySQL 8.0（本机 8.0.43；测试用 Testcontainers `mysql:8.0` 固定 tag） | 时区 `Asia/Shanghai`；`DATETIME(3)` |
| 文档处理 | Apache POI 5.x + poi-tl 1.12.x | 锁定 M1 实测可用补丁；docx/xlsx only |
| 异步任务 | `ai_task` 表 + `@Scheduled` Worker | 不引入 Redis/MQ |
| 前端 | Vue 3 + TypeScript + Vite（锁定当前 stable）+ Element Plus + Pinia + Vue Router + ECharts + docx-preview | Node 22 LTS；`package-lock.json` 入库 |
| 构建/质量 | Maven Wrapper 3.9.4 + Spotless + JaCoCo + Enforcer | 版本集中在父 POM `<properties>` |
| 部署 | Docker 多阶段构建 + Compose；镜像 tag = Git tag | 非 root 运行 |
| CI | GitHub Actions（backend `mvnw verify`；frontend lint/type-check/test/build） | Testcontainers 用 runner 自带 Docker |

## 版本管理约定

1. 后端所有版本号集中在 `backend/pom.xml` 的 `<properties>`；前端集中在 `package.json`；**禁止散落**。
2. 升级任何框架补丁：先改属性 → 本地 `mvnw verify` + 前端全量检查 → 黄金样例回归 → 新 ADR 记录。
3. 引入新依赖必须在本文件追加一行“为什么需要它”。

## 升级触发条件（满足任一即评估）

1. 所用版本线出现无法自行缓解的高危 CVE。
2. Spring AI 发布与更高 Boot 版本对齐且带来必需能力。
3. 需要的功能仅在新版本可用，且生态兼容性已验证。

## 否决的替代方案

- Spring Boot 3.5.x：已 EOL，无安全补丁。
- Spring Boot 4.2.x：2026-11 刚发布，第三方兼容未验证。
- MyBatis-Plus：Boot 4 适配不确定；本项目报表 SQL 为主，`JdbcClient` 足够。
- LangChain4j：与 Spring AI 二选一，避免双框架；本版无 Agent 编排需求。
