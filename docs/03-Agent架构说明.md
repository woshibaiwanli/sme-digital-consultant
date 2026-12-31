# Agent 架构说明（统一对话入口）

> 面向第一次接触本项目的开发者：看完本文即可理解系统分层、Agent 如何完成全部业务操作、状态与数据存在哪里。
> README 讲运行与使用；本文讲结构与协议；清理决策见 `docs/adr/0003-agent-unified-entry.md`。

## 1. 总体分层

```
前端（唯一入口：登录页 + AgentWorkspace）
   │  HTTP/JSON + 会话 Cookie + CSRF（/api/agent/**，/api/auth/**）
   ▼
AgentController（唯一业务 API：会话 / 消息 / 附件 / 轨迹 / 任务 / 文件 / 产物 / 工具清单）
   ▼
AgentConversationService ──► AgentRunService ──► ReActRunner ──► ToolRegistry ──► 24 个 AgentTool
   │                              │                    │               │
   │                              │                    │               ├─ knowledge（BM25）
   │                              │                    │               ├─ workflow（初筛/访谈/方案/申报书/状态/文件）
   │                              │                    │               ├─ dashboard（看板口径）
   │                              │                    │               ├─ llm（抽取/生成/改写）、AsrClient
   │                              │                    │               └─ repo（JdbcClient）
   │                              │                    └─ AgentMemoryService（ai_message + agent_memory）
   │                              └─ agent_run / agent_step 落库
   ├─ AgentAttachmentService（对话附件：落盘 + ai_message.file_ref）
   └─ AgentArtifactService（会话产物：agent_artifact 表 + 本地存储）
   ▼
TaskWorker（进程内并发 2）→ TaskHandlers → 业务服务（Screening/Interview/Solution/Declaration）
   ▲
   └─ ai_task（agent_run_id 归属到发起它的智能体运行；重试复制 biz_ref）
```

| 包 | 职责 | 关键类 |
| --- | --- | --- |
| `config` | 强类型配置、安全、启动校验 | `AppProperties`、`StartupValidator`（启动摘要 + 模板/存储/DB/模型校验，fail-fast）、`SecurityConfig`、`AuthBeans` |
| `common` | 统一错误码/响应体/请求 ID/JSON/内存文件 | `ErrorCodes`、`GlobalExceptionHandler`、`RequestIdFilter`、`Json`、`InMemoryMultipartFile` |
| `llm` | 统一模型层（业务不感知供应商） | `ModelRegistry`（models.yaml 加载+校验+角色路由）、`LlmRouter`、`OpenAiCompatibleClient`（429/5xx 重试）、`MockLlmClient`、`AsrClient` |
| `agent` | **统一入口核心** | `AgentController`、`AgentConversationService`、`AgentAttachmentService`、`AgentArtifactService`、`AgentRunService`、`ReActRunner`、`ToolRegistry`、`AgentMemoryService`、`ToolSupport` |
| `agent.tools` | 24 个业务工具（唯一的业务操作入口） | 见 §4 工具矩阵 |
| `knowledge` | 知识库：切块 + BM25 检索（无独立 Controller） | `TextChunker`、`KnowledgeRetriever`、`KnowledgeService` |
| `workflow` | 四步业务服务 + 状态推导 + 流转 gate + 文件 + 任务 Worker | `ScreeningService`…`DeclarationService`、`StatusService`、`TaskWorker`、`TaskHandlers`、`FileService`、`TaskService`、`GenSupport` |
| `dashboard` | 看板口径查询（无独立 Controller） | `DashboardService`（`dashboard_stats` 工具调用） |
| `system` | 登录/登出/当前用户、健康检查 | `AuthController`、`HealthController` |
| `infra` | 存储、POI 文档处理、评分引擎、种子数据 | `StorageService`、`infra.doc.*`、`SeedRunner` |
| `repo` | JDBC 仓储（SQL 集中） | `CoreRepo`、`FileRepo`、`TaskRepo`、`AiRepo`、`AgentRepo`、`KbRepo`、`DashboardRepo` |

> 已删除：`assistant` 包、`EpController`、`DashboardController`、`KnowledgeController`、`SystemController`；不存在页面级业务接口。

## 2. 一次对话的完整链路

