package com.itwangkai.exception;

import com.itwangkai.pojo.Result;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 全局异常处理的「状态码 + 文案」契约回归。
 *
 * <p>背景：这两类异常原先没有专门 handler，会落进 {@code Exception.class} 的兜底，
 * 返回 <b>HTTP 200 + 「服务器内部错误」</b>。后果是
 * ① 调用方拿到 200 以为请求被受理；
 * ② 「路径写错 / 方法用错」这种客户端问题被伪装成服务端故障，排查方向被带偏。
 *
 * <p>本类钉死三件事：
 * <ul>
 *   <li>HTTP 状态码必须是 405 / 404，不能再是 200（从 {@code @ResponseStatus} 读，不靠人工检查）</li>
 *   <li>响应体仍是 {@code Result} 契约（{@code code}/{@code msg}），
 *       前端 {@code request.js} 只看 {@code code} 不看状态码，Body 变了才会真的坏</li>
 *   <li>这两类异常必须被<b>专门</b>的 handler 接住，不能落进通用兜底</li>
 * </ul>
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private static HttpStatus responseStatusOf(String methodName, Class<?>... parameterTypes) throws Exception {
        ResponseStatus annotation = GlobalExceptionHandler.class
                .getMethod(methodName, parameterTypes)
                .getAnnotation(ResponseStatus.class);

        assertNotNull(annotation, methodName + " 缺少 @ResponseStatus，状态码会退回 200");

        return annotation.value();
    }

    private static boolean handles(Class<?> exceptionType) throws Exception {
        return Arrays.stream(GlobalExceptionHandler.class.getMethods())
                .filter(m -> m.isAnnotationPresent(ExceptionHandler.class))
                .flatMap(m -> Arrays.stream(m.getAnnotation(ExceptionHandler.class).value()))
                .anyMatch(t -> t.equals(exceptionType));
    }

    // ---------- 请求方法不支持：405 ----------

    @Test
    void 请求方法不支持返回405而不是200() throws Exception {
        assertEquals(HttpStatus.METHOD_NOT_ALLOWED,
                responseStatusOf("handleMethodNotSupported", HttpRequestMethodNotSupportedException.class));
    }

    @Test
    void 请求方法不支持的文案带上是哪个方法() {
        Result result = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("GET"));

        assertEquals(0, result.getCode());
        assertTrue(result.getMsg().contains("请求方法不被支持"), result.getMsg());
        assertTrue(result.getMsg().contains("GET"), "文案要说清是哪个方法不被接受：" + result.getMsg());
        // 不能再说「服务器内部错误」——那会让人以为服务端崩了
        assertFalse(result.getMsg().contains("服务器内部错误"), result.getMsg());
    }

    @Test
    void 方法不支持异常被专门的handler接住而不是通用兜底() throws Exception {
        assertTrue(handles(HttpRequestMethodNotSupportedException.class));
    }

    // ---------- 接口不存在：404 ----------

    @Test
    void 接口不存在返回404而不是200() throws Exception {
        assertEquals(HttpStatus.NOT_FOUND,
                responseStatusOf("handleNotFound", Exception.class));
    }

    @Test
    void 没有匹配到处理器时返回接口不存在() {
        Result result = handler.handleNotFound(
                new NoHandlerFoundException("GET", "/nope", new HttpHeaders()));

        assertEquals(0, result.getCode());
        assertTrue(result.getMsg().contains("接口不存在"), result.getMsg());
        assertFalse(result.getMsg().contains("服务器内部错误"), result.getMsg());
    }

    @Test
    void 静态资源没找到时同样返回接口不存在() {
        // 兜底映射尚未关闭的场景（例如换 profile）也不能退回 200
        Result result = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "/nope", "No static resource nope"));

        assertEquals(0, result.getCode());
        assertTrue(result.getMsg().contains("接口不存在"), result.getMsg());
    }

    @Test
    void 接口不存在与请求方法不支持都不会被通用兜底抢走() throws Exception {
        assertTrue(handles(NoHandlerFoundException.class));
        assertTrue(handles(NoResourceFoundException.class));
        // 通用兜底仍然在，用来接住真正未预期的异常
        assertTrue(handles(Exception.class));
    }

    // ---------- 参数 / 请求体格式错误：400 ----------

    @Test
    void 参数类型不匹配返回400而不是200() throws Exception {
        assertEquals(HttpStatus.BAD_REQUEST,
                responseStatusOf("handleArgumentTypeMismatch",
                        MethodArgumentTypeMismatchException.class));
    }

    @Test
    void 参数类型不匹配的文案要说清是哪个参数且不泄露类名() {
        Result result = handler.handleArgumentTypeMismatch(
                new MethodArgumentTypeMismatchException("abc", Integer.class, "page", null, null));

        assertEquals(0, result.getCode());
        assertTrue(result.getMsg().contains("page"), "文案要说清是哪个参数：" + result.getMsg());
        assertTrue(result.getMsg().contains("数字"), "文案要提示期望的类型：" + result.getMsg());

        // Spring 原始文案长这样：
        // Method parameter 'page': Failed to convert value of type 'java.lang.String'
        // to required type 'java.lang.Integer'
        assertFalse(result.getMsg().contains("java.lang"),
                "不能把类名回给前端：" + result.getMsg());
        assertFalse(result.getMsg().contains("Failed to convert"),
                "不能把 Spring 原文回给前端：" + result.getMsg());
        assertFalse(result.getMsg().contains("For input string"),
                "不能把 Spring 原文回给前端：" + result.getMsg());
    }

    @Test
    void 请求体解析失败返回400且不泄露原文() throws Exception {
        assertEquals(HttpStatus.BAD_REQUEST,
                responseStatusOf("handleMessageNotReadable",
                        HttpMessageNotReadableException.class));

        Result result = handler.handleMessageNotReadable(
                new HttpMessageNotReadableException("JSON parse error: Unexpected character",
                        new EmptyHttpInputMessage()));

        assertEquals(0, result.getCode());
        assertFalse(result.getMsg().contains("JSON parse error"), result.getMsg());
        assertFalse(result.getMsg().contains("JsonToken"), result.getMsg());
        assertTrue(result.getMsg().contains("请求体"), result.getMsg());
    }

    @Test
    void 参数格式异常被专门的handler接住而不是通用兜底() throws Exception {
        // 这两个异常都是 RuntimeException 的子类，没有专门 handler 就会被
        // handleRuntimeException 的 getMessage() 原样透传
        assertTrue(handles(MethodArgumentTypeMismatchException.class));
        assertTrue(handles(HttpMessageNotReadableException.class));
    }

    /** 只为构造 HttpMessageNotReadableException 用，不关心内容。 */
    private static final class EmptyHttpInputMessage implements HttpInputMessage {

        @Override
        public java.io.InputStream getBody() {
            return java.io.InputStream.nullInputStream();
        }

        @Override
        public HttpHeaders getHeaders() {
            return new HttpHeaders();
        }
    }

    // ---------- 原有行为不能变 ----------

    @Test
    void 业务异常仍原样透出可读文案() {
        Result result = handler.handleRuntimeException(
                new IllegalArgumentException("物流单号 X 已被订单 Y 使用，请更换单号"));

        assertEquals(0, result.getCode());
        assertEquals("物流单号 X 已被订单 Y 使用，请更换单号", result.getMsg());
    }

    @Test
    void 数据库异常仍然只给通用文案不泄露SQL() {
        Result result = handler.handleDataAccessException(
                new DataAccessException("select * from user where merchant_id = 'MERCHANT0001'") {
                });

        assertEquals(0, result.getCode());
        assertEquals("数据库操作失败，请稍后重试", result.getMsg());
        assertFalse(result.getMsg().contains("select"), "原始 SQL 绝不能回给前端");
    }

    @Test
    void 未预期异常仍走通用兜底文案() {
        Result result = handler.handleException(new IllegalStateException("boom"));

        assertEquals(0, result.getCode());
        assertEquals("服务器内部错误，请稍后重试", result.getMsg());
        assertFalse(result.getMsg().contains("boom"), "内部细节不外泄");
    }
}
