package com.itwangkai.service;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.service.tool.ToolExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 工具执行的「不炸整轮」包装。
 *
 * <p><b>解决的问题</b>：LangChain4j 的 {@code DefaultToolExecutor} 不吞异常。
 * 只要工具抛一次，整轮对话就失败，上层只能降级成本地规则分析，用户拿到的是
 * 一段与问题无关的离线回复。而实践中最常见的失败是「模型把参数传空 / 传错
 * / 编造 ID」——这类错误完全可以让模型自己看到原因后重试纠正，不该打断整轮。
 *
 * <p><b>分两类处理，不能一律吞</b>：
 * <ul>
 *   <li>{@link IllegalArgumentException}：参数缺失、ID 为空、价格非正数等
 *       「模型可自行纠正」的错误 → 转成文本作为工具结果返回。模型下一轮会
 *       据此改正，或如实告诉用户做不到；</li>
 *   <li>其他运行时异常（SQL 故障、空指针、超时、{@link IllegalStateException}
 *       这类会话上下文缺失）：<b>原样抛出</b>，由上层降级。
 *       把系统故障伪装成「参数错误」回给模型，只会让它拿着残缺数据编答案。</li>
 * </ul>
 *
 * <p>同时记录每次调用的工具名、入参与结果摘要。出问题时能直接看日志定位
 * 「模型问了什么、工具回了什么」，不用再靠复现猜。
 *
 * <p>装配位置在内层：{@code ContextAwareToolExecutor(SafeToolExecutor(DefaultToolExecutor))}。
 * 放内层是为了让异常先在这里被拦下，外层仍能正常走它的上下文清理与提案 ID 回传。
 */
public class SafeToolExecutor implements ToolExecutor {

    private static final Logger log = LoggerFactory.getLogger(SafeToolExecutor.class);

    /** 日志里单个字段的最大长度，避免一次查询把 20 条订单全打进日志。 */
    private static final int LOG_LIMIT = 240;

    private final ToolExecutor delegate;

    private final String toolName;

    public SafeToolExecutor(ToolExecutor delegate, String toolName) {
        this.delegate = delegate;
        this.toolName = toolName;
    }

    @Override
    public String execute(ToolExecutionRequest request, Object memoryId) {
        try {
            String result = delegate.execute(request, memoryId);

            log.info("AI 工具 [{}] 成功 args={} result={}",
                    toolName, brief(request.arguments()), brief(result));

            return result;
        } catch (IllegalArgumentException e) {
            // 可恢复：把原因回给模型，让它重试或如实告知用户。
            // 刻意不接 IllegalStateException ——「AI 会话上下文缺失」这类系统错误
            // 回给模型只会让它反复重试同一个必然失败的工具。
            log.warn("AI 工具 [{}] 未执行 args={} cause={}",
                    toolName, brief(request.arguments()), e.getMessage());

            return "[工具未执行] " + e.getMessage()
                    + "。请核对参数后重新调用；若确实无法完成，请如实告知用户原因，"
                    + "不要编造数据，也不要声称已经执行。";
        } catch (RuntimeException e) {
            // 不可恢复：交给上层降级，不能伪造成功
            log.error("AI 工具 [{}] 执行异常 args={}",
                    toolName, brief(request.arguments()), e);

            throw e;
        }
    }

    /** 日志截断：超长内容只留前 LOG_LIMIT 个字符并标注原长。 */
    private static String brief(String value) {
        if (value == null) {
            return "null";
        }

        String flattened = value.replaceAll("\\s+", " ").trim();

        return flattened.length() <= LOG_LIMIT
                ? flattened
                : flattened.substring(0, LOG_LIMIT) + "…(共 " + flattened.length() + " 字)";
    }
}
