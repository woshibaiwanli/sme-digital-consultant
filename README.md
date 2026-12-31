# 中小企业数字化转型咨询助手 · Agent 版

面向中小企业智改数转场景的 AI 咨询工具（需求原型）：覆盖「初筛 → 深度访谈/诊断 → 解决方案 → 申报书」业务主流程，并提供**知识库、ReAct 智能体（工具调用 + 会话记忆）、数据看板、报告改写、语音转写**。

> **定位**：个人 Java 全栈练手项目，按“可上线”工程标准实现：统一模型配置、真实数据库持久化、异步任务、状态机、审计与重试、测试与可复现验证。演示数据全部自拟。
>
> **当前状态**：M1–M8 业务闭环 + Agent 化重构全部完成并完成真实验证——**27 个后端用例全绿**、**18 步 E2E 全链路（MySQL + 真实大模型）通过**、**知识库 + 真实 ReAct 智能体（三种工具 + 记忆追问）通过**。

## 核心能力

| 能力 | 说明 | 真实依赖 |
| --- | --- | --- |
| **统一模型配置** | `backend/config/models.yaml`：供应商 / 模型 / 角色路由（default·extract·generate·optimize·agent）一处配置，加载即校验，启动日志打印脱敏路由表 | 支持 OpenAI 兼容网关 + 本地 Mock；可单角色切 Mock |
| **ReAct 智能体** | 思考（THOUGHT）→ 行动（ACTION）→ 观察（OBSERVATION）→ 最终回答（FINAL），最多 5 步；每步落库可回看 | `agent_run` / `agent_step` 表 + 异步任务 Worker |
| **工具注册与调用** | 实现 `AgentTool` 接口即自动注册；内置 `kb_search` / `enterprise_lookup` / `funnel_stats` 三个真实工具，失败统一兜底为错误观察 | `ToolRegistry` |
| **知识库检索** | 文档入库（录入 / txt·md·docx）→ 自动切块 → BM25 检索（中文 bigram 切词） | `kb_document` / `kb_chunk` 表（MySQL） |
| **会话记忆** | 短期：最近对话上下文；长期：每轮成功问答压缩写入摘要，下一轮自动注入提示词 | `ai_message` / `agent_memory` 表 |
| **执行状态与错误处理** | `agent_run`：PENDING→RUNNING→SUCCEEDED/MAX_STEPS/FAILED；失败错误码落库、任务可重试（重跑前重置步骤） | `ai_task` + `agent_run` 状态机 |
| **配置校验与可观测** | 模型注册表严格校验（缺 Key/缺角色/引用不存在即启动失败）；启动摘要（数据库/模板/存储/模型路由，Key 脱敏）；请求 ID 全链路日志 | `StartupValidator` / `ModelRegistry` |

## 技术栈

| 层 | 选型 |
| --- | --- |
| 后端 | Java 21 + Spring Boot 4.1.4 + Spring Security 7（会话+CSRF）+ Spring JDBC `JdbcClient` + Flyway + MySQL 8 |
| 模型层 | 自研 `LlmClient` 抽象：`LlmRouter`（角色路由）→ `OpenAiCompatibleClient` / `MockLlmClient`；`AsrClient` 独立开关 |
| 文档处理 | Apache POI（docx 模板渲染/读取、xlsx 评测表解析）+ 确定性评分引擎 |
| 异步任务 | `ai_task` 表 + 进程内 Worker（并发 2、幂等、重启自愈 `INTERRUPTED_BY_RESTART`、失败可重试） |
| 前端 | Vue 3 + TypeScript + Vite + Element Plus + Pinia + Vue Router + ECharts + docx-preview |
| 部署 | Docker Compose（mysql/backend/web）+ Nginx 同源反代 + GitHub Actions CI |
| 测试 | JUnit 5：评分/黄金样例/配置校验/知识库/ReAct 全流程（脚本化 LLM 驱动）/H2 冒烟 |

## 目录结构

