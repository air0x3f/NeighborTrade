package com.neighbortrade.module.assistant;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class AssistantConversation {
    public static final int MAX_QUESTION_LENGTH = 500;
    public static final int MAX_ANSWER_LENGTH = 3000;
    public static final int MAX_HISTORY_TURNS = 4;

    private AssistantConversation() {
    }

    public record Turn(
            @NotBlank @Size(max = MAX_QUESTION_LENGTH) String question,
            @NotBlank @Size(max = MAX_ANSWER_LENGTH) String answer) {
    }

    public record Question(
            @NotBlank @Size(max = MAX_QUESTION_LENGTH) String message,
            @Size(max = MAX_HISTORY_TURNS) List<@NotNull @Valid Turn> history) {
    }

    public record Reply(String answer, boolean truncated) {
    }

    public enum ModelMode { DISABLED, LOCAL, REMOTE }
}
