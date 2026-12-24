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
public class BlurRedactImageTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "blur_redact_image",
            "IMAGE",
            "Blur / Redact Image",
            "Pixelates or blacks out percentage regions (x,y,w,h%) to hide phone numbers, faces, or IDs.",
            List.of("png", "jpg", "jpeg", "webp"),
            List.of(FileTypeDetector.MIME_PNG, FileTypeDetector.MIME_JPEG, FileTypeDetector.MIME_WEBP),
            List.of(FileTypeDetector.MIME_PNG, FileTypeDetector.MIME_JPEG),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("regions", "string", "Region (x,y,w,h %)", true, "10,10,40,15", "Semicolon-separated percentage boxes, e.g. 10,10,40,15"),
                    new ToolDescriptor.ParamSpec("mode", "string", "Mode (pixelate/solid)", false, "pixelate", "Choose pixelate or solid.")
            ),
            "Redacted PNG or JPG image"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.IMAGE_MIMES.contains(inputs.get(0).mimeType())) {
            throw new BadRequestException("blur_redact_image requires 1 PNG, JPG, JPEG, or WebP image");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        String regionsRaw = context.stringParam("regions", "10,10,40,15");
        String mode = context.stringParam("mode", "pixelate").toLowerCase();

        BufferedImage src = ImageIO.read(input.path().toFile());
        if (src == null) {
            throw new BadRequestException("Could not decode image: " + input.fileName());
        }
        int w = src.getWidth();
        int h = src.getHeight();
        boolean outPng = FileTypeDetector.MIME_PNG.equals(input.mimeType());
        BufferedImage out = new BufferedImage(w, h, outPng ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            if (!outPng) {
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, w, h);
            }
            g.drawImage(src, 0, 0, null);
        } finally {
            g.dispose();
        }

        int applied = 0;
        for (String entry : regionsRaw.split(";")) {
            String trimmed = entry.trim();
            if (trimmed.isEmpty()) continue;
            String[] p = trimmed.split(",");
            if (p.length != 4) {
                throw new BadRequestException("Each region must be x,y,w,h percentages (e.g. 10,10,40,15)");
            }
            int rx = Math.max(0, Math.min(w - 1, Math.round(Float.parseFloat(p[0].trim()) / 100f * w)));
            int ry = Math.max(0, Math.min(h - 1, Math.round(Float.parseFloat(p[1].trim()) / 100f * h)));
            int rw = Math.max(1, Math.min(w - rx, Math.round(Float.parseFloat(p[2].trim()) / 100f * w)));
            int rh = Math.max(1, Math.min(h - ry, Math.round(Float.parseFloat(p[3].trim()) / 100f * h)));

            if ("solid".equals(mode)) {
                Graphics2D sg = out.createGraphics();
                sg.setColor(Color.BLACK);
                sg.fillRect(rx, ry, rw, rh);
                sg.dispose();
            } else {
                pixelate(out, rx, ry, rw, rh, Math.max(8, Math.min(rw, rh) / 6));
            }
            applied++;
        }

        String fmt = outPng ? "png" : "jpg";
        String outMime = outPng ? FileTypeDetector.MIME_PNG : FileTypeDetector.MIME_JPEG;
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_redacted." + fmt,
                "." + fmt
        );
        Path outPath = context.workDir().resolve(outName);
        ImageIO.write(out, fmt, outPath.toFile());

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("regionsApplied", applied);
        meta.put("mode", mode);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, outMime, meta)), meta);
    }

    private void pixelate(BufferedImage img, int rx, int ry, int rw, int rh, int block) {
        int endX = rx + rw;
        int endY = ry + rh;
        for (int y = ry; y < endY; y += block) {
            for (int x = rx; x < endX; x += block) {
                int bw = Math.min(block, endX - x);
                int bh = Math.min(block, endY - y);
                long sr = 0, sg = 0, sb = 0, count = 0;
                for (int yy = y; yy < y + bh; yy++) {
                    for (int xx = x; xx < x + bw; xx++) {
                        int c = img.getRGB(xx, yy);
                        sr += (c >> 16) & 0xFF;
                        sg += (c >> 8) & 0xFF;
                        sb += c & 0xFF;
                        count++;
                    }
                }
                int avg = (0xFF << 24)
                        | ((int) (sr / count) << 16)
                        | ((int) (sg / count) << 8)
                        | (int) (sb / count);
                for (int yy = y; yy < y + bh; yy++) {
                    for (int xx = x; xx < x + bw; xx++) {
                        img.setRGB(xx, yy, avg);
                    }
                }
            }
        }
    }
}
