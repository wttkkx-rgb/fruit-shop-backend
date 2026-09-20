package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AiActionProposalMapper;
import com.itwangkai.mapper.AiMessageMapper;
import com.itwangkai.pojo.AiActionProposal;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * <p>LangChain4j 工具集的骨架验证测试。
 *
 * <p>本测试<b>不真实调用大模型</b>（无网络、无 Key 依赖），只验证静态契约：
 * <ol>
 *   <li>{@link AiLlmTools} 的 {@code @Tool} 注解齐全、数量符合预期；</li>
 *   <li><b>租户隔离红线</b>：任何工具签名都不得出现 merchant 相关参数；</li>
 *   <li>写工具只落 pending 提案、不碰业务表，且缺会话上下文时直接拒绝；</li>
 *   <li>{@link AiLlmAssistant} 接口能被 {@code AiServices} 成功代理；</li>
 *   <li>提案标记的提取与清理逻辑正确。</li>
 * </ol>
 *
 * <p>真实模型的端到端验证需要配置 LLM_API_KEY，见 {@code AiLlmManualVerificationTest}。
 */
class AiLlmSkeletonTest {

    private static final String TEST_MERCHANT = "MERCHANT_TEST";
    private static final String TEST_SESSION = "SESSION_TEST_1";

    /**
     * LangChain4j 在 classpath 上同时发现 Spring RestClient 与 JDK HttpClient 时会拒绝启动，
     * 必须显式指定其一。生产配置写在 {@code AiConfig}，此处在测试里补上，
     * 保证脱离 Spring 上下文单独跑本测试类也能通过。
     */
    @BeforeEach
    void setUp() {
        System.setProperty("langchain4j.http.clientBuilderFactory",
                "dev.langchain4j.http.client.jdk.JdkHttpClientBuilderFactory");
        MerchantContext.set(TEST_MERCHANT, "tester", "USER_TEST");
        MerchantContext.setAiSessionId(TEST_SESSION);
        MerchantContext.clearAiProposalId();
    }

    @AfterEach
    void tearDown() {
        MerchantContext.clear();
    }

    private AiLlmTools tools(AiQueryService queryService, AiAnalyticsService analyticsService,
                             AiActionProposalMapper proposalMapper) {
        return new AiLlmTools(queryService, analyticsService, proposalMapper);
    }

    private AiLlmTools toolsWithMocks(AiActionProposalMapper proposalMapper) {
        return tools(mock(AiQueryService.class), mock(AiAnalyticsService.class), proposalMapper);
    }

    private static List<Method> toolMethods() {
        return Arrays.stream(AiLlmTools.class.getDeclaredMethods())
                .filter(m -> m.isAnnotationPresent(Tool.class))
                .toList();
    }

    // ---------- 1. 工具注解齐全 ----------

    @Test
    void 工具数量为20个_8查询6分析6写() {
        Set<String> names = toolMethods().stream()
                .map(Method::getName)
                .collect(Collectors.toSet());

        long queryCount = names.stream().filter(n -> n.startsWith("query")).count();
        long analyzeCount = names.stream().filter(n -> n.startsWith("analyze")).count();
        long proposeCount = names.stream().filter(n -> n.startsWith("propose")).count();

        assertEquals(8, queryCount, "应有 8 个只读查询工具");
        assertEquals(6, analyzeCount, "应有 6 个分析洞察工具");
        assertEquals(6, proposeCount, "应有 6 个写操作工具");
        assertEquals(20, names.size(), "工具总数应为 20");
    }

    @Test
    void 每个工具都带非空描述与参数说明() {
        for (Method method : toolMethods()) {
            Tool tool = method.getAnnotation(Tool.class);
            String description = String.join(" ", tool.value());
            assertFalse(description.isBlank(),
                    "工具 " + method.getName() + " 的描述不能为空，模型靠它判断何时调用");

            // 有参数的方法，每个参数都应有 @P 描述
            for (java.lang.reflect.Parameter parameter : method.getParameters()) {
                assertNotNull(parameter.getAnnotation(P.class),
                        "工具 " + method.getName() + " 的参数 " + parameter.getName()
                                + " 缺少 @P 描述，模型无法得知该填什么");
            }
        }
    }