```
POST /api/agent/conversations/{id}/messages {"content": "..."}
  AgentConversationService.postMessage
    ├─ 校验会话归属（仅创建人）
    ├─ 插入 USER 消息；首条消息时把会话标题改为问题摘要
    ├─ 插入 ASSISTANT 占位消息（replyMessageId）
    ├─ AgentRunService.startRun → agent_run(PENDING)
    ├─ TaskService.create("AGENT_RUN") → ai_task(pending)
    │    bizRef=runId；agent_run_id=runId；agent_run.task_id=taskId；消息 task_id=taskId
    └─ 返回 {messageId, replyId, taskId, runId}

TaskWorker（每 2s 轮询，并发上限 2）
  └─ AGENT_RUN → AgentRunService.execute(runId, taskId)
       ├─ resetForRun：清旧步骤、状态 RUNNING（重试场景复用同一条 agent_run）
       ├─ 读取记忆：agent_memory 摘要 + 最近 6 条 ai_message
       ├─ 读取附件清单：AgentAttachmentService.contextText（最近 8 个附件：#id 文件名 类型 大小）
       ├─ ReActRunner.run(...) ──► 每步写 agent_step，工具执行写 ai_task / stage_file / agent_artifact
       ├─ 成功：回填占位消息为最终回答、写记忆摘要、ai_task=succeeded
       └─ 失败：agent_run=FAILED + error_code，占位消息写“推理失败：…”，ai_task=failed（可重试）
```

前端每 2.5s 轮询 `GET /api/agent/conversations/{id}/messages`，只要消息上有 `pending/running` 的 `AGENT_RUN` 任务或本次运行提交的后台任务，就继续轮询；终态后停止。离开页面/刷新后回来仍能看到结果（全部落库）。

## 3. ReAct 协议与保护

### 3.1 输出协议

系统提示词把智能体定位为**平台唯一操作入口**，列出全部工具（名称/参数/用途），并要求模型只输出一个 JSON：

```json
{"thought": "…", "action": "工具名", "action_input": {…}}    // 调用工具
{"thought": "…", "final_answer": "给用户的回答（Markdown）"}  // 结束
```

每轮 user prompt 包含：`today`、`question`、`attachments`、`conversation_memory`、`recent_messages`、`scratchpad`（历次 thought/action/observation，单条观察截断 1500 字）。

### 3.2 循环保护（`ReActRunner`）

| 保护 | 行为 |
| --- | --- |
| 解析失败 | 输出非 JSON / 缺少 action 与 final_answer → 记 `ERROR` 步并提示修正；连续 2 次失败 → `AI_OUTPUT_UNPARSABLE`，运行 FAILED |
| 未知工具 / 工具异常 | `ToolRegistry` 统一返回 `ERROR: …` 作为 observation（success=false），不中断运行；模型可调整或如实回答 |
| **重复相同调用** | 同一 `action + 相同 args` 且此前成功执行过 → 拦截（不再真正执行），返回 `ERROR: 已用相同参数成功调用过…请直接输出 final_answer`；连续拦截 2 次则自动收尾（SUCCEEDED + 说明性回答），防止死循环/浪费配额 |
| 最大步数 | 默认 8 步；超过 → 状态 `MAX_STEPS`、`error_code=AGENT_MAX_STEPS_EXCEEDED`，仍返回说明性回答 |
| 模型限流/5xx | `OpenAiCompatibleClient` 指数退避（3s→8s→15s，最多 4 次尝试）；仍失败 → `AI_QUEUE_FULL`（retryable） |

### 3.3 运行状态机（`agent_run.status`）

```
PENDING ─► RUNNING ─┬─► SUCCEEDED   有 final_answer（或重复调用保护收尾）
                    ├─► MAX_STEPS   达到最大步数
                    └─► FAILED      模型/解析/内部错误（error_code/error_msg 落库）
重试：POST /api/agent/tasks/{id}/retry → 新 ai_task（复制 biz_ref、agent_run_id）
     → Worker 执行 execute(runId, newTaskId) → resetForRun（清旧步骤、重绑消息、状态回 RUNNING）
```

## 4. 工具矩阵（24 项）

所有工具实现 `AgentTool`（`name/description/argsSpec/execute`），注册为 Spring Bean 即自动进入 `ToolRegistry`；`ToolContext(runId, conversationId, userId)` 提供归属与写产物所需上下文。失败约定：返回 `"ERROR: ..."` 文本或抛 `BizException`（注册表转为 `ERROR: CODE message`）。

