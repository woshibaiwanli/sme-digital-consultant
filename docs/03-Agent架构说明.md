# Agent 架构说明

> 面向第一次接触本项目的开发者：15 分钟看懂后端怎么分层、智能体怎么跑、知识库怎么检索、状态存在哪。
> README 里是运行与使用；本文是结构与协议。

## 1. 分层与模块职责

```
HTTP (Controller)  →  Service（业务/编排）  →  Repo（JDBC，SQL 集中）  →  MySQL（Flyway 管理表结构）
                        ↕ 跨模块依赖只允许下方方向
        agent ──► knowledge / workflow(只读查询) / dashboard
        assistant ──► agent（AGENT_RUN）、workflow（REPORT_OPTIMIZE / ASR）
        llm ◄── workflow.screening / interview / declaration、assistant、agent（全部走 LlmClient）
```

| 包 | 职责 | 关键类 |
| --- | --- | --- |
| `config` | 强类型配置、安全、启动校验 | `AppProperties`（`app.*` 配置）、`StartupValidator`（启动摘要+目录/数据库校验，失败即中断）、`SecurityConfig` |
| `common` | 统一错误码/响应体/请求 ID/JSON | `ErrorCodes`、`GlobalExceptionHandler`、`Json` |
| `llm` | **统一模型层**（业务不感知供应商） | `ModelRegistry`（加载 models.yaml + 校验 + 角色路由）、`LlmRouter`（实现 `LlmClient`）、`OpenAiCompatibleClient`、`MockLlmClient`、`AsrClient` |
| `agent` | **ReAct 智能体核心** | `ReActRunner`、`ToolRegistry`、`AgentTool`、`AgentRunService`、`AgentMemoryService`、`tools/*` |
| `knowledge` | **知识库**：切块 + BM25 检索 | `TextChunker`、`KnowledgeRetriever`、`KnowledgeService`、`KnowledgeController` |
| `assistant` | 智能体助手会话与路由 | `AssistantService`、`AssistantController` |
| `workflow` | 四步业务闭环（初筛/访谈/方案/申报书）+ 状态推导 + 文件 + 异步任务 | `ScreeningService`…`DeclarationService`、`StatusService`、`TaskWorker`、`TaskHandlers`、`EpController` |
| `dashboard` | 看板四图（与智能体 `funnel_stats` 共用） | `DashboardService`、`DashboardController` |
| `system` | 登录、用户、政策项目、健康检查 | `AuthController`、`SystemController` |
| `infra` | 存储、文档解析/渲染、评分引擎、种子数据 | `StorageService`、`doc/*`、`SeedRunner` |
| `repo` | 数据访问（JdbcClient；每张表一个仓储） | `CoreRepo`、`FileRepo`、`TaskRepo`、`AiRepo`、`DashboardRepo`、`AgentRepo`、`KbRepo` |

## 2. 统一模型配置（切换模型只改一处）

`backend/config/models.yaml`：

```yaml
providers:                     # 供应商：OpenAI 兼容 或 mock
  - { id: maas, type: openai-compatible, baseUrl: ..., apiKeyEnv: AI_API_KEY }
  - { id: mock, type: mock }
models:                        # 模型：逻辑 id → 真实模型名
  - { id: qwen-flash, provider: maas, name: qwen-flash-2025-07-28, timeoutSeconds: 120 }
roles:                         # 角色路由：业务代码只按角色调用
  default: qwen-flash
  extract: qwen-flash          # 初筛抽取
  generate: qwen-flash         # 诊断报告 / 申报书生成
  optimize: qwen-flash         # 报告改写
  agent: qwen-flash            # 智能体推理
```

