# 部署运维手册（演示环境）

## 一、本地开发

```bash
# 1) 环境（Windows Git Bash）
source scripts/env.sh          # JAVA_HOME → JDK 21（不改全局）

# 2) 数据库（任选）
#   a. 本机 MySQL 8：创建库 sme_consultant，配置 DB_URL/DB_USERNAME/DB_PASSWORD 环境变量
#   b. Docker：cd deploy && docker compose up -d mysql

# 3) 后端
cd backend && mvn spring-boot:run

# 4) 前端
cd frontend && npm install && npm run dev   # http://localhost:5173（代理 /api → 8080）
```

演示账号（首次启动自动创建）：`admin/admin123`、`wangmgr/wang123`、`lisol/li123`、`zhangpm/zhang123`。

## 二、一键部署（Docker Compose）

```bash
cd deploy
cp ../backend/.env.example .env   # 按需修改 DB_PASSWORD / AI_PROVIDER 等
docker compose up -d --build      # mysql → backend → web
# 访问 http://localhost:8081
```

- 健康检查：`/healthz`（进程）、`/readyz`（含 MySQL）。AI 服务/配置异常**不影响**两者。
- 优雅停机：`docker compose down`（**不加 `-v`**，数据卷会被删除）。

## 三、发布与回滚

```bash
# 发布（镜像 tag = Git tag）
git tag -a v0.1.0 -m "演示版" && git push origin v0.1.0
cd deploy && docker compose build && TAG=v0.1.0 docker compose up -d

# 回滚（目标 <2 分钟）
docker compose down            # 不带 -v
TAG=<上一版> docker compose up -d
```

**重启前门禁**（重要）：

```sql
SELECT task_type, COUNT(*) FROM ai_task WHERE status IN ('pending','running') GROUP BY task_type;
```

- `running` 非 0：重启会把它们标记为 `INTERRUPTED_BY_RESTART`（可人工重试）——等跑完或知会业务；
- `pending` 非 0：安全（worker 按并发上限逐个取）。

重启后巡检：`SELECT COUNT(*) FROM ai_task WHERE status='running';` 必须 ≤ 并发上限（默认 2）。

## 四、备份与恢复

```bash
# 每日（示例 cron，注意 CRON_TZ）
0 2 * * * CRON_TZ=Asia/Shanghai docker exec mysql mysqldump -uroot -p"$DB_PASSWORD" --single-transaction sme_consultant | gzip > /backup/mysql_$(date +%F_%H%M%S).sql.gz
0 2 * * * rsync -a --delete /path/uploads/ /backup/uploads/     # 先 --dry-run 验证再启用 --delete
```

- 备份目录必须与数据分盘（或异机）；保留 30 天。
- 恢复演练：库 + uploads **一起恢复**后抽查企业状态推导与文件下载；
  只恢复库会导致状态大面积判低——那是演练做错，不是缺陷。

## 五、降级验证（发布后必做一次）

```bash
docker compose stop backend   # 模拟 AI 依赖故障可另起 mock 失败场景
```

预期：web 仍可访问登录页；backend 停止后 `/healthz` 不可达属于预期（演示单机）。
AI 网关故障模拟：把 `AI_PROVIDER` 指向不可达地址，重启 backend——
列表/看板/上传必须可用，AI 任务失败并显示可重试的错误（`AI_GEN_FAILED`），
`/healthz` 与 `/readyz` 仍为 200。

## 六、监控（最小集）

- 日志：`docker compose logs -f backend`（JSON 行含 request_id）。
- 磁盘水位：`df -h` uploads 卷；<20% 黄、<10% 红。
- 任务队列：`SELECT status, COUNT(*) FROM ai_task GROUP BY status;`
- 错误码分桶（日聚合建议）：按 `error_code` 统计，区分模型质量（`AI_OUTPUT_UNPARSABLE`）
  与基础设施（`AI_GEN_TIMEOUT`/`AI_QUEUE_FULL`）。

## 七、统一 Agent 入口运维

- 迁移：Flyway V2（`kb_document` / `kb_chunk` / `agent_run` / `agent_step` / `agent_memory`）+ **V3（`ai_task.agent_run_id`、`agent_artifact`）** 随启动自动执行。
- 入口：业务接口统一为 `/api/agent/**`；旧页面级接口（`/api/ai`、`/api/enterprise-projects`、`/api/dashboard`、`/api/kb`、`/api/policy-projects`、`/api/users`）已下线，访问返回 404 `RESOURCE_NOT_FOUND`（健康检查时不要再用旧路径探测）。
- 数据库巡检（`/readyz` 200 且 `db=true` 为正常；DB 不通返回 503 但进程不退出）：
  ```bash
  curl -fs http://localhost:18080/healthz && curl -fs http://localhost:18080/readyz
  ```
- 模型配置：`backend/config/models.yaml`（Compose 已挂载 `/app/config:ro`，`AI_CONFIG_FILE=/app/config/models.yaml`）；改模型/角色路由后重启 backend 生效；启动日志会打印脱敏后的路由表，配置非法会直接启动失败并给出原因。
- 健康检查与降级口径不变：AI 网关不可用只影响对话/生成（任务失败可在对话任务卡片点“重试”），`/healthz` 与 `/readyz` 仍为 200；对话接口本身不依赖 AI 才能返回会话/消息历史。
- 常用排查 SQL：
  ```sql
  SELECT id, conversation_id, status, error_code, steps_count, started_at, finished_at
  FROM agent_run ORDER BY id DESC LIMIT 10;
  SELECT run_id, seq, type, tool_name, success, latency_ms FROM agent_step WHERE run_id = ? ORDER BY seq;
  SELECT id, task_type, status, error_code, error_msg, agent_run_id FROM ai_task ORDER BY id DESC LIMIT 20;
  SELECT id, conversation_id, name, size_bytes FROM agent_artifact ORDER BY id DESC LIMIT 10;
  SELECT memory_key, CHAR_LENGTH(memory_value) FROM agent_memory WHERE conversation_id = ?;
  ```
- 磁盘水位：`uploads/` 现在同时保存对话附件（`conv{id}/…`）、企业环节文件（`ep{id}/…`）与报告改写产物，备份/容量估算需包含整个上传目录；`uploads/` 仍然不入 Git。
- 重启影响：重启会把 running 任务标记为 `INTERRUPTED_BY_RESTART`（可重试）；返回页面后点任务卡片“重试”即可，对话记录与运行轨迹不丢。
- 验证脚本：`python scripts/verify-agent.py`（需真实模型与启动后的后端；覆盖工具清单、知识库、看板、完整业务闭环与语音转写；`--quick` 只跑前 3 项，避免频繁触碰网关限流）。旧的 `scripts/e2e-demo.sh` 已随旧接口下线删除。
- 网关限流：`OpenAiCompatibleClient` 对 429/5xx 自动退避重试（3s/8s/15s，共 4 次尝试）；若仍失败，对话消息会显示“本次处理失败 + 重试按钮”（`AI_QUEUE_FULL`）。频繁限流时可在 `models.yaml` 换配额更高的模型或降低并发验证频率。