```
sme-digital-consultant/
├─ backend/                              Spring Boot 后端（唯一入口：SmeApplication）
│  ├─ config/models.yaml                 ★ 模型注册表（统一切换模型/角色路由；不含密钥）
│  ├─ src/main/java/com/smeconsultant/
│  │  ├─ SmeApplication.java             唯一启动入口
│  │  ├─ config/                         强类型配置 AppProperties、模型启动校验 StartupValidator、安全 SecurityConfig
│  │  ├─ common/                         统一错误码/异常/响应体、request_id 过滤器、JSON 工具
│  │  ├─ llm/                            统一模型层：ModelRegistry（加载+校验+路由）、LlmRouter、OpenAI 兼容/Mock 客户端、AsrClient
│  │  ├─ agent/                          ★ Agent 核心：ReActRunner（推理循环）、ToolRegistry（工具注册）、
│  │  │  ├─ tools/                       内置工具（kb_search / enterprise_lookup / funnel_stats）
│  │  │  └─ AgentRunService.java         运行状态机（PENDING/RUNNING/SUCCEEDED/MAX_STEPS/FAILED）、记忆写入、重试重置
│  │  ├─ knowledge/                      知识库：TextChunker 切块、KnowledgeRetriever BM25、KnowledgeService/Controller
│  │  ├─ workflow/                       四步业务流程：初筛/访谈/方案/申报书服务 + 状态推导 + 文件 + Worker + EpController
│  │  ├─ assistant/                      智能体助手：会话管理 + 路由（改写任务 / ReAct 智能体 / 语音转写）
│  │  ├─ dashboard/                      数据看板服务与控制器（与智能体 funnel_stats 共用口径）
│  │  ├─ system/                         登录/用户/政策项目/健康检查
│  │  ├─ infra/                          本地存储、docx/xlsx 解析渲染、评分引擎、种子数据（账号+演示知识文档）
│  │  └─ repo/                           JDBC 数据访问（每张表一个仓储；SQL 集中可查）
│  ├─ src/main/resources/db/migration/   Flyway：V1 业务表与口径视图；V2 知识库 + 智能体运行/步骤/记忆表
│  └─ src/test/java/…                    27 个用例（见「验证」）
├─ frontend/                             Vue3 前端（智能体助手含推理过程时间线、知识库管理页、四步详情、看板四图）
├─ templates/                            5 类演示模板 + scoring/rules-v1.yaml + 3 家虚构企业样例
├─ deploy/                               docker-compose.yml + nginx 配置
├─ docs/                                 规划 / ADR / 看板口径 / 错误码契约 / Agent 架构说明 / 运维 runbook
└─ scripts/                              dev.sh（本地启动）、e2e-demo.sh（18 步业务闭环）、verify-agent.py（知识库+智能体）、模板生成
```

模块职责与设计细节见 [`docs/03-Agent架构说明.md`](docs/03-Agent架构说明.md)；关键决策见 [`docs/adr/0002-agent-refactor.md`](docs/adr/0002-agent-refactor.md)。

## 快速开始

### 1) 数据库（Docker MySQL，推荐）

```bash
docker run -d --name sme-mysql -p 3307:3306 -e TZ=Asia/Shanghai \
  -e MYSQL_ROOT_PASSWORD=sme123456 -e MYSQL_DATABASE=sme_consultant mysql:8.0
```

### 2) 本地配置（不入库）

`backend/.env.local`（已被 `.gitignore` 忽略，请勿提交）：

```bash
# 模型（LLM 真实接入；ASR 网关无 audio 接口时保持 mock）
AI_PROVIDER=openai
AI_ASR_PROVIDER=mock
AI_API_KEY=<你的网关 Key>          # models.yaml 里通过 apiKeyEnv: AI_API_KEY 引用
AI_MODEL=qwen-flash-2025-07-28     # 仅当没有 models.yaml 时作为回退
# 数据库（对应上面的 Docker 容器）
DB_URL='jdbc:mysql://localhost:3307/sme_consultant?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
DB_USERNAME=root
DB_PASSWORD=sme123456
```

### 3) 启动

```bash
# 后端（自动加载 backend/.env.local；MySQL 模式，18080 端口）
bash scripts/dev.sh mysql
# 或离线演示（H2 内存库 + Mock 模型，无需任何外部依赖）
bash scripts/dev.sh

# 前端
cd frontend && npm install && VITE_PROXY_TARGET=http://localhost:18080 npm run dev   # http://localhost:5173

# 也可 Docker Compose 一键起（mysql + backend + web）
cd deploy && cp ../backend/.env.example .env && docker compose up -d --build    # http://localhost:8081
```

演示账号（首次启动自动创建）：`admin/admin123 · wangmgr/wang123 · lisol/li123 · zhangpm/zhang123`。

### 4) 切换模型（统一配置）

编辑 `backend/config/models.yaml` 后重启即可：

```yaml
roles:
  default: qwen-flash      # 所有未单列的角色
  extract: qwen-flash      # 初筛字段抽取
  agent:   qwen-flash      # 智能体推理（可换成更强模型，如取消注释的 qwen-max）
  optimize: qwen-flash     # 报告改写
```

- 供应商 `type: mock` 的模型可让**单个角色**走本地确定性 Mock（离线调试）；
- 删除 `models.yaml` 时回退到 `AI_BASE_URL / AI_API_KEY / AI_MODEL` 环境变量；
- `AI_PROVIDER=mock` 时全部角色走 Mock（离线演示 / 测试）。
- **配置校验**：角色引用了不存在的模型、模型引用了不存在的供应商、需要 Key 却未设置环境变量——启动立即失败并给出可操作的中文错误信息；启动日志输出脱敏路由摘要（Key 只显示后 4 位）。