- 加载即校验（`ModelRegistry.fromYaml`）：角色引用不存在的模型 / 模型引用不存在的供应商 / 供应商类型不支持 / 需要 Key 但环境变量为空 —— 抛 `IllegalStateException`，启动失败，信息包含出错 id 与环境变量名。
- 优先级：`AI_PROVIDER=mock`（全部 Mock）> `models.yaml` > 环境变量回退（`AI_BASE_URL/AI_API_KEY/AI_MODEL`）。
- 业务接口 `LlmClient.completeJson(role, systemPrompt, userPrompt)`：`LlmRouter` 按 role 取 `ResolvedModel`，mock 走 `MockLlmClient`，否则按模型缓存 `OpenAiCompatibleClient`。
- 日志脱敏：`ResolvedModel.describe()` 只暴露 Key 后 4 位。

## 3. ReAct 智能体

### 3.1 请求链路

```
POST /api/ai/conversations/{id}/messages  (非改写指令 → 智能体)
  AssistantService.postMessage
    ├─ 插入 USER 消息
    ├─ 插入 ASSISTANT 占位消息（replyMessageId）
    ├─ AgentRunService.startRun → agent_run(PENDING)
    └─ ai_task(AGENT_RUN, bizRef=runId) → TaskWorker 轮询执行
         └─ TaskHandlers.AGENT_RUN → AgentRunService.execute(runId, taskId)
              ├─ resetForRun：清旧步骤、RUNNING、占位消息重绑新 task（支持重试）
              ├─ AgentMemoryService：读 agent_memory 摘要 + 最近 6 条 ai_message
              ├─ ReActRunner.run(...)  ← 循环，每步落 agent_step
              ├─ 回填占位消息为最终答案；写记忆摘要
              └─ ai_task 置 succeeded（失败则 failed + 错误码，可重试）
```

### 3.2 ReAct 循环（`ReActRunner`）

系统提示词列出工具清单与严格 JSON 输出协议；每轮把「问题 + 记忆摘要 + 最近对话 + 草稿纸（历次 thought/action/observation）」发给模型，模型只返回一个 JSON：

```json
{"thought": "...", "action": "工具名", "action_input": {...}}     // 调工具
{"thought": "...", "final_answer": "给用户的回答"}                // 结束
```

- 每步落库：`THOUGHT`（可选）→ `ACTION`（tool_name/tool_args）→ `OBSERVATION`（结果/成功标记/耗时 ms）→ 循环；终态 `FINAL` 或 `ERROR`。
- 未知工具/工具异常：不中断运行，`ToolRegistry` 返回 `ERROR: ...` 作为观察（success=false），模型可调整或如实回答。
- 输出不是合法 JSON / 缺少 action 与 final_answer：记 ERROR 步并提示模型修正；**连续 2 次**判失败（`AI_OUTPUT_UNPARSABLE`）。
- 模型调用异常：`AI_GEN_TIMEOUT` / `AI_GEN_FAILED` 等错误码落库并置 `agent_run` FAILED。
- 超过 `max_steps`（默认 5）：状态 `MAX_STEPS`，error_code=`AGENT_MAX_STEPS_EXCEEDED`，仍给出说明性回答。

### 3.3 状态机（`agent_run.status`）

```
PENDING ──► RUNNING ──┬──► SUCCEEDED    有 final_answer（或 MAX_STEPS 回落）
                       ├──► MAX_STEPS   达到最大推理步数
                       └──► FAILED      模型/解析/内部错误（error_code 落库）
重试：TaskWorker 重试 → 新 ai_task → execute() 先 reset（清步骤、重绑消息、状态回 RUNNING）
```

### 3.4 工具协议（扩展新工具）

```java
@Component
public class MyTool implements AgentTool {
    public String name() { return "my_tool"; }
    public String description() { return "一句话说明何时使用（进入系统提示词）"; }
    public String argsSpec() { return "{\"arg\":\"说明\"}"; }
    public String execute(Map<String,Object> args, ToolContext ctx) { ... }
}
```

注册为 Spring Bean 即自动进入 `ToolRegistry`，提示词与 `/api/agent/tools` 自动更新，无需改任何调度代码。

内置工具：

