package com.itwangkai.service;

import com.itwangkai.common.MerchantContext;
import com.itwangkai.mapper.AiActionProposalMapper;
import com.itwangkai.mapper.AiMessageMapper;
import com.itwangkai.mapper.AiSessionMapper;
import com.itwangkai.pojo.AiMessage;
import com.itwangkai.pojo.AiSession;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.service.TokenStream;
import dev.langchain4j.service.tool.ToolExecution;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 流式发送消息的编排回归：事件顺序、落库行为、降级语义、上下文登记。
 *
 * <p>模型用假 {@link TokenStream} 驱动（手动触发回调），不依赖真实网络；
 * {@code beginUserTurn / finishAssistantTurn} 经由 selfProxy = this 直调，
 * 事务注解在单测里不生效（mapper 已 mock），只验证编排与落库参数。
 */
@ExtendWith(MockitoExtension.class)
class AiAssistantServiceStreamingTest {

    private static final String MERCHANT = "MERCHANT0001";

    private static final String SESSION_ID = "SESSION1750000000001";

    @Mock
    private AiSessionMapper aiSessionMapper;

    @Mock
    private AiMessageMapper aiMessageMapper;

    @Mock
    private AiActionProposalMapper aiActionProposalMapper;

    private AiAssistantService service;

    /** 记录 sink 收到的事件序列与内容。 */
    private static class RecordingSink implements AiStreamSink {
        final StringBuilder deltas = new StringBuilder();
        List<AiMessage> completedMessages;
        String errorMessage;

        @Override
        public void onDelta(String delta) {
            deltas.append(delta);
        }

        @Override
        public void onComplete(List<AiMessage> messages) {
            completedMessages = messages;
        }

        @Override
        public void onError(String message) {
            errorMessage = message;
        }
    }

    @BeforeEach
    void setUp() {
        service = new AiAssistantService();
        ReflectionTestUtils.setField(service, "aiSessionMapper", aiSessionMapper);
        ReflectionTestUtils.setField(service, "aiMessageMapper", aiMessageMapper);
        ReflectionTestUtils.setField(service, "aiActionProposalMapper", aiActionProposalMapper);
        // 单测里 selfProxy 直接指回自身：@Transactional 不生效，但 mapper 已 mock
        ReflectionTestUtils.setField(service, "selfProxy", service);
        // 提交即执行，回调同步触发，便于断言
        ReflectionTestUtils.setField(service, "aiStreamExecutor",
                (java.util.concurrent.Executor) Runnable::run);
        // 模型配置改为运行时动态读取：mock 成「已配置」，走真实模型路径
        AiModelConfigService modelConfigService = org.mockito.Mockito.mock(AiModelConfigService.class);
        org.mockito.Mockito.lenient().when(modelConfigService.isConfigured()).thenReturn(true);
        ReflectionTestUtils.setField(service, "aiModelConfigService", modelConfigService);

        MerchantContext.set(MERCHANT, "测试操作人", "USR0001");
        // lenient：空内容用例在走到会话逻辑前就抛错，这两个 stub 不一定被用到
        lenient().when(aiSessionMapper.lockUserId(anyString())).thenReturn(null);
        lenient().when(aiSessionMapper.getActive(eq(MERCHANT), anyString()))
                .thenReturn(activeSession());
    }

    @AfterEach
    void tearDown() {
        MerchantContext.clear();
        AiStreamContextRegistry.unregister(SESSION_ID);
    }

    private AiSession activeSession() {
        AiSession session = new AiSession();
        session.setId(SESSION_ID);
        session.setMerchantId(MERCHANT);
        session.setTitle("新会话");

        return session;
    }

    private void givenMessageList(List<AiMessage> messages) {
        when(aiMessageMapper.listBySessionId(MERCHANT, SESSION_ID)).thenReturn(messages);
    }

    /** 假 TokenStream：手动按脚本触发增量/完成/失败回调。 */
    private static class FakeTokenStream implements TokenStream {
        final AtomicReference<Consumer<String>> partial = new AtomicReference<>();
        final AtomicReference<Consumer<ChatResponse>> complete = new AtomicReference<>();
        final AtomicReference<Consumer<Throwable>> error = new AtomicReference<>();

        Runnable onStart = () -> {
        };

        @Override
        public TokenStream onPartialResponse(Consumer<String> handler) {
            partial.set(handler);
            return this;
        }

        @Override
        public TokenStream onRetrieved(Consumer<List<Content>> handler) {
            return this;
        }

        @Override
        public TokenStream onToolExecuted(Consumer<ToolExecution> handler) {
            return this;
        }

        @Override
        public TokenStream onCompleteResponse(Consumer<ChatResponse> handler) {
            complete.set(handler);
            return this;
        }

        @Override
        public TokenStream onError(Consumer<Throwable> handler) {
            error.set(handler);
            return this;
        }

        @Override
        public TokenStream ignoreErrors() {
            return this;
        }

        @Override
        public void start() {
            onStart.run();
        }

        void emitPartial(String delta) {
            partial.get().accept(delta);
        }

        void emitComplete(String text) {
            complete.get().accept(ChatResponse.builder()
                    .aiMessage(dev.langchain4j.data.message.AiMessage.from(text))
                    .build());
        }

