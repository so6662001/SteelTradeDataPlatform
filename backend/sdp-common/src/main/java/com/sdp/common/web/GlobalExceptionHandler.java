package com.sdp.common.web;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.sdp.common.api.ApiResponse;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCategory;
import com.sdp.common.error.ErrorCode;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MissingRequestValueException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

/**
 * 统一的异常处理：所有出错的响应都是统一结构，对外的提示不带内部细节。
 *
 * <p>参数校验失败时只说是哪个字段，不回显字段的值。没预料到的异常对外只说“平台内部错误”，细节进日志。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static final Set<String> REQUIRED_CONSTRAINTS = Set.of(
            NotNull.class.getSimpleName(), NotBlank.class.getSimpleName(), NotEmpty.class.getSimpleName());

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiResponse<Void>> handleBiz(BizException e) {
        ErrorCode errorCode = e.errorCode();
        if (errorCode.category() == ErrorCategory.INTERNAL) {
            // 平台内部的错误，对外只用错误码自带的提示，异常里写的细节只进日志
            log.error("业务异常 code={}", errorCode.code(), e);
            return respond(errorCode, errorCode.message());
        }
        log.info("业务异常 code={} message={}", errorCode.code(), e.getMessage());
        return respond(errorCode, e.getMessage());
    }

    /** 请求体或表单对象的校验失败。 */
    @ExceptionHandler(BindException.class)
    public ResponseEntity<ApiResponse<Void>> handleBind(BindException e) {
        Set<String> missing = new LinkedHashSet<>();
        Set<String> invalid = new LinkedHashSet<>();
        for (FieldError error : e.getFieldErrors()) {
            (isRequiredConstraint(error.getCode()) ? missing : invalid).add(error.getField());
        }
        e.getGlobalErrors().forEach(error -> invalid.add(error.getObjectName()));
        return respondValidation(missing, invalid);
    }

    /** 方法参数（查询参数、路径参数、请求头）的校验失败。 */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodValidation(HandlerMethodValidationException e) {
        Set<String> missing = new LinkedHashSet<>();
        Set<String> invalid = new LinkedHashSet<>();
        e.getParameterValidationResults().forEach(result -> {
            String name = result.getMethodParameter().getParameterName();
            for (MessageSourceResolvable error : result.getResolvableErrors()) {
                if (error instanceof FieldError fieldError) {
                    (isRequiredConstraint(fieldError.getCode()) ? missing : invalid).add(fieldError.getField());
                } else {
                    String[] codes = error.getCodes();
                    String constraint = codes == null || codes.length == 0 ? null : codes[codes.length - 1];
                    (isRequiredConstraint(constraint) ? missing : invalid).add(name);
                }
            }
        });
        return respondValidation(missing, invalid);
    }

    /** 服务层方法上的校验失败。 */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraintViolation(ConstraintViolationException e) {
        Set<String> missing = new LinkedHashSet<>();
        Set<String> invalid = new LinkedHashSet<>();
        for (ConstraintViolation<?> violation : e.getConstraintViolations()) {
            String path = violation.getPropertyPath().toString();
            String field = path.substring(path.lastIndexOf('.') + 1);
            String constraint = violation.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName();
            (isRequiredConstraint(constraint) ? missing : invalid).add(field);
        }
        return respondValidation(missing, invalid);
    }

    @ExceptionHandler(MissingRequestValueException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingValue(MissingRequestValueException e) {
        return respond(CommonErrorCode.REQUIRED_FIELD_MISSING, CommonErrorCode.REQUIRED_FIELD_MISSING.message());
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingParameter(MissingServletRequestParameterException e) {
        return respond(CommonErrorCode.REQUIRED_FIELD_MISSING,
                CommonErrorCode.REQUIRED_FIELD_MISSING.message() + "：" + e.getParameterName());
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingPart(MissingServletRequestPartException e) {
        return respond(CommonErrorCode.REQUIRED_FIELD_MISSING,
                CommonErrorCode.REQUIRED_FIELD_MISSING.message() + "：" + e.getRequestPartName());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return respond(CommonErrorCode.INVALID_FIELD_FORMAT,
                CommonErrorCode.INVALID_FIELD_FORMAT.message() + "：" + e.getName());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotReadable(HttpMessageNotReadableException e) {
        Throwable cause = e.getCause();
        if (cause instanceof JsonMappingException mapping) {
            // JSON 本身合法，但某个字段的类型对不上。只说字段路径，不回显取值
            String path = mapping.getPath().stream()
                    .map(ref -> ref.getFieldName() != null ? ref.getFieldName() : "[" + ref.getIndex() + "]")
                    .collect(Collectors.joining("."));
            String message = CommonErrorCode.INVALID_FIELD_FORMAT.message() + (path.isEmpty() ? "" : "：" + path);
            return respond(CommonErrorCode.INVALID_FIELD_FORMAT, message);
        }
        return respond(CommonErrorCode.MALFORMED_JSON, CommonErrorCode.MALFORMED_JSON.message());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleOthers(Exception e) {
        // Spring 自己的请求处理异常（地址不存在、方法不支持、内容类型不支持等）自带 HTTP 状态
        if (e instanceof ErrorResponse errorResponse) {
            int status = errorResponse.getStatusCode().value();
            ErrorCode errorCode = HttpStatusMapping.errorCodeOf(status);
            if (status >= 500) {
                log.error("请求处理出错 status={}", status, e);
            }
            return ResponseEntity.status(status).body(ApiResponse.error(errorCode));
        }
        log.error("没有预料到的异常", e);
        return respond(CommonErrorCode.INTERNAL_ERROR, CommonErrorCode.INTERNAL_ERROR.message());
    }

    private static boolean isRequiredConstraint(String constraint) {
        return constraint != null && REQUIRED_CONSTRAINTS.contains(constraint);
    }

    private static ResponseEntity<ApiResponse<Void>> respondValidation(Set<String> missing, Set<String> invalid) {
        if (!missing.isEmpty()) {
            return respond(CommonErrorCode.REQUIRED_FIELD_MISSING,
                    CommonErrorCode.REQUIRED_FIELD_MISSING.message() + "：" + String.join("、", missing));
        }
        String fields = invalid.isEmpty() ? "" : "：" + String.join("、", invalid);
        return respond(CommonErrorCode.INVALID_FIELD_FORMAT, CommonErrorCode.INVALID_FIELD_FORMAT.message() + fields);
    }

    private static ResponseEntity<ApiResponse<Void>> respond(ErrorCode errorCode, String message) {
        return ResponseEntity.status(errorCode.httpStatus()).body(ApiResponse.error(errorCode, message));
    }
}