## 使用说明（前 3 分钟）

1. 登录后进入 **智能体助手**（/assistant）→ 新建对话，直接提问：
   - 「知识库里对设备联网改造有什么要求？」→ 智能体调用 `kb_search` 检索知识库并回答；
   - 「查一下楚天云溪机械制造有限公司现在的进度和诊断等级」→ 调用 `enterprise_lookup` 查真实库；
   - 「帮我统计 2027 年 1 月到 12 月的漏斗和等级分布」→ 调用 `funnel_stats`；
   - 回答完成后点消息下方 **「查看推理过程」** 可看逐步的 思考/行动/观察/最终回答 时间线（数据来自 `agent_step` 表）。
   - 上传报告 docx 后输入「润色 / 改写 / 扩写 / 总结 / 排版」→ 走报告改写任务；上传音频 → 异步转写。
2. 进入 **知识库**（/knowledge）：新增文档（手动录入或上传 txt/md/docx，≤10MB）→ 自动切块入库 → 可「检索测试」查看 BM25 命中与分数；也可先试系统预置的 3 篇演示文档。
3. 进入 **我的企业** 走业务四步（初筛 → 深度访谈 → 解决方案 → 申报书），详见 docs/01 口径；样例素材在 `templates/samples/`。

## 验证

```bash
# 1) 单元 + 集成测试（H2 MySQL 模式，Flyway 全量迁移，无需外部服务）
cd backend && export JAVA_HOME=D:/Java/jdk21 && mvn -B test      # 27/27 通过

# 2) 业务闭环 18 步（需后端已启动：MySQL + 真实大模型）
cd backend && bash ../scripts/e2e-demo.sh                        # 初筛→诊断→方案→申报书→DECLARED→看板

# 3) 知识库 + ReAct 智能体（真实大模型）
python scripts/verify-agent.py                                   # kb 检索/入库/删除 + 3 工具会话 + 记忆追问
```

实测结果（2026-12-31，MySQL 8.0.46 容器 + qwen-flash 真实网关）：

- `mvn test`：**27/27 通过**（评分/黄金样例 12 + 模型配置校验 7 + 知识库与 ReAct 流程 8）
- `e2e-demo.sh`：18 步全通（状态推进 待初筛→待诊断→待出方案→待出申报书→已出申报书；评测 32 分一级）
- `verify-agent.py`：知识库检索命中种子文档；**真实 LLM 自主调用** `kb_search` → 引用知识库要求作答、`enterprise_lookup` → 报出“已出申报书/一级”、`funnel_stats` → 报出 1/1/1/1/1 与 100% 留存；追问“刚才查的那家企业下一步做什么”基于**会话记忆**回答（未重复调用工具）
- 启动日志含配置校验摘要；重启后遗留 `running` 任务自动标记 `INTERRUPTED_BY_RESTART`（可重试）

## 文档索引

- 项目规划（v2.0）：[`docs/00-项目规划.md`](docs/00-项目规划.md)
- 看板口径说明：[`docs/01-看板口径说明.md`](docs/01-看板口径说明.md)
- 模板与演示规则：[`docs/02-模板与演示规则说明.md`](docs/02-模板与演示规则说明.md)
- **Agent 架构说明（模块/流程/协议/扩展点）**：[`docs/03-Agent架构说明.md`](docs/03-Agent架构说明.md)
- 错误码契约：[`docs/error-codes.yaml`](docs/error-codes.yaml)
- 运维手册：[`docs/runbooks/deploy.md`](docs/runbooks/deploy.md)
- ADR：[`docs/adr/0001-stack-baseline.md`](docs/adr/0001-stack-baseline.md)、[`docs/adr/0002-agent-refactor.md`](docs/adr/0002-agent-refactor.md)

## 已知边界（演示项目）

- ASR 默认 Mock（网关未提供 OpenAI 风格 `/audio/transcriptions`，实测 404）；`AI_ASR_PROVIDER=openai` + 兼容网关可切换。
- 知识库检索为 BM25 词法检索（无向量/embedding），切块全量加载打分——演示规模足够；上生产量级应升级为 embedding + 向量索引或 MySQL FULLTEXT（接口已收敛在 `KnowledgeRetriever` 一处）。
- 权限为角色级（管理员方法级校验 + 会话归属校验），未做多租户数据行级隔离；单实例部署，无 SSE（前端轮询）。
- `.doc/.ppt` 旧格式仅作为申报书附件存储，不做解析。

## 许可

MIT License（见 [LICENSE](LICENSE)）。仓库公开，欢迎学习交流；请勿将其用于真实商业交付。
