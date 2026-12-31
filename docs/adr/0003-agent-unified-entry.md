# ADR-0003：以 Agent 作为统一对话入口（清理重复能力与旧流程入口）

- 日期：2026-12-31
- 状态：已采纳（代码、测试、真实环境与界面验收均已完成）
- 相关：ADR-0002（Agent 化重构）、`docs/03-Agent架构说明.md`

## 背景

ADR-0002 引入知识库与 ReAct 智能体后，系统同时存在两套操作方式：

1. 传统页面 + 页面级 REST 接口：数据看板、我的企业、四步向导详情、政策项目、知识库、AI 助手（报告改写 / 语音转写）、用户管理；
2. 智能体对话：只能查知识库、查企业、查漏斗，且报告改写与语音转写仍走独立的 `/api/ai` 旧路由与 `REPORT_OPTIMIZE` / `ASR_TRANSCRIBE` 任务。

结果：功能重复、两个入口行为不一致、智能体并不能真正完成业务操作；前端 7 个页面 / 5 条菜单 / 大量组件与接口仅服务旧流程。目标是把 Agent 做成**唯一对话入口**：用户只和 Agent 交互即可完成平台支持的全部操作，同时保留不重复的业务能力、数据与口径。

## 决策

1. **唯一业务 API 收敛为 `/api/agent/**`**：会话、消息、附件、运行轨迹、任务、文件、产物、工具清单；认证接口 `/api/auth/**` 与健康检查 `/healthz`、`/readyz` 保留。
2. **全部业务操作工具化**：24 个 `AgentTool`（知识库、政策、企业、初筛、评测、报告、方案、申报书、文件、任务、看板、报告改写、语音、用户），直接调用既有业务服务与真实数据库/磁盘；原 `funnel_stats` 合并为 `dashboard_stats`。
3. **删除页面级模块与入口**：后端删除 `assistant` 包与 `EpController`、`DashboardController`、`KnowledgeController`、`SystemController`；前端只保留登录页与 Agent 工作台。
4. **报告改写 / 语音转写改为智能体同步工具**：`report_optimize`（docx 受控改写 → `agent_artifact` 产物）、`audio_transcribe`；删除 `REPORT_OPTIMIZE` / `ASR_TRANSCRIBE` 任务类型与旧 `AssistantService`。
5. **对话内文件模型**：新增对话附件（`ai_message.file_ref` + `attachmentId`）与产物（`agent_artifact` 表）；新增 V3 迁移：`ai_task.agent_run_id`（后台任务归属到发起它的智能体运行）与 `agent_artifact`。
6. **智能体可靠性加固**：ReAct 重复相同工具调用保护；OpenAI 兼容客户端对 429/5xx 指数退避重试；工具参数宽松解析与中文错误提示；后台任务重试复制 `biz_ref` 与 `agent_run_id`（修复此前重试丢失业务引用的缺陷）。
7. **错误处理补齐**：新增 `PARAM_INVALID`/`RESOURCE_NOT_FOUND`/`METHOD_NOT_ALLOWED`，统一异常处理覆盖 404/405/400（避免旧接口 404 被兜底成 500）。
8. **前端生产化重写**：单页 Agent 工作台（会话侧栏、欢迎页能力入口、消息 Markdown 安全渲染、任务卡片进度与重试、推理过程抽屉、docx 内嵌预览、拖拽/多选上传、移动端响应式）；`vue-tsc` 纳入构建；按需引入 Element Plus；移除 `echarts`、新增 `marked`/`dompurify`。

## 删除 / 合并 / 保留清单

### 删除（Backend）

