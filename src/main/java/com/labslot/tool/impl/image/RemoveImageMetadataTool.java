package com.labslot.tool.impl.image;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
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
public class RemoveImageMetadataTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "remove_image_metadata",
            "IMAGE",
            "Remove Image Metadata",
            "Strips EXIF, GPS location, camera model, and hidden metadata by cleanly re-encoding pixels.",
            List.of("png", "jpg", "jpeg", "webp"),
            List.of(FileTypeDetector.MIME_PNG, FileTypeDetector.MIME_JPEG, FileTypeDetector.MIME_WEBP),
            List.of(FileTypeDetector.MIME_PNG, FileTypeDetector.MIME_JPEG),
            1,
            1,
            List.of(),
            "Clean PNG or JPG image with EXIF stripped"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.IMAGE_MIMES.contains(inputs.get(0).mimeType())) {
            throw new BadRequestException("remove_image_metadata requires 1 PNG, JPG, JPEG, or WebP image");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        BufferedImage src = ImageIO.read(input.path().toFile());
        if (src == null) {
            throw new BadRequestException("Could not decode image: " + input.fileName());
        }

        boolean outPng = FileTypeDetector.MIME_PNG.equals(input.mimeType());
        BufferedImage clean = new BufferedImage(
                src.getWidth(),
                src.getHeight(),
                outPng ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB
        );
        Graphics2D g = clean.createGraphics();
        try {
            if (!outPng) {
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, src.getWidth(), src.getHeight());
            }
            g.drawImage(src, 0, 0, null);
        } finally {
            g.dispose();
        }

        String fmt = outPng ? "png" : "jpg";
        String outMime = outPng ? FileTypeDetector.MIME_PNG : FileTypeDetector.MIME_JPEG;
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_clean." + fmt,
                "." + fmt
        );
        Path outPath = context.workDir().resolve(outName);
        ImageIO.write(clean, fmt, outPath.toFile());

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("width", clean.getWidth());
        meta.put("height", clean.getHeight());
        meta.put("metadataRemoved", true);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, outMime, meta)), meta);
    }
}
