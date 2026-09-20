package com.itwangkai.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiTopicTest {

    @Test
    void 二十条种子提示词都能命中对应主题() {
        Map<String, AiTopic> expected = Map.ofEntries(
                Map.entry("请分析今天的销售额、订单量和客单价表现。", AiTopic.TODAY_OVERVIEW),
                Map.entry("最近七天哪些水果销量最好？请给出排序和原因。", AiTopic.HOT_PRODUCTS),
                Map.entry("请找出库存不足或即将售罄的商品，并给出补货建议。", AiTopic.INVENTORY_RISK),
                Map.entry("请分析当前待发货和售后订单的处理优先级。", AiTopic.ORDER_PRIORITY),
                Map.entry("哪些客户最可能再次购买？应该推荐什么商品？", AiTopic.CUSTOMER_REPURCHASE),
                Map.entry("汇总最近售后原因，并提出降低售后率的建议。", AiTopic.AFTER_SALES_REVIEW),
                Map.entry("结合售价与优惠情况，找出可以提升毛利的商品。", AiTopic.MARGIN_OPPORTUNITY),
                Map.entry("分析销量较低的商品并给出促销方案。", AiTopic.SLOW_MOVING),
                Map.entry("根据库存与销量估算未来七天的补货数量。", AiTopic.REPLENISHMENT_PLAN),
                Map.entry("按会员等级给出差异化运营建议。", AiTopic.MEMBER_OPERATION),
                Map.entry("不同城市客户的购买偏好有什么差异？", AiTopic.REGION_ANALYSIS),
                Map.entry("对比苹果、葡萄、蓝莓和柑橘的销售趋势。", AiTopic.CATEGORY_TREND),
                Map.entry("分析取消订单的共同特征和可能原因。", AiTopic.CANCELLED_ORDERS),
                Map.entry("哪些物流订单可能存在延迟风险？", AiTopic.LOGISTICS_RISK),
                Map.entry("参考销量与库存，为重点商品提出定价建议。", AiTopic.PRICING_ADVICE),
                Map.entry("为周末设计一场水果组合促销活动。", AiTopic.ACTIVITY_PLAN),
                Map.entry("识别近期不活跃客户并给出召回方案。", AiTopic.CUSTOMER_CHURN),
                Map.entry("结合时令和当前库存给出下一批采购建议。", AiTopic.PURCHASE_ADVICE),
                Map.entry("生成一份适合店长查看的今日经营日报。", AiTopic.DAILY_REPORT),
                Map.entry("根据当前数据列出明天最需要处理的五件事。", AiTopic.TOMORROW_PRIORITIES));

        expected.forEach((prompt, topic) ->
                assertEquals(topic, AiTopic.classify(prompt), prompt));
    }

    @Test
    void 未知问题返回UNKNOWN() {
        assertEquals(AiTopic.UNKNOWN, AiTopic.classify("你好"));
        assertEquals(AiTopic.UNKNOWN, AiTopic.classify(""));
        assertEquals(AiTopic.UNKNOWN, AiTopic.classify(null));
    }

    /**
     * 回归测试：寒暄类输入必须被识别为寒暄。
     *
     * <p>线上真实故障：用户发「你好」时恰好赶上模型调用失败降级到本地规则，
     * 分类器命中 {@code TODAY_OVERVIEW} 的关键词「今天」（问题里含「今天经营情况」），
     * 于是无论用户说什么都回一份今日概览表，看起来完全不像在对话。
     */
    @Test
    void 寒暄输入必须被识别为寒暄而非经营主题() {
        for (String greeting : List.of(
                "你好",
                "您好",
                "hello",
                "hi",
                "哈喽",
                "在吗",
                "你是谁",
                "你好，今天经营情况怎么样？",
                "Hi，帮我看看库存")) {
            assertTrue(AiTopic.isGreeting(greeting), "未识别为寒暄: " + greeting);
        }
    }

    @Test
    void 正常经营问题不能被误判为寒暄() {
        for (String question : List.of(
                "今天经营情况怎么样",
                "哪些商品库存不足",
                "近7天热销排行",
                "有哪些待发货订单")) {
            assertFalse(AiTopic.isGreeting(question), "被误判为寒暄: " + question);
        }
    }

    @Test
    void 空输入不算寒暄() {
        assertFalse(AiTopic.isGreeting(""));
        assertFalse(AiTopic.isGreeting("   "));
        assertFalse(AiTopic.isGreeting(null));
    }
}