| 对象 | 原因 | 原入口/引用 |
| --- | --- | --- |
| `assistant/AssistantService`、`assistant/AssistantController` | 会话管理并入 `agent`；改写/转写改为工具；旧 `/api/ai/**` 与页面重复 | `POST/GET/DELETE /api/ai/conversations**`、`POST /api/ai/conversations/{id}/report|audio`、`GET /api/ai/messages/{id}/file` |
| `workflow/EpController` | 四步业务操作全部由 Agent 工具承接，页面级接口不再保留 | `/api/enterprise-projects/**`、`/api/tasks/{id}**` |
| `dashboard/DashboardController` | 看板数据由 `dashboard_stats` 工具返回（保留 `DashboardService` 口径查询） | `/api/dashboard/funnel|levels|trend|cycle` |
| `knowledge/KnowledgeController` | 知识库管理由 `kb_list/kb_add/kb_delete/kb_search` 承接 | `/api/kb/**` |
| `system/SystemController` | 政策项目/用户查询改为 `policy_list/create`、`user_list` 工具；健康检查拆到 `HealthController` | `/api/policy-projects**`、`/api/users` |
| `agent/tools/FunnelStatsTool` | 能力并入 `dashboard_stats`（补齐趋势与周期分布） | 工具名 `funnel_stats` |
| 任务类型 `REPORT_OPTIMIZE`、`ASR_TRANSCRIBE` | 收敛为同步工具；`TaskHandlers` 不再分发 | `TaskHandlers` |

### 删除（Frontend / 脚本 / 依赖）

| 对象 | 原因 |
| --- | --- |
| 页面 `Dashboard.vue`、`Enterprises.vue`、`EnterpriseDetail.vue`、`PolicyProjects.vue`、`Users.vue`、`Knowledge.vue`、`Assistant.vue` | 旧流程页面，能力已由 Agent 工具承接；界面信息可由对话+任务卡片+预览满足 |
| 组件 `FileTable.vue`、`StatusTag.vue`、`TaskBanner.vue`；布局 `layouts/MainLayout.vue` | 仅服务旧页面 |
| 路由 `/dashboard`、`/enterprises`、`/enterprises/:id`、`/policies`、`/assistant`、`/knowledge`、`/users` 与左侧菜单 | 统一为 `/`（Agent 工作台）与 `/login` |
| 依赖 `echarts` | 看板图表页面已下线，无引用 |
| 脚本 `scripts/e2e-demo.sh` | 调用已删除的页面级接口；由对话式 `scripts/verify-agent.py` 取代 |
| 旧 `/api/ai`、`/api/enterprise-projects` 等接口调用封装（`api/index.ts` 重写） | 统一为 `/api/agent/**` |
| 空目录占位 `.gitkeep`（已有实际文件的目录） | 目录清理 |

### 合并 / 新增

| 对象 | 说明 |
| --- | --- |
| `agent/AgentConversationService` | 合并会话/消息/任务视图/归属校验（来自 `AssistantService` 与旧控制器） |
| `agent/AgentAttachmentService` | 对话附件上传/解析/默认最近附件/提示词附件清单/安全下载 |
| `agent/AgentArtifactService` | 报告改写产物存储与鉴权读取 |
| `agent/tools/*` 新增 21 个工具 | 覆盖全部业务操作（见 `docs/03-Agent架构说明.md` §4） |
| `system/HealthController` | `/healthz`、`/readyz`（DB 不通返回 503 但进程不退出） |
| V3 迁移 `V3__agent_unified.sql` | `ai_task.agent_run_id` + `agent_artifact` |
| 前端 `views/AgentWorkspace.vue`、`components/MessageItem.vue`、`TraceDrawer.vue`、`DocPreviewDialog.vue`、`utils/format.ts`、`styles/main.css` | 统一工作台与设计系统 |
| `scripts/verify-agent.py`（重写） | 对话式真实环境全流程验证（8 项断言） |

### 保留（不重复且仍被使用）

