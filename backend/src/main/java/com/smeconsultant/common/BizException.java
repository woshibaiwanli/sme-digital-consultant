package com.smeconsultant.common;

/**
 * 业务异常：携带错误码与 detail（detail 用于前端按 reason/占位符渲染文案）。
 */
public class BizException extends RuntimeException {

    private final String code;
    private final Object detail;
    private final Boolean retryable;

    public BizException(String code, String message) {
        this(code, message, null, null);
    }

    public BizException(String code, String message, Object detail) {
        this(code, message, detail, null);
    }

    public BizException(String code, String message, Object detail, Boolean retryable) {
        super(message);
        this.code = code;
        this.detail = detail;
        this.retryable = retryable;
    }

    public String code() {
        return code;
    }

    public Object detail() {
        return detail;
    }

    public Boolean retryableOverride() {
        return retryable;
    }
}