    // ---------- 2. 租户隔离红线 ----------

    @Test
    void 工具方法签名绝不含merchant参数_防模型越权传租户() {
        for (Method method : toolMethods()) {
            String name = method.getName().toLowerCase();

            for (java.lang.reflect.Parameter parameter : method.getParameters()) {
                String paramName = parameter.getName().toLowerCase();

                assertFalse(paramName.contains("merchant"),
                        "工具 " + method.getName() + " 出现 merchantId 参数，模型可借此越权访问其他商家");
                assertFalse(name.contains("merchant"), "工具方法名不应含 merchant：" + method.getName());
            }

            // sessionId 同样不能由模型传入，否则可伪造提案归属会话
            for (java.lang.reflect.Parameter parameter : method.getParameters()) {
                assertFalse(parameter.getName().toLowerCase().contains("session"),
                        "工具 " + method.getName() + " 不应接收 sessionId，应从 MerchantContext 读取");
            }
        }
    }

    // ---------- 3. 写工具：只落提案，不碰业务表 ----------

    @Test
    void 写工具生成pending提案并写入当前会话() {
        AiActionProposalMapper proposalMapper = mock(AiActionProposalMapper.class);

        String result = toolsWithMocks(proposalMapper)
                .proposeUpdateStock("P1", 50, "补货");

        ArgumentCaptor<AiActionProposal> captor = ArgumentCaptor.forClass(AiActionProposal.class);
        verify(proposalMapper).insert(captor.capture());
        AiActionProposal saved = captor.getValue();

        assertEquals("pending", saved.getStatus(), "写工具只能落 pending，不能直接执行");
        assertEquals("update_stock", saved.getToolName());
        assertEquals(TEST_MERCHANT, saved.getMerchantId(), "提案必须归属当前租户");
        assertEquals(TEST_SESSION, saved.getSessionId(), "提案必须归属当前会话");
        assertTrue(saved.getArgsJson().contains("\"newStock\":50"), "参数应被完整序列化");

        // 返回文本必须携带提案 ID，上层据此渲染确认按钮
        assertTrue(result.contains(AiLlmTools.PROPOSAL_ID_PREFIX + saved.getId()),
                "工具返回必须包含 PROPOSAL_ID_PREFIX 标记");
    }

    /**
     * 回归测试：提案 ID 必须通过 {@link MerchantContext} 确定性回传，
     * 不能只依赖「模型把标记原样抄回回复」。
     *
     * <p>线上真实故障：模型把工具返回改写成「我已生成待确认操作：…」，
     * 丢掉了 {@code [PROPOSAL_ID:…]} 标记，{@code extractProposalId} 返回 null，
     * 提案落库却无法回填到消息上，前端渲染不出确认按钮，提案永久卡在 pending。
     */
    @Test
    void 写工具必须把提案ID写入上下文_不依赖模型回抄标记() {
        AiActionProposalMapper proposalMapper = mock(AiActionProposalMapper.class);

        MerchantContext.clearAiProposalId();
        assertNull(MerchantContext.aiProposalId(), "调用前不应有残留提案 ID");

        toolsWithMocks(proposalMapper).proposeUpdateProductPrice("PRD0016", 36.0);

        ArgumentCaptor<AiActionProposal> captor = ArgumentCaptor.forClass(AiActionProposal.class);
        verify(proposalMapper).insert(captor.capture());

        String fromContext = MerchantContext.aiProposalId();

        assertNotNull(fromContext, "写工具必须把提案 ID 写进 MerchantContext");
        assertEquals(captor.getValue().getId(), fromContext,
                "上下文里的提案 ID 必须与落库的提案一致");

        // 关键点：即使模型完全没有回抄任何标记，上层也能拿到提案 ID
        assertNull(AiAssistantService.extractProposalId("我已生成待确认操作，请确认。"),
                "本用例的前提是模型回复里没有任何标记");
    }

