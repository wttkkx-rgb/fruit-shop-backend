package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import dev.langchain4j.agent.tool.Tool;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * <p>暴露给大模型的工具集。方法上的 {@code @Tool} 注解会被 LangChain4j 自动转换成
 * JSON Schema（工具名、参数类型、参数描述），无需再手写——原先
 * {@code AiTools.toolSchemas()} 里那 132 行手工 Map 拼装因此可以删除。
 *
 * <p><b>安全边界（务必遵守）</b>：
 * <ul>
 *   <li>方法签名里<b>绝不出现 merchantId 参数</b>，模型无从传入其他商家标识；</li>
 *   <li>租户标识一律从 {@link MerchantContext} 读取，取自登录态 ThreadLocal；</li>
 *   <li>写操作只生成 pending 提案，<b>绝不直接落库</b>，必须由商家二次确认。</li>
 * </ul>
 *
 * <p><b>当前进度</b>：迁移第一步，仅实现 {@code queryOverview} 一个工具，
 * 用于验证 LangChain4j 链路是否跑通；验证通过后再补齐其余 13 个。
 */
@Component
public class AiLlmTools {

    private final AiQueryService queryService;

    public AiLlmTools(AiQueryService queryService) {
        this.queryService = queryService;
    }

    /**
     * 今日经营概览。
     *
     * <p>无参数工具：模型只会在需要「今天卖得怎么样」这类整体情况时调用。
     * 内部转发到原有的 {@link AiQueryService}，业务逻辑与 JSON 序列化零改动。
     */
    @Tool("查询今日经营概览：今日销售额、订单数、低库存商品数、待发货订单数")
    public String queryOverview() {
        // 显式读取一次租户上下文，确保调用链依赖的 merchant_id 已由拦截器填充。
        MerchantContext.merchantId();
        return queryService.query("query_overview", Map.of());
    }
}
