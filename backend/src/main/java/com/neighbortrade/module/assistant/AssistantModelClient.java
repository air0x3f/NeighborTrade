package com.neighbortrade.module.assistant;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.assistant.AssistantConversation.ModelMode;
import com.neighbortrade.module.assistant.AssistantConversation.Reply;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;

@Component
public class AssistantModelClient {
    private static final Logger LOG = LoggerFactory.getLogger(AssistantModelClient.class);
    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]", "host.docker.internal");
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;
    private final ObjectMapper json;
    private final URI endpoint;
    private final String model;
    private final String apiKey;
    private final ModelMode mode;

    public AssistantModelClient(ObjectMapper json,
                                @Value("${neighbortrade.assistant.base-url:}") String baseUrl,
                                @Value("${neighbortrade.assistant.model:}") String model,
                                @Value("${neighbortrade.assistant.api-key:}") String apiKey) {
        this.json = json;
        this.model = model.strip();
        this.apiKey = apiKey.strip();
        endpoint = resolveEndpoint(baseUrl.strip());
        if (endpoint == null || this.model.isBlank()) {
            mode = ModelMode.DISABLED;
        } else if (LOCAL_HOSTS.contains(endpoint.getHost().toLowerCase(Locale.ROOT))) {
            mode = ModelMode.LOCAL;
        } else {
            mode = this.apiKey.isBlank() ? ModelMode.DISABLED : ModelMode.REMOTE;
        }
    }

    public ModelMode mode() {
        return mode;
    }

    public Reply complete(List<Message> messages) {
        return complete(messages, 20000, 500);
    }

    Reply complete(List<Message> messages, int timeout, int tokens) {
        return post(new Completion(model, messages, false, tokens), timeout);
    }

    Reply draft(String instructions, String text, String jpeg) {
        Object content = jpeg.isEmpty() ? text : List.of(
                Map.of("type", "text", "text", text),
                Map.of("type", "image_url", "image_url", Map.of("url", "data:image/jpeg;base64," + jpeg)));
        var payload = new java.util.HashMap<String, Object>();
        payload.put("model", model);
        payload.put("stream", false);
        payload.put("max_tokens", 450);
        if (model.startsWith("qwen3")) payload.put("enable_thinking", false);
        payload.put("messages", List.of(Map.of("role", "system", "content", instructions),
                Map.of("role", "user", "content", content)));
        return post(payload, 18000);
    }

    private Reply post(Object request, int timeout) {
        HttpURLConnection connection = null;
        try {
            byte[] payload = json.writeValueAsBytes(request);
            connection = (HttpURLConnection) endpoint.toURL().openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(3000);
            connection.setReadTimeout(timeout);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Accept", "application/json");
            if (!apiKey.isBlank()) {
                connection.setRequestProperty("Authorization", "Bearer " + apiKey);
            }
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(payload.length);
            try (var stream = connection.getOutputStream()) {
                stream.write(payload);
            }
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                LOG.warn("Assistant provider returned HTTP {}", status);
                throw new ApiException(ErrorCode.ASSISTANT_UNAVAILABLE);
            }
            try (var stream = connection.getInputStream()) {
                byte[] body = stream.readNBytes(MAX_RESPONSE_BYTES + 1);
                if (body.length > MAX_RESPONSE_BYTES) {
                    throw new ApiException(ErrorCode.ASSISTANT_UNAVAILABLE);
                }
                var choice = json.readTree(body).path("choices").path(0);
                var content = choice.path("message").path("content");
                if (!content.isTextual() || content.asText().isBlank()) {
                    throw new ApiException(ErrorCode.ASSISTANT_UNAVAILABLE);
                }
                String answer = content.asText().strip();
                int maxLength = AssistantConversation.MAX_ANSWER_LENGTH;
                if (answer.length() > maxLength) {
                    int end = Character.isHighSurrogate(answer.charAt(maxLength - 1)) ? maxLength - 1 : maxLength;
                    return new Reply(answer.substring(0, end).stripTrailing(), true);
                }
                return new Reply(answer, "length".equals(choice.path("finish_reason").asText()));
            }
        } catch (IOException | IllegalArgumentException ex) {
            LOG.warn("Assistant provider request failed ({})", ex.getClass().getSimpleName());
            throw new ApiException(ErrorCode.ASSISTANT_UNAVAILABLE);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static URI resolveEndpoint(String baseUrl) {
        if (baseUrl.isBlank()) {
            return null;
        }
        try {
            URI base = URI.create(baseUrl);
            if (base.getHost() != null && base.getUserInfo() == null && base.getRawQuery() == null
                    && base.getRawFragment() == null
                    && ("https".equalsIgnoreCase(base.getScheme()) || ("http".equalsIgnoreCase(base.getScheme())
                    && LOCAL_HOSTS.contains(base.getHost().toLowerCase(Locale.ROOT))))) {
                return URI.create(base.toString().replaceFirst("/+$", "") + "/chat/completions");
            }
        } catch (IllegalArgumentException ignored) {
            // The rest of the project remains available if the optional endpoint is misconfigured.
        }
        LOG.warn("Assistant disabled because its model base URL is invalid");
        return null;
    }

    public record Message(String role, String content) {
    }

    private record Completion(String model, List<Message> messages, boolean stream,
                              @JsonProperty("max_tokens") int maxTokens) {
    }
}