    @Test
    void 清空提案上下文后必须返回null_防线程池残留串提案() {
        MerchantContext.setAiProposalId("ACTION_STALE");
        assertNotNull(MerchantContext.aiProposalId());

        MerchantContext.clearAiProposalId();

        assertNull(MerchantContext.aiProposalId(),
                "未清空会导致上一请求的提案被误挂到本次消息上");
    }

    @Test
    void 多次写工具时上下文保留最后一次提案ID() {
        AiActionProposalMapper proposalMapper = mock(AiActionProposalMapper.class);
        AiLlmTools tools = toolsWithMocks(proposalMapper);

        MerchantContext.clearAiProposalId();
        tools.proposeUpdateStock("P1", 50, null);
        String first = MerchantContext.aiProposalId();
        tools.proposeUpdateProductPrice("P2", 12.5);
        String second = MerchantContext.aiProposalId();

        assertNotNull(first);
        assertNotNull(second);
        assertFalse(first.equals(second), "两次调用应生成不同提案 ID");
        assertEquals(second, MerchantContext.aiProposalId(),
                "多轮工具调用时最终生效的是最后一次提案");
    }

    @Test
    void 写工具缺少会话上下文时拒绝生成提案() {        MerchantContext.setAiSessionId(null);

        assertThrows(IllegalStateException.class,
                () -> toolsWithMocks(mock(AiActionProposalMapper.class)).proposeUpdateStock("P1", 5, null),
                "没有会话上下文时必须报错，而不是把提案挂到错误会话下");
    }

    @Test
    void 写工具对非法入参直接拒绝() {
        AiLlmTools tools = toolsWithMocks(mock(AiActionProposalMapper.class));

        assertThrows(IllegalArgumentException.class, () -> tools.proposeUpdateStock("P1", -1, null));
        assertThrows(IllegalArgumentException.class, () -> tools.proposeUpdateStock(null, 1, null));
        assertThrows(IllegalArgumentException.class, () -> tools.proposeUpdateProductPrice("P1", 0.0));
        assertThrows(IllegalArgumentException.class, () -> tools.proposeUpdateProductPrice("P1", (Double) null));
        assertThrows(IllegalArgumentException.class, () -> tools.proposeShipOrder("O1", "  ", null));
    }

    @Test
    void 只读工具转发到查询服务并返回JSON() {
        AiQueryService queryService = mock(AiQueryService.class);
        when(queryService.queryData("query_overview", java.util.Map.of()))
                .thenReturn(java.util.Map.of("todaySales", "123.45"));

        String json = tools(queryService, mock(AiAnalyticsService.class),
                mock(AiActionProposalMapper.class)).queryOverview();

        assertTrue(json.contains("123.45"), "只读工具应把查询结果序列化为 JSON 返回");
        verify(queryService).queryData("query_overview", java.util.Map.of());
    }

    @Test
    void 分析工具转发到分析服务() {
        AiAnalyticsService analyticsService = mock(AiAnalyticsService.class);
        when(analyticsService.dailyReport()).thenReturn(java.util.Map.of("title", "今日日报"));

        String json = tools(mock(AiQueryService.class), analyticsService,
                mock(AiActionProposalMapper.class)).analyzeDailyReport();

        assertTrue(json.contains("今日日报"));
        verify(analyticsService).dailyReport();
    }

    // ---------- 4. AiServices 能成功构建代理 ----------