| 对象 | 说明 |
| --- | --- |
| `AuthController`、`SecurityConfig`、`AuthBeans`、会话/CSRF、`SeedRunner` | 登录与安全底座；账号种子 |
| `workflow` 业务服务（`ScreeningService`、`InterviewService`、`SolutionService`、`DeclarationService`、`StatusService`、`FileService`、`TaskService`、`TaskWorker`、`TaskHandlers`、`GenSupport`、`DetailService`） | 确定性业务逻辑、状态推导、流转 gate、文档生成、后台任务——被工具直接调用 |
| `knowledge` 服务（`TextChunker`、`KnowledgeRetriever`、`KnowledgeService`） | 切块与 BM25 检索，被 `kb_*` 工具与 `report_optimize` 等复用 |
| `dashboard/DashboardService` | 看板口径查询，被 `dashboard_stats` 工具调用 |
| `llm` 全层、`infra.doc.*`、`infra.StorageService`、全部 `repo` 与数据库表/视图/历史数据 | 模型接入、文档处理、存储与数据基线 |
| `templates/` 模板与生成脚本、`scripts/gen_docx.py`、`gen_xlsx.py`、`scripts/dev.sh`、`scripts/env.*` | 产品资产与本地开发/环境脚本 |
| `docs/error-codes.yaml`、`docs/01`、`docs/02`、`docs/runbooks`、CI、Compose/Nginx | 契约、口径、运维与交付配置（同步更新） |
| 测试 `ScoringEngineTest`、`GoldenSampleTest`、`ModelRegistryTest`、`AgentKnowledgeFlowTest` | 回归基线（更新工具名与新增用例后 36/36 通过） |

## 影响范围与兼容性

- **旧接口**：全部页面级接口返回 `404 RESOURCE_NOT_FOUND`（`AppSmokeH2Test` 已逐条断言）。前端、脚本、文档已同步移除引用。
- **数据库**：V3 只做加法（加列、加表），不影响已有数据；历史 `ai_task` 的 `agent_run_id` 为空时不影响新流程（这些任务不显示在对话任务卡片中）。
- **会话/任务接口路径变化**：`/api/ai/**` → `/api/agent/**`；旧会话与消息表结构未变，历史会话仍会在新的会话列表中显示（`ai_conversation` 未迁移）。旧会话若含 `REPORT_OPTIMIZE` 任务，其任务状态仍可读，但不再有对应的旧任务处理器（新对话不产生此类任务）。
- **新建企业必须关联政策项目**：`enterprise_create` 在多个政策项目时会要求指定；无政策项目时提示先 `policy_create`（智能体可在同一轮里自动先建政策，真实验证已通过）。
- **语音转写**：从异步任务变为同步工具调用（当前 ASR 为 Mock，毫秒级；若接入慢速真实 ASR，工具执行时间会落在一个 ReAct 步骤内，需注意前端轮询体验与网关超时）。
- **界面**：默认入口由 `/enterprises`（登录后跳转）改为 `/`；所有业务操作在对话内完成。
- **测试**：36/36 通过；新增 `AgentOperationsTest`、重复调用保护用例，重写 `AppSmokeH2Test` 校验旧接口下线与统一入口冒烟。CI 前端改为 `npm ci`，构建内含 `vue-tsc --noEmit`。

## 验证结果

1. `mvn -B test`：**36/36 通过**（H2 MySQL 模式 + Flyway V1~V3）。
2. `npm run build`：`vue-tsc --noEmit` + Vite 构建通过（主 JS 181KB / CSS 55KB，gzip 69KB / 8.8KB）。
3. 真实环境（MySQL 8.0.46 容器 + qwen-flash 网关）：`python scripts/verify-agent.py` → **PASS=8 / FAIL=0**；数据库核对 `v_ep_status.status=DECLARED`、`diagnosis_level=一级`、5 类环节文件齐备、`agent_artifact` 产物 1 个。
4. 界面验收（Edge 无头 + Playwright）：登录页、欢迎页、会话、任务卡片、推理过程抽屉、docx 预览弹窗、移动端（390×844）均正常渲染，无 JS 异常；favicon 404 已修复（仅剩登录页未登录态 `/api/auth/me` 的预期 401）。
5. 旧接口回归：`GET /api/enterprise-projects` 等 6 个旧路径均返回 404 `RESOURCE_NOT_FOUND`。

## 后续可选项（非本期）

- `audio_transcribe` 若接真实慢速 ASR，可恢复为后台任务 + 产物消息；
- 将「业务任务卡片的产物」也写入 `agent_artifact` 以便统一历史产物列表；
- 行级数据权限（客户经理仅本组织/本人项目）；
- 向量检索替换 BM25。
