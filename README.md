# 中小企业数字化转型咨询助手 · 统一 Agent 工作台

面向中小企业「智改数转」咨询场景的 AI 工作台：**以 Agent 作为唯一对话入口**，用户只需用自然语言对话并上传文件，就能完成平台支持的全部操作——知识库检索与管理、政策项目、企业项目、初筛识别、评测评分、诊断报告、解决方案、申报书、数据统计、报告改写与语音转文字。

> **定位**：个人 Java 全栈练手项目，按“可上线”工程标准实现：真实 MySQL 持久化、确定性业务口径、ReAct 工具编排、异步任务与重试、附件与产物、可观测与测试。演示数据均为自拟。
>
> **当前状态（2026-12-31）**：M1–M8 业务闭环、Agent 化重构、**统一 Agent 入口清理与前端重写**全部完成——后端 **36 个用例全绿**；真实 MySQL 8 + qwen-flash 网关下 `scripts/verify-agent.py` **PASS=8 / FAIL=0**（一句话跑通 政策项目 → 企业项目 → 初筛 → 评测 32 分一级 → 诊断报告 → 解决方案 → 信用代码 → 申报书 → 进度查询 → 报告改写产物 → 语音转写）；界面经 Edge 无头自动化逐页截图验收（登录、欢迎页、会话、后台任务卡片、推理过程抽屉、docx 内嵌预览、移动端响应式）。

## 一、一个入口，24 项能力

前端只有「登录页 + Agent 工作台」两个界面；后端业务接口收敛为 `/api/agent/**`。所有能力通过 Agent 工具调用真实数据库、文档引擎与模型服务完成：

| 分组 | 工具 | 说明 | 真实依赖 |
| --- | --- | --- | --- |
| 知识库 | `kb_search` `kb_list` `kb_add` `kb_delete` | 检索（BM25）、列出、录入文本或上传 txt/md/docx、删除文档 | `kb_document` / `kb_chunk` |
| 政策项目 | `policy_list` `policy_create` | 查看政策项目；管理员/项目经理可新建 | `policy_project` |
| 企业项目 | `enterprise_lookup` `enterprise_detail` `enterprise_create` | 查询列表/进度、查看详情与文件清单与评测得分、新建企业-项目 | `enterprise` / `enterprise_project` / `v_ep_status` |
| 初筛 | `screening_upload` `screening_apply` | 处理上传的初筛调研表（异步识别字段 + 校验错误）；保存确认字段与结论（结论必填，未传字段沿用识别值） | POI + LLM + `stage_file` |
| 深度访谈 | `interview_score` `report_generate` | 评测表 xlsx 确定性重算得分/等级（同步，不调模型）；提交诊断报告生成任务（模板 + AI 段落） | 评分引擎 rules-v1 + POI + LLM |
| 解决方案 | `solution_generate` `solution_upload` | 按准入 gate（仅一级可智能生成）+ 现有系统映射三套模板；人工上传方案 | 准入 gate + 模板 |
| 申报书 | `declaration_set_credit` `declaration_generate` `declaration_upload` | 设置信用代码（回写主档）、生成申报书（字段填充 + 16 段 AI 章节）、上传附件（≤5 个，生成稿不占额度） | POI + LLM + `stage_file` |
| 文件/任务 | `file_delete` `task_manage` | 删除环节文件（状态自动回推）；查询/重试失败任务（仅限当前对话提交的任务） | `stage_file` / `ai_task` |
| 数据统计 | `dashboard_stats` | 漏斗（留存率分母 = 约深度访谈）、等级分布、跟进趋势、申报周期 | `DashboardService` 同口径查询 |
| 文档/语音 | `report_optimize` `audio_transcribe` | 对 docx 做润色/改写/扩写/总结/排版并生成可下载产物；音频转写文本 | POI + LLM；`AsrClient` |
| 系统 | `user_list` | 用户列表（仅管理员） | `sys_user` |

> 智能体在对话中**自动**决定调用哪些工具；工具返回的后台任务（识别/报告/方案/申报书）以任务卡片展示进度、结果文件（预览/下载）与失败重试；每一步 思考/行动/观察/最终回答 均落库，可点「查看推理过程」回看。

## 二、关键设计

