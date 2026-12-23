package com.neighbortrade.module.assistant;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.core.JsonParser;
import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/assistant/listing")
public class ListingAdvisor {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(ListingAdvisor.class);
    // The original topic endpoint accepts only a noun. Draft generation requires separate consent.
    @Value("${neighbortrade.listing.vision:false}")
    private boolean vision;
    static final List<String> GOODS = List.of("显示器","键盘","耳机","鼠标","手机","电脑","书籍","台灯","书桌","吉他","电饭锅","球拍","背包");
    static final List<String> TOPICS = List.of("尺寸","接口","配件","材质","版本","容量");
    private final ObjectReader reader = new ObjectMapper().reader()
            .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    private final AssistantModelClient client;
    private final int budget;
    private final Semaphore slots = new Semaphore(2);
    private final Map<Long,Integer> users = new HashMap<>();
    private long minute, blockedUntil;
    private int failures, used;

    public ListingAdvisor(AssistantModelClient client, @Value("${neighbortrade.listing.calls:0}") int budget) {
        this.client = client;
        this.budget = Math.min(100, budget);
    }

    public record Request(String item, boolean consent) {}
    public record Advice(String source, String topic) {}
    public record Capabilities(boolean text, boolean vision, String contract) {}

    private Capabilities capabilities() {
        boolean active = budget > 0 && client.mode()!=AssistantConversation.ModelMode.DISABLED;
        return new Capabilities(active, active && vision, "topic-v1");
    }

    private synchronized boolean reserve(long user) {
        long now = System.currentTimeMillis();
        if (now < blockedUntil || used >= budget) return false;
        if (minute != now / 60000) {
            minute = now / 60000;
            users.clear();
        }
        if (users.getOrDefault(user,0) >= 2 || !slots.tryAcquire()) return false;
        users.merge(user,1,Integer::sum);
        used++;
        return true;
    }

    private int fallbackCount;
    public synchronized Map<String,Object> runtimeCounts(){
        return Map.of("mode",capabilities().text()?client.mode().name():"DISABLED","calls",used,"failures",fallbackCount);
    }
    private synchronized void result(boolean ok) {
        if(!ok)fallbackCount++;
        slots.release();
        if (ok) failures=0;
        else if (++failures >= 3) {
            blockedUntil = System.currentTimeMillis()+60000;
            failures=0;
        }
    }

    @GetMapping("/status")
    public ApiResponse<Capabilities> status() {
        return ApiResponse.success(capabilities());
    }

    @PostMapping
    public ApiResponse<Advice> suggest(@AuthenticationPrincipal AuthenticatedUser user, @RequestBody Request request) {
        return ApiResponse.success(run(user.id(), request));
    }

    Advice run(long user, Request request) {
        var local = new Advice("RULE", "");
        if (!request.consent() || request.item()==null || !GOODS.contains(request.item())
                || !capabilities().text() || !reserve(user)) return local;
        boolean valid=false;
        try {
            var reply = client.complete(List.of(
                    new AssistantModelClient.Message("system","topic-v1 仅输出 JSON 对象，唯一字段 topic。选择发布前最应核实的一项："+TOPICS),
                    new AssistantModelClient.Message("user",request.item())),4500,48);
            JsonNode data = reader.readTree(reply.answer());
            String topic = data.path("topic").asText();
            if (reply.truncated() || data.size()!=1 || !TOPICS.contains(topic)) return local;
            valid=true;
            return new Advice(client.mode().name(),topic);
        } catch (java.io.IOException | RuntimeException unavailable) {
            return local;
        } finally {
            result(valid);
        }
    }

    @PostMapping("/draft")
    public ApiResponse<ListingDraft.ListingSuggestion> draft(@AuthenticationPrincipal AuthenticatedUser user,
                                                        @RequestBody ListingDraft.ListingInput input) {
        return ApiResponse.success(generate(user.id(), input));
    }

    ListingDraft.ListingSuggestion generate(long user, ListingDraft.ListingInput input) {
        var capabilities = capabilities();
        if (!capabilities.text() || !input.allowed(capabilities.vision()) || !reserve(user))
            return ListingDraft.LOCAL;
        boolean valid = false;
        try {
            String photo = input.withPhoto() ? ListingDraft.clean(input.jpeg()) : "";
            var reply = client.draft(input.prompt(), input.message(), photo);
            if (reply.truncated()) {
                LOG.warn("Listing draft rejected: TRUNCATED");
                return ListingDraft.LOCAL;
            }
            var suggestion = ListingDraft.validate(reader.readTree(reply.answer()), input, client.mode().name());
            valid = suggestion != ListingDraft.LOCAL;
            return suggestion;
        } catch (java.io.IOException | RuntimeException unavailable) {
            LOG.warn("Listing draft failed: {}", unavailable.getClass().getSimpleName());
            return ListingDraft.LOCAL;
        } finally {
            result(valid);
        }
    }
}
