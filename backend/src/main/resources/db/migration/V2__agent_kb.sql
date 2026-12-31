-- V2__agent_kb.sql：知识库 + 智能体（ReAct 运行/步骤/会话记忆）
-- 原则：所有状态落库（不使用内存模拟），可审计、可回看、可重试。

-- ============ 知识库 ============
CREATE TABLE kb_document (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  title       VARCHAR(200) NOT NULL,
  category    VARCHAR(50),
  source      VARCHAR(20)  NOT NULL DEFAULT 'TEXT',   -- TEXT / FILE
  file_name   VARCHAR(200),
  mime        VARCHAR(100),
  size_bytes  BIGINT       NOT NULL DEFAULT 0,
  storage_key VARCHAR(300),
  status      VARCHAR(20)  NOT NULL DEFAULT 'READY',  -- READY / FAILED
  chunk_count INT          NOT NULL DEFAULT 0,
  created_by  BIGINT,
  created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE kb_chunk (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  document_id BIGINT       NOT NULL,
  seq         INT          NOT NULL,
  content     TEXT         NOT NULL,
  char_count  INT          NOT NULL DEFAULT 0,
  created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_kb_chunk_doc ON kb_chunk (document_id);

-- ============ 智能体（ReAct） ============
CREATE TABLE agent_run (
  id                BIGINT AUTO_INCREMENT PRIMARY KEY,
  conversation_id   BIGINT,
  reply_message_id  BIGINT,                 -- 会话里对应的助手占位消息（完成后回填答案）
  task_id           BIGINT,                 -- 当前执行的 ai_task（重试时更新为新任务）
  user_id           BIGINT,
  question          TEXT      NOT NULL,
  status            VARCHAR(20) NOT NULL DEFAULT 'PENDING',  -- PENDING/RUNNING/SUCCEEDED/FAILED/MAX_STEPS
  answer            TEXT,
  error_code        VARCHAR(50),
  error_msg         VARCHAR(500),
  steps_count       INT       NOT NULL DEFAULT 0,
  max_steps         INT       NOT NULL DEFAULT 5,
  model_id          VARCHAR(100),
  total_tokens      INT,
  started_at        TIMESTAMP,
  finished_at       TIMESTAMP,
  created_at        TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_agent_run_task ON agent_run (task_id);
CREATE INDEX idx_agent_run_conv ON agent_run (conversation_id);

CREATE TABLE agent_step (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  run_id      BIGINT      NOT NULL,
  seq         INT         NOT NULL,
  type        VARCHAR(20) NOT NULL,   -- THOUGHT / ACTION / OBSERVATION / FINAL / ERROR
  thought     TEXT,
  tool_name   VARCHAR(60),
  tool_args   TEXT,
  observation TEXT,
  success     BOOLEAN,
  latency_ms  BIGINT,
  created_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_agent_step_run ON agent_step (run_id, seq);

CREATE TABLE agent_memory (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  conversation_id BIGINT      NOT NULL,
  memory_key      VARCHAR(50) NOT NULL,
  memory_value    TEXT        NOT NULL,
  updated_at      TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_agent_memory UNIQUE (conversation_id, memory_key)
);
