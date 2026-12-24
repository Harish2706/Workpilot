package com.labslot.formagent;

import java.util.UUID;

import com.labslot.common.WorkspaceContext;
import com.labslot.formagent.FormAgentDtos.ExtractRequest;
import com.labslot.formagent.FormAgentDtos.ExtractResponse;
import com.labslot.formagent.FormAgentDtos.MatchRequest;
import com.labslot.formagent.FormAgentDtos.MatchResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/form-agent")
public class FormAgentController {

    private final FormAgentService service;

    public FormAgentController(FormAgentService service) {
        this.service = service;
    }

    @PostMapping("/extract")
    public ExtractResponse extract(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @Valid @RequestBody ExtractRequest request
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        return service.extract(workspaceId, request.fileIds(), request.sourceText());
    }

    @PostMapping("/match")
    public MatchResponse match(
            @RequestHeader(WorkspaceContext.HEADER_NAME) String workspaceHeader,
            @Valid @RequestBody MatchRequest request
    ) {
        UUID workspaceId = WorkspaceContext.parseWorkspaceId(workspaceHeader);
        return service.match(workspaceId, request);
    }
}
