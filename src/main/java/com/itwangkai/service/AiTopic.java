package com.itwangkai.service;

import java.util.List;
import java.util.Locale;

/** AI 经营助手分析主题。keywords 按特异性从高到低排列，classify 命中第一个主题即返回。 */
public enum AiTopic {
    REPLENISHMENT_PLAN(List.of("补货计划", "补货数量", "未来七天", "七天补货", "备货")),
    DAILY_REPORT(List.of("经营日报", "日报", "总结")),
    TOMORROW_PRIORITIES(List.of("明天", "明日", "待办")),
    CUSTOMER_CHURN(List.of("流失", "不活跃", "召回", "沉睡")),
    ACTIVITY_PLAN(List.of("活动", "策划", "周末")),
    PRICING_ADVICE(List.of("定价", "调价")),
    MARGIN_OPPORTUNITY(List.of("毛利", "利润", "提价")),
    SLOW_MOVING(List.of("滞销", "卖不动", "清仓", "促销")),
    HOT_PRODUCTS(List.of("热销", "畅销", "排行", "销量最好", "卖得最好")),
    CATEGORY_TREND(List.of("品类", "趋势", "苹果", "葡萄", "蓝莓", "柑橘")),
    REGION_ANALYSIS(List.of("区域", "城市", "地区")),
    CUSTOMER_REPURCHASE(List.of("复购", "再次购买", "回头客", "回购")),
    MEMBER_OPERATION(List.of("会员", "黄金会员", "白银会员")),
    ORDER_PRIORITY(List.of("待发货", "发货", "处理优先级")),
    AFTER_SALES_REVIEW(List.of("售后", "退款", "退货", "赔付")),
    LOGISTICS_RISK(List.of("物流", "快递", "运输", "签收", "配送")),
    CANCELLED_ORDERS(List.of("取消", "退单")),
    PURCHASE_ADVICE(List.of("采购", "进货", "时令")),
    INVENTORY_RISK(List.of("库存", "缺货", "售罄", "预警", "低库存")),
    TODAY_OVERVIEW(List.of("今日", "今天", "概览", "经营概况")),
    UNKNOWN(List.of());

    private final List<String> keywords;

    AiTopic(List<String> keywords) {
        this.keywords = keywords;
    }

    /** 按关键词命中返回主题；未命中返回 UNKNOWN。 */
    static AiTopic classify(String content) {
        String text = content == null ? "" : content.toLowerCase(Locale.ROOT);
        for (AiTopic topic : values()) {
            for (String keyword : topic.keywords) {
                if (text.contains(keyword)) {
                    return topic;
                }
            }
        }
        return UNKNOWN;
    }
}
