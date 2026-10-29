package com.itwangkai.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link AiAssistantService.ProposalMarkerFilter} 的行为钉子。
 *
 * <p>流式路径里提案标记 {@code [PROPOSAL_ID:…]} 可能被切成任意小块到达，
 * 过滤器必须保证：真实标记在任何块边界下都不出现在下发内容里，
 * 且不含标记的正文逐字无损。非完整标记的形似文本（如 {@code [PROPOS_ID:…]）}
 * 不属于标记，与同步路径 {@code stripProposalMarker} 一致地按普通文本放行。
 */
class AiAssistantServiceProposalMarkerFilterTest {

    private final AiAssistantService.ProposalMarkerFilter filter =
            new AiAssistantService.ProposalMarkerFilter();

    @Test
    void 不含标记的文本逐字无损下发() {
        assertEquals("你好，", filter.feed("你好，"));
        assertEquals("今天销售如何？", filter.feed("今天销售如何？"));
        assertEquals("", filter.flush());
    }

    @Test
    void 完整标记在单块内到达时被剥掉() {
        String delta = "已生成 [PROPOSAL_ID:ACTION123] 提案";

        assertEquals("已生成  提案", filter.feed(delta));
        assertEquals("", filter.flush());
    }

    @Test
    void 标记跨块截断时仍不出现在下发内容里() {
        // 块边界切在标记中间：前缀必须被扣住，凑齐后整段剥掉
        assertEquals("已生成 ", filter.feed("已生成 [PROPOS"));
        assertEquals(" 提案", filter.feed("AL_ID:ACTION123] 提案"));
        assertEquals("", filter.flush());
    }

    @Test
    void 标记逐字符到达时不下发任何标记字符() {
        StringBuilder visible = new StringBuilder();
        String marker = "[PROPOSAL_ID:ACTION9]";

        for (int i = 0; i < marker.length(); i++) {
            visible.append(filter.feed(marker.substring(i, i + 1)));
        }

        assertEquals("", visible.toString(), "标记字符一个都不能漏出去");
        assertEquals("", filter.flush());
    }

    @Test
    void 流结束时残缺的标记尾巴被丢弃() {
        assertEquals("正文", filter.feed("正文[PROPOSAL_ID:ACTION1"));

        // 流戛然而止：残缺标记无法闭合，只能整段丢弃，不能把半个 ID 发给商家
        assertEquals("", filter.flush());
    }

    @Test
    void 标记前的内容在标记未闭合时已随块放行() {
        assertEquals("销售概览如下 ", filter.feed("销售概览如下 [PROPOSAL_ID:ACT"));
        assertEquals("", filter.flush());
    }

    @Test
    void 标记单独成块时剥掉且后续正文正常下发() {
        assertEquals("结论：", filter.feed("结论："));
        assertEquals("", filter.feed("[PROPOSAL_ID:A1]"));
        assertEquals("补货 20 箱。", filter.feed("补货 20 箱。"));
        assertEquals("", filter.flush());
    }

    @Test
    void 扣留的前缀最终没凑成标记时按普通文本放行() {
        // "[PROPOS" + "_ID:…" 拼不出 "[PROPOSAL_ID:"，属于模型写的形似文本，
        // 与同步路径行为一致：原样放行，不做任何剥除
        assertEquals("看到 ", filter.feed("看到 [PROPOS"));
        assertEquals("[PROPOS_ID:提示]", filter.feed("_ID:提示]"));
        assertEquals("", filter.flush());
    }
}
