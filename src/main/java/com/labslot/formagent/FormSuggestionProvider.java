package com.labslot.formagent;

import java.util.List;

import com.labslot.formagent.FormAgentDtos.SuggestionItem;
import org.springframework.stereotype.Component;

/**
 * Optional extension hook for plugging in an LLM (e.g. Ollama or hosted API)
 * to fill open-ended paragraph questions when rules-first matching returns MISSING.
 */
public interface FormSuggestionProvider {

    boolean isEnabled();

    String providerName();

    List<SuggestionItem> enrichMissing(String documentText, List<SuggestionItem> currentSuggestions);

    @Component
    class NoOpFormSuggestionProvider implements FormSuggestionProvider {
        @Override
        public boolean isEnabled() {
            return false;
        }

        @Override
        public String providerName() {
            return "rules-only";
        }

        @Override
        public List<SuggestionItem> enrichMissing(String documentText, List<SuggestionItem> currentSuggestions) {
            return currentSuggestions;
        }
    }
}
