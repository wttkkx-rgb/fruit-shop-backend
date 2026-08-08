# AI 经营助手完善 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 让 AI 经营助手能基于数据库真实数据回答全部 20 类经营问题，并在前端补齐经营概览卡片、Markdown 渲染与复制功能。

**Architecture:** 后端新增 `AiTopic` 枚举（主题关键词识别）与 `AiAnalyticsService`（离线分析引擎：一次加载订单/商品/客户/售后/物流数据，按主题输出结构化结果），重构 `AiAssistantService.generateReply` 做意图路由与 Markdown 文本组装；前端在聊天页顶部展示经营概览卡片，并用 `react-markdown` 渲染 AI 回复。

**Tech Stack:** Java 25 + Spring Boot 4.0.7 + MyBatis（后端，不新增依赖）；React 19 + Vite 8 + Ant Design 6 + react-markdown + remark-gfm（前端）。

## Global Constraints

- 后端不新增任何 Maven 依赖；前端仅新增 `react-markdown`、`remark-gfm` 两个依赖（`npm install react-markdown remark-gfm` 安装最新版）。
- 金额一律用 `BigDecimal`，展示保留两位小数；低库存阈值 `< 10`，售罄为 `stock = 0`（见设计文档第 0.5 节约定）。
- 接口契约不变：`POST /merchant/ai-sessions/active/messages` 仍返回完整消息数组；前端消息字段 `id/role/content/createdAt` 不变。
- 回复使用 Markdown 子集：`**标题**`、`| 表格 |`、`- 建议`，由前端 remark-gfm 渲染。
- 销售统计优先用订单 `paidAt`，为空回退 `createdAt`；"近 7 天"= 当前时间前 7 个自然日。
- 后端仓库 `fruit-shop-backend` 工作区存在大量已暂存文件：**每个提交必须用 `git commit -m "..." -- <paths>` 限定文件**，防止误提交暂存区内容。
- `Website` 目录没有 git 仓库：前端任务不做 git 提交，以 `npm run build` 成功作为任务收尾。
- 所有命令在项目根目录执行：后端 `E:\FruitProject\fruit-shop-backend`，前端 `E:\FruitProject\Website`；PowerShell 中执行批处理需带 `.\` 前缀（如 `.\mvnw.cmd`）。

---

## 文件结构

后端（`fruit-shop-backend`）：

| 文件 | 职责 |
| --- | --- |
| `src/main/java/com/itwangkai/service/AiTopic.java` | 新建。20 个分析主题枚举 + 关键词分类 `classify(String)` |
| `src/main/java/com/itwangkai/service/AiAnalyticsService.java` | 新建。离线分析引擎：数据加载 `Context`、20 个主题的公开方法与包内 compute 方法、通用 `result/col/row/money` 辅助 |
| `src/main/java/com/itwangkai/service/AiAssistantService.java` | 修改。注入分析引擎，重构 `generateReply` 为意图路由，新增 `formatReply` |
| `src/test/java/com/itwangkai/service/AiTopicTest.java` | 新建。分类器测试（覆盖 20 条种子提示词） |
| `src/test/java/com/itwangkai/service/AiAnalyticsServiceTest.java` | 新建。各主题 compute 方法测试（纯内存数据，无需数据库） |
| `src/test/java/com/itwangkai/service/AiAssistantServiceTest.java` | 新建。`formatReply` Markdown 输出测试 |

前端（`Website`）：

| 文件 | 职责 |
| --- | --- |
| `src/merchant/pages/aiAssistant/AIAssistant.jsx` | 修改。顶部概览卡片、AI 回复 Markdown 渲染、复制按钮 |
| `src/merchant/pages/aiAssistant/AIAssistant.css` | 修改。概览卡片与 Markdown 表格样式 |
| `src/merchant/pages/aiAssistant/AIHistory.jsx` | 修改。详情抽屉中的 AI 回复 Markdown 渲染 |
| `package.json` | 修改。新增 `react-markdown`、`remark-gfm` 依赖 |

---

### Task 1: AiTopic 枚举与关键词分类器

**Files:**
- Create: `src/main/java/com/itwangkai/service/AiTopic.java`
- Test: `src/test/java/com/itwangkai/service/AiTopicTest.java`

**Interfaces:**
- Consumes: 无（种子数据中 20 条提示词文本，来自 `database/mysql/02_seed_data.sql`）。
- Produces: `enum AiTopic`（20 个业务主题 + `UNKNOWN`）；`static AiTopic AiTopic.classify(String content)` 返回首个命中关键词的主题。Task 8 的 `generateReply` 依赖它。

- [ ] **Step 1: 写失败测试**

创建 `src/test/java/com/itwangkai/service/AiTopicTest.java`：

```java
package com.itwangkai.service;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd test -Dtest=AiTopicTest`

Expected: `FAIL`/编译错误 `cannot find symbol: class AiTopic`。

- [ ] **Step 3: 实现 AiTopic 枚举**

创建 `src/main/java/com/itwangkai/service/AiTopic.java`：

```java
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
```

- [ ] **Step 4: 运行测试确认通过**

Run: `.\mvnw.cmd test -Dtest=AiTopicTest`

Expected: `Tests run: 2, Failures: 0, Errors: 0` 且 `BUILD SUCCESS`。

- [ ] **Step 5: 提交**

```bash
git add src/main/java/com/itwangkai/service/AiTopic.java src/test/java/com/itwangkai/service/AiTopicTest.java
git commit -m "feat: add AI topic classifier" -- src/main/java/com/itwangkai/service/AiTopic.java src/test/java/com/itwangkai/service/AiTopicTest.java
```

Expected: 提交只包含这 2 个文件；`git status` 中其他已暂存文件保持不变。

---

### Task 2: AiAnalyticsService 骨架与今日经营概览

**Files:**
- Create: `src/main/java/com/itwangkai/service/AiAnalyticsService.java`
- Test: `src/test/java/com/itwangkai/service/AiAnalyticsServiceTest.java`

**Interfaces:**
- Consumes: `OrderMapper.list(String)`、`OrderProductMapper.listByOrderIds(String, List<String>)`、`ProductMapper.list(String)`、`CustomerMapper.list(String)`、`OrderMapper.aggregateByCustomer(String)`、`CustomerPreferenceMapper.listByCustomerIds(String, List<String>)`、`AfterSalesMapper.list(String)`、`ShippingMapper.list(String)`、`LogisticsTimelineMapper.listByShippingId(String, String)`；常量 `com.itwangkai.common.MerchantContext.MERCHANT_ID`。
- Produces: 嵌套类 `AiAnalyticsService.Context`（字段见下方代码）；`public Map<String,Object> todayOverview()`；包内方法 `Map<String,Object> computeTodayOverview(Context)`；通用辅助 `result(title,summary,columns,rows,advice)`、`col(key,label)`、`row(Object... kv)`、`money(BigDecimal)`。Task 3–7 在此文件追加 compute 方法，Task 8 调用各 public 方法。

- [ ] **Step 1: 写失败测试**

创建 `src/test/java/com/itwangkai/service/AiAnalyticsServiceTest.java`：

```java
package com.itwangkai.service;

import com.itwangkai.pojo.Customer;
import com.itwangkai.pojo.Order;
import com.itwangkai.pojo.OrderProduct;
import com.itwangkai.pojo.Product;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiAnalyticsServiceTest {

    private static Product product(String id, String name, String category,
                                   String price, String originalPrice, int stock) {
        Product product = new Product();
        product.setId(id);
        product.setName(name);
        product.setCategory(category);
        product.setPrice(new BigDecimal(price));
        product.setOriginalPrice(new BigDecimal(originalPrice));
        product.setStock(stock);
        return product;
    }

    private static Order order(String id, String customerId, String status,
                               LocalDateTime paidAt, String totalAmount) {
        Order order = new Order();
        order.setId(id);
        order.setOrderNo(id);
        order.setCustomerId(customerId);
        order.setOrderStatus(status);
        order.setPaidAt(paidAt);
        order.setTotalAmount(new BigDecimal(totalAmount));
        return order;
    }

    private static OrderProduct orderProduct(String id, String orderId, String productId,
                                             int quantity, String subtotal) {
        OrderProduct op = new OrderProduct();
        op.setId(id);
        op.setOrderId(orderId);
        op.setProductId(productId);
        op.setQuantity(quantity);
        op.setSubtotal(new BigDecimal(subtotal));
        return op;
    }

    private static Customer customer(String id, String name, String city, String level) {
        Customer customer = new Customer();
        customer.setId(id);
        customer.setName(name);
        customer.setCity(city);
        customer.setMemberLevel(level);
        return customer;
    }

    private static AiAnalyticsService.Context sampleContext() {
        AiAnalyticsService.Context ctx = new AiAnalyticsService.Context();
        ctx.products = List.of(
                product("P1", "红富士苹果", "苹果", "10.00", "12.00", 8),
                product("P2", "云南蓝莓", "蓝莓", "15.00", "18.00", 3),
                product("P3", "海南芒果", "芒果", "20.00", "20.00", 50));
        LocalDateTime now = LocalDateTime.now();
        ctx.orders = List.of(
                order("O1", "C1", "completed", now.minusHours(2), "60.00"),
                order("O2", "C2", "pendingShipment", now.minusHours(1), "30.00"),
                order("O3", "C1", "cancelled", now.minusDays(10), "20.00"));
        ctx.orderProducts = List.of(
                orderProduct("OP1", "O1", "P1", 4, "40.00"),
                orderProduct("OP2", "O1", "P2", 1, "15.00"),
                orderProduct("OP3", "O2", "P2", 1, "15.00"),
                orderProduct("OP4", "O3", "P1", 1, "10.00"));
        ctx.customers = List.of(
                customer("C1", "客户A", "上海", "vip"),
                customer("C2", "客户B", "北京", "gold"),
                customer("C3", "客户C", "广州", "normal"));
        ctx.customerAggregates = Map.of(
                "C1", Map.of("orderCount", 2, "totalSpent", 80.00, "lastOrderAt", now.minusHours(2)),
                "C2", Map.of("orderCount", 1, "totalSpent", 30.00, "lastOrderAt", now.minusHours(1)),
                "C3", Map.of("orderCount", 3, "totalSpent", 120.00, "lastOrderAt", now.minusDays(40)));
        ctx.afterSales = List.of();
        ctx.shippings = List.of();
        ctx.logistics = List.of();
        return ctx;
    }

    @Test
    void 今日概览统计今日成交库存与待发货() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeTodayOverview(sampleContext());

        assertEquals("今日经营概览", result.get("title"));
        String summary = String.valueOf(result.get("summary"));
        assertTrue(summary.contains("2 单"), summary);
        assertTrue(summary.contains("90.00"), summary);
        assertTrue(summary.contains("45.00"), summary);
        assertTrue(summary.contains("2 件"), summary);
        assertTrue(summary.contains("1 单"), summary);
        assertEquals(6, ((List<?>) result.get("rows")).size());
    }

    @Test
    void 无数据时今日概览返回零值不报错() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeTodayOverview(new AiAnalyticsService.Context());

        assertTrue(String.valueOf(result.get("summary")).contains("0 单"));
        assertEquals(6, ((List<?>) result.get("rows")).size());
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd test -Dtest=AiAnalyticsServiceTest`

Expected: `FAIL`/编译错误 `cannot find symbol: class AiAnalyticsService`。

- [ ] **Step 3: 实现 AiAnalyticsService（骨架 + 今日概览）**

创建 `src/main/java/com/itwangkai/service/AiAnalyticsService.java`：

```java
package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AfterSalesMapper;
import com.itwangkai.mapper.CustomerMapper;
import com.itwangkai.mapper.CustomerPreferenceMapper;
import com.itwangkai.mapper.LogisticsTimelineMapper;
import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.mapper.OrderProductMapper;
import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.mapper.ShippingMapper;
import com.itwangkai.pojo.AfterSales;
import com.itwangkai.pojo.Customer;
import com.itwangkai.pojo.CustomerPreference;
import com.itwangkai.pojo.LogisticsTimeline;
import com.itwangkai.pojo.Order;
import com.itwangkai.pojo.OrderProduct;
import com.itwangkai.pojo.Product;
import com.itwangkai.pojo.Shipping;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** AI 经营助手离线分析引擎：只读数据库，为每个主题输出结构化结果。 */
@Service
public class AiAnalyticsService {

