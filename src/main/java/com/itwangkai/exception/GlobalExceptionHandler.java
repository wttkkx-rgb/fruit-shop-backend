package com.itwangkai.exception;

import com.itwangkai.pojo.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 全局异常处理：业务异常统一返回 Result.error(消息)
 *
 * <p>⚠️ 数据库异常（{@link DataAccessException}）必须单独拦下，<b>不能</b>走
 * {@link #handleRuntimeException}：它的 message 是 MyBatis 拼的整段
 * SQL 语句 + mapper 文件绝对路径 + 库表结构，直接回给前端属于信息泄露，
 * 而且对用户毫无意义（前端只会显示成一句「操作失败，请稍后重试」）。
 * 这类异常只记日志，对外统一给一句可读文案 —— 需要精确提示时，
 * 由业务层先查再抛 {@link IllegalArgumentException}。
 *
 * <p>⚠️ 「请求方法不支持」与「接口不存在」也必须单独拦下，否则会落进
 * {@link #handleException} 的通用兜底，返回 HTTP 200 + 「服务器内部错误」。
 * 那样有两个害处：① 调用方拿到 200 会以为请求被受理了；
 * ② 文案把「路径/方法写错」这种客户端问题伪装成服务端故障，排查时被带偏。
 * 正确语义是 405 / 404，见下面两个 handler。
 *
 * <p>关于 404 的生效条件：后端不提供任何静态资源，但 Spring 默认会注册一个
 * 匹配 {@code /**} 的 {@code ResourceHttpRequestHandler}。它会把「不存在的路径」
 * 也当成一个合法 handler 接走，于是登录拦截器先跑，把 404 伪装成
 * 「HTTP 200 + NOT_LOGIN」。因此需要同时关闭静态资源兜底映射
 * （{@code spring.web.resources.add-mappings=false}），
 * 不存在的路径才会真正抛出 {@link NoHandlerFoundException}。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    @ResponseStatus(HttpStatus.METHOD_NOT_ALLOWED)
    public Result handleMethodNotSupported(HttpRequestMethodNotSupportedException exception) {
        log.warn("请求方法不被支持：method={} 支持的方法={}",
                exception.getMethod(), exception.getSupportedHttpMethods());

        return Result.error("请求方法不被支持：" + exception.getMethod() + " 请求无法访问该接口");
    }

    /**
     * 接口不存在。
     *
     * <p>两个异常都指向「没有任何 Controller 匹配这个路径」：
     * {@link NoHandlerFoundException} 是关闭静态资源兜底后的正常路径，
     * {@link NoResourceFoundException} 是兜底尚未关闭（例如别的 profile）
     * 时静态资源处理器抛出的，一起兜住，避免又退回 200。
     */
    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Result handleNotFound(Exception exception) {
        log.warn("接口不存在：{}", exception.getMessage());

        return Result.error("接口不存在，请检查请求地址是否正确");
    }

    /**
     * 请求参数 / 请求体格式错误。
     *
     * <p>这两个异常的 message 都是 Spring 内部文案，含
     * {@code java.lang.Integer}、{@code CustomerController.updateProfile(...)}
     * 这类类名与方法签名。它们本身是 {@link RuntimeException} 的子类，
     * 若不单独拦下会落进 {@link #handleRuntimeException} 被原样透传给前端 ——
     * 既是信息泄露，对用户也完全不可读。
     *
     * <p>语义上属于客户端问题，返回 400 而不是 200。
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result handleArgumentTypeMismatch(MethodArgumentTypeMismatchException exception) {
        log.warn("参数类型不匹配：name={} value={} requiredType={}",
                exception.getName(), exception.getValue(),
                exception.getRequiredType() == null
                        ? null : exception.getRequiredType().getSimpleName());

        return Result.error("参数 " + exception.getName()
                + " 格式不正确" + typeHint(exception.getRequiredType()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result handleMessageNotReadable(HttpMessageNotReadableException exception) {
        log.warn("请求体解析失败：{}", exception.getMessage());

        return Result.error("请求体格式不正确，请检查提交的数据是否为合法 JSON");
    }

    private static String typeHint(Class<?> requiredType) {
        if (requiredType == null) {
            return "";
        }

        return switch (requiredType.getSimpleName()) {
            case "Integer", "Long", "Short", "Byte", "Double", "Float", "BigDecimal" -> "，应为数字";
            case "Boolean" -> "，应为 true 或 false";
            case "LocalDate", "LocalDateTime" -> "，应为合法的日期时间";
            default -> "";
        };
    }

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
