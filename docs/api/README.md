# 统一 Agent API（v1）

所有业务操作均通过 `/api/agent/**` 完成；认证与健康检查除外。
请求/响应为 JSON（上传为 `multipart/form-data`），同源 Cookie 会话 + CSRF（非 GET 请求需带 `X-XSRF-TOKEN` 请求头，值来自 `XSRF-TOKEN` Cookie）。
统一错误响应：`{ code, message, detail, requestId, retryable }`（见 `docs/error-codes.yaml`）。

## 认证与健康

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/auth/login` | `{username, password}` → `{username, displayName, role, orgName}` |
| POST | `/api/auth/logout` | 退出登录（销毁会话） |
| GET | `/api/auth/me` | 当前登录用户；未登录 401 `AUTH_UNAUTHENTICATED` |
| GET | `/healthz` | 进程存活（Docker healthcheck） |
| GET | `/readyz` | 就绪检查（含 MySQL `SELECT 1`；DB 不通 503 `{status:"DEGRADED",db:false}`，进程不退出） |

## 会话与消息

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/agent/conversations` | 当前用户的会话列表（时间倒序，软删除不显示） |
| POST | `/api/agent/conversations` | 新建会话，body 可空或 `{title?}` → `{id}` |
| DELETE | `/api/agent/conversations/{id}` | 删除会话（仅创建人；只清对话记录，文件与任务保留） |
| GET | `/api/agent/conversations/{id}/messages` | 消息列表（见下） |
| POST | `/api/agent/conversations/{id}/messages` | 发送消息 `{content}` → `{messageId, replyId, taskId, runId}`；空内容 400 `PARAM_INVALID` |
| POST | `/api/agent/conversations/{id}/attachments` | 上传附件（multipart 字段 `file`）→ `{messageId, attachmentId, name, ext, size}`；格式/大小不合规 400 |
| GET | `/api/agent/messages/{messageId}/file` | 下载对话附件（仅会话创建人） |

### 消息对象（每条）

```json
{
  "id": 12, "role": "USER | ASSISTANT", "content": "…", "createdAt": "2026-12-31T20:00:00",
  "fileRef": { "name": "样例A-初筛调研表.docx", "size": 7200, "ext": "docx", "audio": false },
  "task": { "id": 30, "taskType": "AGENT_RUN", "enterpriseProjectId": null, "status": "pending|running|succeeded|failed",
            "progress": 30, "stage": "智能体推理中", "errorCode": null, "errorMsg": null, "retryable": false,
            "createdAt": "…", "startedAt": "…", "finishedAt": "…" },
  "run": {
    "runId": 21, "status": "SUCCEEDED", "errorCode": null, "errorMsg": null, "stepsCount": 7,
    "modelId": "qwen-flash/qwen-flash-2025-07-28", "startedAt": "…", "finishedAt": "…",
    "artifacts": [ { "id": 1, "name": "报告-修改后-诊断报告-….docx", "mime": "…wordprocessingml.document",
                     "sizeBytes": 7471, "createdAt": "…" } ],
    "tasks": [ { "id": 34, "taskType": "REPORT_GENERATE", "enterpriseProjectId": 3,
                 "status": "succeeded", "progress": 100, "stage": "记录快照",
                 "errorCode": null, "errorMsg": null, "retryable": null,
                 "result": { "fileId": 11, "level": "一级", "fileName": "诊断报告-….docx" } } ]
  }
}
```

- `run.tasks` 为本次智能体运行通过工具提交的后台任务（同类型同企业仅返回最新一条；疑似重试后的最新任务）；
- 附件消息的 `fileRef` 不含内部 `storageKey`；`attachmentId` 即消息 `id`；
- 前端只需在存在 `task.status∈{pending,running}` 或 `run.tasks[].status∈{pending,running}` 时轮询本接口。

## 运行轨迹 / 任务

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/agent/runs/by-task/{taskId}` | 按会话消息上的 `task.id` 取推理轨迹 |
| GET | `/api/agent/runs/{runId}` | 按运行 id 取轨迹 |
| GET | `/api/agent/tasks/{id}` | 查询任务（仅任务归属用户；否则 403） |
| POST | `/api/agent/tasks/{id}/retry` | 重试失败且可重试任务 → `{taskId}`（新任务；`AGENT_RUN` 重试会重置运行与占位消息） |
| GET | `/api/agent/tools` | 工具清单 `[{name, description, argsSpec}]` |

轨迹响应：`{ run, steps[], artifacts[], tasks[] }`；`steps[]` 含 `seq, type(THOUGHT/ACTION/OBSERVATION/FINAL/ERROR), thought, toolName, toolArgs, observation, success, latencyMs, createdAt`。

## 文件与产物

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/agent/files/{fileId}/download` | 下载企业环节文件（报告/方案/申报书/附件/初筛表/评测表） |
| GET | `/api/agent/files/{fileId}/preview` | 预览（按 MIME 返回；docx 由前端渲染） |
| GET | `/api/agent/artifacts/{id}/download` | 下载会话产物（报告改写稿等；仅会话创建人） |
| GET | `/api/agent/artifacts/{id}/preview` | 预览会话产物 |

## 旧接口说明

页面的旧接口（`/api/ai/**`、`/api/enterprise-projects/**`、`/api/dashboard/**`、`/api/kb/**`、`/api/policy-projects`、`/api/users`）已全部删除，访问返回 `404 RESOURCE_NOT_FOUND`。
业务能力请通过会话消息由智能体调用工具完成（能力清单见 `docs/03-Agent架构说明.md` §4）。
