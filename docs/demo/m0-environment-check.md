# M0 环境验证记录（Issue #1）

- 验证时间：2026-12-31 11:05（北京时间）
- 结论：**全部通过**。本机满足 M1 开工条件；唯一注意点是默认 `JAVA_HOME` 指向 Java 8，开发本项目时必须切换到 JDK 21（见“处理方式”）。

## 验证结果

| 项 | 期望 | 实测 | 结论 |
| --- | --- | --- | --- |
| JDK | 21 LTS 可用 | `D:/Java/jdk21` → `java version "21.0.7" 2025-04-15 LTS` | ✅ |
| Maven | 3.9.x 可用 | `Apache Maven 3.9.4`；`JAVA_HOME=D:/Java/jdk21` 时 `Java version: 21.0.7` | ✅ |
| Docker | 引擎可用 | `Docker version 29.10.2`；守护进程运行中（`docker ps` 正常） | ✅ |
| MySQL | 8.0.x 备用本地库 | `Ver 8.0.43 for Win64`（`D:/MySQL/install/bin/mysql.exe`） | ✅（本地开发可选） |
| Node / npm | ≥20 | v22.23.4 / 10.9.9 | ✅ |
| Git | 推送可用 | HTTPS + 本机凭据管理器已验证（见仓库创建记录） | ✅ |
| GitHub | 仓库/里程碑/Issue | 公开仓库已创建并推送；M0–M8 Milestones、标签、Issues 就绪 | ✅ |

## 处理方式：JAVA_HOME 切换

默认 `java`/`JAVA_HOME` 指向 1.8（历史项目），**不修改全局配置**，避免影响其他项目。本项目按以下方式切换：

- Git Bash：`source scripts/env.sh`（内部 `export JAVA_HOME="D:/Java/jdk21"` 并把其 `bin` 前置到 PATH）。
- CMD：`call scripts\env.cmd`。
- IDE（IntelliJ IDEA）：Project SDK 选择 `D:/Java/jdk21`；Maven JVM 使用同一 JDK。
- 验证：`mvn -version` 必须显示 `Java version: 21.0.7`。

## Docker 说明

- Docker Desktop 保持运行状态时，Testcontainers/Compose 才能工作；建议在 Docker Desktop 设置中开启“开机自启”。
- 当前已有其他项目的容器在运行（`sae-postgres`，端口 5432），与本项目（MySQL 3306、应用端口 8080/5173）不冲突。

## 遗留项

- 无阻塞项。M1 第一天将生成 Maven Wrapper（`./mvnw`），此后命令统一为 `./mvnw`。
