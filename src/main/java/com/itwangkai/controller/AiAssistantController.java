package com.itwangkai.controller;

import com.itwangkai.pojo.AiMessage;
import com.itwangkai.pojo.AiSession;
import com.itwangkai.pojo.Result;
import com.itwangkai.service.AiAssistantService;
import com.itwangkai.service.AiStreamSink;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

@RestController
public class AiAssistantController {

    @Autowired
    private AiAssistantService aiAssistantService;

    /** Spring 全局 ObjectMapper（Jackson 3，Boot 4 自动装配）：java.time 类型
     * 开箱即用，与同步接口的 JSON 转换器同一套配置。注意不能用 Jackson 2 的
     * {@code com.fasterxml} 类——Boot 4 的 Bean 是 Jackson 3 的，注入会失败。 */
    @Autowired
    private ObjectMapper objectMapper;

    @GetMapping("/merchant/ai-assistant/overview")
    public Result overview() {
        return Result.success(aiAssistantService.overview());
    }

    @GetMapping("/merchant/ai-assistant/prompts")
    public Result prompts() {
        return Result.success(aiAssistantService.prompts());
    }

    @GetMapping("/merchant/ai-sessions/active/messages")
    public Result activeMessages() {
        return Result.success(aiAssistantService.activeMessages());
    }

    @PostMapping("/merchant/ai-sessions/active/messages")
    public Result sendMessage(@RequestBody Map<String, String> body) {
        String content = body == null ? null : body.get("content");

        return Result.success(aiAssistantService.sendMessage(content));
    }

    /**
     * 流式版发送消息：以 {@code text/event-stream} 逐段推送 AI 回复。
     *
     * <p>事件协议（{@code event:} 名称 + JSON {@code data:}）：
     * <ul>
     *   <li>{@code delta} — {@code {"t":"…"}}，一段增量正文，已过滤内部提案标记；</li>
     *   <li>{@code done}  — {@code {"messages":[…]}}，与同步接口返回值同构的
     *       完整消息列表，前端用它整体替换本地会话；</li>
     *   <li>{@code error} — {@code {"message":"…"}}，仅在连兜底都没写成时出现。</li>
     * </ul>
     *
     * <p>入参校验失败（空消息等）在流开始<b>之前</b>抛出，走全局异常处理器的
     * 普通 JSON 返回——前端检测到响应不是 event-stream 就按同步错误处理。
     *
     * <p>{@code X-Accel-Buffering: no} 让 nginx 对这条响应关闭代理缓冲，
     * 否则增量会被攒到响应结束才一次性吐出，流式就名存实亡了。
     * 超时给 3 分钟：模型超时 60s + 多轮工具调用余量，超时后 emitter 关闭，
     * 服务端编排仍会完成落库。
     */
    @PostMapping(value = "/merchant/ai-assistant/chat/stream",
                 produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter sendMessageStream(@RequestBody Map<String, String> body,
                                        HttpServletResponse response) {
        response.setHeader("X-Accel-Buffering", "no");
        response.setHeader("Cache-Control", "no-cache");

        String content = body == null ? null : body.get("content");

        SseEmitter emitter = new SseEmitter(180_000L);

        aiAssistantService.sendMessageStreaming(content, new SseSink(emitter, objectMapper));

        return emitter;
    }

    /**
     * {@link AiStreamSink} 的 SSE 适配器：把业务事件翻译成具名 SSE 事件。
     *
     * <p>用 {@link AtomicBoolean} 保证 complete/error 只发一次——客户端断开时
     * {@code send} 会抛异常，后续事件必须被吞掉而不是打穿模型回调链。
     * JSON 序列化用 Spring 全局 {@link ObjectMapper}（含 JavaTimeModule，
     * 能处理消息里的 {@code LocalDateTime}）。
     */
    static class SseSink implements AiStreamSink {

        private static final Logger log = LoggerFactory.getLogger(SseSink.class);

        private final SseEmitter emitter;

        private final ObjectMapper mapper;

        private final AtomicBoolean finished = new AtomicBoolean(false);

        SseSink(SseEmitter emitter, ObjectMapper mapper) {
            this.emitter = emitter;
            this.mapper = mapper;
        }

        @Override
        public void onDelta(String delta) {
            if (finished.get()) {
                return;
            }

            send("delta", Map.of("t", delta == null ? "" : delta));
        }

        @Override
        public void onComplete(List<AiMessage> messages) {
            if (!finished.compareAndSet(false, true)) {
                return;
            }

            if (!send("done", Map.of("messages", messages == null ? List.of() : messages))) {
                return;
            }

            emitter.complete();
        }

        @Override
        public void onError(String message) {
            if (!finished.compareAndSet(false, true)) {
                return;
            }

            if (send("error", Map.of("message", message == null ? "" : message))) {
                emitter.complete();
            }
        }

        /** 发一条具名事件；客户端已断开等原因导致失败时按已结束处理。 */
        private boolean send(String event, Object payload) {
            try {
                emitter.send(SseEmitter.event()
                        .name(event)
                        .data(mapper.writeValueAsString(payload),
                              new MediaType(MediaType.APPLICATION_JSON,
                                            StandardCharsets.UTF_8)));

                return true;
            } catch (Exception e) {
                log.debug("SSE 事件发送失败（event={}，客户端可能已断开）。cause={}",
                        event, e.toString());
                finished.set(true);

                try {
                    emitter.completeWithError(e);
                } catch (Exception ignored) {
                    // emitter 已失效，忽略
                }

                return false;
            }
        }
    }

    @DeleteMapping("/merchant/ai-sessions/active/messages")
    public Result clear() {
        return Result.success(aiAssistantService.clear());
    }

    @PostMapping("/merchant/ai-sessions")
    public Result createSession(@RequestBody(required = false) Map<String, String> body) {
        String title = body == null ? null : body.get("title");

        return Result.success(aiAssistantService.createSession(title));
    }

    @GetMapping("/merchant/ai-sessions")
    public Result sessionList(@RequestParam(required = false) String keyword) {
        return Result.success(aiAssistantService.sessionList());
    }

    @GetMapping("/merchant/ai-sessions/{id}")
    public Result sessionDetail(@PathVariable String id) {
        AiSession session = aiAssistantService.detail(id);

        return session == null
                ? Result.error("会话不存在")
                : Result.success(session);
    }

    @PutMapping("/merchant/ai-sessions/{id}/active")
    public Result activate(@PathVariable String id) {
        return Result.success(aiAssistantService.activate(id));
    }

    @DeleteMapping("/merchant/ai-sessions/{id}")
    public Result deleteSession(@PathVariable String id) {
        return Result.success(aiAssistantService.deleteSession(id));
    }
}
