package com.itwangkai.controller;

import com.itwangkai.pojo.AiSession;
import com.itwangkai.pojo.Result;
import com.itwangkai.service.AiAssistantService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class AiAssistantController {

    @Autowired
    private AiAssistantService aiAssistantService;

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
