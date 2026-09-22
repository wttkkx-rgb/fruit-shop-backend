package com.itwangkai.exception;

import com.itwangkai.pojo.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 全局异常处理：业务异常统一返回 Result.error(消息)
 *
 * <p>⚠️ 数据库异常（{@link DataAccessException}）必须单独拦下，<b>不能</b>走
 * {@link #handleRuntimeException}：它的 message 是 MyBatis 拼的整段
 * SQL 语句 + mapper 文件绝对路径 + 库表结构，直接回给前端属于信息泄露，
 * 而且对用户毫无意义（前端只会显示成一句「操作失败，请稍后重试」）。
 * 这类异常只记日志，对外统一给一句可读文案 —— 需要精确提示时，
 * 由业务层先查再抛 {@link IllegalArgumentException}。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(DuplicateKeyException.class)
    public Result handleDuplicateKeyException(DuplicateKeyException exception) {
        log.warn("唯一约束冲突：{}", exception.getMessage());

        return Result.error("数据已存在，请检查是否重复提交");
    }

    @ExceptionHandler(DataAccessException.class)
    public Result handleDataAccessException(DataAccessException exception) {
        log.error("数据库异常", exception);

        return Result.error("数据库操作失败，请稍后重试");
    }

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