- **统一模型配置**：`backend/config/models.yaml` 管理供应商 / 模型 / 角色路由（default·extract·generate·optimize·agent），一处修改即可切换模型；加载即校验（缺 Key / 引用不存在 → 启动失败）；启动日志打印脱敏路由表。
- **ReAct 智能体**：`THOUGHT → ACTION → OBSERVATION → FINAL`，最多 8 步；每步落库 `agent_step`；工具异常统一兜底为错误观察；**重复相同工具调用保护**（已成功的相同调用被拦截并提示直接收尾，防止死循环与浪费配额）；模型输出连续 2 次无法解析判失败；失败可重试（重跑前重置步骤、重绑消息与任务）。
- **后台任务**：`ai_task` + 进程内 Worker（并发 2、幂等、重启自愈 `INTERRUPTED_BY_RESTART`）；工具提交的任务通过 `ai_task.agent_run_id` 归属到对应助手消息；重试复制 `biz_ref` 与归属，旧任务保留审计。
- **附件与产物**：对话附件（doc/docx/xlsx/pdf/ppt/pptx/txt/md/wav/mp3，单个 ≤50MB）落盘并以 `attachmentId` 提供给工具；报告改写产物落 `agent_artifact` 可鉴权下载/预览；企业环节文件通过 `/api/agent/files/**` 鉴权访问。
- **确定性口径**：状态由 `v_ep_status` 视图按最远完成环节倒序推导；评分由 `ScoringEngine` + `rules-v1.yaml` 计算；流转/准入 gate 在后端强制校验（不允许跳过深度访谈、二级及以上拒绝智能生成）；看板口径与列表共用同一实现。
- **模型调用韧性**：OpenAI 兼容客户端对 429 限流与 5xx 做指数退避重试（3s/8s/15s，最多 4 次尝试）；仍失败则返回 `AI_QUEUE_FULL`（可重试）并由任务卡片提供重试入口。
- **安全与健壮**：Spring Security 7 会话 Cookie + CSRF；会话/运行/任务/产物均校验归属（互看 403）；接口 404/405/400 统一错误体 `{code,message,detail,requestId,retryable}`；智能体 Markdown 经 DOMPurify 净化；`request_id` 贯穿日志；`/healthz` 仅进程、`/readyz` 含 MySQL（DB 不通 503 但不退出）。
- **前端生产化**：Vue 3 + TypeScript（`vue-tsc --noEmit` 纳入构建）+ 按需引入 Element Plus（不使用全量组件）+ `marked` + `DOMPurify`；单页 Agent 工作台含会话侧栏、欢迎页能力入口、流式轮询、任务卡片、推理过程抽屉、docx 内嵌预览、拖拽上传、响应式移动端布局。

## 三、技术栈

| 层 | 选型 |
| --- | --- |
| 后端 | Java 21 + Spring Boot 4.1.4 + Spring Security 7（会话+CSRF）+ Spring JDBC `JdbcClient` + Flyway + MySQL 8 |
| 模型层 | `ModelRegistry` + `LlmRouter` → `OpenAiCompatibleClient` / `MockLlmClient`；`AsrClient` 独立开关 |
| 文档处理 | Apache POI（docx 模板渲染/读取/改写、xlsx 评测表解析）+ 确定性评分引擎 |
| 异步任务 | `ai_task` + 进程内 Worker（并发 2、幂等、重启自愈、可重试） |
| 前端 | Vue 3.5 + TypeScript 5.7 + Vite 6 + Pinia + Vue Router + Element Plus（按需）+ marked + DOMPurify + docx-preview |
| 部署 | Docker Compose（mysql / backend / web）+ Nginx 同源反代 + GitHub Actions CI |
| 测试 | JUnit 5：评分/黄金样例/模型配置/知识库与 ReAct 全流程/操作型工具/H2 集成冒烟，共 36 例 |

## 四、目录结构