    static final int LOW_STOCK_THRESHOLD = 10;

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private OrderProductMapper orderProductMapper;

    @Autowired
    private ProductMapper productMapper;

    @Autowired
    private CustomerMapper customerMapper;

    @Autowired
    private CustomerPreferenceMapper customerPreferenceMapper;

    @Autowired
    private AfterSalesMapper afterSalesMapper;

    @Autowired
    private ShippingMapper shippingMapper;

    @Autowired
    private LogisticsTimelineMapper logisticsTimelineMapper;

    /** 一次加载全部分析所需数据。 */
    Context loadContext() {
        Context ctx = new Context();
        ctx.orders = orderMapper.list(MerchantContext.MERCHANT_ID);
        List<String> orderIds = ctx.orders.stream().map(Order::getId).toList();
        ctx.orderProducts = orderIds.isEmpty()
                ? List.of()
                : orderProductMapper.listByOrderIds(MerchantContext.MERCHANT_ID, orderIds);
        ctx.products = productMapper.list(MerchantContext.MERCHANT_ID);
        ctx.customers = customerMapper.list(MerchantContext.MERCHANT_ID);
        ctx.customerAggregates = new HashMap<>();
        for (Map<String, Object> row : orderMapper.aggregateByCustomer(MerchantContext.MERCHANT_ID)) {
            Object customerId = row.get("customerId");
            if (customerId != null) {
                ctx.customerAggregates.put(String.valueOf(customerId), row);
            }
        }
        List<String> customerIds = ctx.customers.stream().map(Customer::getId).toList();
        ctx.preferences = customerIds.isEmpty()
                ? List.of()
                : customerPreferenceMapper.listByCustomerIds(MerchantContext.MERCHANT_ID, customerIds);
        ctx.afterSales = afterSalesMapper.list(MerchantContext.MERCHANT_ID);
        ctx.shippings = shippingMapper.list(MerchantContext.MERCHANT_ID);
        List<LogisticsTimeline> logistics = new ArrayList<>();
        for (Shipping shipping : ctx.shippings) {
            logistics.addAll(logisticsTimelineMapper.listByShippingId(
                    MerchantContext.MERCHANT_ID, shipping.getId()));
        }
        ctx.logistics = logistics;
        return ctx;
    }

    /** 分析数据快照。测试中直接构造本对象并填充字段。 */
    static class Context {
        List<Order> orders = List.of();
        List<OrderProduct> orderProducts = List.of();
        List<Product> products = List.of();
        List<Customer> customers = List.of();
        Map<String, Map<String, Object>> customerAggregates = Map.of();
        List<CustomerPreference> preferences = List.of();
        List<AfterSales> afterSales = List.of();
        List<Shipping> shippings = List.of();
        List<LogisticsTimeline> logistics = List.of();
    }

    public Map<String, Object> todayOverview() {
        return computeTodayOverview(loadContext());
    }

    Map<String, Object> computeTodayOverview(Context ctx) {
        LocalDate today = LocalDate.now();
        List<Order> todayOrders = ctx.orders.stream()
                .filter(o -> o.getPaidAt() != null && o.getPaidAt().toLocalDate().equals(today))
                .toList();
        BigDecimal todaySales = todayOrders.stream()
                .map(o -> o.getTotalAmount() == null ? BigDecimal.ZERO : o.getTotalAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        int orderCount = todayOrders.size();
        BigDecimal avgOrder = orderCount == 0
                ? BigDecimal.ZERO
                : todaySales.divide(BigDecimal.valueOf(orderCount), 2, RoundingMode.HALF_UP);
        long lowStock = ctx.products.stream()
                .filter(p -> (p.getStock() == null ? 0 : p.getStock()) < LOW_STOCK_THRESHOLD)
                .count();
        long pendingShipment = ctx.orders.stream()
                .filter(o -> "pendingShipment".equals(o.getOrderStatus()))
                .count();
        List<Order> weekOrders = salesOrders(ctx, 7);
        Map<String, Integer> quantity = quantityByProduct(ctx, weekOrders);
        Map<String, Product> productById = productById(ctx);
        List<Map.Entry<String, Integer>> top = quantity.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(3)
                .toList();
        String hotText = top.isEmpty()
                ? "暂无"
                : top.stream()
                        .map(e -> productById.containsKey(e.getKey())
                                ? productById.get(e.getKey()).getName() + "(" + e.getValue() + "件)"
                                : e.getKey() + "(" + e.getValue() + "件)")
                        .collect(Collectors.joining("、"));
        String summary = "今日成交 " + orderCount + " 单，销售额 " + money(todaySales)
                + " 元，客单价 " + money(avgOrder) + " 元。低库存商品 " + lowStock
                + " 件，待发货订单 " + pendingShipment + " 单。";
        List<Map<String, Object>> rows = List.of(
                row("metric", "今日销售额", "value", money(todaySales) + " 元"),
                row("metric", "今日订单", "value", orderCount + " 单"),
                row("metric", "客单价", "value", money(avgOrder) + " 元"),
                row("metric", "低库存商品", "value", lowStock + " 件"),
                row("metric", "待发货订单", "value", pendingShipment + " 单"),
                row("metric", "近7天热销", "value", hotText));
        return result("今日经营概览", summary,
                List.of(col("metric", "指标"), col("value", "数值")),
                rows,
                List.of("优先处理待发货订单，保证按时发出。",
                        "低库存商品请按补货建议及时补货。"));
    }

    // ===== 通用辅助 =====

    private static Map<String, Object> result(String title, String summary,
                                              List<Map<String, String>> columns,
                                              List<Map<String, Object>> rows,
                                              List<String> advice) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("title", title);
        r.put("summary", summary);
        r.put("columns", columns);
        r.put("rows", rows);
        r.put("advice", advice);
        return r;
    }

    private static Map<String, String> col(String key, String label) {
        Map<String, String> c = new LinkedHashMap<>();
        c.put("key", key);
        c.put("label", label);
        return c;
    }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> r = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            r.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return r;
    }

    private static String money(BigDecimal value) {
        if (value == null) {
            return "0.00";
        }
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static List<Order> salesOrders(Context ctx, int days) {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(days);
        return ctx.orders.stream()
                .filter(o -> o.getPaidAt() != null && !o.getPaidAt().isBefore(cutoff))
                .toList();
    }

    private static Map<String, Integer> quantityByProduct(Context ctx, List<Order> orders) {
        Set<String> orderIds = orders.stream().map(Order::getId).collect(Collectors.toSet());
        Map<String, Integer> quantity = new HashMap<>();
        for (OrderProduct op : ctx.orderProducts) {
            if (orderIds.contains(op.getOrderId())) {
                quantity.merge(op.getProductId(),
                        op.getQuantity() == null ? 0 : op.getQuantity(), Integer::sum);
            }
        }
        return quantity;
    }

    private static Map<String, BigDecimal> revenueByProduct(Context ctx, List<Order> orders) {
        Set<String> orderIds = orders.stream().map(Order::getId).collect(Collectors.toSet());
        Map<String, BigDecimal> revenue = new HashMap<>();
        for (OrderProduct op : ctx.orderProducts) {
            if (orderIds.contains(op.getOrderId())) {
                revenue.merge(op.getProductId(),
                        op.getSubtotal() == null ? BigDecimal.ZERO : op.getSubtotal(), BigDecimal::add);
            }
        }
        return revenue;
    }

    private static Map<String, Product> productById(Context ctx) {
        return ctx.products.stream().collect(Collectors.toMap(Product::getId, p -> p));
    }

    private static Map<String, Customer> customerById(Context ctx) {
        return ctx.customers.stream().collect(Collectors.toMap(Customer::getId, c -> c));
    }
}

---

### Task 3: 销售类主题（热销商品、品类趋势、毛利机会、滞销诊断、定价建议）

**Files:**
- Modify: `src/main/java/com/itwangkai/service/AiAnalyticsService.java`（在类末尾 `}` 前追加方法）
- Test: `src/test/java/com/itwangkai/service/AiAnalyticsServiceTest.java`

**Interfaces:**
- Consumes: Task 2 的 `Context`、`salesOrders/quantityByProduct/revenueByProduct/productById/result/col/row/money`。
- Produces: `public Map<String,Object> hotProducts()`、`categoryTrend()`、`marginOpportunity()`、`slowMoving()`、`pricingAdvice()` 及对应包内 `computeXxx(Context)`。

- [ ] **Step 1: 追加失败测试**

在 `AiAnalyticsServiceTest` 类的最后一个 `}` 之前追加：

```java
    @Test
    void 热销商品按近七天销量排序() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeHotProducts(sampleContext());

        assertEquals("热销商品", result.get("title"));
        assertTrue(String.valueOf(result.get("summary")).contains("6 件"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(2, rows.size());
        assertEquals(4, rows.get(0).get("quantity"));
        assertEquals("红富士苹果", rows.get(0).get("name"));
    }

    @Test
    void 品类趋势聚合销量() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeCategoryTrend(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(2, rows.size());
        assertEquals("苹果", rows.get(0).get("category"));
        assertEquals(4, rows.get(0).get("quantity"));
    }

    @Test
    void 毛利机会只列出折扣大且销量达标的商品() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeMarginOpportunity(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(1, rows.size());
        assertEquals("红富士苹果", rows.get(0).get("name"));
        assertEquals("8.00", String.valueOf(rows.get(0).get("potential")));
    }

    @Test
    void 滞销诊断找出高库存无销量商品() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeSlowMoving(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(1, rows.size());
        assertEquals("海南芒果", rows.get(0).get("name"));
        assertTrue(String.valueOf(result.get("advice")).contains("清仓"));
    }

    @Test
    void 定价建议覆盖高库存商品() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computePricingAdvice(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        Map<String, Object> mango = rows.stream()
                .filter(r -> "海南芒果".equals(r.get("name")))
                .findFirst()
                .orElseThrow();
        assertTrue(String.valueOf(mango.get("advice")).contains("库存偏高"));
    }
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd test -Dtest=AiAnalyticsServiceTest`

