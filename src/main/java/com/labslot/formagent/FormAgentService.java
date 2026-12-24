package com.labslot.formagent;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.labslot.common.BadRequestException;
import com.labslot.file.FileService;
import com.labslot.file.UploadedFile;
import com.labslot.formagent.FormAgentDtos.ExtractResponse;
import com.labslot.formagent.FormAgentDtos.FactMatch;
import com.labslot.formagent.FormAgentDtos.MatchRequest;
import com.labslot.formagent.FormAgentDtos.MatchResponse;
import com.labslot.formagent.FormAgentDtos.QuestionInput;
import com.labslot.formagent.FormAgentDtos.SuggestionItem;
import com.labslot.storage.StorageService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FormAgentService {

    private final FileService fileService;
    private final StorageService storageService;
    private final FormTextExtractor textExtractor;
    private final FormFactExtractor factExtractor;
    private final FormSuggestionProvider aiProvider;

    public FormAgentService(
            FileService fileService,
            StorageService storageService,
            FormTextExtractor textExtractor,
            FormFactExtractor factExtractor,
            FormSuggestionProvider aiProvider
    ) {
        this.fileService = fileService;
        this.storageService = storageService;
        this.textExtractor = textExtractor;
        this.factExtractor = factExtractor;
        this.aiProvider = aiProvider;
    }

    @Transactional(readOnly = true)
    public ExtractResponse extract(UUID workspaceId, List<Long> fileIds, String sourceText) {
        LoadedText loaded = loadCombinedText(workspaceId, fileIds, sourceText);
        Map<String, FactMatch> facts = factExtractor.extractFacts(loaded.text());
        return new ExtractResponse(facts, loaded.text().length(), loaded.fileNames());
    }

    @Transactional(readOnly = true)
    public MatchResponse match(UUID workspaceId, MatchRequest request) {
        LoadedText loaded = loadCombinedText(workspaceId, request.fileIds(), request.sourceText());
        Map<String, FactMatch> facts = factExtractor.extractFacts(loaded.text());

        List<SuggestionItem> items = new ArrayList<>();
        for (int i = 0; i < request.questions().size(); i++) {
            QuestionInput q = request.questions().get(i);
            String id = (q.id() != null && !q.id().isBlank()) ? q.id() : "q-" + (i + 1);
            FactMatch match = factExtractor.matchQuestion(q.label(), q.datePart(), facts);
            items.add(new SuggestionItem(
                    id,
                    q.label(),
                    q.entryKey(),
                    match.value(),
                    match.confidence(),
                    match.sourceSnippet(),
                    q.isCheckbox(),
                    q.datePart()
            ));
        }

        boolean aiInvoked = false;
        String note = "Deterministic rules-first extraction (instant, $0).";
        if (request.useAiHook()) {
            if (aiProvider.isEnabled()) {
                items = aiProvider.enrichMissing(loaded.text(), items);
                aiInvoked = true;
                note = "Enriched via " + aiProvider.providerName() + ".";
            } else {
                note = "AI hook is off (no external LLM configured) — showing rules-first results.";
            }
        }
        return new MatchResponse(items, aiInvoked, note);
    }

    private LoadedText loadCombinedText(UUID workspaceId, List<Long> fileIds, String sourceText) {
        List<Long> safeIds = fileIds == null ? List.of() : fileIds.stream().distinct().toList();
        String safeText = sourceText == null ? "" : sourceText.trim();
        if (safeIds.isEmpty() && safeText.isEmpty()) {
            throw new BadRequestException("Upload at least one source document or paste source text.");
        }

        StringBuilder sb = new StringBuilder();
        List<String> names = new ArrayList<>();
        for (Long fileId : safeIds) {
            UploadedFile file = fileService.requireReadyFile(workspaceId, fileId);
            Path path = storageService.resolvePath(file.getStorageKey());
            String text = textExtractor.extractText(path, file);
            if (!text.isBlank()) {
                if (!sb.isEmpty()) sb.append("\n\n");
                sb.append(text);
            }
            names.add(file.getOriginalName());
        }
        if (!safeText.isEmpty()) {
            if (!sb.isEmpty()) sb.append("\n\n");
            sb.append(safeText);
            names.add("Pasted text");
        }
        return new LoadedText(sb.toString(), names);
    }

    private record LoadedText(String text, List<String> fileNames) {
    }
}
