package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.service.tool.ToolExecutor;

/**
 * 带「流式上下文回填」的工具执行器，包装 LangChain4j 的
 * {@link dev.langchain4j.service.tool.DefaultToolExecutor}。
 *
 * <p><b>解决的问题</b>：流式对话里，工具由 LangChain4j 在 HTTP 客户端线程上执行，
 * {@code MerchantContext} 的 ThreadLocal 不会从请求线程传过去——工具会拿错
 * （或拿不到）租户。本类在执行前按 memoryId（会话 ID）从
 * {@link AiStreamContextRegistry} 取回上下文、写进当前线程的 ThreadLocal，
 * 执行完捕获提案 ID 回传给完成回调，最后彻底清理，避免线程池复用串租户。
 *
 * <p>同步调用路径（{@code AiAssistantService.sendMessage}）没有登记上下文，
 * {@link #execute} 直接透传给原始执行器，行为与包装前完全一致。
 */
public class ContextAwareToolExecutor implements ToolExecutor {

    private final ToolExecutor delegate;

    public ContextAwareToolExecutor(ToolExecutor delegate) {
        this.delegate = delegate;
    }

    @Override
    public String execute(ToolExecutionRequest request, Object memoryId) {
        AiStreamContextRegistry.StreamContext context =
                AiStreamContextRegistry.get(memoryId == null ? null : String.valueOf(memoryId));

        if (context == null) {
            // 同步路径：ThreadLocal 已由请求线程设置好，原样执行
            return delegate.execute(request, memoryId);
        }

        try {
            MerchantContext.set(context.merchantId(), context.operatorName(), context.userId());
            MerchantContext.setAiSessionId(context.sessionId());
            // 线程池可能复用执行线程，先清掉上一次的提案记录
            MerchantContext.clearAiProposalId();

            return delegate.execute(request, memoryId);
        } finally {
            // 提案 ID 在工具线程上产生，ThreadLocal 传不回完成回调线程，
            // 落进上下文里的原子引用，由 AiAssistantService 在完成时读取
            context.proposalId().set(MerchantContext.aiProposalId());

            MerchantContext.clear();
        }
    }
}
