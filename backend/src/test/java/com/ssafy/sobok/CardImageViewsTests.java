package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import com.ssafy.sobok.ai.CardImageViews;

class CardImageViewsTests {
    private byte[] png(BufferedImage image) throws IOException {
        var bytes = new ByteArrayOutputStream(); ImageIO.write(image, "png", bytes); return bytes.toByteArray();
    }
    @Test void tallScreenKeepsFullImageAndBothOverlappingViewsIncludingTheBottom() throws Exception {
        var image = new BufferedImage(1080, 2080, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        g.setColor(Color.WHITE); g.fillRect(0, 0, 1080, 2080);
        g.setColor(Color.RED); g.drawRect(15, 450, 1050, 250);
        g.setColor(Color.GREEN); g.fillRect(0, 832, 1080, 416);
        g.setColor(Color.BLUE); g.fillRect(0, 1950, 1080, 130); g.dispose();
        byte[] original = png(image);
        var views = CardImageViews.prepare(original, "image/png");
        assertEquals(3, views.length);
        assertArrayEquals(original, views[0].getDataAsByteArray());
        var upper = ImageIO.read(new ByteArrayInputStream(views[1].getDataAsByteArray()));
        var lower = ImageIO.read(new ByteArrayInputStream(views[2].getDataAsByteArray()));
        assertEquals(1080, upper.getWidth());
        assertEquals(Color.GREEN.getRGB(), upper.getRGB(10, upper.getHeight() - 10));
        assertEquals(Color.GREEN.getRGB(), lower.getRGB(10, 10));
        assertEquals(Color.BLUE.getRGB(), lower.getRGB(10, lower.getHeight() - 10));
    }
    @Test void squareScreenUsesOriginalOnly() throws Exception {
        assertEquals(1, CardImageViews.prepare(png(new BufferedImage(500, 500,
                BufferedImage.TYPE_INT_RGB)), "image/png").length);
    }
}