Expected: 编译错误 `cannot find symbol: method computeHotProducts` 等。

- [ ] **Step 3: 实现销售类 compute 方法**

在 `AiAnalyticsService` 的 `computeTodayOverview` 方法之后、`// ===== 通用辅助 =====` 之前插入：

```java
    public Map<String, Object> hotProducts() {
        return computeHotProducts(loadContext());
    }

    Map<String, Object> computeHotProducts(Context ctx) {
        List<Order> weekOrders = salesOrders(ctx, 7);
        Map<String, Integer> quantity = quantityByProduct(ctx, weekOrders);
        Map<String, BigDecimal> revenue = revenueByProduct(ctx, weekOrders);
        Map<String, Product> productById = productById(ctx);
        int totalQuantity = quantity.values().stream().mapToInt(Integer::intValue).sum();
        List<Map<String, Object>> rows = new ArrayList<>();
        List<String> advice = new ArrayList<>();
        quantity.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(5)
                .forEach(entry -> {
                    Product product = productById.get(entry.getKey());
                    String name = product == null ? entry.getKey() : product.getName();
                    BigDecimal rev = revenue.getOrDefault(entry.getKey(), BigDecimal.ZERO);
                    String share = totalQuantity == 0
                            ? "0%"
                            : Math.round(entry.getValue() * 100.0 / totalQuantity) + "%";
                    rows.add(row("name", name, "quantity", entry.getValue(),
                            "revenue", rev.setScale(2, RoundingMode.HALF_UP), "share", share));
                    advice.add(name + " 销量领先，建议保持库存充足并作为主推商品。");
                });
        String summary = totalQuantity == 0
                ? "近 7 天暂无销售数据。"
                : "近 7 天共售出 " + totalQuantity + " 件商品，前五名如下：";
        return result("热销商品", summary,
                List.of(col("name", "商品"), col("quantity", "销量(件)"),
                        col("revenue", "销售额(元)"), col("share", "占比")),
                rows, advice);
    }

    public Map<String, Object> categoryTrend() {
        return computeCategoryTrend(loadContext());
    }

    Map<String, Object> computeCategoryTrend(Context ctx) {
        List<Order> weekOrders = salesOrders(ctx, 7);
        Map<String, Product> productById = productById(ctx);
        Set<String> orderIds = weekOrders.stream().map(Order::getId).collect(Collectors.toSet());
        Map<String, Integer> categoryQuantity = new HashMap<>();
        for (OrderProduct op : ctx.orderProducts) {
            if (!orderIds.contains(op.getOrderId())) {
                continue;
            }
            Product product = productById.get(op.getProductId());
            String category = product == null || product.getCategory() == null
                    ? "未分类" : product.getCategory();
            categoryQuantity.merge(category,
                    op.getQuantity() == null ? 0 : op.getQuantity(), Integer::sum);
        }
        List<Map<String, Object>> rows = categoryQuantity.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(6)
                .map(e -> row("category", e.getKey(), "quantity", e.getValue()))
                .toList();
        String summary = rows.isEmpty()
                ? "近 7 天暂无品类销量数据。"
                : "近 7 天各品类销量：" + rows.stream()
                        .map(r -> r.get("category") + " " + r.get("quantity") + " 件")
                        .collect(Collectors.joining("，")) + "。";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("销量最高的品类建议备足库存，并优先安排在推荐位。");
        return result("品类趋势", summary,
                List.of(col("category", "品类"), col("quantity", "近7天销量(件)")),
                rows, advice);
    }

    public Map<String, Object> marginOpportunity() {
        return computeMarginOpportunity(loadContext());
    }

    Map<String, Object> computeMarginOpportunity(Context ctx) {
        Map<String, Integer> weekQuantity = quantityByProduct(ctx, salesOrders(ctx, 7));
        List<Map<String, Object>> candidates = new ArrayList<>();
        for (Product p : ctx.products) {
            if (p.getPrice() == null || p.getOriginalPrice() == null
                    || p.getOriginalPrice().compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            BigDecimal discount = p.getPrice().divide(p.getOriginalPrice(), 2, RoundingMode.HALF_UP);
            int quantity = weekQuantity.getOrDefault(p.getId(), 0);
            if (discount.compareTo(new BigDecimal("0.90")) >= 0 || quantity < 3) {
                continue;
            }
            BigDecimal potential = p.getOriginalPrice().subtract(p.getPrice())
                    .multiply(BigDecimal.valueOf(quantity));
            candidates.add(row("name", p.getName(),
                    "price", p.getPrice().setScale(2, RoundingMode.HALF_UP),
                    "original", p.getOriginalPrice().setScale(2, RoundingMode.HALF_UP),
                    "discount", discount.multiply(BigDecimal.TEN)
                            .setScale(1, RoundingMode.HALF_UP).toPlainString() + " 折",
                    "quantity", quantity,
                    "potential", potential.setScale(2, RoundingMode.HALF_UP)));
        }
        candidates.sort(Comparator.comparing(
                (Map<String, Object> m) -> (BigDecimal) m.get("potential")).reversed());
        List<Map<String, Object>> rows = candidates.stream().limit(5).toList();
        String summary = rows.isEmpty()
                ? "当前未发现明显的毛利提升机会。"
                : "发现 " + rows.size() + " 款折扣较大且有一定销量的商品，可尝试小幅提价。";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("对折扣大、销量高的商品，可先小幅提价 5% 观察销量变化。");
        return result("毛利机会", summary,
                List.of(col("name", "商品"), col("price", "现价(元)"), col("original", "原价(元)"),
                        col("discount", "折扣"), col("quantity", "近7天销量(件)"),
                        col("potential", "潜在毛利空间(元)")),
                rows, advice);
    }

    public Map<String, Object> slowMoving() {
        return computeSlowMoving(loadContext());
    }

    Map<String, Object> computeSlowMoving(Context ctx) {
        Map<String, Integer> weekQuantity = quantityByProduct(ctx, salesOrders(ctx, 7));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Product p : ctx.products) {
            int quantity = weekQuantity.getOrDefault(p.getId(), 0);
            int stock = p.getStock() == null ? 0 : p.getStock();
            if (quantity == 0 && stock >= LOW_STOCK_THRESHOLD) {
                rows.add(row("name", p.getName(), "stock", stock,
                        "quantity", 0, "advice", "建议促销或降价清仓"));
            }
        }
        rows.sort(Comparator.comparing(
                (Map<String, Object> m) -> (Integer) m.get("stock")).reversed());
        rows = rows.stream().limit(6).toList();
        String summary = rows.isEmpty()
                ? "未发现滞销商品，库存结构良好。"
                : "发现 " + rows.size() + " 款近 7 天无销量且库存偏高的商品：";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("对滞销商品可采用组合促销、降价清仓等方式，减少损耗与占用。");
        return result("滞销诊断", summary,
                List.of(col("name", "商品"), col("stock", "当前库存(件)"),
                        col("quantity", "近7天销量(件)"), col("advice", "建议")),
                rows, advice);
    }

    public Map<String, Object> pricingAdvice() {
        return computePricingAdvice(loadContext());
    }

    Map<String, Object> computePricingAdvice(Context ctx) {
        Map<String, Integer> weekQuantity = quantityByProduct(ctx, salesOrders(ctx, 7));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Product p : ctx.products) {
            if (p.getPrice() == null) {
                continue;
            }
            int quantity = weekQuantity.getOrDefault(p.getId(), 0);
            int stock = p.getStock() == null ? 0 : p.getStock();
            String advice;
            if (quantity >= 10 && stock < LOW_STOCK_THRESHOLD) {
                advice = "热销且库存低，维持现价并优先补货";
            } else if (quantity >= 5) {
                advice = "销量稳定，可尝试小幅提价或捆绑销售";
            } else if (stock >= 30) {
                advice = "库存偏高，建议降价或组合促销";
            } else {
                advice = "维持现价，观察销量";
            }
            rows.add(row("name", p.getName(),
                    "price", p.getPrice().setScale(2, RoundingMode.HALF_UP),
                    "quantity", quantity, "stock", stock, "advice", advice));
        }
        rows.sort(Comparator.comparing(
                (Map<String, Object> m) -> (Integer) m.get("quantity")).reversed());
        rows = rows.stream().limit(8).toList();
        String summary = "结合近 7 天销量与当前库存，给出 " + rows.size() + " 款重点商品定价建议。";
        return result("定价建议", summary,
                List.of(col("name", "商品"), col("price", "现价(元)"), col("quantity", "近7天销量(件)"),
                        col("stock", "库存(件)"), col("advice", "建议")),
                rows, List.of("定价调整后建议观察 3–5 天销量再决定是否进一步调整。"));
    }
```

- [ ] **Step 4: 运行测试确认通过**

Run: `.\mvnw.cmd test -Dtest=AiAnalyticsServiceTest`

Expected: `Tests run: 7, Failures: 0, Errors: 0` 且 `BUILD SUCCESS`。

- [ ] **Step 5: 提交**

```bash
git add src/main/java/com/itwangkai/service/AiAnalyticsService.java src/test/java/com/itwangkai/service/AiAnalyticsServiceTest.java
git commit -m "feat: add sales analytics topics" -- src/main/java/com/itwangkai/service/AiAnalyticsService.java src/test/java/com/itwangkai/service/AiAnalyticsServiceTest.java
```

---

### Task 4: 库存与采购类主题（库存预警、补货计划、采购建议）

**Files:**
- Modify: `src/main/java/com/itwangkai/service/AiAnalyticsService.java`
- Test: `src/test/java/com/itwangkai/service/AiAnalyticsServiceTest.java`

**Interfaces:**
- Consumes: Task 2 的 `Context` 与辅助方法。
- Produces: `public Map<String,Object> inventoryRisk()`、`replenishmentPlan()`、`purchaseAdvice()` 及对应 `computeXxx(Context)`。

- [ ] **Step 1: 追加失败测试**

在 `AiAnalyticsServiceTest` 类末尾追加：

```java
    @Test
    void 库存预警列出低库存并按库存升序() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeInventoryRisk(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(2, rows.size());
        assertEquals("云南蓝莓", rows.get(0).get("name"));
        assertEquals(4, rows.get(0).get("suggest"));
        assertEquals("红富士苹果", rows.get(1).get("name"));
    }

    @Test
    void 补货计划只输出需要补货的商品() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeReplenishmentPlan(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(1, rows.size());
        assertEquals("云南蓝莓", rows.get(0).get("name"));
        assertEquals(4, rows.get(0).get("suggest"));
    }

    @Test
    void 采购建议按建议采购量排序() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computePurchaseAdvice(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(2, rows.size());
        assertEquals("云南蓝莓", rows.get(0).get("name"));
        assertEquals(4, rows.get(0).get("suggest"));
    }
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd test -Dtest=AiAnalyticsServiceTest`

Expected: 编译错误 `cannot find symbol: method computeInventoryRisk` 等。

- [ ] **Step 3: 实现库存与采购类 compute 方法**

在 `computePricingAdvice` 方法之后插入：

