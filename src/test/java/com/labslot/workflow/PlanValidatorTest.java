package com.labslot.workflow;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.labslot.common.BadRequestException;
import com.labslot.common.ResourceNotFoundException;
import com.labslot.file.FileService;
import com.labslot.file.FileTypeDetector;
import com.labslot.file.UploadedFile;
import com.labslot.tool.ToolRegistry;
import com.labslot.tool.convert.HybridOfficeToPdfRouter;
import com.labslot.tool.convert.LibreOfficeToPdfConverter;
import com.labslot.tool.convert.PureJavaOfficeToPdfConverter;
import com.labslot.tool.impl.convert.SpreadsheetToPdfTool;
import com.labslot.tool.impl.pdf.MergePdfTool;
import com.labslot.tool.impl.pdf.ValidatePdfTool;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PlanValidatorTest {

    @Mock
    private FileService fileService;

    private PlanValidator validator;

    @BeforeEach
    void setUp() {
        HybridOfficeToPdfRouter router = new HybridOfficeToPdfRouter(
                new LibreOfficeToPdfConverter("soffice", 5),
                new PureJavaOfficeToPdfConverter(),
                "java"
        );
        ToolRegistry registry = new ToolRegistry(List.of(
                new ValidatePdfTool(),
                new MergePdfTool(),
                new SpreadsheetToPdfTool(router)
        ));
        validator = new PlanValidator(registry, fileService, 15);
    }

    @Test
    void validatesTypeGraphForConvertThenMergeChain() {
        UUID ws = UUID.randomUUID();
        when(fileService.requireReadyFile(ws, 1L))
                .thenReturn(uploaded(ws, "report.xlsx", FileTypeDetector.MIME_XLSX, "xlsx"));
        when(fileService.requireReadyFile(ws, 2L))
                .thenReturn(uploaded(ws, "contract.pdf", FileTypeDetector.MIME_PDF, "pdf"));

        WorkflowPlan plan = new WorkflowPlan(
                "1.0",
                "Convert & Merge",
                "DETERMINISTIC",
                false,
                List.of(),
                List.of(
                        new WorkflowPlan.PlanNode("merge-1", "merge_pdf", "Merge PDFs",
                                List.of("convert-1"), List.of("step:convert-1.output[0]", "file:2"), Map.of(), null, 30, "FAIL_WORKFLOW"),
                        new WorkflowPlan.PlanNode("convert-1", "spreadsheet_to_pdf", "Convert report.xlsx → PDF",
                                List.of(), List.of("file:1"), Map.of(), null, 30, "FAIL_WORKFLOW")
                ),
                List.of("step:merge-1.output[0]")
        );

        List<WorkflowPlan.PlanNode> sorted = validator.validateAndSort(ws, plan);
        assertThat(sorted).extracting(WorkflowPlan.PlanNode::id)
                .containsExactly("convert-1", "merge-1");
    }

    @Test
    void rejectsUnconvertedMismatchClearly() {
        UUID ws = UUID.randomUUID();
        when(fileService.requireReadyFile(ws, 1L))
                .thenReturn(uploaded(ws, "report.xlsx", FileTypeDetector.MIME_XLSX, "xlsx"));

        WorkflowPlan bad = new WorkflowPlan(
                "1.0", "Bad", "MANUAL", false, List.of(),
                List.of(
                        new WorkflowPlan.PlanNode("merge-1", "merge_pdf", "Merge PDFs",
                                List.of(), List.of("file:1", "file:2"), Map.of(), null, 30, "FAIL_WORKFLOW")
                ),
                List.of()
        );

        assertThatThrownBy(() -> validator.validateAndSort(ws, bad))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Add a conversion step first");
    }

    @Test
    void rejectsCyclicDag() {
        UUID ws = UUID.randomUUID();
        WorkflowPlan cyclic = new WorkflowPlan(
                "1.0", "Bad", "DETERMINISTIC", false, List.of(),
                List.of(
                        new WorkflowPlan.PlanNode("a", "validate_pdf", "A", List.of("b"), List.of("file:1"), Map.of(), null, 20, "ABORT_DEPENDENTS"),
                        new WorkflowPlan.PlanNode("b", "validate_pdf", "B", List.of("a"), List.of("file:1"), Map.of(), null, 20, "ABORT_DEPENDENTS")
                ),
                List.of()
        );

        assertThatThrownBy(() -> validator.validateAndSort(ws, cyclic))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("cycle");
    }

    @Test
    void rejectsUnknownTool() {
        UUID ws = UUID.randomUUID();
        WorkflowPlan badTool = new WorkflowPlan(
                "1.0", "Bad", "OLLAMA", false, List.of(),
                List.of(
                        new WorkflowPlan.PlanNode("x", "run_arbitrary_shell", "Nope", List.of(), List.of("file:1"), Map.of(), null, 20, "FAIL_WORKFLOW")
                ),
                List.of()
        );

        assertThatThrownBy(() -> validator.validateAndSort(ws, badTool))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("not registered");
    }

    @Test
    void rejectsCrossWorkspaceFileRef() {
        UUID ws = UUID.randomUUID();
        when(fileService.requireReadyFile(ws, 99L)).thenThrow(new ResourceNotFoundException("File not found: 99"));

        WorkflowPlan plan = new WorkflowPlan(
                "1.0", "Cross", "DETERMINISTIC", false, List.of(),
                List.of(
                        new WorkflowPlan.PlanNode("v", "validate_pdf", "Validate", List.of(), List.of("file:99"), Map.of(), null, 20, "FAIL_WORKFLOW")
                ),
                List.of()
        );

        assertThatThrownBy(() -> validator.validateAndSort(ws, plan))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private UploadedFile uploaded(UUID ws, String name, String mime, String ext) {
        return new UploadedFile(ws, name, mime, ext, 100L, "a".repeat(64),
                ws + "/" + UUID.randomUUID(), "{}", Instant.now().plusSeconds(3600), Instant.now());
    }
}
