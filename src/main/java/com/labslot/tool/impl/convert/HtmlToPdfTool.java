package com.labslot.tool.impl.convert;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.labslot.common.BadRequestException;
import com.labslot.file.FileTypeDetector;
import com.labslot.file.FilenameSanitizer;
import com.labslot.tool.ToolDescriptor;
import com.labslot.tool.ToolExecutionContext;
import com.labslot.tool.ToolInput;
import com.labslot.tool.ToolOutput;
import com.labslot.tool.ToolResult;
import com.labslot.tool.WorkPilotTool;
import org.springframework.stereotype.Component;

@Component
public class HtmlToPdfTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "html_to_pdf",
            "CONVERT",
            "HTML to PDF",
            "Safely converts HTML markup inside a .txt/.md file into a clean paginated PDF (scripts/styles stripped; zero Chromium overhead).",
            List.of("txt", "md"),
            List.of(FileTypeDetector.MIME_TXT, FileTypeDetector.MIME_MD),
            List.of(FileTypeDetector.MIME_PDF),
            1,
            1,
            List.of(),
            "Clean paginated PDF"
    );

    private final MarkdownToPdfTool markdownToPdfTool;

    public HtmlToPdfTool(MarkdownToPdfTool markdownToPdfTool) {
        this.markdownToPdfTool = markdownToPdfTool;
    }

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1) {
            throw new BadRequestException("html_to_pdf requires 1 TXT/MD file containing HTML");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String html = Files.readString(input.path(), StandardCharsets.UTF_8);

        // Safe HTML -> Markdown-like plain text (never executes JS or loads external URLs)
        String cleaned = html
                .replaceAll("(?is)<script[^>]*>.*?</script>", "")
                .replaceAll("(?is)<style[^>]*>.*?</style>", "")
                .replaceAll("(?i)<h1[^>]*>(.*?)</h1>", "\n# $1\n")
                .replaceAll("(?i)<h2[^>]*>(.*?)</h2>", "\n## $1\n")
                .replaceAll("(?i)<h3[^>]*>(.*?)</h3>", "\n### $1\n")
                .replaceAll("(?i)<li[^>]*>(.*?)</li>", "\n- $1")
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</p>|</div>|</tr>", "\n")
                .replaceAll("<[^>]+>", "")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&nbsp;", " ")
                .replace("&quot;", "\"");

        Path tempMd = context.workDir().resolve(FilenameSanitizer.stripExtension(input.fileName()) + ".md");
        Files.writeString(tempMd, cleaned.trim() + "\n", StandardCharsets.UTF_8);
        ToolInput mdInput = new ToolInput(tempMd, tempMd.getFileName().toString(), FileTypeDetector.MIME_MD, Files.size(tempMd));
        ToolResult res = markdownToPdfTool.execute(new ToolExecutionContext(
                List.of(mdInput), context.params(), context.workDir(), context::isCancelled
        ));
        ToolOutput out = res.outputs().get(0);
        return ToolResult.of(List.of(new ToolOutput(out.path(), out.fileName(), out.mimeType(), out.metadata())), res.summary());
    }
}
