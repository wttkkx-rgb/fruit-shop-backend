package com.itwangkai.exception;

import com.itwangkai.pojo.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 全局异常处理：业务异常统一返回 Result.error(消息)
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(RuntimeException.class)
    public Result handleRuntimeException(RuntimeException exception) {
        log.warn("业务异常：{}", exception.getMessage());

        return Result.error(exception.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public Result handleException(Exception exception) {
        log.error("系统异常", exception);

        return Result.error("服务器内部错误，请稍后重试");
    }
}