```java
    public Map<String, Object> inventoryRisk() {
        return computeInventoryRisk(loadContext());
    }

    Map<String, Object> computeInventoryRisk(Context ctx) {
        Map<String, Integer> weekQuantity = quantityByProduct(ctx, salesOrders(ctx, 7));
        List<Product> lowStock = ctx.products.stream()
                .filter(p -> (p.getStock() == null ? 0 : p.getStock()) < LOW_STOCK_THRESHOLD)
                .sorted(Comparator.comparingInt(p -> p.getStock() == null ? 0 : p.getStock()))
                .toList();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Product p : lowStock) {
            int stock = p.getStock() == null ? 0 : p.getStock();
            int weekQty = weekQuantity.getOrDefault(p.getId(), 0);
            int daily = (int) Math.ceil(weekQty / 7.0);
            int suggest = Math.max(0, daily * 7 - stock);
            String status = stock == 0 ? "已售罄" : "库存偏低";
            rows.add(row("name", p.getName(), "stock", stock, "status", status, "suggest", suggest));
        }
        String summary = rows.isEmpty()
                ? "当前库存整体正常，暂无需要紧急补货的商品。"
                : "当前低库存或售罄商品 " + rows.size() + " 件：";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("建议结合近 7 天销量优先补足上表中的商品。");
        return result("库存预警", summary,
                List.of(col("name", "商品"), col("stock", "当前库存(件)"),
                        col("status", "状态"), col("suggest", "建议补货(件)")),
                rows, advice);
    }

    public Map<String, Object> replenishmentPlan() {
        return computeReplenishmentPlan(loadContext());
    }

    Map<String, Object> computeReplenishmentPlan(Context ctx) {
        Map<String, Integer> weekQuantity = quantityByProduct(ctx, salesOrders(ctx, 7));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Product p : ctx.products) {
            int quantity = weekQuantity.getOrDefault(p.getId(), 0);
            int stock = p.getStock() == null ? 0 : p.getStock();
            int daily = (int) Math.ceil(quantity / 7.0);
            int suggest = Math.max(0, daily * 7 - stock);
            if (suggest > 0) {
                rows.add(row("name", p.getName(), "daily", daily, "stock", stock, "suggest", suggest));
            }
        }
        rows.sort(Comparator.comparing(
                (Map<String, Object> m) -> (Integer) m.get("suggest")).reversed());
        rows = rows.stream().limit(8).toList();
        String summary = rows.isEmpty()
                ? "按当前销量，未来 7 天暂无需要补货的商品。"
                : "未来 7 天建议补货 " + rows.size() + " 款商品，估算口径为“日均销量 × 7 − 当前库存”。";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("请优先采购建议量较大的商品，并预留 5% 的损耗余量。");
        return result("补货计划", summary,
                List.of(col("name", "商品"), col("daily", "日均销量(件)"),
                        col("stock", "当前库存(件)"), col("suggest", "建议补货(件)")),
                rows, advice);
    }

    public Map<String, Object> purchaseAdvice() {
        return computePurchaseAdvice(loadContext());
    }

    Map<String, Object> computePurchaseAdvice(Context ctx) {
        Map<String, Integer> weekQuantity = quantityByProduct(ctx, salesOrders(ctx, 7));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Product p : ctx.products) {
            int quantity = weekQuantity.getOrDefault(p.getId(), 0);
            if (quantity < 1) {
                continue;
            }
            int stock = p.getStock() == null ? 0 : p.getStock();
            int daily = (int) Math.ceil(quantity / 7.0);
            int suggest = Math.max(0, daily * 7 - stock);
            rows.add(row("name", p.getName(),
                    "category", p.getCategory() == null ? "-" : p.getCategory(),
                    "daily", daily, "stock", stock, "suggest", suggest));
        }
        rows.sort(Comparator.comparing(
                (Map<String, Object> m) -> (Integer) m.get("suggest")).reversed());
        rows = rows.stream().limit(8).toList();
        String summary = rows.isEmpty()
                ? "当前没有需要采购的商品。"
                : "结合近 7 天销量与库存，建议按以下顺序安排下一批采购：";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("优先采购销量高且库存低的品类；水果类商品注意控制单次采购量以减少损耗。");
        return result("采购建议", summary,
                List.of(col("name", "商品"), col("category", "品类"), col("daily", "日均销量(件)"),
                        col("stock", "当前库存(件)"), col("suggest", "建议采购(件)")),
                rows, advice);
    }
```

- [ ] **Step 4: 运行测试确认通过**

Run: `.\mvnw.cmd test -Dtest=AiAnalyticsServiceTest`

Expected: `Tests run: 10, Failures: 0, Errors: 0` 且 `BUILD SUCCESS`。

- [ ] **Step 5: 提交**

```bash
git add src/main/java/com/itwangkai/service/AiAnalyticsService.java src/test/java/com/itwangkai/service/AiAnalyticsServiceTest.java
git commit -m "feat: add inventory and purchase analytics topics" -- src/main/java/com/itwangkai/service/AiAnalyticsService.java src/test/java/com/itwangkai/service/AiAnalyticsServiceTest.java
```

---

### Task 5: 客户类主题（客户复购、会员运营、区域分析、客户流失）

**Files:**
- Modify: `src/main/java/com/itwangkai/service/AiAnalyticsService.java`
- Test: `src/test/java/com/itwangkai/service/AiAnalyticsServiceTest.java`

**Interfaces:**
- Consumes: Task 2 的 `Context`、`customerAggregates` 与辅助方法。
- Produces: `public Map<String,Object> customerRepurchase()`、`memberOperation()`、`regionAnalysis()`、`customerChurn()` 及对应 `computeXxx(Context)`；私有辅助 `levelLabel(String)`。

- [ ] **Step 1: 追加失败测试**

在 `AiAnalyticsServiceTest` 类末尾追加：

```java
    @Test
    void 客户复购按累计消费排序() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeCustomerRepurchase(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(2, rows.size());
        assertEquals("客户C", rows.get(0).get("name"));
        assertEquals(3, rows.get(0).get("orders"));
    }

    @Test
    void 会员运营按等级分层统计() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeMemberOperation(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(4, rows.size());
        Map<String, Object> vip = rows.get(0);
        assertEquals("VIP 客户", vip.get("level"));
        assertEquals(1, vip.get("customers"));
        assertEquals("80.00", String.valueOf(vip.get("spent")));
    }

    @Test
    void 区域分析按消费金额排序() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeRegionAnalysis(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(3, rows.size());
        assertEquals("广州", rows.get(0).get("city"));
    }

    @Test
    void 客户流失识别三十天未下单客户() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeCustomerChurn(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(1, rows.size());
        assertEquals("客户C", rows.get(0).get("name"));
    }
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd test -Dtest=AiAnalyticsServiceTest`

Expected: 编译错误 `cannot find symbol: method computeCustomerRepurchase` 等。

- [ ] **Step 3: 实现客户类 compute 方法**

在 `computePurchaseAdvice` 方法之后插入：

```java
    public Map<String, Object> customerRepurchase() {
        return computeCustomerRepurchase(loadContext());
    }

    Map<String, Object> computeCustomerRepurchase(Context ctx) {
        Map<String, Customer> customerById = customerById(ctx);
        Map<String, List<String>> preferredCategories = new HashMap<>();
        for (CustomerPreference preference : ctx.preferences) {
            preferredCategories.computeIfAbsent(preference.getCustomerId(), k -> new ArrayList<>())
                    .add(preference.getCategory());
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, Map<String, Object>> entry : ctx.customerAggregates.entrySet()) {
            Object countValue = entry.getValue().get("orderCount");
            int orderCount = countValue instanceof Number ? ((Number) countValue).intValue() : 0;
            if (orderCount < 2) {
                continue;
            }
            Object spentValue = entry.getValue().get("totalSpent");
            BigDecimal totalSpent = spentValue instanceof Number
                    ? new BigDecimal(spentValue.toString()) : BigDecimal.ZERO;
            Object lastValue = entry.getValue().get("lastOrderAt");
            String lastOrder = lastValue == null ? "-" : String.valueOf(lastValue);
            Customer customer = customerById.get(entry.getKey());
            String name = customer == null || customer.getName() == null
                    ? entry.getKey() : customer.getName();
            String city = customer == null || customer.getCity() == null ? "-" : customer.getCity();
            String categories = String.join("、",
                    preferredCategories.getOrDefault(entry.getKey(), List.of()));
            rows.add(row("name", name, "city", city, "orders", orderCount,
                    "spent", totalSpent.setScale(2, RoundingMode.HALF_UP),
                    "lastOrder", lastOrder, "categories", categories.isEmpty() ? "-" : categories));
        }
        rows.sort(Comparator.comparing(
                (Map<String, Object> m) -> (BigDecimal) m.get("spent")).reversed());
        rows = rows.stream().limit(5).toList();
        String summary = rows.isEmpty()
                ? "暂无复购 2 次以上的高价值客户。"
                : "找到 " + rows.size() + " 位高价值复购客户，建议重点维护：";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("对复购客户按其偏好品类推送新品与组合礼盒，并发放专属优惠券。");
        return result("客户复购", summary,
                List.of(col("name", "客户"), col("city", "城市"), col("orders", "下单次数"),
                        col("spent", "累计消费(元)"), col("lastOrder", "最近下单"),
                        col("categories", "偏好品类")),
                rows, advice);
    }

    public Map<String, Object> memberOperation() {
        return computeMemberOperation(loadContext());
    }

    Map<String, Object> computeMemberOperation(Context ctx) {
        Map<String, List<Customer>> byLevel = ctx.customers.stream().collect(Collectors.groupingBy(
                customer -> customer.getMemberLevel() == null ? "normal" : customer.getMemberLevel()));
        List<String> levelOrder = List.of("vip", "gold", "silver", "normal");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String level : levelOrder) {
            List<Customer> customers = byLevel.getOrDefault(level, List.of());
            BigDecimal totalSpent = BigDecimal.ZERO;
            int orderCount = 0;
            for (Customer customer : customers) {
                Map<String, Object> aggregate = ctx.customerAggregates.get(customer.getId());
                if (aggregate == null) {
                    continue;
                }
                Object spent = aggregate.get("totalSpent");
                Object count = aggregate.get("orderCount");
                if (spent instanceof Number) {
                    totalSpent = totalSpent.add(new BigDecimal(spent.toString()));
                }
                if (count instanceof Number) {
                    orderCount += ((Number) count).intValue();
                }
            }
            BigDecimal avg = customers.isEmpty() ? BigDecimal.ZERO
                    : totalSpent.divide(BigDecimal.valueOf(customers.size()), 2, RoundingMode.HALF_UP);
            rows.add(row("level", levelLabel(level), "customers", customers.size(),
                    "orders", orderCount, "spent", totalSpent.setScale(2, RoundingMode.HALF_UP),
                    "avg", avg.setScale(2, RoundingMode.HALF_UP)));
        }
        String summary = "当前会员分布：VIP " + byLevel.getOrDefault("vip", List.of()).size()
                + " 人、黄金 " + byLevel.getOrDefault("gold", List.of()).size()
                + " 人、白银 " + byLevel.getOrDefault("silver", List.of()).size()
                + " 人、普通 " + byLevel.getOrDefault("normal", List.of()).size() + " 人。";
        return result("会员运营", summary,
                List.of(col("level", "等级"), col("customers", "人数"), col("orders", "订单数"),
                        col("spent", "累计消费(元)"), col("avg", "人均消费(元)")),
                rows, List.of(
                        "VIP 客户：提供专属客服与新品优先试吃。",
                        "黄金/白银会员：推送满减券与组合礼盒促进升级。",
                        "普通客户：通过热销单品体验价引导注册与复购。"));
    }

    public Map<String, Object> regionAnalysis() {
        return computeRegionAnalysis(loadContext());
    }

    Map<String, Object> computeRegionAnalysis(Context ctx) {
        Map<String, List<Customer>> byCity = ctx.customers.stream().collect(Collectors.groupingBy(
                customer -> customer.getCity() == null || customer.getCity().isBlank()
                        ? "未知" : customer.getCity()));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, List<Customer>> entry : byCity.entrySet()) {
            int orderCount = 0;
            BigDecimal totalSpent = BigDecimal.ZERO;
            for (Customer customer : entry.getValue()) {
                Map<String, Object> aggregate = ctx.customerAggregates.get(customer.getId());
                if (aggregate == null) {
                    continue;
                }
                Object count = aggregate.get("orderCount");
                Object spent = aggregate.get("totalSpent");
                if (count instanceof Number) {
                    orderCount += ((Number) count).intValue();
                }
                if (spent instanceof Number) {
                    totalSpent = totalSpent.add(new BigDecimal(spent.toString()));
                }
            }
            rows.add(row("city", entry.getKey(), "customers", entry.getValue().size(),
                    "orders", orderCount, "spent", totalSpent.setScale(2, RoundingMode.HALF_UP)));
        }
        rows.sort(Comparator.comparing(
                (Map<String, Object> m) -> (BigDecimal) m.get("spent")).reversed());
        rows = rows.stream().limit(6).toList();
        String summary = rows.isEmpty() ? "暂无客户区域数据。" : "客户主要集中在以下城市：";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("消费最高的城市可加大推广投放；不同城市偏好差异可通过品类趋势进一步确认。");
        return result("区域分析", summary,
                List.of(col("city", "城市"), col("customers", "客户数"),
                        col("orders", "订单数"), col("spent", "消费金额(元)")),
                rows, advice);
    }

    public Map<String, Object> customerChurn() {
        return computeCustomerChurn(loadContext());
    }

    Map<String, Object> computeCustomerChurn(Context ctx) {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(30);
        Map<String, Customer> customerById = customerById(ctx);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, Map<String, Object>> entry : ctx.customerAggregates.entrySet()) {
            Object lastValue = entry.getValue().get("lastOrderAt");
            if (!(lastValue instanceof LocalDateTime lastOrderAt) || !lastOrderAt.isBefore(cutoff)) {
                continue;
            }
            Customer customer = customerById.get(entry.getKey());
            String name = customer == null || customer.getName() == null
                    ? entry.getKey() : customer.getName();
            String city = customer == null || customer.getCity() == null ? "-" : customer.getCity();
            String level = customer == null ? "normal" : customer.getMemberLevel();
            rows.add(row("name", name, "city", city, "level", levelLabel(level),
                    "lastOrder", lastOrderAt.toLocalDate().toString()));
        }
        rows.sort(Comparator.comparing(
                (Map<String, Object> m) -> String.valueOf(m.get("lastOrder"))));
        rows = rows.stream().limit(6).toList();
        String summary = rows.isEmpty()
                ? "近 30 天未发现流失客户。"
                : "发现 " + rows.size() + " 位超过 30 天未下单的客户：";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("向流失客户推送专属优惠券与当季热销水果，并电话回访了解原因。");
        return result("客户流失", summary,
                List.of(col("name", "客户"), col("city", "城市"), col("level", "等级"),
                        col("lastOrder", "最近下单")),
                rows, advice);
    }

    private static String levelLabel(String level) {
        return switch (level) {
            case "vip" -> "VIP 客户";
            case "gold" -> "黄金会员";
            case "silver" -> "白银会员";
            default -> "普通客户";
        };
    }
```

