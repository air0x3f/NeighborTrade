package com.neighbortrade.module.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.assistant.AssistantConversation.ModelMode;
import com.neighbortrade.module.assistant.AssistantConversation.Question;
import com.neighbortrade.module.assistant.AssistantConversation.Turn;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AssistantServiceTest {
    private final ObjectMapper json = new ObjectMapper();
    private final AtomicReference<JsonNode> received = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicInteger calls = new AtomicInteger();
    private HttpServer server;
    private String baseUrl;

    @BeforeEach
    void startProvider() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        server.createContext("/v1/chat/completions", exchange -> {
            calls.incrementAndGet();
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            received.set(json.readTree(exchange.getRequestBody()));
            byte[] response = """
                    {"choices":[{"message":{"content":"在我的发布查看。","reasoning_content":"internal"},"finish_reason":"length"}]}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            try (var output = exchange.getResponseBody()) {
                output.write(response);
            }
        });
        server.createContext("/redirect/chat/completions", exchange -> {
            exchange.getResponseHeaders().add("Location", baseUrl + "/v1/chat/completions");
            exchange.sendResponseHeaders(307, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopProvider() {
        server.stop(0);
    }

    @Test
    void forwardsGroundingAndPriorTurnsAndReturnsOnlyTheAnswer() throws IOException {
        AssistantService service = service(baseUrl + "/v1/");
        assertThat(service.mode()).isEqualTo(ModelMode.LOCAL);

        var reply = service.chat(123, new Question("  怎么查看进度？  ", List.of(new Turn("怎么发布？", "先保存草稿。"))));

        assertThat(reply.answer()).isEqualTo("在我的发布查看。");
        assertThat(reply.truncated()).isTrue();
        assertThat(authorization.get()).isEqualTo("Bearer test-token");
        var request = received.get();
        var messages = request.get("messages");
        assertThat(request.get("model").asText()).isEqualTo("test-model");
        assertThat(request.get("max_tokens").asInt()).isEqualTo(500);
        assertThat(messages.size()).isEqualTo(4);
        assertThat(messages.get(0).get("role").asText()).isEqualTo("system");
        assertThat(messages.get(0).get("content").asText()).contains("取消", "换物", "我的候补", "30 分钟确认", "2–5 件",
                "开始前 15 分钟", "不能自动认定责任", "领取或转交");
        assertThat(messages.get(1).get("content").asText()).isEqualTo("怎么发布？");
        assertThat(messages.get(2).get("role").asText()).isEqualTo("assistant");
        assertThat(messages.get(3).get("content").asText()).isEqualTo("怎么查看进度？");
        assertThat(request.toString()).doesNotContain("test-token", "123");
    }

    @Test
    void unconfiguredCloudAndUnsafeUrlStayDisabled() throws IOException {
        var noKey = new AssistantService(new AssistantModelClient(json, "https://example.org/v1", "test-model", ""));
        assertThat(noKey.mode()).isEqualTo(ModelMode.DISABLED);
        assertThatThrownBy(() -> noKey.chat(1L, new Question("你好", null)))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.ASSISTANT_NOT_CONFIGURED));
        assertThat(service("http://example.org/v1").mode()).isEqualTo(ModelMode.DISABLED);
        assertThat(calls.get()).isZero();
    }

    @Test
    void rejectsProviderRedirectWithoutFollowingIt() throws IOException {
        AssistantService service = service(baseUrl + "/redirect");
        assertThatThrownBy(() -> service.chat(1L, new Question("你好", null)))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.ASSISTANT_UNAVAILABLE));
        assertThat(calls.get()).isZero();
    }

    @Test
    void limitsEachAccountBeforeForwarding() throws IOException {
        AssistantService service = service(baseUrl + "/v1");
        var question = new Question("你好", null);
        for (int i = 0; i < 5; i++) {
            service.chat(1L, question);
        }
        assertThatThrownBy(() -> service.chat(1L, question))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.RATE_LIMITED));
        assertThat(calls.get()).isEqualTo(5);
        assertThat(service.chat(2L, question).answer()).isNotBlank();
    }

    private AssistantService service(String url) throws IOException {
        return new AssistantService(new AssistantModelClient(json, url, "test-model", "test-token"));
    }
}