```
sme-digital-consultant/
├─ backend/
│  ├─ config/models.yaml                 模型注册表（统一切换模型/角色路由；密钥走环境变量）
│  └─ src/main/java/com/smeconsultant/
│     ├─ SmeApplication.java             唯一启动入口
│     ├─ config/                         AppProperties · StartupValidator · SecurityConfig · AuthBeans
│     ├─ common/                         错误码/统一异常/request_id/JSON/InMemoryMultipartFile
│     ├─ llm/                            ModelRegistry · LlmRouter · OpenAiCompatibleClient · MockLlmClient · AsrClient
│     ├─ agent/                          ★ 统一入口核心：AgentController（唯一业务 API）·
│     │  │                                AgentConversationService（会话/消息/任务）· AgentAttachmentService（附件）·
│     │  │                                AgentArtifactService（产物）· AgentRunService · ReActRunner · ToolRegistry ·
│     │  │                                AgentMemoryService · ToolSupport
│     │  └─ tools/                       24 个业务工具（见上表）
│     ├─ knowledge/                      切块 + BM25 检索服务（无独立页面/接口）
│     ├─ workflow/                       四步业务服务 + StatusService + TaskWorker/TaskHandlers + FileService
│     ├─ dashboard/                      DashboardService（Agent dashboard_stats 工具的数据来源）
│     ├─ system/                         AuthController + HealthController
│     ├─ infra/                          存储 · POI 文档处理 · 评分引擎 · SeedRunner
│     └─ repo/                           JDBC 仓储（Core/File/Task/Ai/Agent/Kb/Dashboard）
│  └─ src/main/resources/db/migration/   V1 业务表与视图 · V2 知识库/智能体 · V3 任务归属与产物表
├─ frontend/
│  └─ src/
│     ├─ views/Login.vue                 登录页（品牌分栏 + 演示账号快填）
│     ├─ views/AgentWorkspace.vue        ★ 唯一工作台（会话/消息/上传/拖拽/任务/轨迹/预览）
│     ├─ components/                     MessageItem · TraceDrawer · DocPreviewDialog
│     ├─ api/                            client.ts（CSRF/错误拦截）· index.ts（统一 Agent API）
│     ├─ utils/format.ts                 Markdown 渲染/时间/大小/任务标签
│     └─ styles/main.css                 设计系统与 Element Plus 主题
├─ templates/                            5 类演示模板 + scoring/rules-v1.yaml + 3 家虚构企业样例
├─ deploy/                               docker-compose.yml + nginx 配置
├─ docs/                                 规划 / ADR / 看板口径 / 错误码契约 / Agent 架构 / 统一入口决策 / API / runbook
└─ scripts/                              dev.sh · verify-agent.py（真实对话式全流程验证）· gen_docx/gen_xlsx
```

设计细节：[`docs/03-Agent架构说明.md`](docs/03-Agent架构说明.md)
本次清理决策（删除/合并/保留清单）：[`docs/adr/0003-agent-unified-entry.md`](docs/adr/0003-agent-unified-entry.md)

## 五、快速开始

### 1) 数据库（Docker MySQL，推荐）

```bash
docker run -d --name sme-mysql -p 3307:3306 -e TZ=Asia/Shanghai \
  -e MYSQL_ROOT_PASSWORD=sme123456 -e MYSQL_DATABASE=sme_consultant mysql:8.0
```

首次启动后端时 Flyway 会自动执行 V1→V2→V3 迁移。

### 2) 本地配置（不入库，已被 `.gitignore` 忽略）

`backend/.env.local`：

```bash
AI_PROVIDER=openai
AI_ASR_PROVIDER=mock          # 网关无 OpenAI 风格 /audio/transcriptions 时保持 mock
AI_API_KEY=<你的网关 Key>      # models.yaml 里通过 apiKeyEnv: AI_API_KEY 引用
DB_URL='jdbc:mysql://localhost:3307/sme_consultant?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
DB_USERNAME=root
DB_PASSWORD=sme123456
```

### 3) 启动

```bash
# 后端（自动加载 .env.local；强制 JDK21；MySQL 模式，18080 端口）
bash scripts/dev.sh mysql
# 离线演示（H2 内存库 + Mock 模型，无需任何外部依赖；Mock 模式下智能体不调工具，仅返回演示答复）
bash scripts/dev.sh

# 前端
cd frontend && npm install && VITE_PROXY_TARGET=http://localhost:18080 npm run dev   # http://localhost:5173

# 也可 Docker Compose 一键起（mysql + backend + web）
cd deploy && cp ../backend/.env.example .env && docker compose up -d --build        # http://localhost:8081
```

演示账号（首次启动自动创建，登录页可点击快填）：`admin/admin123 · wangmgr/wang123 · lisol/li123 · zhangpm/zhang123`。

### 4) 切换模型