| 工具 | 参数（核心） | 行为与数据依赖 |
| --- | --- | --- |
| `kb_search` | query, topK | BM25 检索 `kb_chunk`（中文 bigram） |
| `kb_list` | — | 列出 `kb_document` |
| `kb_add` | title, category, content \| attachmentId | 文本入库，或附件（txt/md/docx ≤10MB）→ 切块入库 |
| `kb_delete` | documentId \| title | 删除文档及切块（不可逆） |
| `policy_list` | — | 列出政策项目 |
| `policy_create` | code, name, type, region, dates | 仅 ADMIN / PROJECT_MANAGER；编号查重 |
| `enterprise_lookup` | name \| creditCode（可空=最近 10 个） | 查 `v_ep_status` + 企业/政策信息 |
| `enterprise_detail` | epId | 聚合详情：企业信息、状态、初筛结论/抽取字段与错误、评测得分、全部环节文件（fileId） |
| `enterprise_create` | enterpriseName, policyProjectId/Name/Code | 复用同名企业主档；必须能定位一个政策项目（多个时提示指定；没有时提示先 `policy_create`） |
| `screening_upload` | epId, attachmentId? | 附件 doc/docx ≤20MB → 保存 `stage_file` + 提交 `SCREEN_EXTRACT` 任务（绑定 run） |
| `screening_apply` | epId, conclusion, fields/flat | 合并「已识别字段 + 库内当前值 + 本次入参」后保存；`conclusion` 必填（约深度访谈 / 暂不跟进）；未传字段不丢 |
| `interview_score` | epId, attachmentId? | 校验初筛 gate；xlsx 保存并**同步**解析评分（rules-v1，无 LLM）→ `survey_result`；写回现有系统 |
| `report_generate` | epId | 校验初筛 gate + 已有评测结果 → 提交 `REPORT_GENERATE` 任务 |
| `solution_generate` | epId | `StatusService.requireGenerationAllowed`（诊断等级存在且为一级）+ 系统映射 → `SOLUTION_GENERATE` 任务 |
| `solution_upload` | epId, attachmentId? | 校验已有诊断报告；doc/docx/pdf ≤20MB 保存为方案 |
| `declaration_set_credit` | epId, creditCode | 校验 1–30 位字母数字；回写 `enterprise.credit_code` 并审计 |
| `declaration_generate` | epId | 校验已有方案 + 信用代码 → `DECLARATION_GENERATE` 任务 |
| `declaration_upload` | epId, attachmentIds? | pdf/doc/docx/ppt/pptx 单个≤50MB、合计≤5 个（生成稿不占额度） |
| `file_delete` | fileId | 删除 `stage_file`（磁盘+库）；状态由 `v_ep_status` 自动回推 |
| `task_manage` | action=status\|retry, taskId | 仅本人对话提交的任务可查/重试；AGENT_RUN 重试同步重置运行与消息 |
| `dashboard_stats` | start, end, type | 返回 funnel / levels / trend / cycle（与 `DashboardService` 同口径；跨度 >1 年拒绝） |
| `report_optimize` | instruction, attachmentId? \| fileId? | docx 受控改写（append_summary / rewrite / append_note）→ `agent_artifact` 产物（不覆盖原文件） |
| `audio_transcribe` | attachmentId? | wav/mp3 → `AsrClient.transcribe` → 文本（不回写报告） |
| `user_list` | — | 仅 ADMIN 可查看用户 |

> 工具全部直接读写真实数据库/磁盘（无内存模拟）；后台任务通过 `TaskRepo.bindAgentRunIfAbsent(taskId, runId)` 归属到本次运行，消息接口按 run 聚合展示。

## 5. 附件与产物

### 5.1 附件（用户 → 对话 → 工具）

- 上传接口：`POST /api/agent/conversations/{id}/attachments`（multipart `file`），允许 `doc/docx/xlsx/pdf/ppt/pptx/txt/md/wav/mp3`，单文件 ≤50MB（具体工具再校验各自上限：初筛表 20MB、评测表 xlsx、方案 20MB、知识库 10MB）。
- 存储：`uploads/conv{id}/yyyyMMdd/{uuid}_{安全文件名}`；`ai_message(role=USER, content=NULL, file_ref={key,name,size,ext,audio})`；**附件 id 即消息 id**（对外称 attachmentId）。
- 提示词注入：`AgentAttachmentService.contextText` 把最近 8 个附件列为 `- #id 文件名（ext，大小）`；工具 `attachmentId` 不传时默认取最近一个附件。
- 安全：`resolve` 校验会话归属与附件归属；响应中的消息 `fileRef` 不返回内部 `storageKey`；下载接口 `GET /api/agent/messages/{messageId}/file` 仅创建人可访问。

### 5.2 产物（智能体 → 可下载文件）

