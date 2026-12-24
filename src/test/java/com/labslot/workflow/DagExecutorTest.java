package com.labslot.workflow;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.labslot.artifact.Artifact;
import com.labslot.artifact.ArtifactRepository;
import com.labslot.file.FileService;
import com.labslot.file.FileTypeDetector;
import com.labslot.file.UploadedFile;
import com.labslot.storage.LocalDiskStorageService;
import com.labslot.tool.ToolRegistry;
import com.labslot.tool.convert.HybridOfficeToPdfRouter;
import com.labslot.tool.convert.LibreOfficeToPdfConverter;
import com.labslot.tool.convert.PureJavaOfficeToPdfConverter;
import com.labslot.tool.impl.convert.SpreadsheetToPdfTool;
import com.labslot.tool.impl.pdf.MergePdfTool;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DagExecutorTest {

    @TempDir
    Path tempDir;

    @Test
    void executesMultiStepConvertThenMergeChainToCompletionAndCleansIntermediate() throws Exception {
        LocalDiskStorageService storage = new LocalDiskStorageService(tempDir.toString());
        UUID ws = UUID.randomUUID();

        // Real CSV and PDF inputs stored via LocalDiskStorageService
        Path csvSrc = tempDir.resolve("data.csv");
        Files.writeString(csvSrc, "id,name\n1,Alice\n");
        var storedCsv = storage.store(ws, csvSrc);
        UploadedFile csvFile = new UploadedFile(ws, "data.csv", FileTypeDetector.MIME_CSV, "csv",
                storedCsv.sizeBytes(), storedCsv.sha256(), storedCsv.storageKey(), "{}", Instant.now().plusSeconds(3600), Instant.now());

        Path pdfSrc = tempDir.resolve("base.pdf");
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage());
            doc.save(pdfSrc.toFile());
        }
        var storedPdf = storage.store(ws, pdfSrc);
        UploadedFile pdfFile = new UploadedFile(ws, "base.pdf", FileTypeDetector.MIME_PDF, "pdf",
                storedPdf.sizeBytes(), storedPdf.sha256(), storedPdf.storageKey(), "{}", Instant.now().plusSeconds(3600), Instant.now());

        FileService fileService = mock(FileService.class);
        when(fileService.requireReadyFile(ws, 1L)).thenReturn(csvFile);
        when(fileService.requireReadyFile(ws, 2L)).thenReturn(pdfFile);

        WorkflowRepository wfRepo = mock(WorkflowRepository.class);
        WorkflowExecutionRepository execRepo = mock(WorkflowExecutionRepository.class);
        WorkflowStepRepository stepRepo = mock(WorkflowStepRepository.class);
        ExecutionEventRepository eventRepo = mock(ExecutionEventRepository.class);
        ArtifactRepository artifactRepo = mock(ArtifactRepository.class);

        Workflow wf = new Workflow(ws, "Test", "convert and merge", "DETERMINISTIC", "1.0", "{}", WorkflowStatus.QUEUED, false, Instant.now());
        WorkflowExecution exec = new WorkflowExecution(10L, ws, null, Instant.now());
        WorkflowStep s1 = new WorkflowStep(20L, "convert-1", 1, "spreadsheet_to_pdf", "[]", "{}", 1);
        WorkflowStep s2 = new WorkflowStep(20L, "merge-1", 2, "merge_pdf", "[\"convert-1\"]", "{}", 1);

        List<Artifact> savedArtifacts = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.concurrent.atomic.AtomicLong artId = new java.util.concurrent.atomic.AtomicLong(1);

        when(wfRepo.findById(10L)).thenReturn(Optional.of(wf));
        when(execRepo.findById(20L)).thenReturn(Optional.of(exec));
        when(stepRepo.findByExecutionIdOrderByStepOrderAsc(20L)).thenReturn(List.of(s1, s2));
        when(artifactRepo.save(any(Artifact.class))).thenAnswer(inv -> {
            Artifact a = inv.getArgument(0);
            Field idF = Artifact.class.getDeclaredField("id");
            idF.setAccessible(true);
            idF.set(a, artId.getAndIncrement());
            savedArtifacts.add(a);
            return a;
        });
        when(artifactRepo.findByExecutionIdOrderByIdAsc(20L)).thenAnswer(inv -> List.copyOf(savedArtifacts));

        HybridOfficeToPdfRouter router = new HybridOfficeToPdfRouter(
                new LibreOfficeToPdfConverter("soffice", 5),
                new PureJavaOfficeToPdfConverter(),
                "java"
        );
        ToolRegistry registry = new ToolRegistry(List.of(new SpreadsheetToPdfTool(router), new MergePdfTool()));

        DagExecutor executor = new DagExecutor(
                registry, fileService, storage, new OutputValidator(),
                new QualityGateEvaluator(), null,
                wfRepo, execRepo, stepRepo, eventRepo, artifactRepo,
                new ObjectMapper(), 2, 30, 120
        );

        WorkflowPlan.PlanNode n1 = new WorkflowPlan.PlanNode(
                "convert-1", "spreadsheet_to_pdf", "Convert data.csv → PDF",
                List.of(), List.of("file:1"), Map.of("outputFileName", "data.pdf"), null, 30, "FAIL_WORKFLOW"
        );
        WorkflowPlan.PlanNode n2 = new WorkflowPlan.PlanNode(
                "merge-1", "merge_pdf", "Merge → harish.pdf",
                List.of("convert-1"), List.of("step:convert-1.output[0]", "file:2"),
                Map.of("outputFileName", "harish.pdf"), null, 30, "FAIL_WORKFLOW"
        );
        WorkflowPlan plan = new WorkflowPlan("1.0", "Build harish.pdf", "DETERMINISTIC", false,
                List.of(), List.of(n1, n2), List.of("step:merge-1.output[0]"));

        try {
            executor.runExecution(20L, 10L, ws, plan, List.of(n1, n2), new AtomicBoolean(false));
        } finally {
            executor.shutdown();
        }

        // BOTH steps MUST complete and final status must be COMPLETED!
        assertThat(s1.getStatus()).isEqualTo(StepStatus.COMPLETED);
        assertThat(s2.getStatus()).isEqualTo(StepStatus.COMPLETED);
        assertThat(exec.getStatus()).isEqualTo(WorkflowStatus.COMPLETED);
        assertThat(wf.getStatus()).isEqualTo(WorkflowStatus.COMPLETED);

        // Final artifact harish.pdf exists on disk; intermediate data.pdf was cleaned up!
        Artifact finalArtifact = savedArtifacts.stream().filter(Artifact::isFinal).findFirst().orElseThrow();
        assertThat(finalArtifact.getFileName()).isEqualTo("harish.pdf");
        assertThat(storage.exists(finalArtifact.getStorageKey())).isTrue();

        Artifact intermediate = savedArtifacts.stream().filter(a -> !a.isFinal()).findFirst().orElseThrow();
        assertThat(storage.exists(intermediate.getStorageKey())).isFalse();
    }
}
