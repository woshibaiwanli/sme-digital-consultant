# 中小企业数字化转型咨询助手（演示）

面向中小企业智改数转场景的 AI 咨询工具（需求原型）：覆盖「初筛 → 深度访谈/诊断 → 解决方案 → 申报书」主流程，并提供数据看板与 AI 助手（诊断报告修改、语音转文字）。

> **项目定位**：个人 Java 全栈练手项目；不投入真实业务使用，但按“可上线”的工程标准实现与验收。演示数据全部自拟。
>
> **当前状态：M1–M8 全部实现并完成端到端验证**（12 个后端用例全绿 + 18 步 E2E 全链路 + 看板口径断言）。

## 技术栈

| 层 | 选型 |
| --- | --- |
| 后端 | Java 21 + Spring Boot 4.1.4 + Spring Security 7（会话 + CSRF）+ Spring JDBC `JdbcClient` + Flyway + MySQL 8 |
| AI | 自研 `LlmGateway` / `AsrGateway`（OpenAI 兼容协议；默认 Mock，可离线开发/演示/跑 CI） |
| 文档 | Apache POI（docx 模板渲染、docx 读取、xlsx 评测表解析） |
| 异步任务 | `ai_task` 表 + 进程内 Worker（有界并发默认 2，重启自愈 `INTERRUPTED_BY_RESTART`，幂等 + 可重试） |
| 前端 | Vue 3 + TypeScript + Vite + Element Plus + Pinia + Vue Router + ECharts + docx-preview |
| 部署 | Docker Compose（mysql/backend/web）+ Nginx 同源反代 + GitHub Actions CI |
| 测试 | JUnit 5：评分引擎回归 + 黄金样例文件回归 + H2 全上下文冒烟（12 个用例） |

## 业务闭环（已端到端验证）

```
初筛上传(docx) → AI 抽取 10+ 字段(可人工修正) → 初筛结论分支
  → 深度访谈：评测表(xlsx)解析 → 确定性评分(rules-v1) → 诊断报告 docx
  → 解决方案：准入 gate(诊断<二级) + 勾选映射 3 模板 / 上传
  → 申报书：信用代码(回写主档) + 系统字段填充 + AI 章节 + 附件≤5
  → 数据看板：漏斗(留存率分母=约深度访谈) / 等级分布 / 趋势 / 周期分布
```

- 状态由环节文件“当前有效版本”**倒序派生**（SQL 视图唯一实现），删除文件自动回退。
- 算分、状态、看板口径、方案准入全部为**确定性代码**；AI 只做抽取与文本生成。
- 口径详见 [`docs/01-看板口径说明.md`](docs/01-看板口径说明.md)；错误码契约见 [`docs/error-codes.yaml`](docs/error-codes.yaml)。

## 快速开始

```bash
# 方式一：本地开发（需本机 MySQL 8，先建库 sme_consultant）
cd backend && mvn spring-boot:run            # 默认连 localhost:3306
cd frontend && npm install && npm run dev    # http://localhost:5173

# 方式二：无 MySQL 的离线演示（H2 内存库 + Mock AI）
cd backend && mvn spring-boot:run -Pdemo \
  -Dspring-boot.run.arguments="--server.port=18080 \
  --spring.datasource.url=jdbc:h2:mem:sme;MODE=MySQL;DATABASE_TO_LOWER=TRUE \
  --spring.datasource.username=sa --spring.datasource.password="

# 方式三：Docker Compose 一键起（mysql + backend + web）
cd deploy && cp ../backend/.env.example .env && docker compose up -d --build
# 访问 http://localhost:8081

# 端到端演示脚本（真实 HTTP 跑通四步流程 + 看板断言）
cd backend && bash ../scripts/e2e-demo.sh
```

演示账号（首次启动自动创建）：`admin/admin123 · wangmgr/wang123 · lisol/li123 · zhangpm/zhang123`。

## 仓库结构

```
backend/    Spring Boot 后端（web → service → repo 分层；doc/ 评分与文档处理；ai/ 网关；task/ Worker）
frontend/   Vue3 + TS 前端（api / stores / router / views / components）
templates/  5 类演示模板 + scoring/rules-v1.yaml（唯一事实来源）+ 3 家虚构企业样例
deploy/     docker-compose.yml + nginx 配置
docs/       规划 / ADR / 看板口径 / 错误码契约 / 运维 runbook
scripts/    模板生成 / 环境切换 / E2E 演示脚本
```

## 质量与验证

- `mvn test`：12 个用例全绿——黄金样例 A=32 一级 / B=49 二级 / C=65 三级、模板渲染无残留占位符、
  H2 全上下文冒烟（登录/CSRF/403/状态推导/看板漏斗）。
- `scripts/e2e-demo.sh`：真实 HTTP 全链路 18 步（初筛→诊断→方案→申报书→DECLARED→看板口径断言）。
- GitHub Actions：后端 `mvn verify`、前端 `npm run build`。

## 文档索引

- 项目规划（v2.0）：[`docs/00-项目规划.md`](docs/00-项目规划.md)
- 看板口径说明：[`docs/01-看板口径说明.md`](docs/01-看板口径说明.md)
- 错误码契约：[`docs/error-codes.yaml`](docs/error-codes.yaml)
- 运维手册（部署/备份/降级验证）：[`docs/runbooks/deploy.md`](docs/runbooks/deploy.md)
- ADR：[`docs/adr/0001-stack-baseline.md`](docs/adr/0001-stack-baseline.md)
- 需求原型说明（原文不入库）：[`docs/requirements/README.md`](docs/requirements/README.md)

## 接入真实大模型（已支持）

项目默认 Mock AI（离线可跑）；已实测接入 OpenAI 兼容网关并跑通全链路：

1. 新建 **不入库** 的 `backend/.env.local`（已被 `.gitignore` 覆盖）：

   ```bash
   AI_PROVIDER=openai
   AI_ASR_PROVIDER=mock        # 网关无 OpenAI 风格 /audio/transcriptions 时保持 mock
   AI_BASE_URL=<OpenAI 兼容网关地址>
   AI_API_KEY=<你的 Key>       # 只放本机，绝不提交
   AI_MODEL=<网关模型名>        # 如 qwen-flash-2025-07-28
   ```

2. 启动：`bash scripts/dev.sh`（H2 演示）或 `bash scripts/dev.sh mysql`；Compose 部署则在 `deploy/.env` 填同名变量。

提示词契约（prompts-v2）：四类任务（抽取/报告/申报书/改写）均要求模型**只输出固定键的 JSON**，
服务端做代码围栏剥离与"无残留占位符"检查；AI 只做抽取与文本生成，算分/状态/口径均为确定性代码。

## 已知边界（演示项目）

- AI/ASR 默认 Mock（`AI_PROVIDER=openai` 可切真实 OpenAI 兼容网关）。
- 权限仅角色级（管理员方法级校验），未做数据行级隔离；单实例部署；无 SSE（前端轮询）。
- `.doc/.ppt` 旧格式仅作为申报书附件存储，不做解析。

## 许可

MIT License（见 [LICENSE](LICENSE)）。仓库公开，欢迎学习交流；请勿将其用于真实商业交付。