- 表：`agent_artifact(id, conversation_id, run_id, user_id, name, mime, size_bytes, storage_key, created_at)`。
- 目前由 `report_optimize` 产生（报告/申报书改写稿）；下载/预览：`/api/agent/artifacts/{id}/download|preview`（校验会话归属）。
- 业务环节文件（诊断报告、解决方案、申报书、附件）仍在 `stage_file`，由任务结果 `result_json.fileId` 在前端任务卡片上提供预览/下载：`/api/agent/files/{fileId}/download|preview`。

## 6. 模型配置（切换模型只改一处）

`backend/config/models.yaml`：

```yaml
version: 1
providers:
  - { id: maas, type: openai-compatible, baseUrl: https://.../v1, apiKeyEnv: AI_API_KEY }
  - { id: mock, type: mock }
models:
  - { id: qwen-flash, provider: maas, name: qwen-flash-2025-07-28, timeoutSeconds: 120 }
  - { id: mock-default, provider: mock, name: mock }
roles:
  default: qwen-flash
  extract: qwen-flash      # 初筛字段抽取
  generate: qwen-flash     # 诊断报告 / 申报书 / 方案（如有 AI 段）
  optimize: qwen-flash     # 报告改写
  agent: qwen-flash        # 智能体推理
```

- 加载即校验（`ModelRegistry.fromYaml`）：缺 `default` 角色 / 角色引用不存在的模型 / 模型引用不存在的供应商 / 类型不支持 / 需要 Key 但环境变量为空 → 启动失败，错误信息包含具体 id 与环境变量名。
- 优先级：`AI_PROVIDER=mock`（全部 Mock）> `models.yaml` > 环境变量回退（`AI_BASE_URL/AI_API_KEY/AI_MODEL`）；`AI_ASR_PROVIDER` 独立控制语音识别（与 LLM 解耦）。
- 日志脱敏：Key 仅显示后 4 位；业务只依赖 `LlmClient.completeJson(role, system, user)`。

## 7. 数据表（Flyway V1 → V3）

- 业务：`sys_user`、`policy_project`、`enterprise`、`enterprise_project`、`stage_file`、`survey_result`、`generation_snapshot`、`operation_log`、`ai_conversation`、`ai_message`、`ai_task`；视图 `v_current_stage_file`、`v_ep_status`（状态唯一口径）。
- V2：`kb_document`、`kb_chunk`、`agent_run`、`agent_step`、`agent_memory`。
- V3（统一入口）：`ai_task.agent_run_id`（任务归属智能体运行）+ 索引；`agent_artifact` 产物表。
- 关键列：
  - `agent_run(id, conversation_id, reply_message_id, task_id, user_id, question, status, answer, error_code, error_msg, steps_count, max_steps, model_id, started_at, finished_at, created_at)`
  - `agent_step(id, run_id, seq, type∈THOUGHT/ACTION/OBSERVATION/FINAL/ERROR, thought, tool_name, tool_args, observation, success, latency_ms, created_at)`
  - `agent_memory(conversation_id, memory_key, memory_value, updated_at)`，`KEY_SUMMARY=summary` 保留尾部 2000 字。
  - `ai_task.agent_run_id`：工具提交的后台任务与 `AGENT_RUN` 任务都绑定 runId；消息接口按 run 聚合（同类型同企业仅展示最新一条，便于重试）。

## 8. 记忆

| 层 | 存储 | 说明 |
| --- | --- | --- |
| 短期上下文 | `ai_message` | 最近 6 条有效问答（过滤占位与过程文案），注入 `recent_messages` |
| 长期摘要 | `agent_memory`（key=summary） | 每轮成功问答压缩为「- 用户：… / 助手：…」追加，保留尾部 2000 字，注入 `conversation_memory` |

## 9. 统一 API（/api/agent）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET/POST | `/api/agent/conversations` | 会话列表 / 新建（仅创建人可见，软删除） |
| DELETE | `/api/agent/conversations/{id}` | 删除对话（仅清对话记录，文件与任务保留） |
| GET/POST | `/api/agent/conversations/{id}/messages` | 消息列表（含附件引用、任务状态、运行摘要、后台任务、产物）/ 发送消息（触发 AGENT_RUN 任务） |
| POST | `/api/agent/conversations/{id}/attachments` | 上传附件（multipart `file`） |
| GET | `/api/agent/messages/{messageId}/file` | 下载对话附件（仅会话创建人） |
| GET | `/api/agent/runs/{id}`、`/api/agent/runs/by-task/{taskId}` | 推理轨迹（run + steps + artifacts + tasks，校验归属） |
| GET | `/api/agent/tasks/{id}`、POST `/api/agent/tasks/{id}/retry` | 任务查询 / 重试（校验归属） |
| GET | `/api/agent/files/{fileId}/download\|preview` | 企业环节文件下载 / 预览 |
| GET | `/api/agent/artifacts/{id}/download\|preview` | 会话产物下载 / 预览（仅会话创建人） |
| GET | `/api/agent/tools` | 已注册工具清单（名称/说明/参数） |
| GET/POST | `/api/auth/login`、`/api/auth/logout`、`/api/auth/me` | 认证 |
| GET | `/healthz`、`/readyz` | 进程存活 / 就绪（含 MySQL；DB 不通 503 但进程不退出） |

