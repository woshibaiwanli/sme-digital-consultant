# ADR-0002：Agent 化重构（模块重排 + 统一模型配置 + 知识库 + ReAct 智能体）

- 状态：已接受
- 日期：2026-12-31
- 决策人：开发者本人
- 影响范围：后端包结构、模型接入层、新增知识库与智能体模块、前端助手/知识库页

## 背景

M1–M8 交付后项目已经能跑通业务闭环并接入真实大模型，但存在三个问题：
1. 包结构按技术层平铺（`service/` 20+ 类、`web/` 逻辑分散在 `ApiController`），新人不易看懂；
2. 模型配置散落在环境变量与各处代码，切换模型要改配置项且无校验；
3. 仅有"报告改写 + 语音转写"两类 AI 能力，缺少 Agent 核心能力（知识库检索、ReAct、工具注册、记忆、运行状态），达不到"Agent 项目"的交付要求。

## 决策

### 1. 按职责重排后端模块（不改变对外 API）

`ai→llm`（统一模型层）、`doc→infra/doc`、`service` 拆入 `workflow / dashboard / assistant / system`，新增 `agent`、`knowledge` 两个一级模块；`web` 拆为 `system/SystemController`、`dashboard/DashboardController`、`workflow/EpController`、`assistant/AssistantController`、`knowledge/KnowledgeController`、`agent/AgentController`。`repo` 保持单一数据访问层（SQL 集中，便于查阅）。原有接口路径与行为不变（18 步 E2E 回归通过）。

**否决**：按功能纵向切片（每模块自带 repo/controller）。本项目单表跨模块复用多（企业-项目被 workflow/dashboard/agent 工具共用），单 repo 层更省代码。

### 2. 统一模型配置：`models.yaml` 注册表 + 启动校验

`providers → models → roles(default/extract/generate/optimize/agent)` 三级：角色由业务代码按名调用，供应商/模型/密钥集中在 YAML；密钥只从环境变量读取（`apiKeyEnv`）。`ModelRegistry` 加载即校验并 fail-fast；启动日志打印脱敏路由表。保留 `AI_PROVIDER=mock`（全 Mock）与无 YAML 时的环境变量回退。

**否决**：仅环境变量（无法按角色换不同模型、无校验）；引入 Spring AI / LangChain4j 的路由（版本耦合 + 当前只需 chat completions 一种协议）；数据库存模型配置（改配置需要动库，容易把密钥写进库）。

### 3. ReAct 智能体：异步任务执行 + 全量落库

- 循环协议：模型只输出 JSON（`thought + action + action_input` 或 `thought + final_answer`），服务端解析并执行工具；最多 5 步；解析失败连续 2 次判失败；未知工具/工具异常作为失败观察返回给模型自愈。
- 运行挂在现有 `ai_task` Worker 上（任务类型 `AGENT_RUN`），复用并发控制、重启自愈、失败重试；重试时 `resetForRun` 清旧步骤并重绑占位消息。
- 状态与步骤全部落库（`agent_run` / `agent_step`），前端「查看推理过程」按 taskId 拉取。
- 会话记忆：`agent_memory` 存摘要 + `ai_message` 取最近上下文，均真实 DB。

**否决**：同步 HTTP 内跑 ReAct（长耗时/刷新丢状态）；进程内 Map 存步骤（重启丢失、不可审计）；引入独立 Agent 框架（与现有任务/会话体系重复）。

### 4. 知识库：MySQL 存储切块 + BM25（Java 内打分）

`kb_document`/`kb_chunk` 存入库文本与切块；检索为纯函数 BM25（中文 bigram 切词），从 DB 取切块打分取 topK。种子写入 3 篇演示文档（指标说明/设备联网要求/申报清单），与系统口径一致。

**否决**：仅内存索引（重启丢失、违反"真实数据库"要求）；直接上向量库/Embedding（当前网关无稳定 embedding 模型、单机多一个依赖；检索实现已收敛在 `KnowledgeRetriever`，后续可平滑替换为向量检索）；MySQL FULLTEXT ngram（需服务端 ngram 参数，运维成本高于收益）。

### 5. 工具注册：`AgentTool` Bean 自动发现

实现接口并注册为 Spring Bean 即入 `ToolRegistry`；提示词与 `/api/agent/tools` 自动生成；`ToolRegistry.execute` 统一兜底异常并截断过长观察。首批工具 `kb_search` / `enterprise_lookup` / `funnel_stats` 分别复用知识库、企业查询与看板服务（口径同源）。

### 6. 测试策略

- 保留 H2（MySQL 模式）+ Flyway 全量迁移的集成测试；ReAct 分支用 `@Primary` 脚本化 `LlmClient` 精确驱动（可断言步骤类型/工具名/观察内容/状态机）。
- 真实链路（真实 MySQL 容器 + 真实网关）由 `scripts/e2e-demo.sh` 与 `scripts/verify-agent.py` 验证。

## 后果

- 正面：模型/角色切换只改 YAML；新增工具零调度代码；智能体执行可回看可重试可审计；27 个自动化用例 + 2 个真实环境脚本覆盖关键流程。
- 代价：知识库检索为词法级（无同义改写），大语料需升级向量检索；ReAct 单会话串行（并发由 Worker 上限控制）；`agent_run` 未做历史分页清理（后续按保留期归档）。
