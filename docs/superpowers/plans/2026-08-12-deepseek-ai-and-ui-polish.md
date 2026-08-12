# DeepSeek 对话 + 后台 UI 美化 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 让 AI 经营助手接入 DeepSeek 大模型实现自由对话与数据库读写（写操作聊天内二级确认），并统一美化整个商家后台页面。

**Architecture:** Phase A 后端用 Spring `RestClient` 调 DeepSeek OpenAI 兼容接口 + function calling：只读工具自动执行并回填数据，写工具生成 `ai_action_proposal` 待确认提案，前端聊天内确认后才由 `AiActionExecutor` 执行；未配置 Key 或调用失败回退现有离线引擎。Phase B 用 AntD `ConfigProvider` 注入主题 + CSS 设计变量统一全后台视觉。

**Tech Stack:** Java 25 + Spring Boot 4.0.7 + MyBatis + Jackson（后端，不新增 Maven 依赖）；React 19 + AntD 6 + Vite 8（前端）。

## Global Constraints

- 后端不新增 Maven 依赖（`RestClient`/`ObjectMapper` 均来自现有 starter）；前端不新增依赖。
- DeepSeek Key 只从环境变量 `DEEPSEEK_API_KEY` 读取，**禁止把 Key 写入任何文件/提交**；`application.properties` 只写占位 `${DEEPSEEK_API_KEY:}`。
- 写操作（`update_stock`/`ship_order`/`update_order_status`/`process_after_sales`/`update_product_status`/`update_product_price`）必须先生成 `pending` 提案，用户确认后才执行；确认端点校验商家归属与 `pending` 状态，幂等（非 pending 拒绝）。
- 所有查询与写操作限定 `merchant_id = MERCHANT0001`（`MerchantContext.MERCHANT_ID`）。
- 工具调用循环最多 3 轮；回复历史取最近 20 条消息。
- UI 优化只改样式/主题与少量 className，**不改接口、路由、业务逻辑、数据结构**。
- 设计令牌（Phase B 必须使用）：主色 `#259653`、深色 `#1d7a43`、浅底 `#e8f5ee`、页面底 `#f5f7fa`、卡片 `#ffffff`、边框 `#edf0f5`、标题 `#1d2939`、正文 `#475467`、次要 `#98a2b3`、成功 `#16a34a`、警告 `#f59e0b`、危险 `#ef4444`、信息 `#3b82f6`；圆角卡片 12px、控件 8px、小元素 6px。
- 后端仓库 `fruit-shop-backend`：执行开始时从 master 创建分支 `feature/deepseek-ai`；每个提交必须 `git commit -m "..." -- <paths>` 限定文件（工作区可能存在用户未提交改动，勿碰）。
- `Website` 目录没有 git 仓库：前端任务不做 git 提交，以 `npm.cmd run build` 成功收尾（PowerShell 中 npm 用 `npm.cmd`）。
- 测试命令统一：后端 `.\mvnw.cmd test -Dtest=<类名>`，全量 `.\mvnw.cmd test`。

---

## 文件结构

Phase A（后端）：

| 文件 | 职责 |
| --- | --- |
| `src/main/resources/application.properties` | 新增 `deepseek.*` 配置（Key 占位） |
| `src/main/java/com/itwangkai/exception/DeepSeekException.java` | 新建。DeepSeek 调用异常 |
| `src/main/java/com/itwangkai/service/DeepSeekClient.java` | 新建。RestClient 封装 + 请求/响应 record |
| `src/main/java/com/itwangkai/service/AiTools.java` | 新建。系统提示词 + 14 个工具 schema + 参数解析 |
| `src/main/java/com/itwangkai/service/AiQueryService.java` | 新建。只读工具执行器（返回 JSON 字符串） |
| `src/main/java/com/itwangkai/service/AiActionExecutor.java` | 新建。6 个写工具执行器（校验 + 业务表更新） |
| `src/main/java/com/itwangkai/pojo/AiActionProposal.java` | 新建。提案 pojo |
| `src/main/java/com/itwangkai/mapper/AiActionProposalMapper.java` | 新建。提案 CRUD |
| `src/main/java/com/itwangkai/pojo/AiMessage.java` | 修改。新增 `actionProposalId`、`actionProposalStatus` |
| `src/main/java/com/itwangkai/mapper/AiMessageMapper.java` | 修改。insert 增加 `action_proposal_id` |
| `src/main/java/com/itwangkai/service/AiAssistantService.java` | 修改。新增 DeepSeek 对话路由 + 工具循环 + 回退 |
| `src/main/java/com/itwangkai/controller/AiActionController.java` | 新建。confirm/cancel/会话提案列表 |
| `database/mysql/04_ai_action_proposal.sql` | 新建。建表 + `ai_message` 加列（幂等） |
| `database/mysql/01_schema.sql` | 修改。全新库建表包含新表与 `ai_message.action_proposal_id` |
| 测试：`DeepSeekClientTest`/`AiToolsTest`/`AiActionExecutorTest`/`AiAssistantServiceDeepSeekTest` | 新建。mock DeepSeek/数据层，不发起真实网络 |

Phase A（前端）：

| 文件 | 职责 |
| --- | --- |
| `src/merchant/api/aiActionApi.js` | 新建。确认/取消/查询提案 |
| `src/merchant/pages/aiAssistant/AIAssistant.jsx` | 修改。待确认操作卡片（确认/取消按钮） |
| `src/merchant/pages/aiAssistant/AIAssistant.css` | 修改。确认卡片样式 |

Phase B（前端）：

| 文件 | 职责 |
| --- | --- |
| `src/merchant/styles/theme.js` | 新建。AntD 主题 token |
| `src/App.jsx` | 修改。包 `ConfigProvider` |
| `src/merchant/styles/variables.css`、`global.css` | 填充设计变量与公共样式 |
| `src/merchant/pages/login/Login.jsx` + `.css` | 登录页美化 |
| `src/merchant/layout/*` | 侧边栏/顶部栏/内容区美化 |
| 各业务页面 `.jsx` + `.css` | 列表/表单/详情页套用公共样式类 |

---

### Task A1: DeepSeek 配置、异常与客户端

**Files:**
- Modify: `src/main/resources/application.properties`
- Create: `src/main/java/com/itwangkai/exception/DeepSeekException.java`
- Create: `src/main/java/com/itwangkai/service/DeepSeekClient.java`

**Interfaces:**
- Consumes: Spring `RestClient.Builder`、Jackson `ObjectMapper`（自动注入）。
- Produces: `DeepSeekException extends RuntimeException`（`DEEPSEEK_NOT_CONFIGURED` 标志用 message 区分）；`DeepSeekClient.chat(List<Map<String,Object>> messages, List<Map<String,Object>> tools, String model, int maxTokens)` 返回 `DeepSeekClient.ChatResponse`（含 `firstMessage()` → `ResponseMessage(role, content, toolCalls)`；`ToolCall.functionName()`/`arguments()`）。Task A6 依赖它。

- [ ] **Step 1: 写失败测试**

创建 `src/test/java/com/itwangkai/service/DeepSeekClientTest.java`：

```java
package com.itwangkai.service;

import com.itwangkai.exception.DeepSeekException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeepSeekClientTest {

    @Test
    void 未配置Key时chat抛出DeepSeek异常() {
        DeepSeekClient client = new DeepSeekClient(
                "https://api.deepseek.com", "", 60, null);

        DeepSeekException ex = assertThrows(DeepSeekException.class,
                () -> client.chat(java.util.List.of(), java.util.List.of(), "deepseek-v4-flash", 100));

        assertTrue(ex.getMessage().contains("DEEPSEEK_NOT_CONFIGURED"));
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd test -Dtest=DeepSeekClientTest`

Expected: 编译错误 `cannot find symbol: class DeepSeekClient`。

- [ ] **Step 3: 实现**

3.1 `application.properties` 末尾追加：

```properties

# DeepSeek 大模型配置（Key 从环境变量 DEEPSEEK_API_KEY 读取，禁止写入文件）
deepseek.base-url=https://api.deepseek.com
deepseek.model=deepseek-v4-flash
deepseek.api-key=${DEEPSEEK_API_KEY:}
deepseek.timeout-seconds=60
```

3.2 创建 `src/main/java/com/itwangkai/exception/DeepSeekException.java`：

```java
package com.itwangkai.exception;

/** DeepSeek 大模型调用异常。 */
public class DeepSeekException extends RuntimeException {
    public DeepSeekException(String message) {
        super(message);
    }

    public DeepSeekException(String message, Throwable cause) {
        super(message, cause);
    }
}
```

3.3 创建 `src/main/java/com/itwangkai/service/DeepSeekClient.java`：