- [ ] **Step 4: 运行测试确认通过**

Run: `.\mvnw.cmd test -Dtest=AiAnalyticsServiceTest`

Expected: `Tests run: 14, Failures: 0, Errors: 0` 且 `BUILD SUCCESS`。

- [ ] **Step 5: 提交**

```bash
git add src/main/java/com/itwangkai/service/AiAnalyticsService.java src/test/java/com/itwangkai/service/AiAnalyticsServiceTest.java
git commit -m "feat: add customer analytics topics" -- src/main/java/com/itwangkai/service/AiAnalyticsService.java src/test/java/com/itwangkai/service/AiAnalyticsServiceTest.java
```

---

### Task 6: 服务与风险类主题（订单分析、售后复盘、取消订单、物流风险）

**Files:**
- Modify: `src/main/java/com/itwangkai/service/AiAnalyticsService.java`
- Test: `src/test/java/com/itwangkai/service/AiAnalyticsServiceTest.java`

**Interfaces:**
- Consumes: Task 2 的 `Context` 与辅助方法；测试需要 `AfterSales`、`Shipping`、`LogisticsTimeline` pojo。
- Produces: `public Map<String,Object> orderPriority()`、`afterSalesReview()`、`cancelledOrders()`、`logisticsRisk()` 及对应 `computeXxx(Context)`；私有辅助 `orderStatusLabel(String)`、`afterSalesTypeLabel(String)`、`isRiskyShipping(Shipping, Context)`（Task 7 复用）。

- [ ] **Step 1: 追加失败测试（含新增 import 与测试数据构造）**

在 `AiAnalyticsServiceTest` 的 import 区补充：

```java
import com.itwangkai.pojo.AfterSales;
import com.itwangkai.pojo.LogisticsTimeline;
import com.itwangkai.pojo.Shipping;
```

在类中追加测试数据构造方法：

```java
    private static AiAnalyticsService.Context afterSalesContext() {
        AiAnalyticsService.Context ctx = sampleContext();
        AfterSales refund = new AfterSales();
        refund.setId("A1");
        refund.setAfterSalesType("refundOnly");
        refund.setReason("水果破损");
        refund.setStatus("pending");
        AfterSales replacement = new AfterSales();
        replacement.setId("A2");
        replacement.setAfterSalesType("replacement");
        replacement.setReason("错发漏发");
        replacement.setStatus("completed");
        ctx.afterSales = List.of(refund, replacement);
        return ctx;
    }

    private static AiAnalyticsService.Context logisticsContext() {
        AiAnalyticsService.Context ctx = sampleContext();
        Shipping stale = new Shipping();
        stale.setId("S1");
        stale.setOrderId("O1");
        stale.setShippingCompany("顺丰速运");
        stale.setShippedAt(LocalDateTime.now().minusDays(6));
        Shipping fine = new Shipping();
        fine.setId("S2");
        fine.setOrderId("O2");
        fine.setShippingCompany("中通快递");
        fine.setShippedAt(LocalDateTime.now().minusHours(5));
        LogisticsTimeline inTransit = new LogisticsTimeline();
        inTransit.setId("L1");
        inTransit.setShippingId("S1");
        inTransit.setTitle("运输中");
        inTransit.setEventTime(LocalDateTime.now().minusDays(2));
        LogisticsTimeline delivered = new LogisticsTimeline();
        delivered.setId("L2");
        delivered.setShippingId("S2");
        delivered.setTitle("已签收");
        delivered.setEventTime(LocalDateTime.now().minusHours(1));
        ctx.shippings = List.of(stale, fine);
        ctx.logistics = List.of(inTransit, delivered);
        return ctx;
    }
```

在类末尾追加测试：

```java
    @Test
    void 订单分析统计各状态数量() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeOrderPriority(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(6, rows.size());
        assertTrue(String.valueOf(result.get("summary")).contains("待发货 1 单"));
        assertTrue(String.valueOf(result.get("summary")).contains("售后处理中 0 单"));
    }

    @Test
    void 售后复盘按类型聚合() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeAfterSalesReview(afterSalesContext());

        assertTrue(String.valueOf(result.get("summary")).contains("2 单"));
        assertTrue(String.valueOf(result.get("summary")).contains("待处理 1 单"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(2, rows.size());
        assertTrue(String.valueOf(result.get("advice")).contains("水果破损"));
    }

    @Test
    void 取消订单统计金额与品类() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeCancelledOrders(sampleContext());

        assertTrue(String.valueOf(result.get("summary")).contains("1 单"));
        assertTrue(String.valueOf(result.get("summary")).contains("20.00"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(1, rows.size());
        assertEquals("苹果", rows.get(0).get("category"));
    }

    @Test
    void 物流风险识别发货超时未签收() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeLogisticsRisk(logisticsContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(1, rows.size());
        assertEquals("O1", rows.get(0).get("orderNo"));
        assertTrue(String.valueOf(rows.get(0).get("risk")).contains("5 天"));
    }
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd test -Dtest=AiAnalyticsServiceTest`

Expected: 编译错误 `cannot find symbol: method computeOrderPriority` 等。

- [ ] **Step 3: 实现服务与风险类 compute 方法**

在 `levelLabel` 方法之后插入：

