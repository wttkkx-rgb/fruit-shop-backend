package com.itwangkai.service;

import com.itwangkai.pojo.AiMessage;

import java.util.List;

/**
 * 流式对话的下沉出口。业务层通过它推送事件，不直接依赖
 * Spring 的 {@code SseEmitter}——这样 {@code AiAssistantService} 保持
 * 可单测（测试里用一个收集器实现即可），传输细节全部留在控制器层。
 *
 * <p>三个方法的调用顺序由 {@code AiAssistantService#sendMessageStreaming}
 * 保证：delta 零到多次 → 之后恰好一次 complete 或 error（三选二互斥）。
 * 实现方必须容忍在连接已断开后被继续调用（做幂等吞掉），不能抛异常打穿回调链。
 */
public interface AiStreamSink {

    /** 推送一段增量正文。文本已经过提案标记过滤，可直接渲染给商家。 */
    void onDelta(String delta);

    /** 正常结束：带上与同步接口同构的完整消息列表（服务端真相，前端直接整体替换）。 */
    void onComplete(List<AiMessage> messages);

    /** 异常结束。仅用于「连兜底都没写成」的极端情况；常规失败会走本地分析并以 complete 收尾。 */
    void onError(String message);
}
