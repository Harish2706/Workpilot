package com.labslot.formagent;

import java.util.List;
import java.util.Map;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

public final class FormAgentDtos {

    private FormAgentDtos() {
    }

    public record ExtractRequest(
            List<Long> fileIds,
            @Size(max = 120_000, message = "Source text must be 120,000 characters or fewer")
            String sourceText
    ) {
    }

    public record FactMatch(
            String value,
            String confidence,
            String sourceSnippet
    ) {
    }

    public record ExtractResponse(
            Map<String, FactMatch> facts,
            int charactersRead,
            List<String> filesProcessed
    ) {
    }

    public record QuestionInput(
            String id,
            String label,
            String entryKey,
            boolean isCheckbox,
            String datePart
    ) {
    }

    public record MatchRequest(
            List<Long> fileIds,
            @Size(max = 120_000, message = "Source text must be 120,000 characters or fewer")
            String sourceText,
            @NotEmpty(message = "At least one question is required")
            List<QuestionInput> questions,
            boolean useAiHook
    ) {
    }

    public record SuggestionItem(
            String id,
            String label,
            String entryKey,
            String value,
            String confidence,
            String sourceSnippet,
            boolean isCheckbox,
            String datePart
    ) {
    }

    public record MatchResponse(
            List<SuggestionItem> suggestions,
            boolean aiHookInvoked,
            String providerNote
    ) {
    }
}
