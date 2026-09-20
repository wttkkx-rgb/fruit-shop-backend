package com.itwangkai.controller;

import com.itwangkai.mapper.AiActionProposalMapper;
import com.itwangkai.pojo.AiActionProposal;
import com.itwangkai.service.AiActionExecutor;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiActionControllerTest {

    private static final String MERCHANT = "MERCHANT0001";

    private static AiActionController controller(AiActionProposalMapper proposalMapper,
                                                AiActionExecutor executor) {
        return new AiActionController(proposalMapper, executor,
                mock(com.itwangkai.mapper.AiMessageMapper.class),
                mock(com.itwangkai.mapper.AiSessionMapper.class));
    }

    private static AiActionProposal pendingProposal() {
        AiActionProposal proposal = new AiActionProposal();
        proposal.setId("A1");
        proposal.setSessionId("S1");
        proposal.setToolName("update_stock");
        proposal.setArgsJson("{\"productId\":\"P1\",\"newStock\":50}");
        proposal.setStatus("pending");
        return proposal;
    }

    @Test
    void 确认执行待确认提案并标记executed() {
        AiActionProposalMapper proposalMapper = mock(AiActionProposalMapper.class);
        AiActionProposal proposal = pendingProposal();
        // 必须走带行锁的读取：无锁读会让并发确认重复执行业务动作
        when(proposalMapper.lockById(MERCHANT, "A1")).thenReturn(proposal);
        when(proposalMapper.updateResultIfPending(eq(MERCHANT), eq("A1"), eq("executed"),
                anyString(), any())).thenReturn(1);

        AiActionExecutor executor = mock(AiActionExecutor.class);
        when(executor.execute("update_stock", Map.of("productId", "P1", "newStock", 50), "AI 助手"))
                .thenReturn("{\"afterStock\":50}");

        controller(proposalMapper, executor).confirm("A1", "AI 助手");

        verify(proposalMapper).updateResultIfPending(eq(MERCHANT), eq("A1"), eq("executed"),
                eq("{\"afterStock\":50}"), any());
    }

    @Test
    void 非pending提案拒绝再次确认() {
        AiActionProposalMapper proposalMapper = mock(AiActionProposalMapper.class);
        AiActionProposal proposal = new AiActionProposal();
        proposal.setId("A1");
        proposal.setStatus("executed");
        when(proposalMapper.lockById(MERCHANT, "A1")).thenReturn(proposal);

        AiActionExecutor executor = mock(AiActionExecutor.class);

        assertThrows(RuntimeException.class, () -> controller(proposalMapper, executor).confirm("A1", "AI 助手"));
        verify(executor, never()).execute(any(), any(), any());
    }

    /**
     * 并发场景下的关键断言：两个请求同时确认同一提案，
     * 只有一个能拿到 {@code affected = 1}，另一个必须失败。
     *
     * <p>这里模拟「行锁失效 / 或被绕过」的极端情况——条件更新的行数为 0，
     * 说明提案已被别人处理，本次业务动作必须作废，且<b>不得</b>再写消息。
     */
    @Test
    void 条件更新未命中时必须作废本次执行() {
        AiActionProposalMapper proposalMapper = mock(AiActionProposalMapper.class);
        AiActionProposal proposal = pendingProposal();
        when(proposalMapper.lockById(MERCHANT, "A1")).thenReturn(proposal);
        // 模拟已被并发请求抢先处理：条件更新影响 0 行
        when(proposalMapper.updateResultIfPending(eq(MERCHANT), eq("A1"), eq("executed"),
                anyString(), any())).thenReturn(0);

        AiActionExecutor executor = mock(AiActionExecutor.class);
        when(executor.execute(anyString(), any(), anyString())).thenReturn("{\"afterStock\":50}");

        assertThrows(RuntimeException.class,
                () -> controller(proposalMapper, executor).confirm("A1", "AI 助手"));
    }

    @Test
    void 取消也走行锁与条件更新() {
        AiActionProposalMapper proposalMapper = mock(AiActionProposalMapper.class);
        when(proposalMapper.lockById(MERCHANT, "A1")).thenReturn(pendingProposal());
        when(proposalMapper.updateResultIfPending(eq(MERCHANT), eq("A1"), eq("cancelled"),
                eq(null), any())).thenReturn(1);

        controller(proposalMapper, mock(AiActionExecutor.class)).cancel("A1");

        verify(proposalMapper).updateResultIfPending(eq(MERCHANT), eq("A1"), eq("cancelled"),
                eq(null), any());
    }

    @Test
    void 取消已被处理的提案必须失败() {
        AiActionProposalMapper proposalMapper = mock(AiActionProposalMapper.class);
        AiActionProposal proposal = new AiActionProposal();
        proposal.setId("A1");
        proposal.setStatus("executed");
        when(proposalMapper.lockById(MERCHANT, "A1")).thenReturn(proposal);

        assertThrows(RuntimeException.class,
                () -> controller(proposalMapper, mock(AiActionExecutor.class)).cancel("A1"));
    }
}
