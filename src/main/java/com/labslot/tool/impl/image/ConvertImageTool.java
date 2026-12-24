package com.labslot.tool.impl.image;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.imageio.ImageIO;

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
public class ConvertImageTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "convert_image",
            "IMAGE",
            "Convert Image",
            "Converts PNG, JPG, JPEG, or WebP images cleanly into PNG or JPG format.",
            List.of("png", "jpg", "jpeg", "webp"),
            List.of(FileTypeDetector.MIME_PNG, FileTypeDetector.MIME_JPEG, FileTypeDetector.MIME_WEBP),
            List.of(FileTypeDetector.MIME_PNG, FileTypeDetector.MIME_JPEG),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("format", "string", "Target Format", false, "png", "Choose png or jpg.")
            ),
            "Converted PNG or JPG image"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.IMAGE_MIMES.contains(inputs.get(0).mimeType())) {
            throw new BadRequestException("convert_image requires 1 PNG, JPG, JPEG, or WebP image");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String fmt = context.stringParam("format", "png").trim().toLowerCase(Locale.ROOT);
        if ("jpeg".equals(fmt)) {
            fmt = "jpg";
        }
        if (!"png".equals(fmt) && !"jpg".equals(fmt)) {
            throw new BadRequestException("Target format must be png or jpg");
        }

        BufferedImage src = ImageIO.read(input.path().toFile());
        if (src == null) {
            throw new BadRequestException("Could not decode image: " + input.fileName());
        }

        boolean toPng = "png".equals(fmt);
        BufferedImage out;
        if (toPng) {
            out = src;
        } else {
            out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            try {
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, src.getWidth(), src.getHeight());
                g.drawImage(src, 0, 0, null);
            } finally {
                g.dispose();
            }
        }

        String outMime = toPng ? FileTypeDetector.MIME_PNG : FileTypeDetector.MIME_JPEG;
        String ext = "." + fmt;
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_converted" + ext,
                ext
        );
        Path outPath = context.workDir().resolve(outName);
        ImageIO.write(out, fmt, outPath.toFile());

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("format", fmt);
        meta.put("width", out.getWidth());
        meta.put("height", out.getHeight());
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, outMime, meta)), meta);
    }
}