```java
    public Map<String, Object> orderPriority() {
        return computeOrderPriority(loadContext());
    }

    Map<String, Object> computeOrderPriority(Context ctx) {
        List<String> statuses = List.of("pendingShipment", "afterSale", "pendingPayment",
                "shipped", "completed", "cancelled");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String status : statuses) {
            long count = ctx.orders.stream()
                    .filter(o -> status.equals(o.getOrderStatus()))
                    .count();
            rows.add(row("status", orderStatusLabel(status), "count", count));
        }
        long pendingShipment = (long) rows.get(0).get("count");
        long afterSale = (long) rows.get(1).get("count");
        long pendingPayment = (long) rows.get(2).get("count");
        String summary = "当前待发货 " + pendingShipment + " 单、售后处理中 " + afterSale
                + " 单、待付款 " + pendingPayment + " 单。";
        return result("订单分析", summary,
                List.of(col("status", "状态"), col("count", "数量(单)")),
                rows, List.of(
                        "第一优先级：待发货订单，避免超时发货。",
                        "第二优先级：售后处理中订单，避免投诉升级。",
                        "第三优先级：待付款订单，可发送催付提醒。"));
    }

    public Map<String, Object> afterSalesReview() {
        return computeAfterSalesReview(loadContext());
    }

    Map<String, Object> computeAfterSalesReview(Context ctx) {
        long pending = ctx.afterSales.stream()
                .filter(a -> "pending".equals(a.getStatus()))
                .count();
        long total = ctx.afterSales.size();
        Map<String, Long> byType = ctx.afterSales.stream()
                .collect(Collectors.groupingBy(AfterSales::getAfterSalesType, Collectors.counting()));
        List<String> types = List.of("refundOnly", "returnRefund", "replacement");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String type : types) {
            long count = byType.getOrDefault(type, 0L);
            if (count == 0) {
                continue;
            }
            String share = total == 0 ? "0%" : Math.round(count * 100.0 / total) + "%";
            rows.add(row("type", afterSalesTypeLabel(type), "count", count, "share", share));
        }
        Map<String, Long> byReason = ctx.afterSales.stream()
                .filter(a -> a.getReason() != null && !a.getReason().isBlank())
                .collect(Collectors.groupingBy(AfterSales::getReason, Collectors.counting()));
        List<String> topReasons = byReason.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(3)
                .map(Map.Entry::getKey)
                .toList();
        String summary = "当前共有售后申请 " + total + " 单，其中待处理 " + pending + " 单。";
        List<String> advice = new ArrayList<>();
        if (pending > 0) {
            advice.add("请优先处理待处理售后，避免客户投诉升级。");
        }
        if (!topReasons.isEmpty()) {
            advice.add("常见售后原因：" + String.join("、", topReasons)
                    + "。建议加强包装与品控，降低售后率。");
        }
        if (advice.isEmpty()) {
            advice.add("售后情况正常，继续保持品控。");
        }
        return result("售后复盘", summary,
                List.of(col("type", "售后类型"), col("count", "单数"), col("share", "占比")),
                rows, advice);
    }

    public Map<String, Object> cancelledOrders() {
        return computeCancelledOrders(loadContext());
    }

    Map<String, Object> computeCancelledOrders(Context ctx) {
        List<Order> cancelled = ctx.orders.stream()
                .filter(o -> "cancelled".equals(o.getOrderStatus()))
                .toList();
        BigDecimal totalAmount = cancelled.stream()
                .map(o -> o.getTotalAmount() == null ? BigDecimal.ZERO : o.getTotalAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal avgAmount = cancelled.isEmpty() ? BigDecimal.ZERO
                : totalAmount.divide(BigDecimal.valueOf(cancelled.size()), 2, RoundingMode.HALF_UP);
        Map<String, Product> productById = productById(ctx);
        Set<String> cancelledIds = cancelled.stream().map(Order::getId).collect(Collectors.toSet());
        Map<String, Integer> categoryQuantity = new HashMap<>();
        for (OrderProduct op : ctx.orderProducts) {
            if (!cancelledIds.contains(op.getOrderId())) {
                continue;
            }
            Product product = productById.get(op.getProductId());
            String category = product == null || product.getCategory() == null
                    ? "未分类" : product.getCategory();
            categoryQuantity.merge(category,
                    op.getQuantity() == null ? 0 : op.getQuantity(), Integer::sum);
        }
        List<Map<String, Object>> rows = categoryQuantity.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(5)
                .map(e -> row("category", e.getKey(), "quantity", e.getValue()))
                .toList();
        String summary = cancelled.isEmpty()
                ? "暂无取消订单。"
                : "共取消 " + cancelled.size() + " 单，取消金额合计 " + money(totalAmount)
                        + " 元，平均每单 " + money(avgAmount) + " 元。";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("取消订单主要集中在品类："
                        + rows.stream().map(r -> String.valueOf(r.get("category"))).collect(Collectors.joining("、"))
                        + "，建议优化配送时效与库存承诺。");
        return result("取消订单", summary,
                List.of(col("category", "品类"), col("quantity", "取消件数")),
                rows, advice);
    }

    public Map<String, Object> logisticsRisk() {
        return computeLogisticsRisk(loadContext());
    }

    Map<String, Object> computeLogisticsRisk(Context ctx) {
        Map<String, Order> orderById = ctx.orders.stream()
                .collect(Collectors.toMap(Order::getId, o -> o));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Shipping shipping : ctx.shippings) {
            if (!isRiskyShipping(shipping, ctx)) {
                continue;
            }
            List<LogisticsTimeline> events = ctx.logistics.stream()
                    .filter(l -> shipping.getId().equals(l.getShippingId()))
                    .toList();
            LocalDateTime lastEvent = events.stream()
                    .map(LogisticsTimeline::getEventTime)
                    .filter(Objects::nonNull)
                    .max(LocalDateTime::compareTo)
                    .orElse(shipping.getShippedAt());
            boolean stale = lastEvent.isBefore(LocalDateTime.now().minusDays(3));
            Order order = orderById.get(shipping.getOrderId());
            rows.add(row("orderNo", order == null ? shipping.getOrderId() : order.getOrderNo(),
                    "company", shipping.getShippingCompany() == null ? "-" : shipping.getShippingCompany(),
                    "shippedAt", shipping.getShippedAt().toLocalDate().toString(),
                    "risk", stale ? "超过 3 天无物流更新" : "发货超过 5 天未签收"));
        }
        String summary = rows.isEmpty() ? "暂无物流风险订单。"
                : "发现 " + rows.size() + " 单存在物流风险：";
        List<String> advice = rows.isEmpty()
                ? List.of()
                : List.of("请联系承运商核实上述订单运输状态，并及时同步客户预计送达时间。");
        return result("物流风险", summary,
                List.of(col("orderNo", "订单号"), col("company", "物流公司"),
                        col("shippedAt", "发货日期"), col("risk", "风险描述")),
                rows, advice);
    }

    private static boolean isRiskyShipping(Shipping shipping, Context ctx) {
        if (shipping.getShippedAt() == null) {
            return false;
        }
        List<LogisticsTimeline> events = ctx.logistics.stream()
                .filter(l -> shipping.getId().equals(l.getShippingId()))
                .toList();
        boolean delivered = events.stream().anyMatch(l -> l.getTitle() != null
                && (l.getTitle().contains("签收") || l.getTitle().contains("完成")));
        if (delivered) {
            return false;
        }
        LocalDateTime lastEvent = events.stream()
                .map(LogisticsTimeline::getEventTime)
                .filter(Objects::nonNull)
                .max(LocalDateTime::compareTo)
                .orElse(shipping.getShippedAt());
        return lastEvent.isBefore(LocalDateTime.now().minusDays(3))
                || shipping.getShippedAt().isBefore(LocalDateTime.now().minusDays(5));
    }

    private static String orderStatusLabel(String status) {
        return switch (status) {
            case "pendingShipment" -> "待发货";
            case "afterSale" -> "售后处理中";
            case "pendingPayment" -> "待付款";
            case "shipped" -> "已发货";
            case "completed" -> "已完成";
            case "cancelled" -> "已取消";
            default -> status;
        };
    }

    private static String afterSalesTypeLabel(String type) {
        return switch (type) {
            case "refundOnly" -> "仅退款";
            case "returnRefund" -> "退货退款";
            case "replacement" -> "换货补发";
            default -> type;
        };
    }
```

- [ ] **Step 4: 运行测试确认通过**

Run: `.\mvnw.cmd test -Dtest=AiAnalyticsServiceTest`

Expected: `Tests run: 18, Failures: 0, Errors: 0` 且 `BUILD SUCCESS`。

- [ ] **Step 5: 提交**

```bash
git add src/main/java/com/itwangkai/service/AiAnalyticsService.java src/test/java/com/itwangkai/service/AiAnalyticsServiceTest.java
git commit -m "feat: add order, after-sales, cancellation and logistics analytics" -- src/main/java/com/itwangkai/service/AiAnalyticsService.java src/test/java/com/itwangkai/service/AiAnalyticsServiceTest.java
```

---

### Task 7: 综合类主题（经营日报、明日重点、活动策划）

**Files:**
- Modify: `src/main/java/com/itwangkai/service/AiAnalyticsService.java`
- Test: `src/test/java/com/itwangkai/service/AiAnalyticsServiceTest.java`

**Interfaces:**
- Consumes: Task 2 的 `Context` 与辅助方法；Task 6 的 `isRiskyShipping(Shipping, Context)`。
- Produces: `public Map<String,Object> dailyReport()`、`tomorrowPriorities()`、`activityPlan()` 及对应 `computeXxx(Context)`；私有辅助 `countLogisticsRisk(Context)`。

- [ ] **Step 1: 追加失败测试**

在 `AiAnalyticsServiceTest` 类末尾追加：

```java
    @Test
    void 经营日报汇总关键指标() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeDailyReport(sampleContext());

        String summary = String.valueOf(result.get("summary"));
        assertTrue(summary.contains("90.00"), summary);
        assertTrue(summary.contains("2 单"), summary);
        assertTrue(summary.contains("2 件"), summary);
        assertTrue(summary.contains("1 单"), summary);
    }

    @Test
    void 明日重点输出五项待办() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeTomorrowPriorities(logisticsContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(5, rows.size());
        assertEquals(1, rows.get(0).get("priority"));
        assertTrue(String.valueOf(rows.get(0).get("note")).contains("1 单"));
    }

    @Test
    void 活动策划组合热销滞销与会员() {
        AiAnalyticsService service = new AiAnalyticsService();
        Map<String, Object> result = service.computeActivityPlan(sampleContext());

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(3, rows.size());
        assertTrue(String.valueOf(rows.get(0).get("target")).contains("红富士苹果"));
        assertTrue(String.valueOf(rows.get(1).get("target")).contains("海南芒果"));
    }
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd test -Dtest=AiAnalyticsServiceTest`

Expected: 编译错误 `cannot find symbol: method computeDailyReport` 等。

- [ ] **Step 3: 实现综合类 compute 方法**

在 `afterSalesTypeLabel` 方法之后插入：

