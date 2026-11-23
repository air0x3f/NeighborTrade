package com.neighbortrade.module.assistant;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.assistant.AssistantConversation.ModelMode;
import com.neighbortrade.module.assistant.AssistantConversation.Question;
import com.neighbortrade.module.assistant.AssistantConversation.Reply;
import com.neighbortrade.module.assistant.AssistantModelClient.Message;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Semaphore;

@Service
public class AssistantService {
    private static final long MINUTE = Duration.ofMinutes(1).toNanos();
    private static final int ACCOUNT_LIMIT = 5;
    private static final int TOTAL_LIMIT = 20;

    private final AssistantModelClient model;
    private final String guide;
    private final Semaphore requests = new Semaphore(2);
    private final Map<Long, Integer> accountCounts = new HashMap<>();
    private long windowStart = System.nanoTime();
    private int total;

    public AssistantService(AssistantModelClient model) throws IOException {
        this.model = model;
        guide = new ClassPathResource("assistant/guide.txt").getContentAsString(StandardCharsets.UTF_8);
    }

    public ModelMode mode() {
        return model.mode();
    }

    public Reply chat(long userId, Question question) {
        if (mode() == ModelMode.DISABLED) {
            throw new ApiException(ErrorCode.ASSISTANT_NOT_CONFIGURED);
        }
        if (!requests.tryAcquire()) {
            throw new ApiException(ErrorCode.ASSISTANT_BUSY);
        }
        try {
            reserveQuota(userId);
            var messages = new ArrayList<Message>();
            messages.add(new Message("system", guide));
            if (question.history() != null) {
                for (var turn : question.history()) {
                    messages.add(new Message("user", turn.question()));
                    messages.add(new Message("assistant", turn.answer()));
                }
            }
            messages.add(new Message("user", question.message().strip()));
            return model.complete(messages);
        } finally {
            requests.release();
        }
    }

    private synchronized void reserveQuota(long userId) {
        long now = System.nanoTime();
        if (now - windowStart >= MINUTE) {
            windowStart = now;
            accountCounts.clear();
            total = 0;
        }
        int used = accountCounts.getOrDefault(userId, 0);
        if (total >= TOTAL_LIMIT || used >= ACCOUNT_LIMIT) {
            throw new ApiException(ErrorCode.RATE_LIMITED);
        }
        accountCounts.put(userId, used + 1);
        total++;
    }
}