编辑 `backend/config/models.yaml` 后重启：

```yaml
roles:
  default: qwen-flash      # 未单列的角色
  extract: qwen-flash      # 初筛字段抽取
  generate: qwen-flash     # 报告 / 申报书 AI 段落
  optimize: qwen-flash     # 报告改写
  agent: qwen-flash        # 智能体推理（可换成更强模型）
```

- 模型可指向 `type: mock` 的供应商，让**单个角色**离线或切换供应商；
- `AI_PROVIDER=mock` 时全部走 Mock；删除/改名 `models.yaml` 会报启动错误（fail-fast，不静默降级）；
- 配置非法（角色引用不存在的模型、需要 Key 未设置等）会在启动时直接失败并给出中文原因；启动摘要中 Key 只显示后 4 位。

## 六、使用示例（登录后直接对话）

| 你想做的事 | 直接说 | 智能体会调用 |
| --- | --- | --- |
| 问政策/指标口径 | 知识库里关于设备联网改造有哪些要求？ | `kb_search` |
| 看整体数据 | 看看今年数转项目的漏斗和等级分布 | `dashboard_stats` |
| 建项目 | 帮我创建政策项目：编号 P-2027-01，名称 2027年数转专项；再为「XX公司」创建企业项目 | `policy_create` → `enterprise_create` |
| 处理初筛表 | 先点「上传文件」选初筛调研表 docx，再说：把刚上传的初筛表挂到 XX 公司，提交识别；识别完成后说：保存初筛信息，结论为约深度访谈 | `screening_upload` →（任务）→ `screening_apply` |
| 评分与报告 | 上传评测调研表 xlsx 后说：给 XX 公司评分；再说：生成诊断报告 | `interview_score` → `report_generate` |
| 方案与申报书 | 生成解决方案 → 设置统一社会信用代码为 9142xxxx → 生成申报书 | `solution_generate` → `declaration_set_credit` → `declaration_generate` |
| 查进度/文件 | 查看 XX 公司当前的进度、诊断等级和已有文件清单 | `enterprise_detail` |
| 改报告 | 上传报告 docx 后说：把这份报告总结成一段话，生成新文件 | `report_optimize`（生成物可下载/预览） |
| 语音转文字 | 上传 wav/mp3 后说：把这段录音转成文字 | `audio_transcribe` |
| 管知识库 | 把下面内容加入知识库：标题…内容… / 列出知识库文档 / 删除《…》 | `kb_add` / `kb_list` / `kb_delete` |

- 上传后**不用手动选功能**：智能体根据文件名与你的语句自动判断用哪个工具（例如「初筛调研表.docx」→ 初筛识别，「评测调研表.xlsx」→ 评分，「.wav」→ 语音转写）。
- 报告/方案/申报书是后台任务：对话里出现任务卡片（进度、完成、失败重试）；完成后点「预览/下载」。点击助手消息下「查看推理过程」可看每一步思考与工具调用。

## 七、验证

```bash
# 1) 后端单元 + 集成测试（H2 MySQL 模式，Flyway V1~V3，无需外部服务）
cd backend && export JAVA_HOME=D:/Java/jdk21 && mvn -B test            # 36/36 通过

# 2) 前端类型检查 + 生产构建（build 已包含 vue-tsc --noEmit）
cd frontend && npm run build

# 3) 真实环境对话式全流程（需后端已启动：MySQL + 真实大模型）
python scripts/verify-agent.py                                         # 约 2–4 分钟
python scripts/verify-agent.py --quick                                 # 仅工具清单 + 知识库 + 看板
```

实测结果（2026-12-31，MySQL 8.0.46 容器 `sme-mysql:3307` + qwen-flash 真实网关）：