```java
    public Map<String, Object> dailyReport() {
        return computeDailyReport(loadContext());
    }

    Map<String, Object> computeDailyReport(Context ctx) {
        LocalDate today = LocalDate.now();
        List<Order> todayOrders = ctx.orders.stream()
                .filter(o -> o.getPaidAt() != null && o.getPaidAt().toLocalDate().equals(today))
                .toList();
        BigDecimal todaySales = todayOrders.stream()
                .map(o -> o.getTotalAmount() == null ? BigDecimal.ZERO : o.getTotalAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        long lowStock = ctx.products.stream()
                .filter(p -> (p.getStock() == null ? 0 : p.getStock()) < LOW_STOCK_THRESHOLD)
                .count();
        long pendingShipment = ctx.orders.stream()
                .filter(o -> "pendingShipment".equals(o.getOrderStatus()))
                .count();
        long pendingAfterSales = ctx.afterSales.stream()
                .filter(a -> "pending".equals(a.getStatus()))
                .count();
        List<Map<String, Object>> rows = List.of(
                row("metric", "今日销售额", "value", money(todaySales) + " 元"),
                row("metric", "今日订单", "value", todayOrders.size() + " 单"),
                row("metric", "累计订单", "value", ctx.orders.size() + " 单"),
                row("metric", "在售商品", "value", ctx.products.size() + " 款"),
                row("metric", "低库存商品", "value", lowStock + " 件"),
                row("metric", "待发货订单", "value", pendingShipment + " 单"),
                row("metric", "售后待处理", "value", pendingAfterSales + " 单"));
        String summary = "今日经营日报：销售额 " + money(todaySales) + " 元，成交 "
                + todayOrders.size() + " 单；低库存商品 " + lowStock + " 件，待发货 "
                + pendingShipment + " 单，售后待处理 " + pendingAfterSales + " 单。";
        return result("经营日报", summary,
                List.of(col("metric", "指标"), col("value", "数值")),
                rows, List.of("明日优先处理发货、补货与售后事项，具体见“明日重点”。"));
    }

    public Map<String, Object> tomorrowPriorities() {
        return computeTomorrowPriorities(loadContext());
    }

    Map<String, Object> computeTomorrowPriorities(Context ctx) {
        long pendingShipment = ctx.orders.stream()
                .filter(o -> "pendingShipment".equals(o.getOrderStatus()))
                .count();
        long pendingAfterSales = ctx.afterSales.stream()
                .filter(a -> "pending".equals(a.getStatus()))
                .count();
        long logisticsRisk = countLogisticsRisk(ctx);
        Product lowestStock = ctx.products.stream()
                .filter(p -> (p.getStock() == null ? 0 : p.getStock()) < LOW_STOCK_THRESHOLD)
                .min(Comparator.comparingInt(p -> p.getStock() == null ? 0 : p.getStock()))
                .orElse(null);
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(row("priority", 1, "item", "处理待发货订单",
                "note", pendingShipment + " 单待发货，避免超时"));
        rows.add(row("priority", 2, "item", "补充低库存商品",
                "note", lowestStock == null ? "暂无紧急补货需求" : "优先补货：" + lowestStock.getName()));
        rows.add(row("priority", 3, "item", "处理售后申请",
                "note", pendingAfterSales + " 单待处理"));
        rows.add(row("priority", 4, "item", "跟进物流风险",
                "note", logisticsRisk + " 单需联系承运商"));
        rows.add(row("priority", 5, "item", "复盘取消订单",
                "note", "分析取消原因并优化配送与承诺"));
        return result("明日重点", "明天最需要处理的 5 件事：",
                List.of(col("priority", "优先级"), col("item", "事项"), col("note", "说明")),
                rows, List.of("按优先级逐项处理，处理完一项勾销一项。"));
    }

    public Map<String, Object> activityPlan() {
        return computeActivityPlan(loadContext());
    }

    Map<String, Object> computeActivityPlan(Context ctx) {
        List<Order> weekOrders = salesOrders(ctx, 7);
        Map<String, Integer> quantity = quantityByProduct(ctx, weekOrders);
        Map<String, Product> productById = productById(ctx);
        List<String> hotNames = quantity.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(3)
                .map(e -> productById.get(e.getKey()) == null
                        ? e.getKey() : productById.get(e.getKey()).getName())
                .toList();
        List<String> slowNames = ctx.products.stream()
                .filter(p -> quantity.getOrDefault(p.getId(), 0) == 0
                        && (p.getStock() == null ? 0 : p.getStock()) >= LOW_STOCK_THRESHOLD)
                .limit(3)
                .map(Product::getName)
                .toList();
        long vipCount = ctx.customers.stream()
                .filter(c -> "vip".equals(c.getMemberLevel()) || "gold".equals(c.getMemberLevel()))
                .count();
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(row("plan", "热销组合礼盒",
                "target", hotNames.isEmpty() ? "热销单品" : String.join("、", hotNames),
                "content", "组合售价满 99 减 15"));
        rows.add(row("plan", "滞销清仓",
                "target", slowNames.isEmpty() ? "暂无滞销商品" : String.join("、", slowNames),
                "content", "9 折限时 3 天清仓"));
        rows.add(row("plan", "会员专享日",
                "target", vipCount + " 位高价值会员",
                "content", "会员日满 128 减 20"));
        return result("活动策划", "基于热销、滞销与会员结构，为您推荐以下周末活动方案：",
                List.of(col("plan", "活动"), col("target", "目标商品/人群"), col("content", "方案内容")),
                rows, List.of("活动前备足热销商品库存，控制滞销商品促销力度，活动后复盘转化数据。"));
    }

    private static long countLogisticsRisk(Context ctx) {
        return ctx.shippings.stream()
                .filter(shipping -> isRiskyShipping(shipping, ctx))
                .count();
    }
```

- [ ] **Step 4: 运行测试确认通过**

Run: `.\mvnw.cmd test -Dtest=AiAnalyticsServiceTest`

Expected: `Tests run: 21, Failures: 0, Errors: 0` 且 `BUILD SUCCESS`。

- [ ] **Step 5: 提交**

```bash
git add src/main/java/com/itwangkai/service/AiAnalyticsService.java src/test/java/com/itwangkai/service/AiAnalyticsServiceTest.java
git commit -m "feat: add daily report, tomorrow priorities and activity plan" -- src/main/java/com/itwangkai/service/AiAnalyticsService.java src/test/java/com/itwangkai/service/AiAnalyticsServiceTest.java
```

---

### Task 8: 重构 generateReply 接入分析引擎

**Files:**
- Modify: `src/main/java/com/itwangkai/service/AiAssistantService.java`
- Test: `src/test/java/com/itwangkai/service/AiAssistantServiceTest.java`（新建）

**Interfaces:**
- Consumes: `AiTopic.classify(String)`（Task 1）；`AiAnalyticsService` 全部 20 个 public 方法（Task 2–7）。
- Produces: `private String generateReply(String content)`（保持原有签名，`sendMessage` 无需改动）；`static String formatReply(Map<String,Object>)`（供测试）。

- [ ] **Step 1: 写失败测试**

创建 `src/test/java/com/itwangkai/service/AiAssistantServiceTest.java`：

```java
package com.itwangkai.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

class AiAssistantServiceTest {

    @Test
    void formatReply生成Markdown表格与建议() {
        Map<String, Object> result = Map.of(
                "title", "库存预警",
                "summary", "当前低库存或售罄商品 1 件。",
                "columns", List.of(
                        Map.of("key", "name", "label", "商品"),
                        Map.of("key", "stock", "label", "当前库存(件)")),
                "rows", List.of(Map.of("name", "云南蓝莓", "stock", 3)),
                "advice", List.of("建议优先补货云南蓝莓。"));

        String text = AiAssistantService.formatReply(result);

        assertTrue(text.contains("**库存预警**"));
        assertTrue(text.contains("| 商品 | 当前库存(件) |"));
        assertTrue(text.contains("| 云南蓝莓 | 3 |"));
        assertTrue(text.contains("- 建议优先补货云南蓝莓。"));
    }

    @Test
    void formatReply空数据不报错() {
        Map<String, Object> result = Map.of(
                "title", "热销商品",
                "summary", "近 7 天暂无销售数据。",
                "columns", List.of(),
                "rows", List.of(),
                "advice", List.of());

        String text = AiAssistantService.formatReply(result);

        assertTrue(text.contains("近 7 天暂无销售数据。"));
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd test -Dtest=AiAssistantServiceTest`

Expected: 编译错误 `cannot find symbol: method formatReply`。

- [ ] **Step 3: 重构 AiAssistantService**

3.1 修改 import：删除 `import com.itwangkai.pojo.AfterSales;`，新增 `import java.util.stream.Collectors;`（`java.util.List`、`java.util.Locale`、`java.util.Map` 已存在，继续保留）。

3.2 在 `@Autowired private AiSessionMapper aiSessionMapper;` 之后新增字段：

```java
    @Autowired
    private AiAnalyticsService aiAnalyticsService;
```

3.3 将现有 `private String generateReply(String content) { ... }` 整个方法体替换为：

```java
    private String generateReply(String content) {
        AiTopic topic = AiTopic.classify(content);
        Map<String, Object> result = switch (topic) {
            case TODAY_OVERVIEW -> aiAnalyticsService.todayOverview();
            case HOT_PRODUCTS -> aiAnalyticsService.hotProducts();
            case INVENTORY_RISK -> aiAnalyticsService.inventoryRisk();
            case ORDER_PRIORITY -> aiAnalyticsService.orderPriority();
            case CUSTOMER_REPURCHASE -> aiAnalyticsService.customerRepurchase();
            case AFTER_SALES_REVIEW -> aiAnalyticsService.afterSalesReview();
            case MARGIN_OPPORTUNITY -> aiAnalyticsService.marginOpportunity();
            case SLOW_MOVING -> aiAnalyticsService.slowMoving();
            case REPLENISHMENT_PLAN -> aiAnalyticsService.replenishmentPlan();
            case MEMBER_OPERATION -> aiAnalyticsService.memberOperation();
            case REGION_ANALYSIS -> aiAnalyticsService.regionAnalysis();
            case CATEGORY_TREND -> aiAnalyticsService.categoryTrend();
            case CANCELLED_ORDERS -> aiAnalyticsService.cancelledOrders();
            case LOGISTICS_RISK -> aiAnalyticsService.logisticsRisk();
            case PRICING_ADVICE -> aiAnalyticsService.pricingAdvice();
            case ACTIVITY_PLAN -> aiAnalyticsService.activityPlan();
            case CUSTOMER_CHURN -> aiAnalyticsService.customerChurn();
            case PURCHASE_ADVICE -> aiAnalyticsService.purchaseAdvice();
            case DAILY_REPORT -> aiAnalyticsService.dailyReport();
            case TOMORROW_PRIORITIES -> aiAnalyticsService.tomorrowPriorities();
            default -> aiAnalyticsService.todayOverview();
        };
        String reply = formatReply(result);
        if (topic == AiTopic.UNKNOWN) {
            reply += "\n\n您可以点击左侧推荐问题，或直接询问：库存、热销、售后、会员、物流、日报等。";
        }
        return reply;
    }

    /** 将分析引擎的结构化结果格式化为 Markdown 文本。 */
    static String formatReply(Map<String, Object> result) {
        StringBuilder reply = new StringBuilder();
        Object title = result.get("title");
        Object summary = result.get("summary");
        if (title != null && !String.valueOf(title).isBlank()) {
            reply.append("**").append(title).append("**\n\n");
        }
        if (summary != null && !String.valueOf(summary).isBlank()) {
            reply.append(summary).append("\n\n");
        }
        @SuppressWarnings("unchecked")
        List<Map<String, String>> columns = (List<Map<String, String>>) result.get("columns");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        if (columns != null && !columns.isEmpty() && rows != null && !rows.isEmpty()) {
            reply.append("| ");
            reply.append(columns.stream().map(c -> c.get("label")).collect(Collectors.joining(" | ")));
            reply.append(" |\n| ");
            reply.append(columns.stream().map(c -> "---").collect(Collectors.joining(" | ")));
            reply.append(" |\n");
            for (Map<String, Object> row : rows) {
                reply.append("| ");
                reply.append(columns.stream()
                        .map(c -> String.valueOf(
                                row.get(c.get("key")) == null ? "" : row.get(c.get("key"))))
                        .collect(Collectors.joining(" | ")));
                reply.append(" |\n");
            }
            reply.append("\n");
        }
        @SuppressWarnings("unchecked")
        List<String> advice = (List<String>) result.get("advice");
        if (advice != null && !advice.isEmpty()) {
            reply.append("建议：\n");
            for (String item : advice) {
                reply.append("- ").append(item).append("\n");
            }
        }
        return reply.toString().trim();
    }
```

- [ ] **Step 4: 运行全部后端测试确认通过**

Run: `.\mvnw.cmd test`

Expected: `Tests run: 26, Failures: 0, Errors: 0`（AiTopicTest 2 + AiAnalyticsServiceTest 21 + AiAssistantServiceTest 2 + 原有 1）且 `BUILD SUCCESS`。

- [ ] **Step 5: 提交**

```bash
git add src/main/java/com/itwangkai/service/AiAssistantService.java src/test/java/com/itwangkai/service/AiAssistantServiceTest.java
git commit -m "feat: route AI replies through analytics engine" -- src/main/java/com/itwangkai/service/AiAssistantService.java src/test/java/com/itwangkai/service/AiAssistantServiceTest.java
```

