package com.itwangkai.service;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.service.tool.ToolExecutor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工具执行的容错边界回归。
 *
 * <p>要守住的分界线只有一条：<b>模型传错参数可以自己纠正，系统故障不能伪装成参数错误</b>。
 * 前者若抛出去，整轮对话直接降级成「大模型暂不可用」；后者若被吞掉，模型会拿着
 * 残缺数据编答案 —— 两种都是线上很难查的那种错。
 */
class SafeToolExecutorTest {

    private static ToolExecutionRequest request() {
        return ToolExecutionRequest.builder()
                .id("call-1")
                .name("propose_update_product_price")
                .arguments("{\"productId\":\"\",\"price\":-1}")
                .build();
    }

    private static SafeToolExecutor wrap(ToolExecutor delegate) {
        return new SafeToolExecutor(delegate, "propose_update_product_price");
    }

    @Test
    void 正常结果原样透传() {
        SafeToolExecutor executor = wrap((req, memoryId) -> "[PROPOSAL_ID:ACTION1] 提案已生成");

        assertEquals("[PROPOSAL_ID:ACTION1] 提案已生成", executor.execute(request(), "S1"));
    }

    @Test
    void 返回值可以是空串() {
        SafeToolExecutor executor = wrap((req, memoryId) -> "");

        assertEquals("", executor.execute(request(), "S1"));
    }

    @Test
    void 参数错误转成文本回给模型而不是抛出() {
        SafeToolExecutor executor = wrap((req, memoryId) -> {
            throw new IllegalArgumentException("缺少参数: productId");
        });

        String result = executor.execute(request(), "S1");

        assertTrue(result.contains("缺少参数: productId"), "必须保留原始原因，模型才能改对参数");
        assertTrue(result.contains("工具未执行"), "要明确告诉模型这次调用没有生效");
        assertTrue(result.contains("不要编造数据"), "要拦住「工具失败仍然瞎答」这条路径");
    }

    @Test
    void 价格非法这类校验同样可恢复() {
        SafeToolExecutor executor = wrap((req, memoryId) -> {
            throw new IllegalArgumentException("价格必须大于 0");
        });

        assertTrue(executor.execute(request(), "S1").contains("价格必须大于 0"));
    }

    @Test
    void 会话上下文缺失必须照原样抛() {
        SafeToolExecutor executor = wrap((req, memoryId) -> {
            throw new IllegalStateException("AI 会话上下文缺失，无法生成提案");
        });

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> executor.execute(request(), "S1"));

        assertEquals("AI 会话上下文缺失，无法生成提案", error.getMessage());
    }

    @Test
    void 数据库或空指针必须照原样抛() {
        SafeToolExecutor executor = wrap((req, memoryId) -> {
            throw new NullPointerException("orders 为空");
        });

        assertThrows(NullPointerException.class, () -> executor.execute(request(), "S1"));
    }

    @Test
    void 超长入参与结果不影响执行() {
        String huge = "x".repeat(5000);
        SafeToolExecutor executor = wrap((req, memoryId) -> huge);

        ToolExecutionRequest bigRequest = ToolExecutionRequest.builder()
                .id("call-2")
                .name("query_orders")
                .arguments("{\"status\":\"" + huge + "\"}")
                .build();

        assertEquals(huge, executor.execute(bigRequest, "S1"));
    }
}
