package com.labslot.workspace;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WorkspaceService {

    private final WorkspaceRepository workspaceRepository;

    public WorkspaceService(WorkspaceRepository workspaceRepository) {
        this.workspaceRepository = workspaceRepository;
    }

    @Transactional
    public Workspace getOrCreate(UUID workspaceId) {
        Instant now = Instant.now();
        return workspaceRepository.findById(workspaceId)
                .map(existing -> {
                    existing.touch(now);
                    return existing;
                })
                .orElseGet(() -> workspaceRepository.save(new Workspace(workspaceId, now)));
    }
}
