package com.smeconsultant.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.util.Map;

/**
 * 统一错误响应体：{code, message, detail, requestId, retryable}。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    public record ApiError(String code, String message, Object detail, String requestId, boolean retryable) {}

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiError> biz(BizException ex, jakarta.servlet.http.HttpServletRequest req) {
        int status = ErrorCodes.httpStatusOf(ex.code());
        boolean retryable = ex.retryableOverride() != null
                ? ex.retryableOverride()
                : ErrorCodes.retryableByDefault(ex.code());
        String requestId = String.valueOf(req.getAttribute(RequestIdFilter.ATTR));
        if (status >= 500) {
            log.error("biz error code={} msg={}", ex.code(), ex.getMessage(), ex);
        } else {
            log.warn("biz error code={} msg={} detail={}", ex.code(), ex.getMessage(), ex.detail());
        }
        return ResponseEntity.status(HttpStatus.valueOf(status))
                .body(new ApiError(ex.code(), ex.getMessage(), ex.detail(), requestId, retryable));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiError> tooLarge(MaxUploadSizeExceededException ex, jakarta.servlet.http.HttpServletRequest req) {
        return ResponseEntity.status(400)
                .body(new ApiError(ErrorCodes.FILE_SIZE_EXCEEDED, "文件大小超过限制，请检查后重新上传",
                        null, String.valueOf(req.getAttribute(RequestIdFilter.ATTR)), false));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> invalid(MethodArgumentNotValidException ex, jakarta.servlet.http.HttpServletRequest req) {
        String msg = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> e.getField() + ": " + e.getDefaultMessage())
                .findFirst().orElse("参数不合法");
        return ResponseEntity.status(400)
                .body(new ApiError(ErrorCodes.INTERNAL_ERROR, msg, null,
                        String.valueOf(req.getAttribute(RequestIdFilter.ATTR)), false));
    }

    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    public ResponseEntity<ApiError> denied(Exception ex, jakarta.servlet.http.HttpServletRequest req) {
        return ResponseEntity.status(403)
                .body(new ApiError(ErrorCodes.AUTH_NO_PERMISSION, "没有执行该操作的权限",
                        null, String.valueOf(req.getAttribute(RequestIdFilter.ATTR)), false));
    }

    @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
    public ResponseEntity<ApiError> notFound(Exception ex, jakarta.servlet.http.HttpServletRequest req) {
        return ResponseEntity.status(404)
                .body(new ApiError(ErrorCodes.RESOURCE_NOT_FOUND, "接口或资源不存在",
                        null, String.valueOf(req.getAttribute(RequestIdFilter.ATTR)), false));
    }

    @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiError> methodNotAllowed(Exception ex, jakarta.servlet.http.HttpServletRequest req) {
        return ResponseEntity.status(405)
                .body(new ApiError(ErrorCodes.METHOD_NOT_ALLOWED, "请求方法不支持",
                        null, String.valueOf(req.getAttribute(RequestIdFilter.ATTR)), false));
    }

    @ExceptionHandler({org.springframework.http.converter.HttpMessageNotReadableException.class,
            org.springframework.web.bind.MissingServletRequestParameterException.class,
            org.springframework.web.multipart.support.MissingServletRequestPartException.class})
    public ResponseEntity<ApiError> badRequest(Exception ex, jakarta.servlet.http.HttpServletRequest req) {
        return ResponseEntity.status(400)
                .body(new ApiError(ErrorCodes.PARAM_INVALID, "请求参数或请求体格式不正确",
                        null, String.valueOf(req.getAttribute(RequestIdFilter.ATTR)), false));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> any(Exception ex, jakarta.servlet.http.HttpServletRequest req) {
        String requestId = String.valueOf(req.getAttribute(RequestIdFilter.ATTR));
        log.error("unhandled error requestId={}", requestId, ex);
        return ResponseEntity.status(500)
                .body(new ApiError(ErrorCodes.INTERNAL_ERROR, "服务内部错误，请稍后重试；如持续出现请联系管理员并提供 request_id",
                        Map.of("requestId", requestId), requestId, false));
    }
}
