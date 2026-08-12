package com.itwangkai.service;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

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
                    + "2. 修改数据流程（非常重要）：当用户要求修改库存、订单、售后或商品数据时，"
                    + "第一步必须发起对应的写工具调用（update_stock / ship_order / update_order_status / "
                    + "process_after_sales / update_product_status / update_product_price），"
                    + "把用户的要求转换成工具参数。收到工具返回的“提案已生成”结果后，"
                    + "再用中文告诉用户“我已生成待确认操作，请确认后执行”。"
                    + "禁止只口头描述修改计划而不调用工具，绝对不要声称已经执行。\n"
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
