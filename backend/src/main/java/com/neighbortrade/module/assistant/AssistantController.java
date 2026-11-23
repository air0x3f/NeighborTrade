package com.neighbortrade.module.assistant;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.module.assistant.AssistantConversation.ModelMode;
import com.neighbortrade.module.assistant.AssistantConversation.Question;
import com.neighbortrade.module.assistant.AssistantConversation.Reply;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/assistant")
public class AssistantController {
    private final AssistantService assistant;

    public AssistantController(AssistantService assistant) {
        this.assistant = assistant;
    }

    @GetMapping("/status")
    public ApiResponse<ModelMode> status() {
        return ApiResponse.success(assistant.mode());
    }

    @PostMapping("/chat")
    public ApiResponse<Reply> chat(@AuthenticationPrincipal AuthenticatedUser user,
                                   @Valid @RequestBody Question question) {
        return ApiResponse.success(assistant.chat(user.id(), question));
    }
}
