package com.labslot.tool.impl.image;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
public class RotateImageTool implements WorkPilotTool {

    private static final Set<Integer> ALLOWED_ANGLES = Set.of(90, 180, 270);

    private static final ToolDescriptor DESCRIPTOR = new ToolDescriptor(
            "rotate_image",
            "IMAGE",
            "Rotate Image",
            "Rotates a PNG, JPG, JPEG, or WebP image clockwise by 90, 180, or 270 degrees.",
            List.of("png", "jpg", "jpeg", "webp"),
            List.of(FileTypeDetector.MIME_PNG, FileTypeDetector.MIME_JPEG, FileTypeDetector.MIME_WEBP),
            List.of(FileTypeDetector.MIME_PNG, FileTypeDetector.MIME_JPEG),
            1,
            1,
            List.of(
                    new ToolDescriptor.ParamSpec("degrees", "number", "Degrees (90, 180, 270)", false, 90, "Clockwise rotation angle.")
            ),
            "Rotated PNG or JPG image"
    );

    @Override
    public ToolDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public void validate(List<ToolInput> inputs, Map<String, Object> params) {
        if (inputs.size() != 1 || !FileTypeDetector.IMAGE_MIMES.contains(inputs.get(0).mimeType())) {
            throw new BadRequestException("rotate_image requires 1 PNG, JPG, JPEG, or WebP image");
        }
    }

    @Override
    public ToolResult execute(ToolExecutionContext context) throws Exception {
        ToolInput input = context.inputs().get(0);
        int degrees = context.intParam("degrees", 90);
        if (!ALLOWED_ANGLES.contains(degrees)) {
            throw new BadRequestException("degrees must be 90, 180, or 270");
        }

        BufferedImage src = ImageIO.read(input.path().toFile());
        if (src == null) {
            throw new BadRequestException("Could not decode image: " + input.fileName());
        }

        int w = src.getWidth();
        int h = src.getHeight();
        boolean swap = (degrees == 90 || degrees == 270);
        int newW = swap ? h : w;
        int newH = swap ? w : h;

        boolean writePng = FileTypeDetector.MIME_PNG.equals(input.mimeType());
        BufferedImage out = new BufferedImage(
                newW,
                newH,
                writePng ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB
        );
        Graphics2D g = out.createGraphics();
        try {
            if (!writePng) {
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, newW, newH);
            }
            AffineTransform tx = new AffineTransform();
            tx.translate(newW / 2.0, newH / 2.0);
            tx.rotate(Math.toRadians(degrees));
            tx.translate(-w / 2.0, -h / 2.0);
            g.drawImage(src, tx, null);
        } finally {
            g.dispose();
        }

        String fmt = writePng ? "png" : "jpg";
        String outMime = writePng ? FileTypeDetector.MIME_PNG : FileTypeDetector.MIME_JPEG;
        String outName = context.outputNameParam(
                FilenameSanitizer.stripExtension(input.fileName()) + "_rot" + degrees + "." + fmt,
                "." + fmt
        );
        Path outPath = context.workDir().resolve(outName);
        ImageIO.write(out, fmt, outPath.toFile());

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("degrees", degrees);
        meta.put("width", newW);
        meta.put("height", newH);
        meta.put("sizeBytes", Files.size(outPath));
        return ToolResult.of(List.of(new ToolOutput(outPath, outName, outMime, meta)), meta);
    }
}
