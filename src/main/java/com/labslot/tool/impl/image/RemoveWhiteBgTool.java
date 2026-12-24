package com.labslot.tool.impl.image;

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
public class RemoveWhiteBgTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "remove_white_bg",
            "IMAGE",
            "Remove White Background",
            "Turns white or near-white solid backgrounds transparent (ideal for scanned signatures, logos, and product shots).",
            List.of("png", "jpg", "jpeg", "webp"),
            List.of(FileTypeDetector.MIME_PNG, FileTypeDetector.MIME_JPEG, FileTypeDetector.MIME_WEBP),
            List.of(FileTypeDetector.MIME_PNG),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("tolerance", "number", "Tolerance (10–80)", false, 30, "Higher value removes slightly off-white paper shading.")
            ),
            "Transparent PNG image"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.IMAGE_MIMES.contains(inputs.get(0).mimeType())) {
            throw new BadRequestException("remove_white_bg requires 1 PNG, JPG, JPEG, or WebP image");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        int tolerance = Math.max(10, Math.min(80, context.intParam("tolerance", 30)));
        int threshold = 255 - tolerance;

        BufferedImage src = ImageIO.read(input.path().toFile());
        if (src == null) {
            throw new BadRequestException("Could not decode image: " + input.fileName());
        }

        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        long cleared = 0;

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = src.getRGB(x, y);
                int r = (argb >> 16) & 0xFF;
                int g = (argb >> 8) & 0xFF;
                int b = argb & 0xFF;
                if (r >= threshold && g >= threshold && b >= threshold) {
                    out.setRGB(x, y, 0x00000000);
                    cleared++;
                } else {
                    out.setRGB(x, y, argb | 0xFF000000);
                }
            }
        }

        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_transparent.png",
                ".png"
        );
        Path outPath = context.workDir().resolve(outName);
        ImageIO.write(out, "png", outPath.toFile());

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("width", w);
        meta.put("height", h);
        meta.put("tolerance", tolerance);
        meta.put("pixelsCleared", cleared);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PNG, meta)), meta);
    }
}
