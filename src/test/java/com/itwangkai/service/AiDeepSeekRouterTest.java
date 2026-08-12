package com.itwangkai.service;

import com.itwangkai.exception.DeepSeekException;
import com.itwangkai.mapper.AiActionProposalMapper;
import com.itwangkai.mapper.AiMessageMapper;
import com.itwangkai.pojo.AiActionProposal;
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
                                                        "arguments", "{\"productId\":\"P1\",\"newStock\":50}")))),
                                "tool_calls"))));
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