        void emitError(Throwable t) {
            error.get().accept(t);
        }
    }

    private AiMessage userMessage() {
        AiMessage message = new AiMessage();
        message.setId("MSG-U1");
        message.setRole("user");
        message.setContent("补货建议");
        message.setCreatedAt(LocalDateTime.now());

        return message;
    }

    @Test
    void 正常流式回复按序下发增量并落库() {
        when(aiMessageMapper.listBySessionId(MERCHANT, SESSION_ID))
                .thenReturn(List.of(userMessage()));
        givenMessageList(List.of(userMessage()));

        FakeTokenStream stream = new FakeTokenStream();
        stream.onStart = () -> {
            stream.emitPartial("今日销售 ");
            stream.emitPartial("平稳。");
            stream.emitComplete("今日销售 平稳。");
        };

        ReflectionTestUtils.setField(service, "aiLlmAssistant",
                new AiLlmAssistant() {
                    @Override
                    public String chat(String sessionId, String message) {
                        throw new UnsupportedOperationException();
                    }

                    @Override
                    public TokenStream chatStream(String sessionId, String message) {
                        assertEquals(SESSION_ID, sessionId);
                        return stream;
                    }
                });

        RecordingSink sink = new RecordingSink();
        service.sendMessageStreaming("补货建议", sink);

        assertEquals("今日销售 平稳。", sink.deltas.toString(), "增量应原样拼成完整回复");
        assertNotNull(sink.completedMessages, "完成事件必须携带完整消息列表");
        assertTrue(sink.errorMessage == null, "成功路径不应有 error 事件");

        ArgumentCaptor<AiMessage> captor = ArgumentCaptor.forClass(AiMessage.class);
        verify(aiMessageMapper, atLeastOnce()).insert(captor.capture());
        AiMessage assistant = captor.getAllValues().stream()
                .filter(message -> "assistant".equals(message.getRole()))
                .findFirst().orElseThrow();

        assertEquals("今日销售 平稳。", assistant.getContent());
        assertEquals(SESSION_ID, assistant.getSessionId());
        assertNull(assistant.getActionProposalId(), "无标记回复不挂提案");

        // 流结束后登记表必须清掉，否则上下文泄漏到下一个同 ID 会话
        assertTrue(AiStreamContextRegistry.get(SESSION_ID) == null, "登记表应已注销");
        assertTrue(MerchantContext.aiSessionId() == null, "上下文应已清理");
    }

    @Test
    void 回复中的提案标记被剥掉但提案ID回填到消息上() {
        givenMessageList(List.of(userMessage()));

        String raw = "已生成提案 [PROPOSAL_ID:ACTION77] 请确认。";

        FakeTokenStream stream = new FakeTokenStream();
        stream.onStart = () -> {
            stream.emitPartial(raw);
            stream.emitComplete(raw);
        };

        ReflectionTestUtils.setField(service, "aiLlmAssistant",
                new AiLlmAssistant() {
                    @Override
                    public String chat(String sessionId, String message) {
                        throw new UnsupportedOperationException();
                    }

                    @Override
                    public TokenStream chatStream(String sessionId, String message) {
                        return stream;
                    }
                });

        RecordingSink sink = new RecordingSink();
        service.sendMessageStreaming("调库存", sink);

        assertEquals("已生成提案  请确认。", sink.deltas.toString(),
                "标记不能推给前端");
        verify(aiMessageMapper, atLeastOnce()).insert(any());
    }

    @Test
    void 模型失败时降级本地分析并照常落库() {
        givenMessageList(List.of(userMessage()));

        // 本地兜底会真的跑分析引擎：mock 掉，只验证「失败 → 兜底 → 落库」链路
        AiAnalyticsService analytics = org.mockito.Mockito.mock(AiAnalyticsService.class);
        when(analytics.hotProducts()).thenReturn(java.util.Map.of("title", "热销"));
        ReflectionTestUtils.setField(service, "aiAnalyticsService", analytics);

        FakeTokenStream stream = new FakeTokenStream();
        stream.onStart = () -> stream.emitError(new RuntimeException("boom"));

        ReflectionTestUtils.setField(service, "aiLlmAssistant",
                new AiLlmAssistant() {
                    @Override
                    public String chat(String sessionId, String message) {
                        throw new UnsupportedOperationException();
                    }

                    @Override
                    public TokenStream chatStream(String sessionId, String message) {
                        return stream;
                    }
                });

        RecordingSink sink = new RecordingSink();
        service.sendMessageStreaming("热销商品", sink);

        assertNotNull(sink.completedMessages, "降级也应以 complete 收尾，前端无需特殊分支");
        assertTrue(sink.completedMessages.size() > 0);
        assertNull(sink.errorMessage);
        verify(aiMessageMapper, atLeastOnce()).insert(any());
        assertTrue(AiStreamContextRegistry.get(SESSION_ID) == null);
    }

    @Test
    void 空内容直接抛错不开流() {
        RecordingSink sink = new RecordingSink();

        try {
            service.sendMessageStreaming("   ", sink);
            throw new AssertionError("应抛出异常");
        } catch (RuntimeException expected) {
            assertTrue(expected.getMessage().contains("消息内容"));
        }

        verify(aiMessageMapper, never()).insert(any());
    }
}
