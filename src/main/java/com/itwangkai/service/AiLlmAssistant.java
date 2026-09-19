package com.itwangkai.service;

import dev.langchain4j.service.MemoryId;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/**
 * <p>声明式 AI 助手接口。LangChain4j 在运行期自动生成实现类，负责：
 * <ul>
 *   <li>把 {@link AiPromptConstants#SYSTEM_PROMPT} 作为 system 消息注入每轮对话；</li>
 *   <li>装配 {@link AiLlmTools} 中的 {@code @Tool} 方法为可用工具；</li>
 *   <li>驱动「模型思考 → 调用工具 → 回填结果 → 再思考」的循环直至得出答案；</li>
 *   <li>按 {@code @MemoryId} 分片维护多轮对话记忆。</li>
 * </ul>
 *
 * <p>对比被替换的 {@code AiDeepSeekRouter}（152 行）：其中手写的 messages 组装、
 * {@code tool_calls} 解析、assistant/tool 消息回填、最多 3 轮的循环控制，
 * 现在全部由框架承担，此处只剩一个方法签名。
 *
 * <p><b>关于装配方式</b>：本接口不标注 {@code @AiService}，改由
 * {@code AiConfig} 显式构建 Bean。原因：
 * <ol>
 *   <li>需要在构建时注入 {@code ChatMemoryProvider}，把 {@code @MemoryId} 映射到
 *       项目已有的 ai_message 表（框架默认是内存实现，重启即丢）；</li>
 *   <li>模型 base-url / api-key 需从既有配置键读取，显式装配便于审查与替换。</li>
 * </ol>
 */
public interface AiLlmAssistant {

    /**
     * 单轮对话入口。
     *
     * @param sessionId 会话 ID。框架以它作为 ChatMemory 的分片键，
     *                  确保不同会话（乃至不同商家）的记忆彼此隔离；
     *                  传入值必须是已通过租户校验的会话主键。
     * @param message   用户输入的自然语言内容
     * @return 模型的最终回复文本
     */
    @SystemMessage(AiPromptConstants.SYSTEM_PROMPT)
    String chat(@MemoryId String sessionId, @UserMessage String message);
}