| 工具 | 作用 | 数据来源 |
| --- | --- | --- |
| `kb_search` | 知识库检索（query, topK） | `kb_chunk`（BM25） |
| `enterprise_lookup` | 企业-项目进度/结论/等级（name 或 creditCode） | `enterprise*` + `v_ep_status` |
| `funnel_stats` | 漏斗 + 等级分布（start/end/type） | `DashboardService`（与看板同口径） |

## 4. 知识库

- 表：`kb_document`（标题/分类/来源/切块数/存储 key）、`kb_chunk`（document_id, seq, content）。
- 入库：`POST /api/kb/documents`（JSON）或 `/upload`（multipart：txt/md/docx ≤10MB；docx 用 POI 抽取段落）。
- 切块：`TextChunker` 按段落聚合到 400 字；超长段落带 60 字重叠滑窗。
- 检索：`KnowledgeRetriever` 纯函数 BM25（中文 bigram + 英文词；k1=1.2, b=0.75），`KnowledgeService.search` 从 `kb_chunk` JOIN `kb_document` 取全量切块打分取 topK，返回 `{title, category, score, snippet}`。
- 升级路径：只替换 `KnowledgeRetriever`（或 `KbRepo.allChunks`）为 embedding + 向量检索，`KbSearchTool` 与接口不变。

## 5. 会话记忆

| 层 | 存储 | 说明 |
| --- | --- | --- |
| 短期上下文 | `ai_message` | 取同会话最近 6 条有效问答（过滤占位/过程文案），注入提示词 `recent_messages` |
| 长期摘要 | `agent_memory`（conversation_id + key=`summary`） | 每轮成功问答压缩成 "- 用户：…/助手：…" 追加，保留尾部 2000 字；下一轮注入 `conversation_memory` |

记忆写入在 `AgentRunService.execute` 成功分支；记忆读取在 `AgentMemoryService`。均为数据库读写（重启不丢）。

## 6. 错误码（智能体相关）

| code | HTTP/位置 | 场景 |
| --- | --- | --- |
| `AI_GEN_TIMEOUT` / `AI_GEN_FAILED` | 任务失败 | 模型超时/调用失败（retryable=true） |
| `AI_OUTPUT_UNPARSABLE` | 任务失败 | 连续 2 次输出不是合法 JSON（retryable=true） |
| `AGENT_MAX_STEPS_EXCEEDED` | `agent_run.error_code` | 达到最大步数（任务仍 succeeded，消息给说明） |
| `INTERRUPTED_BY_RESTART` | 任务失败 | 服务重启打断 running 任务（retryable=true） |
| `AUTH_NO_PERMISSION` | 403 | 访问他人会话/运行记录 |

## 7. 关键表

- `agent_run`（conversation_id, reply_message_id, task_id, question, status, answer, error_code, error_msg, steps_count, max_steps, model_id, started_at, finished_at）
- `agent_step`（run_id, seq, type∈THOUGHT/ACTION/OBSERVATION/FINAL/ERROR, thought, tool_name, tool_args, observation, success, latency_ms）
- `agent_memory`（conversation_id, memory_key, memory_value, updated_at; UNIQUE(conversation_id, memory_key)）
- `kb_document` / `kb_chunk`（见 §4）

迁移脚本：`backend/src/main/resources/db/migration/V2__agent_kb.sql`。

## 8. 验证脚本与测试

| 验证 | 方式 |
| --- | --- |
| 模型配置校验 | `ModelRegistryTest`（7 例：角色回落/缺 Key/未知供应商/未知模型/缺 default/类型不支持/mock） |
| 知识库 | `AgentKnowledgeFlowTest`（入库→检索→删除；种子文档可检索） |
| ReAct 全分支 | `AgentKnowledgeFlowTest`（脚本化 LLM：kb_search 两步+步骤落库+消息回填+记忆注入；enterprise_lookup+funnel_stats 真实库；未知工具；最大步数；解析失败两次；taskId 执行时任务被置 succeeded） |
| 真实大模型 | `scripts/verify-agent.py`（知识库三工具会话 + 记忆追问） |
| 真实数据库 | `scripts/e2e-demo.sh`（18 步业务闭环，MySQL 8 + 真实模型） |
