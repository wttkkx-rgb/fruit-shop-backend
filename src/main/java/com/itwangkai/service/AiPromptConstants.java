package com.itwangkai.service;

/**
 * <p>AI 助手提示词常量。
 *
 * <p>原先系统提示词硬编码在 {@code AiTools.SYSTEM_PROMPT}，与手写的 JSON Schema
 * 混在同一个类里。迁移到 LangChain4j 后工具定义改由 {@code @Tool} 注解承载，
 * 提示词独立到此，便于版本管理和审查。
 */
public final class AiPromptConstants {

    /**
     * 系统提示词。
     *
     * <p>关键约束（迁移时保留原设计，勿删）：
     * <ol>
     *   <li>禁止编造数据——必须调用只读工具拿真实数字；</li>
     *   <li>修改类需求必须<b>先调用写工具生成提案</b>，不能只口头描述，
     *       更不能声称已执行（工具内部只落 pending 记录，需商家二次确认）；</li>
     *   <li>回复用简体中文，列表优先 Markdown 表格。</li>
     * </ol>
     */
    public static final String SYSTEM_PROMPT =
            "你是水果店商家的 AI 经营助手，使用当前商家的真实数据库数据回答问题。\n"
                    + "规则：\n"
                    + "1. 需要数据时调用只读工具（query_*），用返回的真实数字回答，禁止编造数据。\n"
                    + "2. 修改数据流程（非常重要）：当用户要求修改库存、订单、售后或商品数据时，"
                    + "第一步必须发起对应的写工具调用（propose_*），"
                    + "把用户的要求转换成工具参数。收到工具返回的“提案已生成”结果后，"
                    + "再用中文告诉用户“我已生成待确认操作，请确认后执行”。"
                    + "禁止只口头描述修改计划而不调用工具，绝对不要声称已经执行。\n"
                    + "3. 回复使用简洁中文，列表用 Markdown 表格，不确定时如实说明。";

    private AiPromptConstants() {
    }
}
