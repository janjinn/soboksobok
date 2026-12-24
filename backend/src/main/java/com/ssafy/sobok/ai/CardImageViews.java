package com.ssafy.sobok.ai;

import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import javax.imageio.ImageIO;
import org.springframework.ai.content.Media;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.util.MimeTypeUtils;

/** Full screen plus overlapping views; no annotation-based selection or removal. */
public final class CardImageViews {
    private CardImageViews() {}

    public static Media[] prepare(byte[] original, String contentType) throws IOException {
        var views = new ArrayList<Media>();
        views.add(new Media(MimeTypeUtils.parseMimeType(contentType), new ByteArrayResource(original)));
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(original));
        if (image == null || image.getHeight() < image.getWidth() * 1.5) return views.toArray(Media[]::new);
        int cropHeight = (int) Math.ceil(image.getHeight() * 0.6);
        double scale = Math.min(1.0, 1600.0 / Math.max(image.getWidth(), cropHeight));
        int width = Math.max(1, (int) Math.round(image.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(cropHeight * scale));
        for (int top : new int[] {0, image.getHeight() - cropHeight}) {
            var crop = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            var graphics = crop.createGraphics();
            try {
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                graphics.drawImage(image, 0, 0, width, height, 0, top, image.getWidth(), top + cropHeight, null);
            } finally { graphics.dispose(); }
            var output = new ByteArrayOutputStream();
            if (!ImageIO.write(crop, "png", output)) throw new IOException("PNG encoder unavailable");
            views.add(new Media(MimeTypeUtils.IMAGE_PNG, new ByteArrayResource(output.toByteArray())));
        }
        return views.toArray(Media[]::new);
    }
}
