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

        verify(proposalMapper).updateResult(
                org.mockito.ArgumentMatchers.eq("MERCHANT0001"),
                org.mockito.ArgumentMatchers.eq("A1"),
                org.mockito.ArgumentMatchers.eq("executed"),
                org.mockito.ArgumentMatchers.eq("{\"afterStock\":50}"),
                org.mockito.ArgumentMatchers.any());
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
