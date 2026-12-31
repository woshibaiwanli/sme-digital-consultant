# 中小企业数字化转型咨询助手（练习项目）

面向中小企业智改数转场景的内部 AI 咨询工具（需求原型）：覆盖「初筛 → 深度访谈/诊断 → 解决方案 → 申报书」主流程，并提供数据看板与 AI 助手（诊断报告修改、语音转文字）。

> **项目定位**：个人 Java 全栈练手项目；不投入真实业务使用，但按“可上线”的工程标准规划、实现与验收。演示数据全部自拟。
>
> **当前状态：M0 已完成（环境验证 / 模板 / 评分规则 / 样例 / ADR / 仓库骨架）**；业务代码尚未编写，下一步 M1 后端底座。

## 先看什么

- **项目规划（v2.0 全文修订版）**：[`docs/00-项目规划.md`](docs/00-项目规划.md)
  - 第 0 章：Java 可行性结论、对旧规划的修正、本机与 GitHub 连接器实检结果
  - 第 1–2 章：目标范围、Java 技术方案与选型（含被否决备选）
  - 第 3–5 章：目录结构、M0–M8 里程碑、WBS 任务清单
  - 第 6–8 章：假设/待确认项、风险、验收标准
  - 第 9 章：单人 Git/GitHub 工作流（含连接器能力边界）
- 需求原文说明：[`docs/requirements/README.md`](docs/requirements/README.md)（原文不入库）
- 架构决策记录目录：`docs/adr/`（M0 起补充 ADR-0001）

## 已定决策

- **D1 = A**：全新从零实现，不读取、不借鉴、不对比当前目录下任何其他项目。
- **D7 = GitHub**：账号 `woshibaiwanli`；仓库 **`woshibaiwanli/sme-digital-consultant`（Public，已创建并推送）**：https://github.com/woshibaiwanli/sme-digital-consultant
- **后端**：Java 21 LTS + Spring Boot 4.1.x（Spring MVC + Spring Security 7 会话/CSRF + Spring JDBC `JdbcClient` + Flyway + Spring AI 2.0.x + Apache POI/poi-tl）。
- **前端**：Vue 3 + TypeScript + Vite + Element Plus + Pinia + Vue Router + ECharts + docx-preview。
- **数据库/部署**：MySQL 8；Docker Compose + Nginx；GitHub Actions CI。

## 当前已完成（2026-12-31）

- [x] 项目目录 `sme-digital-consultant/`
- [x] 本地 Git 仓库重建为干净历史；规划 v2.0 全文重写并提交
- [x] T1–T8 按默认确认；仓库可见性 Public（作品集）；Docker Desktop 实测可用
- [x] 公开仓库已创建并完成首次推送：https://github.com/woshibaiwanli/sme-digital-consultant
- [x] GitHub 上建立 M0–M8 Milestones、7 个标签、M0 Issues（#1–#4）
- [x] 脱敏复查通过（公司/地域/需求原文 0 命中）并附 MIT 许可
- [x] M0：环境验证（#1）、模板/评分规则/样例（#2，黄金样例自检通过：A=32 一级 / B=49 二级 / C=65 三级）、ADR-0001（#3）、仓库骨架（#4）
- [ ] M1：后端底座与身份权限（下一步）

## 规划中的目录结构（M1 起逐步落地）

```text
sme-digital-consultant/
├── docs/                 # 规划、口径说明、ADR、API、运维手册、演示脚本
├── backend/              # Spring Boot 4.1 + Java 21（Maven 单模块）
├── frontend/             # Vue 3 + TypeScript + Vite
├── templates/            # 5 类文档模板、评分规则、虚构企业样例（版本化）
├── deploy/               # Docker Compose、Nginx、备份脚本
├── scripts/              # 初始化、数据重置、对账脚本
├── .github/workflows/    # CI（首次推送后启用）
└── README.md
```

## 本机环境准备（M0）

- 当前默认 `java` 是 1.8；JDK 21 位于 `D:/Java/jdk21`（21.0.7 LTS），M0 需把项目 `JAVA_HOME` 切到它。
- 已有：Maven 3.9.4、Node 22.23.4 / npm 10.9.9、MySQL 8.0.43、**Docker Desktop（实测 29.10.2，守护进程运行中）**。
- SSH 密钥已生成（`~/.ssh/id_ed25519`），公钥待添加到 GitHub；远程 `origin` 已配置。

## 许可

MIT License（见 [LICENSE](LICENSE)）。仓库公开，欢迎学习交流；请勿将其用于真实商业交付。