---

### Task 9: 后端集成验证

**Files:** 无代码改动（纯验证）。

- [ ] **Step 1: 全量后端测试**

Run: `.\mvnw.cmd test`

Expected: `Tests run: 26, Failures: 0, Errors: 0`，`BUILD SUCCESS`。

- [ ] **Step 2: 启动后端**

Run: `.\mvnw.cmd spring-boot:run`

Expected: 控制台出现 `Started FruitShopBackendApplication`，8080 端口可访问（`Test-NetConnection localhost -Port 8080` 返回 `True`）。

- [ ] **Step 3: 手动验证 20 个推荐问题**

前端登录后进入 AI 经营助手，逐条点击 20 个推荐提问。每条回答必须：

- 包含真实数字（销售额/单数/件数/百分比），不是固定话术；
- 表格正常显示（浏览器渲染出 `| 商品 | 库存 |` 表头）；
- 回复末尾有"建议："列表；
- 无报错弹出。

Expected: 20 条全部满足；无 `messageApi.error` 弹窗。

---

### Task 10: 前端经营概览卡片

**Files:**
- Modify: `src/merchant/pages/aiAssistant/AIAssistant.jsx`
- Modify: `src/merchant/pages/aiAssistant/AIAssistant.css`

**Interfaces:**
- Consumes: `getAIAssistantOverview()`（已在 `src/merchant/api/aiAssistantApi.js` 存在），返回 `{ todaySales, todayOrderCount, lowStockCount, pendingShipmentCount }`。
- Produces: 页面顶部 4 张 `Statistic` 概览卡片；无接口变化。

> 注意：`Website` 目录没有 git 仓库，本任务及 Task 11 **不做 git 提交**，以 `npm.cmd run build` 成功收尾。

- [ ] **Step 1: 修改 import**

在 `AIAssistant.jsx` 的 `@ant-design/icons` import 中新增：

```jsx
  CarOutlined,
  ShoppingOutlined,
  WarningOutlined,
```

在 `antd` import 中新增 `Statistic`；在 `../../api/aiAssistantApi` import 中新增 `getAIAssistantOverview`。

- [ ] **Step 2: 新增 state 与加载逻辑**

在 `const [historyDeletingId, setHistoryDeletingId] = useState(null)` 之后新增：

```jsx
  const [overview, setOverview] = useState({
    todaySales: 0,
    todayOrderCount: 0,
    lowStockCount: 0,
    pendingShipmentCount: 0,
  })
  const [overviewLoading, setOverviewLoading] = useState(true)
```

在 `loadAssistantData` 对应的 `useEffect` 之后新增（概览加载失败只降级、不阻断聊天）：

```jsx
  useEffect(() => {
    let cancelled = false

    async function loadOverview() {
      try {
        const data = await getAIAssistantOverview()

        if (!cancelled) {
          setOverview({
            todaySales: data.todaySales ?? 0,
            todayOrderCount: data.todayOrderCount ?? 0,
            lowStockCount: data.lowStockCount ?? 0,
            pendingShipmentCount: data.pendingShipmentCount ?? 0,
          })
        }
      } catch (error) {
        console.error('加载经营概览失败：', error)
      } finally {
        if (!cancelled) {
          setOverviewLoading(false)
        }
      }
    }

    loadOverview()

    return () => {
      cancelled = true
    }
  }, [])
```

- [ ] **Step 3: 渲染概览卡片**

在 `<header ...>...</header>` 之后、现有 `<Row gutter={[24, 24]} align="stretch">` 之前插入：

```jsx
      <Row gutter={[16, 16]} className="ai-overview-row">
        <Col xs={12} xl={6}>
          <Card className="ai-overview-card" loading={overviewLoading}>
            <Statistic
              title="今日销售额"
              value={overview.todaySales}
              precision={2}
              prefix="¥"
            />
          </Card>
        </Col>

        <Col xs={12} xl={6}>
          <Card className="ai-overview-card" loading={overviewLoading}>
            <Statistic
              title="今日订单"
              value={overview.todayOrderCount}
              suffix="单"
              prefix={<ShoppingOutlined />}
            />
          </Card>
        </Col>

        <Col xs={12} xl={6}>
          <Card className="ai-overview-card" loading={overviewLoading}>
            <Statistic
              title="低库存商品"
              value={overview.lowStockCount}
              suffix="件"
              prefix={<WarningOutlined />}
            />
          </Card>
        </Col>

        <Col xs={12} xl={6}>
          <Card className="ai-overview-card" loading={overviewLoading}>
            <Statistic
              title="待发货订单"
              value={overview.pendingShipmentCount}
              suffix="单"
              prefix={<CarOutlined />}
            />
          </Card>
        </Col>
      </Row>
```

- [ ] **Step 4: 追加样式**

在 `AIAssistant.css` 末尾追加：

```css
.ai-overview-row {
  margin-bottom: 24px;
}

.ai-overview-card {
  border-radius: 12px;
  box-shadow: 0 1px 2px rgba(16, 24, 40, 0.05);
}
```

- [ ] **Step 5: 构建验证**

Run: `npm.cmd run build`

Expected: `✓ built in ...`，退出码 0。

- [ ] **Step 6: 手动检查**

打开 AI 经营助手页，确认 4 张卡片显示与接口一致的真实数字（与聊天回答中的今日销售额一致）。

---

### Task 11: 前端 Markdown 渲染与复制按钮

**Files:**
- Modify: `package.json`（新增依赖）
- Modify: `src/merchant/pages/aiAssistant/AIAssistant.jsx`
- Modify: `src/merchant/pages/aiAssistant/AIHistory.jsx`
- Modify: `src/merchant/pages/aiAssistant/AIAssistant.css`

**Interfaces:**
- Consumes: 后端回复文本（Markdown 子集）。
- Produces: 聊天页与历史详情抽屉中的 AI 回复均以 Markdown 渲染；AI 消息带复制按钮。

- [ ] **Step 1: 安装依赖**

Run: `npm install react-markdown remark-gfm`

Expected: `package.json` 出现 `react-markdown` 与 `remark-gfm`，`node_modules` 更新完成。

- [ ] **Step 2: 修改 AIAssistant.jsx**

2.1 在 `@ant-design/icons` import 中新增 `CopyOutlined`，并新增：

```jsx
import ReactMarkdown from 'react-markdown'
import remarkGfm from 'remark-gfm'
```

2.2 在 `handleInputKeyDown` 之前新增复制处理：

```jsx
  const handleCopy = async (content) => {
    try {
      await navigator.clipboard.writeText(content)
      messageApi.success('已复制')
    } catch (error) {
      console.error('复制失败：', error)
      messageApi.error('复制失败')
    }
  }
```

2.3 消息 meta 区域（`<div className="ai-message-meta">` 内）在 `<time>{item.createdAt}</time>` 之后追加：

```jsx
                            {isAssistant && (
                              <Button
                                type="text"
                                size="small"
                                className="ai-message-copy"
                                icon={<CopyOutlined />}
                                onClick={() => handleCopy(item.content)}
                              >
                                复制
                              </Button>
                            )}
```

2.4 消息气泡内容替换为：

```jsx
                          <div className="ai-message-bubble">
                            {isAssistant ? (
                              <div className="ai-message-markdown">
                                <ReactMarkdown
                                  remarkPlugins={[remarkGfm]}
                                >
                                  {item.content}
                                </ReactMarkdown>
                              </div>
                            ) : (
                              <div className="ai-message-text">
                                {item.content}
                              </div>
                            )}
                          </div>
```

- [ ] **Step 3: 修改 AIHistory.jsx**

新增 import：

```jsx
import ReactMarkdown from 'react-markdown'
import remarkGfm from 'remark-gfm'
```

将详情抽屉中的消息气泡内容替换为：

```jsx
                    <div className="ai-message-bubble">
                      {isAssistant ? (
                        <div className="ai-message-markdown">
                          <ReactMarkdown
                            remarkPlugins={[remarkGfm]}
                          >
                            {item.content}
                          </ReactMarkdown>
                        </div>
                      ) : (
                        <div className="ai-message-text">
                          {item.content}
                        </div>
                      )}
                    </div>
```

- [ ] **Step 4: 追加样式**

在 `AIAssistant.css` 末尾追加：

```css
.ai-message-markdown {
  font-size: 14px;
  line-height: 1.7;
}

.ai-message-markdown table {
  width: 100%;
  margin: 8px 0;
  border-collapse: collapse;
  font-size: 13px;
}

.ai-message-markdown th,
.ai-message-markdown td {
  padding: 6px 10px;
  border: 1px solid #eaecf0;
  text-align: left;
}

.ai-message-markdown th {
  background: #f9fafb;
}

.ai-message-markdown ul,
.ai-message-markdown ol {
  padding-left: 20px;
}

.ai-message-markdown pre {
  background: #f8fafc;
  padding: 8px 12px;
  border-radius: 8px;
  overflow-x: auto;
}

.ai-message-copy {
  margin-left: 8px;
  color: #98a2b3;
  font-size: 12px;
  height: 22px;
  padding: 0 4px;
}
```

- [ ] **Step 5: 构建验证**

Run: `npm.cmd run build`

Expected: `✓ built in ...`，退出码 0。

- [ ] **Step 6: 手动检查**

- AI 回复中的 `**标题**` 显示为加粗、表格显示为真实表格、`- 建议` 显示为列表；
- 悬停 AI 消息出现"复制"按钮，点击后提示"已复制"，粘贴内容正确；
- 历史详情抽屉中 AI 回复同样以 Markdown 渲染；
- 用户消息保持纯文本。

---

### Task 12: 全量回归

**Files:** 无代码改动（纯验证）。

- [ ] **Step 1: 后端测试**

Run（后端目录 `E:\FruitProject\fruit-shop-backend`）：`.\mvnw.cmd test`

Expected: `BUILD SUCCESS`，`Failures: 0, Errors: 0`。

- [ ] **Step 2: 前端构建**

Run（前端目录 `E:\FruitProject\Website`）：`npm.cmd run build`

Expected: `✓ built in ...`，退出码 0。

- [ ] **Step 3: 端到端手动清单**

启动后端（`.\mvnw.cmd spring-boot:run`）与前端（`npm.cmd run dev`）后逐项核对：

1. 逐条点击 20 个推荐问题，回复均含真实数据、Markdown 表格与建议列表；
2. 任意提问（如"你好"）返回经营概览与引导语；
3. 顶部 4 张概览卡片数字与真实数据一致；
4. 新建会话 → 欢迎语正常；清空会话 → 仅剩欢迎语；删除会话 → 自动切到剩余会话；
5. 历史页搜索标题/内容、查看详情（Markdown 渲染）、继续会话均正常；
6. 商品、订单、库存、客户、售后等其他模块无回归。

Expected: 全部通过。

---

## 执行交接

计划已完成，保存于 `docs/superpowers/plans/2026-08-08-ai-assistant-enhancement.md`。两种执行方式：

1. **Subagent-Driven（推荐）**——每个任务派发独立子代理执行，任务间做两阶段审查，迭代快、隔离好。
2. **Inline Execution**——在本会话内按 executing-plans 批量执行，带检查点。

选哪种？
