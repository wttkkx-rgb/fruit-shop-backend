package com.itwangkai.service;

import com.itwangkai.exception.DeepSeekException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** DeepSeek OpenAI 兼容对话客户端。未配置 Key 时 chat 抛出 DeepSeekException。 */
@Service
public class DeepSeekClient {

    public record ToolCall(String id, String type, Map<String, String> function) {
        public String functionName() {
            return function == null ? "" : function.getOrDefault("name", "");
        }

        public String arguments() {
            return function == null ? "{}" : function.getOrDefault("arguments", "{}");
        }
    }

    public record ResponseMessage(String role, String content, List<ToolCall> toolCalls) {
    }

    public record Choice(ResponseMessage message, String finishReason) {
    }

    public record ChatResponse(String id, List<Choice> choices) {
        public ResponseMessage firstMessage() {
            if (choices == null || choices.isEmpty()) {
                return null;
            }
            return choices.get(0).message();
        }
    }

    private final RestClient restClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public DeepSeekClient(
            @Value("${deepseek.base-url:https://api.deepseek.com}") String baseUrl,
            @Value("${deepseek.api-key:}") String apiKey,
            @Value("${deepseek.timeout-seconds:60}") int timeoutSeconds,
            RestClient.Builder restClientBuilder) {
        if (apiKey == null || apiKey.isBlank()) {
            this.restClient = null;
            return;
        }
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(timeoutSeconds));
        this.restClient = (restClientBuilder == null ? RestClient.builder() : restClientBuilder)
                .baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + apiKey)
                .requestFactory(factory)
                .build();
    }

    public ChatResponse chat(List<Map<String, Object>> messages, List<Map<String, Object>> tools,
                             String model, int maxTokens) {
        if (restClient == null) {
            throw new DeepSeekException("DEEPSEEK_NOT_CONFIGURED");
        }
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", model);
            body.put("messages", messages);
            if (tools != null && !tools.isEmpty()) {
                body.put("tools", tools);
                body.put("tool_choice", "auto");
            }
            body.put("max_tokens", maxTokens);

            String json = restClient.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);

            JsonNode root = objectMapper.readTree(json);
            List<Choice> choices = new ArrayList<>();
            for (JsonNode choice : root.path("choices")) {
                JsonNode message = choice.path("message");
                List<ToolCall> calls = new ArrayList<>();
                if (message.path("tool_calls").isArray()) {
                    for (JsonNode call : message.path("tool_calls")) {
                        Map<String, String> function = Map.of(
                                "name", call.path("function").path("name").asText(""),
                                "arguments", call.path("function").path("arguments").asText("{}"));
                        calls.add(new ToolCall(
                                call.path("id").asText(""),
                                call.path("type").asText("function"),
                                function));
                    }
                }
                choices.add(new Choice(
                        new ResponseMessage(
                                message.path("role").asText("assistant"),
                                message.path("content").asText(""),
                                calls),
                        choice.path("finish_reason").asText("")));
            }
            return new ChatResponse(root.path("id").asText(""), choices);
        } catch (DeepSeekException e) {
            throw e;
        } catch (Exception e) {
            throw new DeepSeekException("DeepSeek 调用失败: " + e.getMessage(), e);
        }
    }
}