- `mvn test`：**36/36 通过**（评分 6 + 黄金样例 5 + 模型配置 7 + 知识库/ReAct 9 + 操作型工具 7 + H2 冒烟 2）
- `verify-agent.py`：**PASS=8 / FAIL=0**。真实模型自主完成：`policy_create → enterprise_create`（epId=3）→ `screening_upload`（SCREEN_EXTRACT 成功）→ `screening_apply` → `interview_score`（**32 分 / 一级**）→ `report_generate`（文件已生成）→ `solution_generate`（无系统方案）→ `declaration_set_credit` → `declaration_generate` → `enterprise_detail`（**已出申报书 / 一级**）→ `report_optimize`（产物 7.47KB，可下载预览）→ `audio_transcribe`。
- 数据库核对：`v_ep_status.status = DECLARED`、`diagnosis_level = 一级`、信用代码已回写主档；`stage_file` 含初筛表 / 评测表 / 诊断报告 / 解决方案 / 申报书 5 类文件（均 `file_missing=0`）；`agent_artifact` 含报告改写产物。
- 界面验收（Edge 无头 + Playwright）：登录页、欢迎页、会话消息、任务卡片、推理过程抽屉、docx 内嵌预览、移动端（390×844）布局均正常，无 JS 报错。

## 八、本次「统一 Agent 入口」清理摘要

- **删除**：6 个页面级后端控制器（`EpController` / `DashboardController` / `KnowledgeController` / `SystemController` / `AssistantController` / `AssistantService` 及其 `/api/ai`、`/api/enterprise-projects`、`/api/dashboard`、`/api/kb`、`/api/policy-projects`、`/api/users` 接口，现统一返回 404 `RESOURCE_NOT_FOUND`）；7 个旧前端页面、旧组件/布局、旧路由与菜单；旧脚本 `e2e-demo.sh`；无用依赖 `echarts`；旧工具 `funnel_stats`（并入 `dashboard_stats`）；环境 `REPORT_OPTIMIZE` / `ASR_TRANSCRIBE` 任务（收敛为智能体同步工具 `report_optimize` / `audio_transcribe`）。
- **合并**：会话/附件/消息并入 `agent` 包；全部业务操作收敛为 24 个 Agent 工具；前端统一为 Agent 工作台（含知识库、任务、产物、推理过程）。
- **保留**：登录/会话安全、四步业务服务与确定性状态/评分/准入、文件存储与模板、看板口径、异步任务 Worker、数据表与历史数据、文档处理与模型层。
- 完整清单与理由见 [`docs/adr/0003-agent-unified-entry.md`](docs/adr/0003-agent-unified-entry.md)。

## 九、文档索引

- 项目规划：[`docs/00-项目规划.md`](docs/00-项目规划.md)
- Agent 架构说明：[`docs/03-Agent架构说明.md`](docs/03-Agent架构说明.md)
- 统一入口清理决策：[`docs/adr/0003-agent-unified-entry.md`](docs/adr/0003-agent-unified-entry.md)
- 统一 API 说明：[`docs/api/README.md`](docs/api/README.md)
- 看板口径：[`docs/01-看板口径说明.md`](docs/01-看板口径说明.md)（数据统一经 `dashboard_stats` 查询）
- 模板与演示规则：[`docs/02-模板与演示规则说明.md`](docs/02-模板与演示规则说明.md)
- 错误码契约：[`docs/error-codes.yaml`](docs/error-codes.yaml)
- 运维手册：[`docs/runbooks/deploy.md`](docs/runbooks/deploy.md)
- ADR：[`0001-stack-baseline.md`](docs/adr/0001-stack-baseline.md) · [`0002-agent-refactor.md`](docs/adr/0002-agent-refactor.md) · [`0003-agent-unified-entry.md`](docs/adr/0003-agent-unified-entry.md)

## 十、已知边界

- ASR 默认 Mock（当前网关未提供 OpenAI 风格 `/audio/transcriptions`，实测 404）；`AI_ASR_PROVIDER=openai` + 兼容网关可切换。
- 知识库为 BM25 词法检索（无向量索引），演示规模足够；升级只需替换 `KnowledgeRetriever`/`KbRepo.allChunks`。
- 权限为角色级 + 会话/任务归属校验，未做多租户与企业数据行级隔离（所有登录用户可访问企业项目与文件）；单实例部署，无 SSE，前端轮询。
- 智能体回答可能提及工具名（提示词已要求不暴露，模型偶发不遵守，不影响功能）。
- `.doc/.ppt` 旧格式仅作申报书附件存储，不做解析；报告改写仅支持 `.docx`。
- 大模型网关限流较严时，一次多步工具调用可能触发重试等待（客户端 429/5xx 指数退避），可在 `models.yaml` 换成配额更高的模型。

## 许可

MIT License（见 [LICENSE](LICENSE)）。仓库公开，欢迎学习交流；请勿将其用于真实商业交付。