完整请求/响应字段见 [`docs/api/README.md`](api/README.md)。**旧页面级接口已全部删除**，访问会得到 `404 RESOURCE_NOT_FOUND`（由统一异常处理返回）。

## 10. 错误码（与 `docs/error-codes.yaml` 同步）

| code | HTTP | 场景 |
| --- | --- | --- |
| `PARAM_INVALID` | 400 | 参数缺失/非法、请求体格式错误、工具参数校验失败 |
| `RESOURCE_NOT_FOUND` / `METHOD_NOT_ALLOWED` | 404 / 405 | 接口不存在（含已下线的旧接口）/ 方法不支持 |
| `AUTH_UNAUTHENTICATED` / `AUTH_NO_PERMISSION` | 401 / 403 | 未登录 / 访问他人会话、运行、任务、产物 |
| `FILE_FORMAT_UNSUPPORTED` `FILE_SIZE_EXCEEDED` `FILE_COUNT_EXCEEDED` `FILE_EMPTY` `FILE_PARSE_FAILED` `FILE_NOT_FOUND` | 4xx | 附件/文件校验与读取 |
| `STAGE_PREREQ_UNMET` `SCREENING_NOT_FOR_INTERVIEW` `DIAGNOSIS_MISSING` `DIAGNOSIS_LEVEL_GTE_2` `CREDIT_CODE_REQUIRED` `SCORING_FAILED` | 400/422 | 流转 gate 与确定性校验 |
| `AI_GEN_FAILED` `AI_GEN_TIMEOUT` `AI_OUTPUT_UNPARSABLE` `AI_QUEUE_FULL` `ASR_FAILED` `INTERRUPTED_BY_RESTART` | 502/504/429/422 | 模型/任务失败（可重试） |
| `AGENT_MAX_STEPS_EXCEEDED` | agent_run 标记 | 达到最大步数（任务成功，回答给说明） |

统一错误响应：`{code, message, detail, requestId, retryable}`；`requestId` 同时写入日志便于排查。

## 11. 测试与验证

| 范围 | 测试类 | 说明 |
| --- | --- | --- |
| 评分引擎 | `ScoringEngineTest`（6） | 等级边界、满分、异常值、方案映射优先级 |
| 黄金样例 | `GoldenSampleTest`（5） | 样例 A/B/C xlsx 解析 + 评分 32/49/65；docx 抽取；模板渲染无残留；初筛表读取 |
| 模型配置 | `ModelRegistryTest`（7） | 角色回落、缺 Key、未知供应商/模型、缺 default、类型不支持、mock |
| 知识库 + ReAct | `AgentKnowledgeFlowTest`（9） | 入库/检索/删除、种子文档、ReAct 多步 kb_search、enterprise_lookup + dashboard_stats 真实库、未知工具、最大步数、解析失败两次、taskId 成功标记、记忆注入、**重复调用保护** |
| 操作型工具 | `AgentOperationsTest`（7） | 24 个工具注册完整性；政策/企业/初筛工具链路；screening_apply 合并与结论必填；评测评分 32/一级 + gate + 任务归属；知识库/用户权限；报告改写产物 + 语音转写 + 文件删除；任务重试保留 bizRef 与归属 |
| HTTP 冒烟 | `AppSmokeH2Test`（2） | 健康检查、CSRF、401、登录、**旧接口全部 404**、工具清单、会话、附件校验与下载、Mock 模型下完整对话执行、越权 403、空消息 400 |

真实环境验证脚本：`scripts/verify-agent.py`（需要已启动的后端 + 真实模型 + MySQL），覆盖工具清单、知识库问答、看板统计、完整业务闭环（建项目 → 初筛 → 评分 → 报告 → 方案 → 信用代码 → 申报书 → 查进度 → 报告改写产物）、语音转文字。
