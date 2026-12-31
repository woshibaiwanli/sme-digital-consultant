-- V1__init.sql：核心表与口径视图（MySQL 8 / H2 MySQL 模式兼容）
-- 约定：DATETIME 全部为本地时间 Asia/Shanghai（DEC-14）；状态由视图派生（DEC-1/3/11/13）。

CREATE TABLE sys_user (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  username      VARCHAR(50)  NOT NULL UNIQUE,
  password_hash VARCHAR(100) NOT NULL,
  display_name  VARCHAR(50)  NOT NULL,
  role          VARCHAR(30)  NOT NULL,          -- ADMIN / CUSTOMER_MANAGER / SOLUTION_MANAGER / PROJECT_MANAGER
  org_name      VARCHAR(100),
  enabled       BOOLEAN      NOT NULL DEFAULT TRUE,
  created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE policy_project (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  code        VARCHAR(50)  NOT NULL UNIQUE,
  name        VARCHAR(120) NOT NULL,
  type        VARCHAR(30)  NOT NULL DEFAULT '数转',
  region      VARCHAR(100),
  start_date  DATE,
  end_date    DATE,
  description VARCHAR(500),
  created_by  BIGINT,
  created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE enterprise (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  name          VARCHAR(120) NOT NULL,
  credit_code   VARCHAR(30),
  industry      VARCHAR(50),
  employee_count INT,
  annual_output VARCHAR(30),
  province      VARCHAR(30),
  city          VARCHAR(30),
  district      VARCHAR(30),
  address       VARCHAR(200),
  contact_name  VARCHAR(50),
  contact_phone VARCHAR(50),
  created_by    BIGINT,
  created_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE enterprise_project (
  id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
  enterprise_id       BIGINT NOT NULL,
  policy_project_id   BIGINT NOT NULL,
  survey_date         DATE,
  digital_stage       VARCHAR(30),
  willingness         VARCHAR(30),
  priority            VARCHAR(30),
  existing_system     VARCHAR(40),
  screening_conclusion VARCHAR(30),            -- INTERVIEW / PASS_ON / NULL
  diagnosis_level     VARCHAR(20),              -- 一级/二级/三级/四级/NULL
  created_by          BIGINT,
  created_at          TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_ep UNIQUE (enterprise_id, policy_project_id)
);

-- 统一环节文件表：状态与周期都从它派生（DEC-2/3/5）
CREATE TABLE stage_file (
  id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
  enterprise_project_id BIGINT NOT NULL,
  stage                 VARCHAR(20) NOT NULL,   -- screening / interview / solution / declaration
  kind                  VARCHAR(20) NOT NULL,   -- form / input / report / plan / draft / attachment / assistant
  source                VARCHAR(20) NOT NULL,   -- upload / generated
  file_name             VARCHAR(200) NOT NULL,
  mime                  VARCHAR(100),
  size_bytes            BIGINT NOT NULL DEFAULT 0,
  storage_key           VARCHAR(300) NOT NULL,
  version_no            INT NOT NULL DEFAULT 1,
  effective_at          TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  file_missing          BOOLEAN NOT NULL DEFAULT FALSE,
  participates_in_status BOOLEAN NOT NULL DEFAULT TRUE,
  missing_reason        VARCHAR(50),
  uploaded_by           BIGINT,
  created_at            TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_stage_file_ep ON stage_file (enterprise_project_id, stage, kind);

-- 评测得分记录（G2：带规则版本，同版本可复现）
CREATE TABLE survey_result (
  id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
  enterprise_project_id BIGINT NOT NULL,
  total_score           INT NOT NULL,
  level                 VARCHAR(20),
  rule_version          VARCHAR(20) NOT NULL,
  detail_json           TEXT,
  errors_json           TEXT,
  created_at            TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 异步任务（DEC-8）
CREATE TABLE ai_task (
  id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
  task_type             VARCHAR(40) NOT NULL,
  enterprise_project_id BIGINT,
  biz_ref               VARCHAR(100),
  status                VARCHAR(20) NOT NULL DEFAULT 'pending',  -- pending/running/succeeded/failed
  progress              INT NOT NULL DEFAULT 0,
  stage                 VARCHAR(20),
  error_code            VARCHAR(50),
  error_msg             VARCHAR(500),
  retryable             BOOLEAN NOT NULL DEFAULT FALSE,
  input_hash            VARCHAR(64),
  attempts              INT NOT NULL DEFAULT 0,
  result_json           TEXT,
  created_by            BIGINT,
  created_at            TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  started_at            TIMESTAMP,
  finished_at           TIMESTAMP
);
CREATE INDEX idx_task_status ON ai_task (status, id);

-- AI 助手会话（仅创建人可见；软删）
CREATE TABLE ai_conversation (
  id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
  enterprise_project_id BIGINT,
  owner_id              BIGINT NOT NULL,
  title                 VARCHAR(200),
  deleted               BOOLEAN NOT NULL DEFAULT FALSE,
  created_at            TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE ai_message (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  conversation_id BIGINT NOT NULL,
  role            VARCHAR(20) NOT NULL,      -- USER / ASSISTANT
  content         TEXT,
  task_id         BIGINT,
  file_ref        TEXT,                      -- JSON {key,name,size,mime}
  created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 生成快照（DEC-6：MVP 必落）
CREATE TABLE generation_snapshot (
  id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
  enterprise_project_id BIGINT NOT NULL,
  stage                 VARCHAR(20) NOT NULL,
  stage_file_id         BIGINT,
  prompt_version        VARCHAR(60),
  template_version      VARCHAR(120),
  model_name            VARCHAR(100),
  rule_version          VARCHAR(20),
  input_json            TEXT,
  created_by            BIGINT,
  created_at            TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE operation_log (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id     BIGINT,
  action      VARCHAR(50) NOT NULL,
  target_type VARCHAR(50),
  target_id   VARCHAR(64),
  detail      TEXT,
  created_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 当前有效版本视图：排序规则全库唯一（DEC-3/11/13，file_missing 过滤）
CREATE VIEW v_current_stage_file AS
SELECT t.* FROM (
  SELECT sf.*,
         ROW_NUMBER() OVER (
           PARTITION BY sf.enterprise_project_id, sf.stage, sf.kind
           ORDER BY sf.effective_at DESC,
                    CASE WHEN sf.source = 'upload' THEN 1 ELSE 0 END DESC,
                    sf.version_no DESC
         ) AS rn
  FROM stage_file sf
  WHERE sf.file_missing = FALSE
) t WHERE t.rn = 1;

-- 企业-项目状态视图：按最远完成环节倒序（DEC-1/2，qa 定稿口径）
CREATE VIEW v_ep_status AS
SELECT ep.id AS enterprise_project_id,
       CASE
         WHEN d.ep_id IS NOT NULL THEN 'DECLARED'
         WHEN s.ep_id IS NOT NULL THEN 'TO_DECLARATION'
         WHEN r.ep_id IS NOT NULL THEN 'TO_SOLUTION'
         WHEN c.ep_id IS NOT NULL THEN 'TO_INTERVIEW'
         ELSE 'TO_SCREENING'
       END AS status
FROM enterprise_project ep
LEFT JOIN (SELECT DISTINCT enterprise_project_id AS ep_id FROM v_current_stage_file WHERE stage = 'declaration') d ON d.ep_id = ep.id
LEFT JOIN (SELECT DISTINCT enterprise_project_id AS ep_id FROM v_current_stage_file WHERE stage = 'solution')  s ON s.ep_id = ep.id
LEFT JOIN (SELECT DISTINCT enterprise_project_id AS ep_id FROM v_current_stage_file WHERE stage = 'interview' AND kind = 'report') r ON r.ep_id = ep.id
LEFT JOIN (SELECT DISTINCT enterprise_project_id AS ep_id FROM v_current_stage_file WHERE stage = 'screening') c ON c.ep_id = ep.id;
