package com.labslot.tool.impl.image;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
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
public class ExtractSignatureTool implements WorkPilotTool {

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "extract_signature",
            "IMAGE",
            "Extract Signature",
            "Removes paper background, speckles, and faint ruled lines to isolate crisp ink strokes as a reusable transparent PNG.",
            List.of("png", "jpg", "jpeg", "webp"),
            List.of(FileTypeDetector.MIME_PNG, FileTypeDetector.MIME_JPEG, FileTypeDetector.MIME_WEBP),
            List.of(FileTypeDetector.MIME_PNG),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("threshold", "number", "Ink Threshold (60–240)", false, 185, "Lower keeps only darker ink; higher keeps lighter pen strokes."),
                    new ToolDescriptor.ParamSpec("despeckle", "string", "Despeckle? (true/false)", false, "true", "Removes tiny paper grain dots and faint ruled lines."),
                    new ToolDescriptor.ParamSpec("largestCluster", "string", "Isolate Largest Cluster? (true/false)", false, "false", "Crops tightly around the main signature ink cluster."),
                    new ToolDescriptor.ParamSpec("inkColor", "string", "Ink Color", false, "black", "Choose black, blue, or original.")
            ),
            "Transparent PNG signature cutout"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.IMAGE_MIMES.contains(inputs.get(0).mimeType())) {
            throw new BadRequestException("extract_signature requires 1 PNG, JPG, JPEG, or WebP image");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        int threshold = Math.max(60, Math.min(240, context.intParam("threshold", 185)));
        boolean despeckle = Boolean.parseBoolean(context.stringParam("despeckle", "true"));
        boolean largestCluster = Boolean.parseBoolean(context.stringParam("largestCluster", "false"));
        String inkColor = context.stringParam("inkColor", "black").toLowerCase();

        BufferedImage src = ImageIO.read(input.path().toFile());
        if (src == null) {
            throw new BadRequestException("Could not decode image: " + input.fileName());
        }

        int w = src.getWidth();
        int h = src.getHeight();
        boolean[] mask = new boolean[w * h];

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = src.getRGB(x, y);
                int a = (argb >>> 24) & 0xFF;
                if (a < 20) continue;
                int r = (argb >> 16) & 0xFF;
                int g = (argb >> 8) & 0xFF;
                int b = argb & 0xFF;
                double lum = 0.299 * r + 0.587 * g + 0.114 * b;
                if (lum < threshold) {
                    mask[y * w + x] = true;
                }
            }
        }

        if (despeckle) {
            // Remove thin horizontal ruled lines spanning > 65% of row width
            for (int y = 0; y < h; y++) {
                int count = 0;
                for (int x = 0; x < w; x++) {
                    if (mask[y * w + x]) count++;
                }
                if (count > w * 0.65) {
                    for (int x = 0; x < w; x++) mask[y * w + x] = false;
                }
            }
            // Remove isolated single-pixel paper grain
            boolean[] filtered = mask.clone();
            for (int y = 1; y < h - 1; y++) {
                for (int x = 1; x < w - 1; x++) {
                    int idx = y * w + x;
                    if (!mask[idx]) continue;
                    int neighbors = 0;
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            if (dx == 0 && dy == 0) continue;
                            if (mask[(y + dy) * w + (x + dx)]) neighbors++;
                        }
                    }
                    if (neighbors <= 1) filtered[idx] = false;
                }
            }
            mask = filtered;
        }

        int minX = w, minY = h, maxX = -1, maxY = -1;
        if (largestCluster) {
            boolean[] bestMask = keepLargestComponent(mask, w, h);
            if (bestMask != null) {
                mask = bestMask;
            }
        }

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (mask[y * w + x]) {
                    if (x < minX) minX = x;
                    if (y < minY) minY = y;
                    if (x > maxX) maxX = x;
                    if (y > maxY) maxY = y;
                }
            }
        }

        if (maxX < minX || maxY < minY) {
            throw new BadRequestException("No ink strokes detected. Try increasing the ink threshold.");
        }

        int pad = 8;
        int cx0 = Math.max(0, minX - pad);
        int cy0 = Math.max(0, minY - pad);
        int cx1 = Math.min(w - 1, maxX + pad);
        int cy1 = Math.min(h - 1, maxY + pad);
        int outW = cx1 - cx0 + 1;
        int outH = cy1 - cy0 + 1;

        BufferedImage out = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_ARGB);
        long inkPixels = 0;
        for (int y = cy0; y <= cy1; y++) {
            for (int x = cx0; x <= cx1; x++) {
                if (!mask[y * w + x]) continue;
                int argb = src.getRGB(x, y);
                int r = (argb >> 16) & 0xFF;
                int g = (argb >> 8) & 0xFF;
                int b = argb & 0xFF;
                int outRgb = switch (inkColor) {
                    case "blue" -> 0x0B3D91;
                    case "original" -> ((int) (r * 0.55) << 16) | ((int) (g * 0.55) << 8) | (int) (b * 0.55);
                    default -> 0x000000;
                };
                out.setRGB(x - cx0, y - cy0, (0xFF << 24) | outRgb);
                inkPixels++;
            }
        }

        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_signature.png",
                ".png"
        );
        Path outPath = context.workDir().resolve(outName);
        ImageIO.write(out, "png", outPath.toFile());

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("width", outW);
        meta.put("height", outH);
        meta.put("inkPixels", inkPixels);
        meta.put("threshold", threshold);
        meta.put("despeckle", despeckle);
        meta.put("largestCluster", largestCluster);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, FileTypeDetector.MIME_PNG, meta)), meta);
    }

    private boolean[] keepLargestComponent(boolean[] mask, int w, int h) {
        int[] labels = new int[w * h];
        int currentLabel = 0;
        int bestLabel = 0;
        int bestSize = 0;
        Deque<Integer> queue = new ArrayDeque<>();

        for (int i = 0; i < mask.length; i++) {
            if (!mask[i] || labels[i] != 0) continue;
            currentLabel++;
            int size = 0;
            labels[i] = currentLabel;
            queue.add(i);
            while (!queue.isEmpty()) {
                int idx = queue.removeFirst();
                size++;
                int x = idx % w;
                int y = idx / w;
                for (int dy = -2; dy <= 2; dy++) {
                    for (int dx = -2; dx <= 2; dx++) {
                        int nx = x + dx;
                        int ny = y + dy;
                        if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                        int nIdx = ny * w + nx;
                        if (mask[nIdx] && labels[nIdx] == 0) {
                            labels[nIdx] = currentLabel;
                            queue.addLast(nIdx);
                        }
                    }
                }
            }
            if (size > bestSize) {
                bestSize = size;
                bestLabel = currentLabel;
            }
        }
        if (bestLabel == 0) return null;
        boolean[] out = new boolean[mask.length];
        for (int i = 0; i < mask.length; i++) {
            if (labels[i] == bestLabel) out[i] = true;
        }
        return out;
    }
}
