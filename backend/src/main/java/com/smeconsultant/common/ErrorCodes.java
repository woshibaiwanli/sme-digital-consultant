package com.smeconsultant.common;

import java.util.Map;

/**
 * 统一错误码（接口契约附件，与 docs/error-codes.yaml 同步维护）。
 * 命名与 HTTP 状态映射集中在此，前端按 code 渲染文案与行动按钮。
 */
public final class ErrorCodes {

    private ErrorCodes() {}

    // ---- 认证与权限 ----
    public static final String AUTH_UNAUTHENTICATED = "AUTH_UNAUTHENTICATED";   // 401
    public static final String AUTH_LOGIN_FAILED = "AUTH_LOGIN_FAILED";         // 401
    public static final String AUTH_NO_PERMISSION = "AUTH_NO_PERMISSION";       // 403

    // ---- 参数 ----
    public static final String PARAM_INVALID = "PARAM_INVALID";                 // 400
    public static final String RESOURCE_NOT_FOUND = "RESOURCE_NOT_FOUND";       // 404
    public static final String METHOD_NOT_ALLOWED = "METHOD_NOT_ALLOWED";       // 405

    // ---- 文件 ----
    public static final String FILE_FORMAT_UNSUPPORTED = "FILE_FORMAT_UNSUPPORTED"; // 400
    public static final String FILE_SIZE_EXCEEDED = "FILE_SIZE_EXCEEDED";           // 400
    public static final String FILE_COUNT_EXCEEDED = "FILE_COUNT_EXCEEDED";         // 400
    public static final String FILE_EMPTY = "FILE_EMPTY";                           // 400
    public static final String FILE_PARSE_FAILED = "FILE_PARSE_FAILED";             // 422
    public static final String FILE_NOT_FOUND = "FILE_NOT_FOUND";                   // 404

    // ---- 流程与校验 ----
    public static final String STAGE_PREREQ_UNMET = "STAGE_PREREQ_UNMET";           // 400
    public static final String SCREENING_NOT_FOR_INTERVIEW = "SCREENING_NOT_FOR_INTERVIEW"; // 400
    public static final String DIAGNOSIS_MISSING = "DIAGNOSIS_MISSING";             // 400 detail.reason=NO_REPORT|LEVEL_UNKNOWN
    public static final String DIAGNOSIS_LEVEL_GTE_2 = "DIAGNOSIS_LEVEL_GTE_2";     // 400
    public static final String CREDIT_CODE_REQUIRED = "CREDIT_CODE_REQUIRED";       // 400
    public static final String DATE_RANGE_EXCEEDED = "DATE_RANGE_EXCEEDED";         // 400
    public static final String AI_EXTRACT_INVALID = "AI_EXTRACT_INVALID";           // 422
    public static final String SCORING_FAILED = "SCORING_FAILED";                   // 422

    // ---- AI / 任务 ----
    public static final String AI_GEN_FAILED = "AI_GEN_FAILED";                     // 502
    public static final String AI_GEN_TIMEOUT = "AI_GEN_TIMEOUT";                   // 504
    public static final String AI_OUTPUT_UNPARSABLE = "AI_OUTPUT_UNPARSABLE";       // 502
    public static final String AI_SCOPE_UNSUPPORTED = "AI_SCOPE_UNSUPPORTED";       // 200（会话语义，不走 toast）
    public static final String AI_QUEUE_FULL = "AI_QUEUE_FULL";                     // 429
    public static final String ASR_FAILED = "ASR_FAILED";                           // 422
    public static final String TASK_NOT_FOUND = "TASK_NOT_FOUND";                   // 404
    public static final String TASK_NOT_RETRYABLE = "TASK_NOT_RETRYABLE";           // 400
    public static final String TASK_RUNNING = "TASK_RUNNING";                       // 409
    public static final String INTERRUPTED_BY_RESTART = "INTERRUPTED_BY_RESTART";   // 任务态标记
    public static final String AGENT_MAX_STEPS_EXCEEDED = "AGENT_MAX_STEPS_EXCEEDED"; // 智能体达到最大推理步数（运行状态标记）
    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";                   // 500

    private static final Map<String, Integer> HTTP = Map.ofEntries(
            Map.entry(AUTH_UNAUTHENTICATED, 401),
            Map.entry(AUTH_LOGIN_FAILED, 401),
            Map.entry(AUTH_NO_PERMISSION, 403),
            Map.entry(PARAM_INVALID, 400),
            Map.entry(RESOURCE_NOT_FOUND, 404),
            Map.entry(METHOD_NOT_ALLOWED, 405),
            Map.entry(FILE_FORMAT_UNSUPPORTED, 400),
            Map.entry(FILE_SIZE_EXCEEDED, 400),
            Map.entry(FILE_COUNT_EXCEEDED, 400),
            Map.entry(FILE_EMPTY, 400),
            Map.entry(FILE_PARSE_FAILED, 422),
            Map.entry(FILE_NOT_FOUND, 404),
            Map.entry(STAGE_PREREQ_UNMET, 400),
            Map.entry(SCREENING_NOT_FOR_INTERVIEW, 400),
            Map.entry(DIAGNOSIS_MISSING, 400),
            Map.entry(DIAGNOSIS_LEVEL_GTE_2, 400),
            Map.entry(CREDIT_CODE_REQUIRED, 400),
            Map.entry(DATE_RANGE_EXCEEDED, 400),
            Map.entry(AI_EXTRACT_INVALID, 422),
            Map.entry(SCORING_FAILED, 422),
            Map.entry(AI_GEN_FAILED, 502),
            Map.entry(AI_GEN_TIMEOUT, 504),
            Map.entry(AI_OUTPUT_UNPARSABLE, 502),
            Map.entry(AI_SCOPE_UNSUPPORTED, 200),
            Map.entry(AI_QUEUE_FULL, 429),
            Map.entry(ASR_FAILED, 422),
            Map.entry(TASK_NOT_FOUND, 404),
            Map.entry(TASK_NOT_RETRYABLE, 400),
            Map.entry(TASK_RUNNING, 409),
            Map.entry(INTERNAL_ERROR, 500)
    );

    public static int httpStatusOf(String code) {
        return HTTP.getOrDefault(code, 500);
    }

    /** 默认是否可重试（后端下发 retryable，前端不得自行推断）。 */
    public static boolean retryableByDefault(String code) {
        return switch (code) {
            case AI_GEN_FAILED, AI_GEN_TIMEOUT, AI_OUTPUT_UNPARSABLE, AI_QUEUE_FULL,
                 ASR_FAILED, SCORING_FAILED, INTERRUPTED_BY_RESTART -> true;
            default -> false;
        };
    }
}