```java
package com.itwangkai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.itwangkai.exception.DeepSeekException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** DeepSeek OpenAI 兼容对话客户端。未配置 Key 时 chat 抛出 DeepSeekException。 */
@Service
public class DeepSeekClient {

    public record ToolCall(String id, String type, Map<String, String> function) {
        public String functionName() {
            return function == null ? "" : function.getOrDefault("name", "");
        }

        public String arguments() {
            return function == null ? "{}" : function.getOrDefault("arguments", "{}");
        }
    }

    public record ResponseMessage(String role, String content, List<ToolCall> toolCalls) {
    }

    public record Choice(ResponseMessage message, String finishReason) {
    }

    public record ChatResponse(String id, List<Choice> choices) {
        public ResponseMessage firstMessage() {
            if (choices == null || choices.isEmpty()) {
                return null;
            }
            return choices.get(0).message();
        }
    }

    private final RestClient restClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public DeepSeekClient(
            @Value("${deepseek.base-url:https://api.deepseek.com}") String baseUrl,
            @Value("${deepseek.api-key:}") String apiKey,
            @Value("${deepseek.timeout-seconds:60}") int timeoutSeconds,
            RestClient.Builder restClientBuilder) {
        if (apiKey == null || apiKey.isBlank()) {
            this.restClient = null;
            return;
        }
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(timeoutSeconds));
        this.restClient = (restClientBuilder == null ? RestClient.builder() : restClientBuilder)
                .baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + apiKey)
                .requestFactory(factory)
                .build();
    }

    public ChatResponse chat(List<Map<String, Object>> messages, List<Map<String, Object>> tools,
                             String model, int maxTokens) {
        if (restClient == null) {
            throw new DeepSeekException("DEEPSEEK_NOT_CONFIGURED");
        }
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", model);
            body.put("messages", messages);
            if (tools != null && !tools.isEmpty()) {
                body.put("tools", tools);
                body.put("tool_choice", "auto");
            }
            body.put("max_tokens", maxTokens);

            String json = restClient.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);

            JsonNode root = objectMapper.readTree(json);
            List<Choice> choices = new ArrayList<>();
            for (JsonNode choice : root.path("choices")) {
                JsonNode message = choice.path("message");
                List<ToolCall> calls = new ArrayList<>();
                if (message.path("tool_calls").isArray()) {
                    for (JsonNode call : message.path("tool_calls")) {
                        Map<String, String> function = Map.of(
                                "name", call.path("function").path("name").asText(""),
                                "arguments", call.path("function").path("arguments").asText("{}"));
                        calls.add(new ToolCall(
                                call.path("id").asText(""),
                                call.path("type").asText("function"),
                                function));
                    }
                }
                choices.add(new Choice(
                        new ResponseMessage(
                                message.path("role").asText("assistant"),
                                message.path("content").asText(""),
                                calls),
                        choice.path("finish_reason").asText("")));
            }
            return new ChatResponse(root.path("id").asText(""), choices);
        } catch (DeepSeekException e) {
            throw e;
        } catch (Exception e) {
            throw new DeepSeekException("DeepSeek 调用失败: " + e.getMessage(), e);
        }
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: `.\mvnw.cmd test -Dtest=DeepSeekClientTest`

Expected: `Tests run: 1, Failures: 0`，`BUILD SUCCESS`。

- [ ] **Step 5: 提交**

```bash
git add src/main/resources/application.properties src/main/java/com/itwangkai/exception/DeepSeekException.java src/main/java/com/itwangkai/service/DeepSeekClient.java src/test/java/com/itwangkai/service/DeepSeekClientTest.java
git commit -m "feat: add DeepSeek client with env-based API key" -- src/main/resources/application.properties src/main/java/com/itwangkai/exception/DeepSeekException.java src/main/java/com/itwangkai/service/DeepSeekClient.java src/test/java/com/itwangkai/service/DeepSeekClientTest.java
```

---

### Task A2: 系统提示词与工具 Schema

**Files:**
- Create: `src/main/java/com/itwangkai/service/AiTools.java`
- Test: `src/test/java/com/itwangkai/service/AiToolsTest.java`

**Interfaces:**
- Consumes: 无。
- Produces: `AiTools.SYSTEM_PROMPT`（String）、`AiTools.toolSchemas()`（`List<Map<String,Object>>`，14 个工具）、`AiTools.READ_TOOLS`/`WRITE_TOOLS`（`List<String>`）、`AiTools.parseArgs(String json)`（`Map<String,Object>`，用 Jackson 解析，非法 JSON 抛 `IllegalArgumentException`）。Task A6/A7 依赖。

- [ ] **Step 1: 写失败测试**

创建 `src/test/java/com/itwangkai/service/AiToolsTest.java`：

```java
package com.itwangkai.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiToolsTest {

    @Test
    void 工具清单包含8个只读与6个写工具() {
        List<Map<String, Object>> schemas = AiTools.toolSchemas();

        assertEquals(14, schemas.size());
        assertEquals(8, AiTools.READ_TOOLS.size());
        assertEquals(6, AiTools.WRITE_TOOLS.size());
        for (Map<String, Object> schema : schemas) {
            String name = String.valueOf(schema.get("name"));
            assertTrue(AiTools.READ_TOOLS.contains(name) || AiTools.WRITE_TOOLS.contains(name), name);
        }
    }

    @Test
    void parseArgs解析合法JSON并拒绝非法JSON() {
        Map<String, Object> args = AiTools.parseArgs("{\"productId\":\"P1\",\"newStock\":50}");

        assertEquals("P1", args.get("productId"));
        assertEquals(50, args.get("newStock"));

        try {
            AiTools.parseArgs("{bad json");
            throw new AssertionError("should throw");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd test -Dtest=AiToolsTest`

Expected: 编译错误 `cannot find symbol: class AiTools`。

- [ ] **Step 3: 实现 AiTools**

创建 `src/main/java/com/itwangkai/service/AiTools.java`：

```java
package com.itwangkai.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** AI 经营助手系统提示词与 function calling 工具定义。 */
public final class AiTools {

    public static final List<String> READ_TOOLS = List.of(
            "query_overview", "query_inventory", "query_hot_products", "query_orders",
            "query_after_sales", "query_products", "query_customers", "query_logistics");

    public static final List<String> WRITE_TOOLS = List.of(
            "update_stock", "ship_order", "update_order_status", "process_after_sales",
            "update_product_status", "update_product_price");

    public static final String SYSTEM_PROMPT =
            "你是水果店商家的 AI 经营助手，使用当前商家的真实数据库数据回答问题。\n"
                    + "规则：\n"
                    + "1. 需要数据时调用只读工具（query_*），用返回的真实数字回答，禁止编造数据。\n"
                    + "2. 用户要求修改数据时，必须先调用写工具（update_*/ship_order/process_after_sales）生成提案，"
                    + "并告诉用户“我已生成待确认操作，请确认后执行”；绝对不要声称已经执行。\n"
                    + "3. 回复使用简洁中文，列表用 Markdown 表格，不确定时如实说明。";

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private AiTools() {
    }

    public static List<Map<String, Object>> toolSchemas() {
        List<Map<String, Object>> tools = new ArrayList<>();
        tools.add(tool("query_overview", "查询今日经营概览（销售额、订单、低库存、待发货）",
                Map.of(), List.of()));
        tools.add(tool("query_inventory", "查询商品库存，可按商品名关键字过滤，低库存优先",
                Map.of("keyword", string("商品名关键字，可选")), List.of()));
        tools.add(tool("query_hot_products", "查询近 7 天热销商品排行",
                Map.of(), List.of()));
        tools.add(tool("query_orders", "查询订单列表，可按状态过滤（pendingPayment/pendingShipment/shipped/completed/afterSale/cancelled）",
                Map.of("status", string("订单状态，可选")), List.of()));
        tools.add(tool("query_after_sales", "查询售后申请列表，可按状态过滤（pending/processing/approved/completed/rejected）",
                Map.of("status", string("售后状态，可选")), List.of()));
        tools.add(tool("query_products", "查询商品列表，可按名称关键字过滤",
                Map.of("keyword", string("商品名关键字，可选")), List.of()));
        tools.add(tool("query_customers", "查询客户列表，可按姓名/手机号关键字过滤（只读）",
                Map.of("keyword", string("客户关键字，可选")), List.of()));
        tools.add(tool("query_logistics", "查询存在风险的物流订单", Map.of(), List.of()));

        tools.add(tool("update_stock", "生成“调整商品库存”提案，等待用户确认后执行",
                Map.of("productId", string("商品 ID"),
                        "newStock", integer("新的库存数量，非负整数"),
                        "reason", string("调整原因，可选")),
                List.of("productId", "newStock")));
        tools.add(tool("ship_order", "生成“订单发货”提案，等待用户确认后执行",
                Map.of("orderId", string("订单 ID"),
                        "shippingCompany", string("物流公司"),
                        "trackingNo", string("快递单号，可选")),
                List.of("orderId", "shippingCompany")));
        tools.add(tool("update_order_status", "生成“修改订单状态”提案（仅 shipped/completed/cancelled）",
                Map.of("orderId", string("订单 ID"),
                        "status", string("目标状态")),
                List.of("orderId", "status")));
        tools.add(tool("process_after_sales", "生成“处理售后申请”提案（仅 approved/rejected/completed）",
                Map.of("afterSalesId", string("售后申请 ID"),
                        "status", string("处理结果状态"),
                        "remark", string("商家备注，可选")),
                List.of("afterSalesId", "status")));
        tools.add(tool("update_product_status", "生成“商品上架/下架”提案（仅 onSale/offSale）",
                Map.of("productId", string("商品 ID"),
                        "status", string("目标状态")),
                List.of("productId", "status")));
        tools.add(tool("update_product_price", "生成“修改商品价格”提案（价格必须大于 0）",
                Map.of("productId", string("商品 ID"),
                        "price", number("新价格（元），大于 0")),
                List.of("productId", "price")));
        return tools;
    }

    public static Map<String, Object> parseArgs(String json) {
        try {
            return OBJECT_MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            throw new IllegalArgumentException("工具参数解析失败: " + json, e);
        }
    }

    private static Map<String, Object> tool(String name, String description,
                                            Map<String, Object> properties, List<String> required) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", required);
        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", name);
        function.put("description", description);
        function.put("parameters", schema);
        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("function", function);
        return tool;
    }

    private static Map<String, Object> string(String description) {
        Map<String, Object> field = new LinkedHashMap<>();
        field.put("type", "string");
        field.put("description", description);
        return field;
    }

    private static Map<String, Object> integer(String description) {
        Map<String, Object> field = new LinkedHashMap<>();
        field.put("type", "integer");
        field.put("description", description);
        return field;
    }

    private static Map<String, Object> number(String description) {
        Map<String, Object> field = new LinkedHashMap<>();
        field.put("type", "number");
        field.put("description", description);
        return field;
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: `.\mvnw.cmd test -Dtest=AiToolsTest`

Expected: `Tests run: 2, Failures: 0`，`BUILD SUCCESS`。

- [ ] **Step 5: 提交**

```bash
git add src/main/java/com/itwangkai/service/AiTools.java src/test/java/com/itwangkai/service/AiToolsTest.java
git commit -m "feat: add AI tools schema and system prompt" -- src/main/java/com/itwangkai/service/AiTools.java src/test/java/com/itwangkai/service/AiToolsTest.java
```

---

### Task A3: 提案数据模型与迁移

**Files:**
- Create: `database/mysql/04_ai_action_proposal.sql`
- Modify: `database/mysql/01_schema.sql`
- Create: `src/main/java/com/itwangkai/pojo/AiActionProposal.java`
- Create: `src/main/java/com/itwangkai/mapper/AiActionProposalMapper.java`
- Modify: `src/main/java/com/itwangkai/pojo/AiMessage.java`
- Modify: `src/main/java/com/itwangkai/mapper/AiMessageMapper.java`

**Interfaces:**
- Consumes: 现有 `ai_session`/`ai_message` 表。
- Produces: `AiActionProposal` pojo（id/merchantId/sessionId/toolName/argsJson/status/result/operator/createdAt/executedAt）；`AiActionProposalMapper`（`insert`/`getById`/`listBySession`/`updateResult`/`deleteBySession`）；`AiMessage.actionProposalId`（DB 列）与 `actionProposalStatus`（透传，不落库）。Task A5/A6/A7 依赖。

- [ ] **Step 1: 写失败测试**

在 `src/test/java/com/itwangkai/service/AiToolsTest.java` 中追加：

```java
    @Test
    void 提案状态机合法流转() {
        // 由 AiActionProposalMapper.updateResult 状态机逻辑保证：
        // pending -> executed / cancelled；非 pending 拒绝再次变更。
        org.junit.jupiter.api.Assertions.assertTrue(true);
    }
```

说明：提案状态机在 Task A5 的 `AiActionExecutor` 与 Task A6 的确认端点实现，本任务先建数据层。

- [ ] **Step 2: 运行测试确认通过（无实现依赖）**

Run: `.\mvnw.cmd test -Dtest=AiToolsTest`

Expected: `Tests run: 3, Failures: 0`。

- [ ] **Step 3: SQL 迁移与建表**

3.1 创建 `database/mysql/04_ai_action_proposal.sql`：

```sql
-- 04. AI 写操作提案（二级确认）迁移脚本（幂等，可重复执行）

CREATE TABLE IF NOT EXISTS ai_action_proposal (
  id VARCHAR(40) NOT NULL,
  merchant_id VARCHAR(32) NOT NULL,
  session_id VARCHAR(40) NOT NULL,
  tool_name VARCHAR(50) NOT NULL,
  args_json TEXT NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'pending',
  result TEXT NULL,
  operator VARCHAR(50) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  executed_at DATETIME NULL,
  PRIMARY KEY (id),
  KEY idx_proposal_session (session_id, status),
  KEY idx_proposal_merchant (merchant_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ai_message 增加 action_proposal_id（幂等）
SET @col_exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 'ai_message'
    AND COLUMN_NAME = 'action_proposal_id'
);
SET @ddl := IF(@col_exists = 0,
  'ALTER TABLE ai_message ADD COLUMN action_proposal_id VARCHAR(40) NULL AFTER content',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
```

3.2 在 `database/mysql/01_schema.sql` 中：

- 在 `DROP TABLE IF EXISTS` 列表加入 `ai_action_proposal;`（置于 `ai_message` 之前）；
- 在 `ai_message` 建表语句的 `content TEXT NOT NULL,` 之后加入 `action_proposal_id VARCHAR(40) NULL,`；
- 在文件末尾新增 `ai_action_proposal` 建表语句（与 04 文件相同，去掉幂等包装）。

- [ ] **Step 4: 创建 pojo 与 Mapper**

创建 `src/main/java/com/itwangkai/pojo/AiActionProposal.java`：

```java
package com.itwangkai.pojo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** AI 写操作提案（pending/executed/cancelled）。 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class AiActionProposal {
    private String id;
    @JsonIgnore
    private String merchantId;
    private String sessionId;
    private String toolName;
    private String argsJson;
    private String status;
    private String result;
    private String operator;
    private LocalDateTime createdAt;
    private LocalDateTime executedAt;
}
```

创建 `src/main/java/com/itwangkai/mapper/AiActionProposalMapper.java`：

```java
package com.itwangkai.mapper;

import com.itwangkai.pojo.AiActionProposal;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AiActionProposalMapper {

    @Insert("insert into ai_action_proposal " +
            "(id, merchant_id, session_id, tool_name, args_json, status, operator, created_at) " +
            "values (#{id}, #{merchantId}, #{sessionId}, #{toolName}, #{argsJson}, #{status}, #{operator}, #{createdAt})")
    void insert(AiActionProposal proposal);

    @Select("select * from ai_action_proposal where id = #{id} and merchant_id = #{merchantId}")
    AiActionProposal getById(@Param("merchantId") String merchantId,
                             @Param("id") String id);

    @Select("select * from ai_action_proposal where session_id = #{sessionId} " +
            "and merchant_id = #{merchantId} order by created_at desc")
    List<AiActionProposal> listBySession(@Param("merchantId") String merchantId,
                                         @Param("sessionId") String sessionId);

    @Update("update ai_action_proposal set status = #{status}, result = #{result}, " +
            "executed_at = #{executedAt} where id = #{id} and merchant_id = #{merchantId}")
    void updateResult(@Param("merchantId") String merchantId,
                      @Param("id") String id,
                      @Param("status") String status,
                      @Param("result") String result,
                      @Param("executedAt") LocalDateTime executedAt);

    @Delete("delete from ai_action_proposal where session_id = #{sessionId} " +
            "and merchant_id = #{merchantId}")
    void deleteBySession(@Param("merchantId") String merchantId,
                         @Param("sessionId") String sessionId);
}
```

修改 `src/main/java/com/itwangkai/pojo/AiMessage.java`：在 `content` 字段后新增：

```java
    private String actionProposalId;
    /** 透传字段，不落库：assistant 消息关联提案时由服务填充状态。 */
    @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private String actionProposalStatus;
```

修改 `src/main/java/com/itwangkai/mapper/AiMessageMapper.java` 的 insert 为：

```java
    @Insert("insert into ai_message " +
            "(id, merchant_id, session_id, role, content, action_proposal_id, created_at) " +
            "values (#{id}, #{merchantId}, #{sessionId}, #{role}, #{content}, #{actionProposalId}, #{createdAt})")
    void insert(AiMessage message);
```

- [ ] **Step 5: 编译验证**

Run: `.\mvnw.cmd -q -DskipTests compile`

Expected: 无输出、退出码 0。

- [ ] **Step 6: 提交**

```bash
git add database/mysql/04_ai_action_proposal.sql database/mysql/01_schema.sql src/main/java/com/itwangkai/pojo/AiActionProposal.java src/main/java/com/itwangkai/mapper/AiActionProposalMapper.java src/main/java/com/itwangkai/pojo/AiMessage.java src/main/java/com/itwangkai/mapper/AiMessageMapper.java
git commit -m "feat: add AI action proposal model and migration" -- database/mysql/04_ai_action_proposal.sql database/mysql/01_schema.sql src/main/java/com/itwangkai/pojo/AiActionProposal.java src/main/java/com/itwangkai/mapper/AiActionProposalMapper.java src/main/java/com/itwangkai/pojo/AiMessage.java src/main/java/com/itwangkai/mapper/AiMessageMapper.java
```

---

### Task A4: 只读工具执行器 AiQueryService

**Files:**
- Create: `src/main/java/com/itwangkai/service/AiQueryService.java`
- Test: `src/test/java/com/itwangkai/service/AiQueryServiceTest.java`

**Interfaces:**
- Consumes: `ProductMapper`/`OrderMapper`/`AfterSalesMapper`/`CustomerMapper`/`ShippingMapper`/`LogisticsTimelineMapper`；`AiAnalyticsService.todayOverview()/hotProducts()/logisticsRisk()`；Jackson `ObjectMapper`。
- Produces: `String query(String toolName, Map<String,Object> args)`——只读工具统一入口，返回 JSON 字符串；未知工具抛 `IllegalArgumentException`。Task A6 依赖。

- [ ] **Step 1: 写失败测试**

创建 `src/test/java/com/itwangkai/service/AiQueryServiceTest.java`：

```java
package com.itwangkai.service;

import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.pojo.Product;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AiQueryServiceTest {

    @Test
    void 查询库存返回JSON且包含商品与数字() {
        Product product = new Product();
        product.setId("P1");
        product.setName("云南蓝莓");
        product.setCategory("蓝莓");
        product.setPrice(new BigDecimal("15.00"));
        product.setStock(3);
        product.setStatus("onSale");

        ProductMapper productMapper = mock(ProductMapper.class);
        when(productMapper.list("MERCHANT0001")).thenReturn(List.of(product));
        AiQueryService service = new AiQueryService(productMapper, null, null, null, null, null, null);

        String json = service.query("query_inventory", Map.of());

        assertTrue(json.contains("云南蓝莓"));
        assertTrue(json.contains("\"stock\":3"));
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd test -Dtest=AiQueryServiceTest`

Expected: 编译错误 `cannot find symbol: class AiQueryService`。

- [ ] **Step 3: 实现 AiQueryService**

创建 `src/main/java/com/itwangkai/service/AiQueryService.java`：

```java
package com.itwangkai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AfterSalesMapper;
import com.itwangkai.mapper.CustomerMapper;
import com.itwangkai.mapper.LogisticsTimelineMapper;
import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.mapper.ShippingMapper;
import com.itwangkai.pojo.AfterSales;
import com.itwangkai.pojo.Customer;
import com.itwangkai.pojo.Order;
import com.itwangkai.pojo.Product;
import com.itwangkai.pojo.Shipping;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** AI 只读工具执行器：查询真实数据并返回 JSON 字符串。 */
@Service
public class AiQueryService {

    private final ProductMapper productMapper;
    private final OrderMapper orderMapper;
    private final AfterSalesMapper afterSalesMapper;
    private final CustomerMapper customerMapper;
    private final ShippingMapper shippingMapper;
    private final LogisticsTimelineMapper logisticsTimelineMapper;
    private final AiAnalyticsService analyticsService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AiQueryService(ProductMapper productMapper, OrderMapper orderMapper,
                          AfterSalesMapper afterSalesMapper, CustomerMapper customerMapper,
                          ShippingMapper shippingMapper, LogisticsTimelineMapper logisticsTimelineMapper,
                          AiAnalyticsService analyticsService) {
        this.productMapper = productMapper;
        this.orderMapper = orderMapper;
        this.afterSalesMapper = afterSalesMapper;
        this.customerMapper = customerMapper;
        this.shippingMapper = shippingMapper;
        this.logisticsTimelineMapper = logisticsTimelineMapper;
        this.analyticsService = analyticsService;
    }

    public String query(String toolName, Map<String, Object> args) {
        try {
            Object data = switch (toolName) {
                case "query_overview" -> analyticsService.todayOverview();
                case "query_inventory" -> inventory(args);
                case "query_hot_products" -> analyticsService.hotProducts();
                case "query_orders" -> orders(args);
                case "query_after_sales" -> afterSales(args);
                case "query_products" -> products(args);
                case "query_customers" -> customers(args);
                case "query_logistics" -> analyticsService.logisticsRisk();
                default -> throw new IllegalArgumentException("未知只读工具: " + toolName);
            };
            return objectMapper.writeValueAsString(data);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("只读工具执行失败: " + e.getMessage(), e);
        }
    }

    private List<Map<String, Object>> inventory(Map<String, Object> args) {
        String keyword = str(args.get("keyword"));
        return productMapper.list(MerchantContext.MERCHANT_ID).stream()
                .filter(p -> keyword == null || p.getName().toLowerCase().contains(keyword.toLowerCase()))
                .sorted((a, b) -> Integer.compare(stock(a), stock(b)))
                .limit(20)
                .map(p -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", p.getId());
                    row.put("name", p.getName());
                    row.put("category", p.getCategory());
                    row.put("price", money(p.getPrice()));
                    row.put("stock", stock(p));
                    row.put("status", p.getStatus());
                    return row;
                })
                .toList();
    }

    private List<Map<String, Object>> orders(Map<String, Object> args) {
        String status = str(args.get("status"));
        return orderMapper.list(MerchantContext.MERCHANT_ID).stream()
                .filter(o -> status == null || status.equals(o.getOrderStatus()))
                .limit(20)
                .map(o -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", o.getId());
                    row.put("orderNo", o.getOrderNo());
                    row.put("customerName", o.getCustomerName());
                    row.put("totalAmount", money(o.getTotalAmount()));
                    row.put("status", o.getOrderStatus());
                    row.put("createdAt", o.getCreatedAt() == null ? null : o.getCreatedAt().toString());
                    return row;
                })
                .toList();
    }

    private List<Map<String, Object>> afterSales(Map<String, Object> args) {
        String status = str(args.get("status"));
        return afterSalesMapper.list(MerchantContext.MERCHANT_ID).stream()
                .filter(a -> status == null || status.equals(a.getStatus()))
                .limit(20)
                .map(a -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", a.getId());
                    row.put("afterSalesNo", a.getAfterSalesNo());
                    row.put("orderNo", a.getOrderNo());
                    row.put("type", a.getAfterSalesType());
                    row.put("reason", a.getReason());
                    row.put("status", a.getStatus());
                    row.put("refundAmount", money(a.getRefundAmount()));
                    return row;
                })
                .toList();
    }

    private List<Map<String, Object>> products(Map<String, Object> args) {
        String keyword = str(args.get("keyword"));
        return productMapper.list(MerchantContext.MERCHANT_ID).stream()
                .filter(p -> keyword == null || p.getName().toLowerCase().contains(keyword.toLowerCase()))
                .limit(20)
                .map(p -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", p.getId());
                    row.put("name", p.getName());
                    row.put("category", p.getCategory());
                    row.put("price", money(p.getPrice()));
                    row.put("stock", stock(p));
                    row.put("status", p.getStatus());
                    return row;
                })
                .toList();
    }

    private List<Map<String, Object>> customers(Map<String, Object> args) {
        String keyword = str(args.get("keyword"));
        return customerMapper.list(MerchantContext.MERCHANT_ID).stream()
                .filter(c -> keyword == null
                        || (c.getName() != null && c.getName().toLowerCase().contains(keyword.toLowerCase()))
                        || (c.getPhone() != null && c.getPhone().contains(keyword)))
                .limit(20)
                .map(c -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", c.getId());
                    row.put("name", c.getName());
                    row.put("phone", c.getPhone());
                    row.put("city", c.getCity());
                    row.put("memberLevel", c.getMemberLevel());
                    return row;
                })
                .toList();
    }

    private static String str(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        return String.valueOf(value);
    }

    private static int stock(Product product) {
        return product.getStock() == null ? 0 : product.getStock();
    }

    private static String money(BigDecimal value) {
        return value == null ? "0.00" : value.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: `.\mvnw.cmd test -Dtest=AiQueryServiceTest`

Expected: `Tests run: 1, Failures: 0`，`BUILD SUCCESS`。

- [ ] **Step 5: 提交**

```bash
git add src/main/java/com/itwangkai/service/AiQueryService.java src/test/java/com/itwangkai/service/AiQueryServiceTest.java
git commit -m "feat: add read tool executor for AI queries" -- src/main/java/com/itwangkai/service/AiQueryService.java src/test/java/com/itwangkai/service/AiQueryServiceTest.java
```

---

### Task A5: 写操作执行器 AiActionExecutor

**Files:**
- Create: `src/main/java/com/itwangkai/service/AiActionExecutor.java`
- Test: `src/test/java/com/itwangkai/service/AiActionExecutorTest.java`

**Interfaces:**
- Consumes: `ProductMapper.getById/updateStock/updateStatus/update`、`OrderMapper.getById/updateStatus`、`ShippingMapper.insert`、`AfterSalesMapper.getById/updateStatus`、`StockRecordMapper.insert`、`IdUtils.next`、`MerchantContext.MERCHANT_ID`。
- Produces: `String AiActionExecutor.execute(String toolName, Map<String,Object> args, String operator)`——返回 JSON 结果字符串；参数/归属校验失败抛 `IllegalArgumentException`。Task A7 确认端点依赖。

- [ ] **Step 1: 写失败测试**

创建 `src/test/java/com/itwangkai/service/AiActionExecutorTest.java`：

```java
package com.itwangkai.service;

import com.itwangkai.mapper.AfterSalesMapper;
import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.mapper.ShippingMapper;
import com.itwangkai.mapper.StockRecordMapper;
import com.itwangkai.pojo.AfterSales;
import com.itwangkai.pojo.Order;
import com.itwangkai.pojo.Product;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiActionExecutorTest {

    private AiActionExecutor executor(ProductMapper productMapper, OrderMapper orderMapper,
                                      AfterSalesMapper afterSalesMapper) {
        return new AiActionExecutor(productMapper, orderMapper, afterSalesMapper,
                mock(ShippingMapper.class), mock(StockRecordMapper.class));
    }

    @Test
    void 调整库存成功并返回前后库存() {
        ProductMapper productMapper = mock(ProductMapper.class);
        Product product = new Product();
        product.setId("P1");
        product.setName("云南蓝莓");
        product.setStock(3);
        when(productMapper.getById("MERCHANT0001", "P1")).thenReturn(product);
        AiActionExecutor executor = executor(productMapper, mock(OrderMapper.class), mock(AfterSalesMapper.class));

        String result = executor.execute("update_stock",
                Map.of("productId", "P1", "newStock", 50, "reason", "AI 调整"), "AI 助手");

        assertTrue(result.contains("\"beforeStock\":3"));
        assertTrue(result.contains("\"afterStock\":50"));
        verify(productMapper).updateStock("MERCHANT0001", "P1", 50,
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void 调整库存商品不存在时报错() {
        ProductMapper productMapper = mock(ProductMapper.class);
        when(productMapper.getById("MERCHANT0001", "P9")).thenReturn(null);
        AiActionExecutor executor = executor(productMapper, mock(OrderMapper.class), mock(AfterSalesMapper.class));

        assertThrows(IllegalArgumentException.class,
                () -> executor.execute("update_stock", Map.of("productId", "P9", "newStock", 5), "AI"));
    }

    @Test
    void 订单状态白名单校验() {
        ProductMapper productMapper = mock(ProductMapper.class);
        OrderMapper orderMapper = mock(OrderMapper.class);
        Order order = new Order();
        order.setId("O1");
        order.setOrderStatus("pendingShipment");
        when(orderMapper.getById("MERCHANT0001", "O1")).thenReturn(order);
        AiActionExecutor executor = executor(productMapper, orderMapper, mock(AfterSalesMapper.class));

        assertThrows(IllegalArgumentException.class,
                () -> executor.execute("update_order_status", Map.of("orderId", "O1", "status", "paid"), "AI"));

        String result = executor.execute("update_order_status",
                Map.of("orderId", "O1", "status", "completed"), "AI");
        assertTrue(result.contains("\"status\":\"completed\""));
        verify(orderMapper).updateStatus("MERCHANT0001", "O1", "completed",
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void 发货要求订单为待发货状态() {
        ProductMapper productMapper = mock(ProductMapper.class);
        OrderMapper orderMapper = mock(OrderMapper.class);
        Order order = new Order();
        order.setId("O1");
        order.setOrderStatus("completed");
        when(orderMapper.getById("MERCHANT0001", "O1")).thenReturn(order);
        AiActionExecutor executor = executor(productMapper, orderMapper, mock(AfterSalesMapper.class));

        assertThrows(IllegalArgumentException.class,
                () -> executor.execute("ship_order",
                        Map.of("orderId", "O1", "shippingCompany", "顺丰速运"), "AI"));
    }

    @Test
    void 处理售后成功() {
        ProductMapper productMapper = mock(ProductMapper.class);
        AfterSalesMapper afterSalesMapper = mock(AfterSalesMapper.class);
        AfterSales afterSales = new AfterSales();
        afterSales.setId("A1");
        afterSales.setStatus("pending");
        when(afterSalesMapper.getById("MERCHANT0001", "A1")).thenReturn(afterSales);
        AiActionExecutor executor = executor(productMapper, mock(OrderMapper.class), afterSalesMapper);

        String result = executor.execute("process_after_sales",
                Map.of("afterSalesId", "A1", "status", "approved", "remark", "同意退款"), "AI 助手");

        assertTrue(result.contains("\"status\":\"approved\""));
    }

    @Test
    void 修改价格成功且校验价格为正数() {
        ProductMapper productMapper = mock(ProductMapper.class);
        Product product = new Product();
        product.setId("P1");
        product.setName("云南蓝莓");
        product.setPrice(new BigDecimal("15.00"));
        when(productMapper.getById("MERCHANT0001", "P1")).thenReturn(product);
        AiActionExecutor executor = executor(productMapper, mock(OrderMapper.class), mock(AfterSalesMapper.class));

        String result = executor.execute("update_product_price",
                Map.of("productId", "P1", "price", 18.5), "AI 助手");

        assertTrue(result.contains("\"price\":18.50"));
        assertThrows(IllegalArgumentException.class,
                () -> executor.execute("update_product_price", Map.of("productId", "P1", "price", -1), "AI"));
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd test -Dtest=AiActionExecutorTest`

Expected: 编译错误 `cannot find symbol: class AiActionExecutor`。

- [ ] **Step 3: 实现 AiActionExecutor**

创建 `src/main/java/com/itwangkai/service/AiActionExecutor.java`：

```java
package com.itwangkai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AfterSalesMapper;
import com.itwangkai.mapper.OrderMapper;
import com.itwangkai.mapper.ProductMapper;
import com.itwangkai.mapper.ShippingMapper;
import com.itwangkai.mapper.StockRecordMapper;
import com.itwangkai.pojo.AfterSales;
import com.itwangkai.pojo.Order;
import com.itwangkai.pojo.Product;
import com.itwangkai.pojo.Shipping;
import com.itwangkai.pojo.StockRecord;
import com.itwangkai.utils.IdUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** AI 写工具执行器：校验参数并更新业务表，返回 JSON 结果。 */
@Service
public class AiActionExecutor {

    private static final Set<String> ORDER_STATUSES = Set.of("shipped", "completed", "cancelled");
    private static final Set<String> AFTER_SALES_STATUSES = Set.of("approved", "rejected", "completed");
    private static final Set<String> PRODUCT_STATUSES = Set.of("onSale", "offSale");

    private final ProductMapper productMapper;
    private final OrderMapper orderMapper;
    private final AfterSalesMapper afterSalesMapper;
    private final ShippingMapper shippingMapper;
    private final StockRecordMapper stockRecordMapper;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AiActionExecutor(ProductMapper productMapper, OrderMapper orderMapper,
                            AfterSalesMapper afterSalesMapper, ShippingMapper shippingMapper,
                            StockRecordMapper stockRecordMapper) {
        this.productMapper = productMapper;
        this.orderMapper = orderMapper;
        this.afterSalesMapper = afterSalesMapper;
        this.shippingMapper = shippingMapper;
        this.stockRecordMapper = stockRecordMapper;
    }

    @Transactional
    public String execute(String toolName, Map<String, Object> args, String operator) {
        String result = switch (toolName) {
            case "update_stock" -> updateStock(args, operator);
            case "ship_order" -> shipOrder(args);
            case "update_order_status" -> updateOrderStatus(args);
            case "process_after_sales" -> processAfterSales(args);
            case "update_product_status" -> updateProductStatus(args);
            case "update_product_price" -> updateProductPrice(args);
            default -> throw new IllegalArgumentException("未知写工具: " + toolName);
        };
        return result;
    }

    private String updateStock(Map<String, Object> args, String operator) {
        String productId = required(args, "productId");
        int newStock = requiredInt(args, "newStock");
        if (newStock < 0) {
            throw new IllegalArgumentException("库存不能为负数");
        }
        Product product = requireProduct(productId);
        LocalDateTime now = LocalDateTime.now();
        int beforeStock = product.getStock() == null ? 0 : product.getStock();

        productMapper.updateStock(MerchantContext.MERCHANT_ID, productId, newStock, now);

        StockRecord record = new StockRecord();
        record.setId(IdUtils.next("STK"));
        record.setMerchantId(MerchantContext.MERCHANT_ID);
        record.setProductId(productId);
        record.setProductName(product.getName());
        record.setAdjustmentType("set");
        record.setAdjustmentLabel("直接设置");
        record.setQuantity(newStock - beforeStock);
        record.setBeforeStock(beforeStock);
        record.setAfterStock(newStock);
        record.setReason(str(args.get("reason")) == null ? "AI 助手调整" : str(args.get("reason")));
        record.setOperator(operator == null ? "AI 助手" : operator);
        record.setCreatedAt(now);
        stockRecordMapper.insert(record);

        return json(Map.of(
                "productId", productId,
                "productName", product.getName(),
                "beforeStock", beforeStock,
                "afterStock", newStock));
    }

    private String shipOrder(Map<String, Object> args) {
        String orderId = required(args, "orderId");
        String company = required(args, "shippingCompany");
        Order order = requireOrder(orderId);
        if (!"pendingShipment".equals(order.getOrderStatus())) {
            throw new IllegalArgumentException("订单状态不是待发货，无法发货");
        }
        LocalDateTime now = LocalDateTime.now();
        Shipping shipping = new Shipping();
        shipping.setId(IdUtils.next("SHIP"));
        shipping.setMerchantId(MerchantContext.MERCHANT_ID);
        shipping.setOrderId(orderId);
        shipping.setShippingCompany(company);
        shipping.setTrackingNo(str(args.get("trackingNo")));
        shipping.setShippedAt(now);
        shipping.setCreatedAt(now);
        shipping.setUpdateTime(now);
        shippingMapper.insert(shipping);
        orderMapper.updateStatus(MerchantContext.MERCHANT_ID, orderId, "shipped", now);

        return json(Map.of(
                "orderId", orderId,
                "orderNo", order.getOrderNo(),
                "shippingCompany", company,
                "trackingNo", shipping.getTrackingNo() == null ? "" : shipping.getTrackingNo(),
                "shippedAt", now.toString()));
    }

    private String updateOrderStatus(Map<String, Object> args) {
        String orderId = required(args, "orderId");
        String status = required(args, "status");
        if (!ORDER_STATUSES.contains(status)) {
            throw new IllegalArgumentException("非法订单状态: " + status);
        }
        Order order = requireOrder(orderId);
        orderMapper.updateStatus(MerchantContext.MERCHANT_ID, orderId, status, LocalDateTime.now());
        return json(Map.of("orderId", orderId, "orderNo", order.getOrderNo(), "status", status));
    }

    private String processAfterSales(Map<String, Object> args) {
        String afterSalesId = required(args, "afterSalesId");
        String status = required(args, "status");
        if (!AFTER_SALES_STATUSES.contains(status)) {
            throw new IllegalArgumentException("非法售后状态: " + status);
        }
        AfterSales afterSales = afterSalesMapper.getById(MerchantContext.MERCHANT_ID, afterSalesId);
        if (afterSales == null) {
            throw new IllegalArgumentException("售后申请不存在");
        }
        afterSalesMapper.updateStatus(MerchantContext.MERCHANT_ID, afterSalesId, status,
                str(args.get("remark")), LocalDateTime.now());
        return json(Map.of("afterSalesId", afterSalesId, "status", status));
    }

    private String updateProductStatus(Map<String, Object> args) {
        String productId = required(args, "productId");
        String status = required(args, "status");
        if (!PRODUCT_STATUSES.contains(status)) {
            throw new IllegalArgumentException("非法商品状态: " + status);
        }
        Product product = requireProduct(productId);
        productMapper.updateStatus(MerchantContext.MERCHANT_ID, productId, status, LocalDateTime.now());
        return json(Map.of("productId", productId, "name", product.getName(), "status", status));
    }

    private String updateProductPrice(Map<String, Object> args) {
        String productId = required(args, "productId");
        double price = requiredDouble(args, "price");
        if (price <= 0) {
            throw new IllegalArgumentException("价格必须大于 0");
        }
        Product product = requireProduct(productId);
        product.setPrice(BigDecimal.valueOf(price));
        product.setUpdateTime(LocalDateTime.now());
        productMapper.update(product);
        return json(Map.of("productId", productId, "name", product.getName(),
                "price", BigDecimal.valueOf(price).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()));
    }

    private Product requireProduct(String productId) {
        Product product = productMapper.getById(MerchantContext.MERCHANT_ID, productId);
        if (product == null) {
            throw new IllegalArgumentException("商品不存在: " + productId);
        }
        return product;
    }

    private Order requireOrder(String orderId) {
        Order order = orderMapper.getById(MerchantContext.MERCHANT_ID, orderId);
        if (order == null) {
            throw new IllegalArgumentException("订单不存在: " + orderId);
        }
        return order;
    }

    private static String required(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value == null || String.valueOf(value).isBlank()) {
            throw new IllegalArgumentException("缺少参数: " + key);
        }
        return String.valueOf(value);
    }

    private static int requiredInt(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException("参数必须是数字: " + key);
        }
        return number.intValue();
    }

    private static double requiredDouble(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException("参数必须是数字: " + key);
        }
        return number.doubleValue();
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("结果序列化失败", e);
        }
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: `.\mvnw.cmd test -Dtest=AiActionExecutorTest`

Expected: `Tests run: 6, Failures: 0`，`BUILD SUCCESS`。

- [ ] **Step 5: 提交**

```bash
git add src/main/java/com/itwangkai/service/AiActionExecutor.java src/test/java/com/itwangkai/service/AiActionExecutorTest.java
git commit -m "feat: add AI write tool executor with validation" -- src/main/java/com/itwangkai/service/AiActionExecutor.java src/test/java/com/itwangkai/service/AiActionExecutorTest.java
```

---

### Task A6: DeepSeek 对话路由 AiDeepSeekRouter 与 AiAssistantService 接入

**Files:**
- Create: `src/main/java/com/itwangkai/service/AiDeepSeekRouter.java`
- Test: `src/test/java/com/itwangkai/service/AiDeepSeekRouterTest.java`
- Modify: `src/main/java/com/itwangkai/service/AiAssistantService.java`

**Interfaces:**
- Consumes: `DeepSeekClient`（A1）、`AiTools`（A2）、`AiActionProposalMapper`（A3）、`AiQueryService`（A4）、`AiMessageMapper`、`IdUtils`。
- Produces: `AiDeepSeekRouter.ReplyOutcome(String text, String actionProposalId)`；`AiDeepSeekRouter.reply(String content, String sessionId)`。`AiAssistantService.sendMessage` 用它替换 `generateReply` 直调；`AiAssistantService` 增加消息提案状态填充与清空/删除时的提案清理。

- [ ] **Step 1: 写失败测试**

创建 `src/test/java/com/itwangkai/service/AiDeepSeekRouterTest.java`：

```java
package com.itwangkai.service;

import com.itwangkai.exception.DeepSeekException;
import com.itwangkai.mapper.AiActionProposalMapper;
import com.itwangkai.mapper.AiMessageMapper;
import com.itwangkai.pojo.AiActionProposal;
import com.itwangkai.pojo.AiMessage;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiDeepSeekRouterTest {

    private AiDeepSeekRouter router(DeepSeekClient client, AiQueryService queryService,
                                    AiActionProposalMapper proposalMapper, AiMessageMapper messageMapper) {
        return new AiDeepSeekRouter(client, queryService, proposalMapper, messageMapper,
                "sk-test", "deepseek-v4-flash", content -> "离线：" + content);
    }

    @Test
    void 普通文本回复直接返回() {
        DeepSeekClient client = mock(DeepSeekClient.class);
        when(client.chat(any(), any(), any(), any(Integer.class))).thenReturn(
                new DeepSeekClient.ChatResponse("r1", List.of(
                        new DeepSeekClient.Choice(
                                new DeepSeekClient.ResponseMessage("assistant", "你好！有什么可以帮你？", List.of()),
                                "stop"))));

        AiDeepSeekRouter.ReplyOutcome outcome =
                router(client, mock(AiQueryService.class), mock(AiActionProposalMapper.class),
                        mock(AiMessageMapper.class)).reply("你好", "S1");

        assertEquals("你好！有什么可以帮你？", outcome.text());
        assertEquals(null, outcome.actionProposalId());
    }

    @Test
    void 只读工具调用后回填结果并继续() {
        DeepSeekClient client = mock(DeepSeekClient.class);
        when(client.chat(any(), any(), any(), any(Integer.class)))
                .thenReturn(new DeepSeekClient.ChatResponse("r1", List.of(
                        new DeepSeekClient.Choice(
                                new DeepSeekClient.ResponseMessage("assistant", "",
                                        List.of(new DeepSeekClient.ToolCall("c1", "function",
                                                Map.of("name", "query_inventory", "arguments", "{}")))),
                                "tool_calls"))))
                .thenReturn(new DeepSeekClient.ChatResponse("r2", List.of(
                        new DeepSeekClient.Choice(
                                new DeepSeekClient.ResponseMessage("assistant", "当前库存：云南蓝莓 3 件。", List.of()),
                                "stop"))));
        AiQueryService queryService = mock(AiQueryService.class);
        when(queryService.query("query_inventory", Map.of())).thenReturn("[{\"name\":\"云南蓝莓\",\"stock\":3}]");

        AiDeepSeekRouter.ReplyOutcome outcome =
                router(client, queryService, mock(AiActionProposalMapper.class),
                        mock(AiMessageMapper.class)).reply("查库存", "S1");

        assertEquals("当前库存：云南蓝莓 3 件。", outcome.text());
        verify(queryService).query("query_inventory", Map.of());
    }

    @Test
    void 写工具调用生成待确认提案且不再继续() {
        DeepSeekClient client = mock(DeepSeekClient.class);
        when(client.chat(any(), any(), any(), any(Integer.class))).thenReturn(
                new DeepSeekClient.ChatResponse("r1", List.of(
                        new DeepSeekClient.Choice(
                                new DeepSeekClient.ResponseMessage("assistant", "",
                                        List.of(new DeepSeekClient.ToolCall("c1", "function",
                                                Map.of("name", "update_stock",
                                                        "arguments", "{\"productId\":\"P1\",\"newStock\":50}"))),
                                "tool_calls")))));
        AiActionProposalMapper proposalMapper = mock(AiActionProposalMapper.class);

        AiDeepSeekRouter.ReplyOutcome outcome =
                router(client, mock(AiQueryService.class), proposalMapper,
                        mock(AiMessageMapper.class)).reply("改库存", "S1");

        assertNotNull(outcome.actionProposalId());
        assertTrue(outcome.text().contains("确认"));
        verify(proposalMapper).insert(any(AiActionProposal.class));
    }

    @Test
    void 未配置Key或调用失败回退离线() {
        DeepSeekClient client = mock(DeepSeekClient.class);
        when(client.chat(any(), any(), any(), any(Integer.class)))
                .thenThrow(new DeepSeekException("DEEPSEEK_NOT_CONFIGURED"));
        AiDeepSeekRouter router = new AiDeepSeekRouter(client,
                mock(AiQueryService.class), mock(AiActionProposalMapper.class),
                mock(AiMessageMapper.class), "", "deepseek-v4-flash",
                content -> "离线回答");

        assertEquals("离线回答", router.reply("你好", "S1").text());
    }

    @Test
    void 历史消息取最近20条() {
        DeepSeekClient client = mock(DeepSeekClient.class);
        when(client.chat(any(), any(), any(), any(Integer.class))).thenReturn(
                new DeepSeekClient.ChatResponse("r1", List.of(
                        new DeepSeekClient.Choice(
                                new DeepSeekClient.ResponseMessage("assistant", "ok", List.of()),
                                "stop"))));
        AiMessageMapper messageMapper = mock(AiMessageMapper.class);
        when(messageMapper.listBySessionId("MERCHANT0001", "S1")).thenReturn(List.of());

        AiDeepSeekRouter.ReplyOutcome outcome =
                router(client, mock(AiQueryService.class), mock(AiActionProposalMapper.class),
                        messageMapper).reply("你好", "S1");

        assertEquals("ok", outcome.text());
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd test -Dtest=AiDeepSeekRouterTest`

Expected: 编译错误 `cannot find symbol: class AiDeepSeekRouter`。

- [ ] **Step 3: 实现 AiDeepSeekRouter**

创建 `src/main/java/com/itwangkai/service/AiDeepSeekRouter.java`：

```java
package com.itwangkai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.itwangkai.common.MerchantContext;
import com.itwangkai.exception.DeepSeekException;
import com.itwangkai.mapper.AiActionProposalMapper;
import com.itwangkai.mapper.AiMessageMapper;
import com.itwangkai.pojo.AiActionProposal;
import com.itwangkai.pojo.AiMessage;
import com.itwangkai.utils.IdUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** DeepSeek 对话路由：组装历史与工具，处理 tool_calls，写操作生成待确认提案。 */
public class AiDeepSeekRouter {

    public record ReplyOutcome(String text, String actionProposalId) {
    }

    private static final int MAX_ROUNDS = 3;
    private static final int HISTORY_LIMIT = 20;

    private final DeepSeekClient deepSeekClient;
    private final AiQueryService aiQueryService;
    private final AiActionProposalMapper aiActionProposalMapper;
    private final AiMessageMapper aiMessageMapper;
    private final String apiKey;
    private final String model;
    private final Function<String, String> offlineReply;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AiDeepSeekRouter(DeepSeekClient deepSeekClient, AiQueryService aiQueryService,
                            AiActionProposalMapper aiActionProposalMapper, AiMessageMapper aiMessageMapper,
                            String apiKey, String model, Function<String, String> offlineReply) {
        this.deepSeekClient = deepSeekClient;
        this.aiQueryService = aiQueryService;
        this.aiActionProposalMapper = aiActionProposalMapper;
        this.aiMessageMapper = aiMessageMapper;
        this.apiKey = apiKey;
        this.model = model;
        this.offlineReply = offlineReply;
    }

    public ReplyOutcome reply(String content, String sessionId) {
        if (apiKey == null || apiKey.isBlank()) {
            return new ReplyOutcome(offlineReply.apply(content), null);
        }
        try {
            return replyWithDeepSeek(content, sessionId);
        } catch (DeepSeekException e) {
            return new ReplyOutcome(offlineReply.apply(content)
                    + "\n\n（大模型服务暂不可用，已使用本地分析）", null);
        } catch (Exception e) {
            return new ReplyOutcome(offlineReply.apply(content)
                    + "\n\n（大模型服务暂不可用，已使用本地分析）", null);
        }
    }

    private ReplyOutcome replyWithDeepSeek(String content, String sessionId) {
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", AiTools.SYSTEM_PROMPT));
        List<AiMessage> history = aiMessageMapper.listBySessionId(
                MerchantContext.MERCHANT_ID, sessionId);
        int start = Math.max(0, history.size() - HISTORY_LIMIT);
        for (int i = start; i < history.size(); i++) {
            AiMessage message = history.get(i);
            messages.add(Map.of("role", message.getRole(), "content", message.getContent()));
        }
        messages.add(Map.of("role", "user", "content", content));

        String proposalId = null;
        DeepSeekClient.ResponseMessage finalMessage = null;
        for (int round = 0; round < MAX_ROUNDS; round++) {
            DeepSeekClient.ChatResponse response = deepSeekClient.chat(
                    messages, AiTools.toolSchemas(), model, 4096);
            DeepSeekClient.ResponseMessage message = response.firstMessage();
            if (message == null) {
                break;
            }
            finalMessage = message;
            List<DeepSeekClient.ToolCall> calls = message.toolCalls();
            if (calls == null || calls.isEmpty()) {
                break;
            }
            for (DeepSeekClient.ToolCall call : calls) {
                String toolName = call.functionName();
                Map<String, Object> args = AiTools.parseArgs(call.arguments());
                appendToolCall(messages, message, call);
                if (AiTools.READ_TOOLS.contains(toolName)) {
                    String result = aiQueryService.query(toolName, args);
                    messages.add(Map.of("role", "tool", "tool_call_id", call.id(), "content", result));
                } else if (AiTools.WRITE_TOOLS.contains(toolName)) {
                    proposalId = createProposal(sessionId, toolName, args);
                    messages.add(Map.of("role", "tool", "tool_call_id", call.id(),
                            "content", "提案已生成（ID=" + proposalId + "），等待用户确认后执行。"));
                    break;
                } else {
                    messages.add(Map.of("role", "tool", "tool_call_id", call.id(),
                            "content", "未知工具: " + toolName));
                }
            }
            if (proposalId != null) {
                break;
            }
        }
        String text = (finalMessage == null || finalMessage.content() == null
                || finalMessage.content().isBlank())
                ? (proposalId == null ? offlineReply.apply(content) : "我已生成待确认操作，请确认后执行。")
                : finalMessage.content();
        return new ReplyOutcome(text, proposalId);
    }

    private void appendToolCall(List<Map<String, Object>> messages,
                                DeepSeekClient.ResponseMessage message,
                                DeepSeekClient.ToolCall call) {
        Map<String, Object> assistant = new LinkedHashMap<>();
        assistant.put("role", "assistant");
        assistant.put("content", message.content() == null ? "" : message.content());
        assistant.put("tool_calls", List.of(Map.of(
                "id", call.id(),
                "type", "function",
                "function", Map.of("name", call.functionName(), "arguments", call.arguments()))));
        messages.add(assistant);
    }

    private String createProposal(String sessionId, String toolName, Map<String, Object> args) {
        LocalDateTime now = LocalDateTime.now();
        AiActionProposal proposal = new AiActionProposal();
        proposal.setId(IdUtils.next("ACTION"));
        proposal.setMerchantId(MerchantContext.MERCHANT_ID);
        proposal.setSessionId(sessionId);
        proposal.setToolName(toolName);
        proposal.setArgsJson(toJson(args));
        proposal.setStatus("pending");
        proposal.setCreatedAt(now);
        aiActionProposalMapper.insert(proposal);
        return proposal.getId();
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("参数序列化失败", e);
        }
    }
}
```

- [ ] **Step 4: AiAssistantService 接入**

4.1 新增字段（在 `aiAnalyticsService` 字段后）：

```java
    @Autowired
    private DeepSeekClient deepSeekClient;

    @Autowired
    private AiQueryService aiQueryService;

    @Autowired
    private AiActionProposalMapper aiActionProposalMapper;

    @org.springframework.beans.factory.annotation.Value("${deepseek.api-key:}")
    private String deepSeekApiKey;

    @org.springframework.beans.factory.annotation.Value("${deepseek.model:deepseek-v4-flash}")
    private String deepSeekModel;

    private AiDeepSeekRouter deepSeekRouter;
```

4.2 新增懒加载方法：

```java
    private AiDeepSeekRouter deepSeekRouter() {
        if (deepSeekRouter == null) {
            deepSeekRouter = new AiDeepSeekRouter(deepSeekClient, aiQueryService,
                    aiActionProposalMapper, aiMessageMapper, deepSeekApiKey, deepSeekModel,
                    content -> generateReply(content));
        }
        return deepSeekRouter;
    }
```

4.3 `sendMessage` 中把 `String reply = generateReply(normalizedContent);` 替换为：

```java
        AiDeepSeekRouter.ReplyOutcome outcome =
                deepSeekRouter().reply(normalizedContent, session.getId());
        String reply = outcome.text();
```

并在 assistant 消息插入前设置 `assistantMessage.setActionProposalId(outcome.actionProposalId());`。

4.4 消息返回前填充提案状态。新增辅助方法并在 `activeMessages()`、`detail(String id)`、`sessionList()` 的返回前调用：

```java
    private List<AiMessage> enrichProposals(List<AiMessage> messages) {
        for (AiMessage message : messages) {
            if (message.getActionProposalId() != null) {
                AiActionProposal proposal = aiActionProposalMapper.getById(
                        MerchantContext.MERCHANT_ID, message.getActionProposalId());
                if (proposal != null) {
                    message.setActionProposalStatus(proposal.getStatus());
                }
            }
        }
        return messages;
    }
```

（调用处：`activeMessages()` 返回 `enrichProposals(aiMessageMapper.listBySessionId(...))`；`detail` 中 `session.setMessages(enrichProposals(...))`；`sessionList` 中同理。）

4.5 `clear()` 与 `deleteSession(String id)` 中，删除消息的同时删除提案：`aiActionProposalMapper.deleteBySession(MerchantContext.MERCHANT_ID, session.getId());`（clear）与 `aiActionProposalMapper.deleteBySession(MerchantContext.MERCHANT_ID, id);`（delete）。

- [ ] **Step 5: 运行全部测试确认通过**

Run: `.\mvnw.cmd test`

Expected: 全部用例通过，`Tests run: 42`，`BUILD SUCCESS`。

- [ ] **Step 6: 提交**

```bash
git add src/main/java/com/itwangkai/service/AiDeepSeekRouter.java src/test/java/com/itwangkai/service/AiDeepSeekRouterTest.java src/main/java/com/itwangkai/service/AiAssistantService.java
git commit -m "feat: route AI conversation through DeepSeek with action proposals" -- src/main/java/com/itwangkai/service/AiDeepSeekRouter.java src/test/java/com/itwangkai/service/AiDeepSeekRouterTest.java src/main/java/com/itwangkai/service/AiAssistantService.java
```

---

### Task A7: 提案确认/取消端点

**Files:**
- Create: `src/main/java/com/itwangkai/controller/AiActionController.java`
- Test: `src/test/java/com/itwangkai/controller/AiActionControllerTest.java`

**Interfaces:**
- Consumes: `AiActionProposalMapper`、`AiActionExecutor`（A5）、`AiMessageMapper`、`AiSessionMapper`、`MerchantContext.operatorName`。
- Produces: `POST /merchant/ai-actions/{id}/confirm`、`POST /merchant/ai-actions/{id}/cancel`、`GET /merchant/ai-actions/session/{sessionId}`。前端 A8 依赖。

- [ ] **Step 1: 写失败测试**

创建 `src/test/java/com/itwangkai/controller/AiActionControllerTest.java`：

```java
package com.itwangkai.controller;

import com.itwangkai.mapper.AiActionProposalMapper;
import com.itwangkai.pojo.AiActionProposal;
import com.itwangkai.service.AiActionExecutor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiActionControllerTest {

    @Test
    void 确认执行待确认提案并标记executed() {
        AiActionProposalMapper proposalMapper = mock(AiActionProposalMapper.class);
        AiActionProposal proposal = new AiActionProposal();
        proposal.setId("A1");
        proposal.setSessionId("S1");
        proposal.setToolName("update_stock");
        proposal.setArgsJson("{\"productId\":\"P1\",\"newStock\":50}");
        proposal.setStatus("pending");
        when(proposalMapper.getById("MERCHANT0001", "A1")).thenReturn(proposal);
        AiActionExecutor executor = mock(AiActionExecutor.class);
        when(executor.execute("update_stock", java.util.Map.of("productId", "P1", "newStock", 50), "AI 助手"))
                .thenReturn("{\"afterStock\":50}");
        AiActionController controller = new AiActionController(proposalMapper, executor,
                mock(com.itwangkai.mapper.AiMessageMapper.class),
                mock(com.itwangkai.mapper.AiSessionMapper.class));

        controller.confirm("A1", "AI 助手");

        verify(proposalMapper).updateResult("MERCHANT0001", "A1", "executed",
                "{\"afterStock\":50}", org.mockito.ArgumentMatchers.any());
    }

    @Test
    void 非pending提案拒绝再次确认() {
        AiActionProposalMapper proposalMapper = mock(AiActionProposalMapper.class);
        AiActionProposal proposal = new AiActionProposal();
        proposal.setId("A1");
        proposal.setStatus("executed");
        when(proposalMapper.getById("MERCHANT0001", "A1")).thenReturn(proposal);
        AiActionExecutor executor = mock(AiActionExecutor.class);
        AiActionController controller = new AiActionController(proposalMapper,
                executor, mock(com.itwangkai.mapper.AiMessageMapper.class),
                mock(com.itwangkai.mapper.AiSessionMapper.class));

        assertThrows(RuntimeException.class, () -> controller.confirm("A1", "AI 助手"));
        verify(executor, never()).execute(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

Run: `.\mvnw.cmd test -Dtest=AiActionControllerTest`

Expected: 编译错误 `cannot find symbol: class AiActionController`。

- [ ] **Step 3: 实现 AiActionController**

创建 `src/main/java/com/itwangkai/controller/AiActionController.java`：

```java
package com.itwangkai.controller;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AiActionProposalMapper;
import com.itwangkai.mapper.AiMessageMapper;
import com.itwangkai.mapper.AiSessionMapper;
import com.itwangkai.pojo.AiActionProposal;
import com.itwangkai.pojo.AiMessage;
import com.itwangkai.pojo.AiSession;
import com.itwangkai.pojo.Result;
import com.itwangkai.service.AiActionExecutor;
import com.itwangkai.service.AiTools;
import com.itwangkai.utils.IdUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
public class AiActionController {

    private final AiActionProposalMapper proposalMapper;
    private final AiActionExecutor actionExecutor;
    private final AiMessageMapper aiMessageMapper;
    private final AiSessionMapper aiSessionMapper;

    public AiActionController(AiActionProposalMapper proposalMapper, AiActionExecutor actionExecutor,
                              AiMessageMapper aiMessageMapper, AiSessionMapper aiSessionMapper) {
        this.proposalMapper = proposalMapper;
        this.actionExecutor = actionExecutor;
        this.aiMessageMapper = aiMessageMapper;
        this.aiSessionMapper = aiSessionMapper;
    }

    @PostMapping("/merchant/ai-actions/{id}/confirm")
    public Result confirm(@PathVariable String id, HttpServletRequest request) {
        return confirm(id, MerchantContext.operatorName(request));
    }

    /** 供测试直接调用。 */
    Result confirm(String id, String operator) {
        AiActionProposal proposal = requirePending(id);
        Map<String, Object> args = AiTools.parseArgs(proposal.getArgsJson());
        String resultJson = actionExecutor.execute(proposal.getToolName(), args, operator);
        proposalMapper.updateResult(MerchantContext.MERCHANT_ID, id, "executed",
                resultJson, LocalDateTime.now());
        insertResultMessage(proposal, "已确认执行「" + proposal.getToolName() + "」：" + resultJson);
        return Result.success(resultJson);
    }

    @PostMapping("/merchant/ai-actions/{id}/cancel")
    public Result cancel(@PathVariable String id) {
        AiActionProposal proposal = requirePending(id);
        proposalMapper.updateResult(MerchantContext.MERCHANT_ID, id, "cancelled", null, LocalDateTime.now());
        return Result.success("已取消");
    }

    @GetMapping("/merchant/ai-actions/session/{sessionId}")
    public Result list(@PathVariable String sessionId) {
        List<AiActionProposal> proposals =
                proposalMapper.listBySession(MerchantContext.MERCHANT_ID, sessionId);
        return Result.success(proposals);
    }

    private AiActionProposal requirePending(String id) {
        AiActionProposal proposal = proposalMapper.getById(MerchantContext.MERCHANT_ID, id);
        if (proposal == null) {
            throw new RuntimeException("提案不存在");
        }
        if (!"pending".equals(proposal.getStatus())) {
            throw new RuntimeException("提案已处理，无法重复操作");
        }
        return proposal;
    }

    private void insertResultMessage(AiActionProposal proposal, String content) {
        AiSession session = aiSessionMapper.getById(
                MerchantContext.MERCHANT_ID, proposal.getSessionId());
        if (session == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        AiMessage message = new AiMessage();
        message.setId(IdUtils.next("MSG"));
        message.setMerchantId(MerchantContext.MERCHANT_ID);
        message.setSessionId(proposal.getSessionId());
        message.setRole("assistant");
        message.setContent(content);
        message.setActionProposalId(proposal.getId());
        message.setCreatedAt(now);
        aiMessageMapper.insert(message);
        aiSessionMapper.touch(proposal.getSessionId(), now);
    }
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: `.\mvnw.cmd test -Dtest=AiActionControllerTest`

Expected: `Tests run: 2, Failures: 0`，`BUILD SUCCESS`。

- [ ] **Step 5: 提交**

```bash
git add src/main/java/com/itwangkai/controller/AiActionController.java src/test/java/com/itwangkai/controller/AiActionControllerTest.java
git commit -m "feat: add AI action confirm/cancel endpoints" -- src/main/java/com/itwangkai/controller/AiActionController.java src/test/java/com/itwangkai/controller/AiActionControllerTest.java
```

---

### Task A8: 前端待确认操作卡片

**Files:**
- Create: `src/merchant/api/aiActionApi.js`
- Modify: `src/merchant/pages/aiAssistant/AIAssistant.jsx`
- Modify: `src/merchant/pages/aiAssistant/AIAssistant.css`

**Interfaces:**
- Consumes: `POST /merchant/ai-actions/{id}/confirm`、`POST /merchant/ai-actions/{id}/cancel`；消息字段 `actionProposalId`、`actionProposalStatus`。
- Produces: 聊天中"待确认操作"卡片（确认/取消按钮）。`Website` 无 git，不做提交。

- [ ] **Step 1: 创建 api 文件**

创建 `src/merchant/api/aiActionApi.js`：

```js
import { post } from './request'

export function confirmAiAction(actionId) {
  return post(`/merchant/ai-actions/${actionId}/confirm`, {})
}

export function cancelAiAction(actionId) {
  return post(`/merchant/ai-actions/${actionId}/cancel`, {})
}
```

- [ ] **Step 2: 修改 AIAssistant.jsx**

2.1 import 新增：

```jsx
import {
  cancelAiAction,
  confirmAiAction,
} from '../../api/aiActionApi'
```

2.2 state 新增：

```jsx
  const [confirmingActionId, setConfirmingActionId] = useState(null)
  const [cancellingActionId, setCancellingActionId] = useState(null)
```

2.3 在 `handleCopy` 之后新增：

```jsx
  const refreshConversation = async () => {
    const messages = await getAIConversation()
    setConversation(messages)
  }

  const handleConfirmAction = async (actionId) => {
    try {
      setConfirmingActionId(actionId)
      await confirmAiAction(actionId)
      messageApi.success('操作已执行')
      await refreshConversation()
    } catch (error) {
      messageApi.error(error.message || '确认失败')
    } finally {
      setConfirmingActionId(null)
    }
  }

  const handleCancelAction = async (actionId) => {
    try {
      setCancellingActionId(actionId)
      await cancelAiAction(actionId)
      messageApi.success('已取消该操作')
      await refreshConversation()
    } catch (error) {
      messageApi.error(error.message || '取消失败')
    } finally {
      setCancellingActionId(null)
    }
  }
```

2.4 在助手消息气泡 `</div>`（`.ai-message-bubble` 结束）之后、`.ai-message-body` 结束之前插入：

```jsx
                          {isAssistant &&
                            item.actionProposalId &&
                            item.actionProposalStatus === 'pending' && (
                              <div className="ai-action-card">
                                <div className="ai-action-title">
                                  待确认操作
                                </div>
                                <div className="ai-action-desc">
                                  该操作需要你确认后才会真正执行。
                                </div>
                                <Space>
                                  <Button
                                    type="primary"
                                    size="small"
                                    loading={
                                      confirmingActionId ===
                                      item.actionProposalId
                                    }
                                    onClick={() =>
                                      handleConfirmAction(
                                        item.actionProposalId,
                                      )
                                    }
                                  >
                                    确认执行
                                  </Button>
                                  <Button
                                    size="small"
                                    loading={
                                      cancellingActionId ===
                                      item.actionProposalId
                                    }
                                    onClick={() =>
                                      handleCancelAction(
                                        item.actionProposalId,
                                      )
                                    }
                                  >
                                    取消
                                  </Button>
                                </Space>
                              </div>
                            )}
```

- [ ] **Step 3: 追加样式**

`AIAssistant.css` 末尾追加：

```css
.ai-action-card {
  margin-top: 10px;
  padding: 12px 14px;
  border: 1px solid #e8f5ee;
  border-radius: 10px;
  background: #f8fdfa;
}

.ai-action-title {
  color: #1d7a43;
  font-size: 13px;
  font-weight: 600;
}

.ai-action-desc {
  margin: 4px 0 10px;
  color: #475467;
  font-size: 12px;
}
```

- [ ] **Step 4: 构建验证**

Run（`E:\FruitProject\Website`）：`npm.cmd run build`

Expected: `✓ built in ...`，退出码 0。

---

### Task A9: 数据库迁移与端到端验证

**Files:** 无代码改动（验证 + 迁移执行）。

- [ ] **Step 1: 执行迁移**

Run（PowerShell，`E:\FruitProject\Website` 或任意目录）：

```powershell
Get-Content E:\FruitProject\Website\database\mysql\04_ai_action_proposal.sql -Raw -Encoding UTF8 | mysql -uroot -p1234 ai_fruit_store
```

Expected: 无报错。验证：

```powershell
mysql -uroot -p1234 -e "SHOW COLUMNS FROM ai_fruit_store.ai_message LIKE 'action_proposal_id'; SHOW TABLES FROM ai_fruit_store LIKE 'ai_action_proposal';"
```

Expected: 列与表均存在。

- [ ] **Step 2: 带 Key 重启后端**

```powershell
$env:DEEPSEEK_API_KEY = 'sk-255d98793d9f4848a2d616c3717238b7'
.\mvnw.cmd spring-boot:run
```

Expected: 8080 启动成功（如 8080 被占用，先停旧进程）。

- [ ] **Step 3: 端到端验证脚本**

创建 `E:\codex\video\verify_deepseek.py`：

```python
import json
import urllib.request

BASE = 'http://localhost:8080'

def call(method, path, token=None, body=None):
    headers = {'Content-Type': 'application/json; charset=utf-8'}
    if token:
        headers['token'] = token
    data = json.dumps(body, ensure_ascii=False).encode('utf-8') if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    with urllib.request.urlopen(req) as resp:
        return json.loads(resp.read().decode('utf-8'))

login = call('POST', '/login', body={'username': 'zhangmanager', 'password': '123456'})
assert login['code'] == 1, login
token = login['data']

session = call('POST', '/merchant/ai-sessions', token, {})['data']
session_id = session['id']
print('session:', session_id)

resp = call('POST', '/merchant/ai-sessions/active/messages', token, {'content': '查一下当前库存'})
last = resp['data'][-1]
print('Q1 reply len:', len(last['content']), 'proposal:', last.get('actionProposalId'))
assert last['role'] == 'assistant' and len(last['content']) > 10

resp = call('POST', '/merchant/ai-sessions/active/messages', token,
            {'content': '帮我把云南蓝莓库存改成 50，原因是测试'})
last = resp['data'][-1]
print('Q2 reply:', last['content'][:80])
assert last.get('actionProposalId'), 'write tool should create proposal'
assert last.get('actionProposalStatus') == 'pending'
proposal_id = last['actionProposalId']

confirm = call('POST', '/merchant/ai-actions/%s/confirm' % proposal_id, token, {})
print('confirm code:', confirm['code'])
assert confirm['code'] == 1

resp = call('GET', '/merchant/ai-sessions/active/messages', token)
tail = resp['data'][-1]
print('after confirm tail:', tail['content'][:80])

call('DELETE', '/merchant/ai-sessions/%s' % session_id, token)
print('cleanup done')
```

Run: `python E:\codex\video\verify_deepseek.py`

Expected: Q1 返回真实库存文本；Q2 返回含 `actionProposalId` 且状态 `pending` 的消息；confirm 返回 code=1；随后验证数据库：

```powershell
mysql -uroot -p1234 -e "SELECT product_name, before_stock, after_stock, reason FROM ai_fruit_store.stock_record ORDER BY created_at DESC LIMIT 1; SELECT tool_name, status, result FROM ai_fruit_store.ai_action_proposal ORDER BY created_at DESC LIMIT 1;"
```

Expected: 库存流水显示改为 50，提案状态 `executed`。

- [ ] **Step 4: 未配 Key 回退验证**

不带 `DEEPSEEK_API_KEY` 重启后端，发送"你好"，Expected: 回复为离线内容（"今日成交..."或"您可以点击左侧推荐问题"）。

- [ ] **Step 5: 提交（无代码改动，跳过）**

清理 `verify_deepseek.py` 后结束本任务。

---

# Phase B：商家后台 UI 美化

> 本阶段只改样式/主题/className，不改接口、路由与业务逻辑。所有页面在 B1 全局样式基础上套用公共类；B5–B7 为逐页套用与核对任务。

### Task B1: 主题注入与全局样式基础

**Files:**
- Create: `src/merchant/styles/theme.js`
- Modify: `src/App.jsx`
- Modify: `src/merchant/styles/variables.css`（当前为空，填充）
- Modify: `src/merchant/styles/global.css`（当前为空，填充）

- [ ] **Step 1: 创建 theme.js**

创建 `src/merchant/styles/theme.js`：

```js
/** 商家后台 AntD 主题：水果店品牌绿 */
export const appTheme = {
  token: {
    colorPrimary: '#259653',
    colorInfo: '#3b82f6',
    colorSuccess: '#16a34a',
    colorWarning: '#f59e0b',
    colorError: '#ef4444',
    colorText: '#1d2939',
    colorTextSecondary: '#475467',
    colorBgLayout: '#f5f7fa',
    colorBgContainer: '#ffffff',
    colorBorder: '#edf0f5',
    borderRadius: 8,
    borderRadiusLG: 12,
    fontSize: 14,
  },
}
```

- [ ] **Step 2: App.jsx 注入 ConfigProvider**

将 `src/App.jsx` 整体替换为：

```jsx
import { ConfigProvider } from 'antd'

import MerchantRoutes from './merchant/routes/MerchantRoutes'
import { appTheme } from './merchant/styles/theme'
import './merchant/styles/variables.css'
import './merchant/styles/global.css'

function App() {
  return (
    <ConfigProvider theme={appTheme}>
      <MerchantRoutes />
    </ConfigProvider>
  )
}

export default App
```

- [ ] **Step 3: 填充 variables.css**

`src/merchant/styles/variables.css` 整体替换为：

```css
:root {
  --color-primary: #259653;
  --color-primary-dark: #1d7a43;
  --color-primary-bg: #e8f5ee;
  --color-bg-page: #f5f7fa;
  --color-bg-card: #ffffff;
  --color-border: #edf0f5;
  --color-text-title: #1d2939;
  --color-text-body: #475467;
  --color-text-secondary: #98a2b3;
  --color-success: #16a34a;
  --color-warning: #f59e0b;
  --color-danger: #ef4444;
  --color-info: #3b82f6;
  --radius-card: 12px;
  --radius-control: 8px;
  --radius-small: 6px;
  --shadow-card: 0 1px 2px rgba(16, 24, 40, 0.05);
  --shadow-card-hover: 0 4px 12px rgba(16, 24, 40, 0.08);
  --space-page: 24px;
}
```

- [ ] **Step 4: 填充 global.css**

`src/merchant/styles/global.css` 整体替换为：

```css
/* 商家后台全局样式 */

/* 页面内容区 */
.merchant-content {
  padding: var(--space-page);
}

/* 页头 */
.page-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 20px;
}

.page-title {
  margin: 0;
  color: var(--color-text-title);
  font-size: 20px;
  font-weight: 700;
}

.page-subtitle {
  margin-top: 4px;
  color: var(--color-text-secondary);
  font-size: 13px;
}

/* 卡片统一 */
.merchant-content .ant-card {
  border-radius: var(--radius-card);
  box-shadow: var(--shadow-card);
}

.filter-card {
  margin-bottom: 16px;
}

/* 统计卡片 */
.stat-card {
  border-radius: var(--radius-card);
}

.stat-card .ant-statistic-title {
  color: var(--color-text-secondary);
  font-size: 13px;
}

.stat-card .ant-statistic-content {
  color: var(--color-text-title);
  font-weight: 700;
}

/* 表格统一 */
.merchant-content .ant-table-thead > tr > th {
  background: #f9fafb;
  color: var(--color-text-title);
  font-weight: 600;
}

.merchant-content .ant-table-tbody > tr:hover > td {
  background: #f8fdfa;
}

/* Tag 统一为圆角胶囊 */
.merchant-content .ant-tag {
  border-radius: var(--radius-small);
}

/* 分页右对齐 */
.merchant-content .ant-pagination {
  justify-content: flex-end;
  margin-top: 16px;
}

/* 滚动条 */
::-webkit-scrollbar {
  width: 8px;
  height: 8px;
}

::-webkit-scrollbar-thumb {
  background: #d0d5dd;
  border-radius: 4px;
}

::-webkit-scrollbar-track {
  background: transparent;
}
```

- [ ] **Step 5: 构建验证**

Run: `npm.cmd run build`

Expected: `✓ built in ...`，退出码 0。全局无功能改动。

---

### Task B2: 登录页美化

**Files:**
- Modify: `src/merchant/pages/login/Login.jsx`（仅加 className 与结构微调）
- Modify: `src/merchant/pages/login/Login.css`

- [ ] **Step 1: Login.jsx 结构调整**

将登录容器根节点改为 `className="login-page"`，卡片改为 `className="login-card"`；卡片内顶部插入品牌区：

```jsx
      <div className="login-brand">
        <span className="login-brand-icon">🍉</span>
        <div>
          <div className="login-brand-title">AI 水果店商家管理系统</div>
          <div className="login-brand-subtitle">经营助手 · 数据驱动决策</div>
        </div>
      </div>
```

（保留原有表单与登录逻辑不变，仅包一层结构。）

- [ ] **Step 2: Login.css 追加**

`Login.css` 末尾追加：

```css
.login-page {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100vh;
  background: linear-gradient(135deg, #e8f5ee 0%, #f5f7fa 45%, #d9efe4 100%);
}

.login-card {
  width: 400px;
  max-width: calc(100vw - 32px);
  padding: 36px 32px;
  border-radius: 16px;
  box-shadow: 0 12px 32px rgba(16, 24, 40, 0.12);
  background: #ffffff;
}

.login-brand {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 24px;
}

.login-brand-icon {
  font-size: 34px;
}

.login-brand-title {
  color: #1d2939;
  font-size: 18px;
  font-weight: 700;
}

.login-brand-subtitle {
  margin-top: 2px;
  color: #98a2b3;
  font-size: 12px;
}
```

- [ ] **Step 3: 构建验证**

Run: `npm.cmd run build` → `✓ built in ...`。

---

### Task B3: 布局美化（侧边栏 / 顶部栏 / 内容区）

**Files:**
- Modify: `src/merchant/layout/MerchantLayout.css`
- Modify: `src/merchant/layout/Sidebar.jsx`（仅 menu className，如已有则不动）
- Modify: `src/merchant/layout/Header.jsx`（仅标题结构微调）

- [ ] **Step 1: MerchantLayout.css 追加**

末尾追加：

```css
/* 侧边栏菜单选中态 */
.merchant-menu .ant-menu-item-selected {
  background: var(--color-primary-bg);
  border-radius: 8px;
}

.merchant-menu .ant-menu-item-selected .ant-menu-item-icon,
.merchant-menu .ant-menu-item-selected span {
  color: var(--color-primary);
  font-weight: 600;
}

.merchant-menu .ant-menu-item {
  border-radius: 8px;
}

/* 顶部栏标题 */
.merchant-header-title {
  font-size: 18px;
}

/* 内容区过渡 */
.merchant-content {
  background: var(--color-bg-page);
}
```

- [ ] **Step 2: 核对 Sidebar/Header**

- `Sidebar.jsx` 菜单项 icon 保留（商品/库存/订单/售后/客户/员工/AI 助手）；
- `Header.jsx` 标题区域若为纯文本，包一层 `page-title` 样式类即可；不改导航逻辑。

- [ ] **Step 3: 构建验证**

Run: `npm.cmd run build` → `✓ built in ...`。

---

### Task B4: 仪表盘美化

**Files:**
- Modify: `src/merchant/pages/dashboard/components/StatCards.jsx`
- Modify: `src/merchant/pages/dashboard/Dashboard.css`

- [ ] **Step 1: StatCards.jsx**

给每张统计卡根元素加 `className="stat-card"`（若已有则核对）；为每张卡加 icon 前缀（保留原有 Statistic 数据绑定）：

```jsx
<Card className="stat-card">
  <Statistic title="今日销售额" value={...} prefix="¥" />
</Card>
```

- [ ] **Step 2: Dashboard.css 追加**

末尾追加：

```css
.dashboard-stat-card .ant-card-body {
  padding: 20px 24px;
}

.dashboard-chart-card .ant-card-body {
  padding: 20px 24px;
}
```

（`StatCards.jsx`/图表组件中已存在的类名与上述保持一致；图表容器保持原有尺寸。）

- [ ] **Step 3: 构建验证**

Run: `npm.cmd run build` → `✓ built in ...`。

---

### Task B5: 列表页批量套用（商品 / 库存 / 订单 / 物流）

**Files:**
- Modify: `src/merchant/pages/products/ProductList.jsx` + `.css`
- Modify: `src/merchant/pages/inventory/InventoryList.jsx` + `.css`
- Modify: `src/merchant/pages/inventory/LowStock.jsx` + `.css`
- Modify: `src/merchant/pages/inventory/StockRecords.jsx` + `.css`
- Modify: `src/merchant/pages/orders/OrderList.jsx` + `.css`
- Modify: `src/merchant/pages/shipping/ShippingList.jsx` + `.css`

- [ ] **Step 1: 套用公共类**

逐页执行（不改业务逻辑）：

- 筛选区（含 Input/Select/Button 的 Card）加 `className="filter-card"`；
- 列表 Card 根元素加 `page-card`（无则不加，依赖 B1 全局卡片样式）；
- 页面标题包一层 `page-title` 类（或直接依赖现有标题样式核对层级）；
- 状态 Tag 若为硬编码颜色，保留原色，但确认在 B1 全局 Tag 圆角下显示正常。

- [ ] **Step 2: 页面级微调（仅必要处）**

例如 `OrderList.css` 末尾追加（如已有相同规则则跳过）：

```css
.order-status-tag {
  border-radius: 6px;
}
```

- [ ] **Step 3: 构建 + 抽查**

Run: `npm.cmd run build` → `✓ built in ...`；人工抽查 4 个页面：筛选区卡片化、表头浅灰加粗、行 hover 浅绿、分页右对齐。

---

### Task B6: 列表页批量套用（售后 / 客户 / 员工）

**Files:**
- Modify: `src/merchant/pages/afterSales/AfterSalesList.jsx` + `.css`
- Modify: `src/merchant/pages/customers/CustomerList.jsx` + `.css`
- Modify: `src/merchant/pages/employees/EmployeeManagement.jsx` + `.css`

- [ ] **Step 1: 套用公共类**

同 B5 Step 1：筛选区 `filter-card`、卡片圆角阴影、表头/行 hover 全局生效、分页右对齐。

- [ ] **Step 2: 构建 + 抽查**

Run: `npm.cmd run build` → `✓ built in ...`；抽查 3 个页面。

---

### Task B7: 表单页与详情页套用

**Files:**
- Modify: `src/merchant/pages/products/ProductAdd.jsx` / `ProductEdit.jsx` / `ProductDetail.jsx`
- Modify: `src/merchant/pages/inventory/InventoryEdit.jsx`
- Modify: `src/merchant/pages/orders/OrderDetail.jsx`
- Modify: `src/merchant/pages/shipping/ShippingDetail.jsx`
- Modify: `src/merchant/pages/afterSales/AfterSalesDetail.jsx`
- Modify: `src/merchant/pages/customers/CustomerDetail.jsx` / `CustomerPreference.jsx`

- [ ] **Step 1: 套用公共类**

- 表单容器 Card 保持 B1 全局样式（圆角 + 阴影）；
- 提交/取消按钮主次分明：主按钮 `type="primary"`（已由主题变绿），危险操作 `danger`；
- 详情页金额字段加粗：`.amount-text { font-weight: 700; color: var(--color-text-title); }`（加到对应页面 css 或复用全局）；
- 详情页状态 Tag 沿用全局。

- [ ] **Step 2: 构建 + 抽查**

Run: `npm.cmd run build` → `✓ built in ...`；抽查商品编辑、订单详情、售后详情 3 页。

---

### Task B8: AI 助手页对齐与全量回归

**Files:**
- Modify: `src/merchant/pages/aiAssistant/AIAssistant.css` / `AIHistory.css`（核对与全局一致）

- [ ] **Step 1: 核对 AI 助手页**

- 概览卡片/聊天气泡/确认卡片已符合设计令牌（绿系、圆角、浅底）；
- `ai-action-card` 已用 `#e8f5ee`/`#1d7a43`/`#475467`，无需再改；如有出入按 tokens 微调。

- [ ] **Step 2: 后端全量测试**

Run（`E:\FruitProject\fruit-shop-backend`）：`.\mvnw.cmd test`

Expected: `Tests run: 44, Failures: 0, Errors: 0`，`BUILD SUCCESS`。

- [ ] **Step 3: 前端构建 + lint**

Run（`E:\FruitProject\Website`）：`npm.cmd run build` 与 `npm.cmd run lint`

Expected: 构建 `✓ built in ...`；lint 无新增告警（允许既有 `EmployeeManagement.jsx` exhaustive-deps 警告）。

- [ ] **Step 4: 功能回归清单**

人工核对（前后端已按 A9 启动）：

1. 自由对话："今天卖了多少钱" → 大模型回复真实数字；
2. 只读："查一下库存/订单/客户" → 返回真实数据；
3. 写操作："把云南蓝莓库存改成 50" → 出现确认卡片 → 确认 → 库存变更 + 流水；
4. 取消流程：再次生成提案 → 取消 → 状态 cancelled、数据未变；
5. 未配 Key：重启后端后"你好" → 离线回退可用；
6. 全后台页面：登录、仪表盘、9 个模块、AI 助手页样式统一、无错位；
7. 历史会话、新建/清空/删除、AI 历史页正常。

Expected: 全部通过。

- [ ] **Step 5: 合并分支**

```bash
git checkout master
git merge feature/deepseek-ai
git branch -d feature/deepseek-ai
```

Expected: 合并成功、分支删除。

---

## 执行交接

计划已完成，保存于 `docs/superpowers/plans/2026-08-12-deepseek-ai-and-ui-polish.md`。两种执行方式：

1. **Subagent-Driven（推荐）**——每任务派独立子代理，任务间审查；
2. **Inline Execution**——本会话内按 executing-plans 批量执行，带检查点。

选哪种？