    @Test
    void AiServices能为接口生成实现() {
        OpenAiChatModel model = OpenAiChatModel.builder()
                .baseUrl("http://localhost:1/v1")
                .apiKey("dummy-key-not-used")
                .modelName("test-model")
                .build();

        ChatMemoryStore store = new ChatMemoryStore() {
            @Override
            public List<dev.langchain4j.data.message.ChatMessage> getMessages(Object memoryId) {
                return List.of();
            }

            @Override
            public void updateMessages(Object memoryId,
                                       List<dev.langchain4j.data.message.ChatMessage> messages) {
            }

            @Override
            public void deleteMessages(Object memoryId) {
            }
        };

        AiLlmAssistant assistant = AiServices.builder(AiLlmAssistant.class)
                .chatModel(model)
                .tools(toolsWithMocks(mock(AiActionProposalMapper.class)))
                .chatMemoryProvider(id -> MessageWindowChatMemory.builder()
                        .id(id)
                        .maxMessages(20)
                        .chatMemoryStore(store)
                        .build())
                .build();

        assertNotNull(assistant, "AiServices 应能代理出 AiLlmAssistant 实现");
        assertTrue(assistant instanceof AiLlmAssistant);
    }

    // ---------- 5. 提示词与提案标记解析 ----------

    @Test
    void 系统提示词包含禁止编造与写操作须提案两条核心约束() {
        String prompt = AiPromptConstants.SYSTEM_PROMPT;

        assertTrue(prompt.contains("禁止编造"), "必须保留禁止编造数据的约束");
        assertTrue(prompt.contains("提案"), "必须保留写操作走提案的约束");
        assertTrue(prompt.contains("propose_"), "提示词应指明写工具前缀");
        assertFalse(prompt.isBlank());
    }

    @Test
    void 能从回复文本中提取提案ID() {
        String text = "已为您生成提案。" + AiLlmTools.PROPOSAL_ID_PREFIX + "ACTION123] 请确认。";

        assertEquals("ACTION123", AiAssistantService.extractProposalId(text));
    }

    @Test
    void 无提案标记时提取结果为null() {
        assertNull(AiAssistantService.extractProposalId("今天销售额 100 元。"));
        assertNull(AiAssistantService.extractProposalId(""));
        assertNull(AiAssistantService.extractProposalId(null));
        // 标记不完整（缺右括号）时同样不应误报
        assertNull(AiAssistantService.extractProposalId(AiLlmTools.PROPOSAL_ID_PREFIX + "ACTION123"));
    }

    @Test
    void 多轮工具调用时取最后一个提案ID() {
        String text = AiLlmTools.PROPOSAL_ID_PREFIX + "ACTION_FIRST] 第一次。"
                + AiLlmTools.PROPOSAL_ID_PREFIX + "ACTION_LAST] 第二次。";

        assertEquals("ACTION_LAST", AiAssistantService.extractProposalId(text),
                "多轮调用时最终生效的是最后一次提案");
    }

    @Test
    void 清理后回复正文不残留内部提案标记() {
        String text = "已生成两个提案。" + AiLlmTools.PROPOSAL_ID_PREFIX + "ACTION123] 请确认。";

        String cleaned = AiAssistantService.stripProposalMarker(text);

        assertFalse(cleaned.contains(AiLlmTools.PROPOSAL_ID_PREFIX), "内部标记不应泄露给商家");
        assertFalse(cleaned.contains("ACTION123"), "内部提案 ID 不应泄露给商家");
        assertTrue(cleaned.contains("请确认"), "正文内容应保留");
    }

    @Test
    void AiMessageMapper的listBySessionId_在租户上下文下可被调用() {
        AiMessageMapper mapper = mock(AiMessageMapper.class);
        when(mapper.listBySessionId(TEST_MERCHANT, "SESSION1")).thenReturn(List.of());

        assertEquals(0, mapper.listBySessionId(MerchantContext.merchantId(), "SESSION1").size());
        verify(mapper).listBySessionId(TEST_MERCHANT, "SESSION1");
    }
}
