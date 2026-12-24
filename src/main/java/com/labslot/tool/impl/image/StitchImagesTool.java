package com.labslot.tool.impl.image;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.imageio.ImageIO;

import com.labslot.common.BadRequestException;
import com.labslot.file.FileTypeDetector;
import com.labslot.tool.ToolDescriptor;
import com.labslot.tool.ToolExecutionContext;
import com.labslot.tool.ToolInput;
import com.labslot.tool.ToolOutput;
import com.labslot.tool.ToolResult;
import com.labslot.tool.WorkPilotTool;
import org.springframework.stereotype.Component;

@Component
public class StitchImagesTool implements WorkPilotTool {

    private static final int MAX_DIM = 10_000;

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "stitch_images",
            "IMAGE",
            "Stitch Images",
            "Combines 2–10 images side by side (horizontal) or stacked (vertical) into a single PNG.",
            List.of("png", "jpg", "jpeg", "webp"),
            List.of(FileTypeDetector.MIME_PNG, FileTypeDetector.MIME_JPEG, FileTypeDetector.MIME_WEBP),
            List.of(FileTypeDetector.MIME_PNG),
            2,
            10,
            List.of(
                    new ToolDescriptor.ParamSpec("direction", "string", "Direction", false, "vertical", "Choose vertical or horizontal."),
                    new ToolDescriptor.ParamSpec("gap", "number", "Gap (px)", false, 0, "Optional spacing between images.")
            ),
            "Stitched PNG image"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() < 2) {
            throw new BadRequestException("stitch_images requires at least 2 images");
        }
        for (ToolInput in : inputs) {
            if (!FileTypeDetector.IMAGE_MIMES.contains(in.mimeType())) {
                throw new BadRequestException("Unsupported image: " + in.fileName());
            }
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        String dir = context.stringParam("direction", "vertical").toLowerCase(Locale.ROOT);
        boolean horizontal = dir.startsWith("h");
        int gap = Math.max(0, Math.min(200, context.intParam("gap", 0)));

        List<BufferedImage> imgs = new ArrayList<>();
        int totalW = 0;
        int totalH = 0;
        for (ToolInput in : context.inputs()) {
            BufferedImage img = ImageIO.read(in.path().toFile());
            if (img == null) {
                throw new BadRequestException("Could not decode image: " + in.fileName());
            }
            imgs.add(img);
            if (horizontal) {
                totalW += img.getWidth();
                totalH = Math.max(totalH, img.getHeight());
            } else {
                totalW = Math.max(totalW, img.getWidth());
                totalH += img.getHeight();
            }
        }
        if (horizontal) totalW += gap * (imgs.size() - 1);
        else totalH += gap * (imgs.size() - 1);

        if (totalW > MAX_DIM || totalH > MAX_DIM) {
            throw new BadRequestException("Stitched image exceeds max dimensions (" + MAX_DIM + " px). Resize images first.");
        }

        BufferedImage out = new BufferedImage(totalW, totalH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, totalW, totalH);
            int offset = 0;
            for (BufferedImage img : imgs) {
                if (horizontal) {
                    g.drawImage(img, offset, (totalH - img.getHeight()) / 2, null);
                    offset += img.getWidth() + gap;
                } else {
                    g.drawImage(img, (totalW - img.getWidth()) / 2, offset, null);
                    offset += img.getHeight() + gap;
                }
            }
        } finally {
            g.dispose();
        }

        String outName = context.outputNameParam("stitched.png", ".png");
        Path outPath = context.workDir().resolve(outName);
        ImageIO.write(out, "png", outPath.toFile());

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("width", totalW);
        meta.put("height", totalH);
        meta.put("direction", horizontal ? "horizontal" : "vertical");
        meta.put("imageCount", imgs.size());
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PNG, meta)), meta);
    }
}
