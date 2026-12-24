package com.ssafy.sobok;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import com.ssafy.sobok.ai.ReceiptImageViews;

class ReceiptImageViewsTests {
    @Test void compactReceiptMiddleFocusPreservesWholeRowsAndOriginalPixels() throws Exception {
        var image=new BufferedImage(335,597,BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<597;y++)for(int x=0;x<335;x++)image.setRGB(x,y,new Color(x%256,y%256,(x+y)%256).getRGB());
        byte[] original=png(image);
        var prepared=ReceiptImageViews.prepareDetailed(original,"image/png",true);
        assertFalse(prepared.longReceipt());assertTrue(prepared.middleFocus());
        assertEquals(4,prepared.media().length);assertArrayEquals(original,prepared.media()[0].getDataAsByteArray());
        var middle=ImageIO.read(new ByteArrayInputStream(prepared.media()[3].getDataAsByteArray()));
        assertEquals(image.getRGB(0,149),middle.getRGB(0,0));
        assertEquals(image.getRGB(334,447),middle.getRGB(middle.getWidth()-1,middle.getHeight()-1));
        assertTrue(Math.max(middle.getWidth(),middle.getHeight())<=1200);
        assertEquals(1,ReceiptImageViews.prepare(original,"image/png",false).length);
    }
    private byte[] png(BufferedImage image) throws IOException {
        var out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    @Test void tallReceiptPreservesOriginalAndAddsOrderedBoundedViews() throws Exception {
        var image = new BufferedImage(285, 680, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        g.setColor(Color.RED); g.fillRect(0, 0, 285, 272);
        g.setColor(Color.GREEN); g.fillRect(0, 272, 285, 136);
        g.setColor(Color.BLUE); g.fillRect(0, 408, 285, 272); g.dispose();
        byte[] original = png(image);
        var views = ReceiptImageViews.prepare(original, "image/png", true);
        assertEquals(4, views.length);
        assertArrayEquals(original, views[0].getDataAsByteArray());
        var upper = ImageIO.read(new ByteArrayInputStream(views[1].getDataAsByteArray()));
        var lower = ImageIO.read(new ByteArrayInputStream(views[2].getDataAsByteArray()));
        assertTrue(upper.getWidth() > image.getWidth());
        assertTrue(Math.max(upper.getWidth(), upper.getHeight()) <= 1200);
        assertEquals(Color.RED.getRGB(), upper.getRGB(10, 10));
        assertEquals(Color.GREEN.getRGB(), upper.getRGB(10, upper.getHeight() - 10));
        assertEquals(Color.GREEN.getRGB(), lower.getRGB(10, 10));
        assertEquals(Color.BLUE.getRGB(), lower.getRGB(10, lower.getHeight() - 10));
    }

    @Test void nonReceiptsAndLargeOrSquareImagesUseOnlyOriginal() throws Exception {
        for (var image : new BufferedImage[] {
                new BufferedImage(1000, 2000, BufferedImage.TYPE_INT_RGB),
                new BufferedImage(285, 285, BufferedImage.TYPE_INT_RGB)}) {
            assertEquals(1, ReceiptImageViews.prepare(png(image), "image/png", true).length);
        }
        assertEquals(1, ReceiptImageViews.prepare(png(new BufferedImage(285, 680,
                BufferedImage.TYPE_INT_RGB)), "image/png", false).length);
    }
    @Test void verySmallPrintAddsOneBoundedPixelPreservingFocusWithoutChangingNormalViews() throws Exception {
        var image=new BufferedImage(236,397,BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<397;y++)for(int x=0;x<236;x++)image.setRGB(x,y,new Color(x%256,y%256,(x+y)%256).getRGB());
        byte[] original=png(image);
        var views=ReceiptImageViews.prepare(original,"image/png",true);
        assertEquals(4,views.length);assertArrayEquals(original,views[0].getDataAsByteArray());
        var focus=ImageIO.read(new ByteArrayInputStream(views[3].getDataAsByteArray()));
        assertTrue(Math.max(focus.getWidth(),focus.getHeight())<=1200);
        assertEquals(image.getRGB((int)Math.floor(236*0.35),(int)Math.floor(397*0.20)),focus.getRGB(0,0));
        assertEquals(image.getRGB(235,(int)Math.floor(397*0.20)+(int)Math.ceil(397*0.40)-1),focus.getRGB(focus.getWidth()-1,focus.getHeight()-1));
        assertEquals(1,ReceiptImageViews.prepare(original,"image/png",false).length);
        assertEquals(4,ReceiptImageViews.prepare(png(new BufferedImage(256,500,BufferedImage.TYPE_INT_RGB)),"image/png",true).length);
    }
    @Test void narrowPaperOnDarkSquareBackgroundIsEnlargedWithoutLosingOriginal() throws Exception {
        var image=new BufferedImage(800,800,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();
        g.setColor(Color.DARK_GRAY);g.fillRect(0,0,800,800);g.setColor(Color.WHITE);g.fillRect(280,0,200,800);g.dispose();
        byte[] original=png(image);var prepared=ReceiptImageViews.prepareDetailed(original,"image/png",true);
        assertTrue(prepared.longReceipt());assertTrue(prepared.media().length>=3);assertArrayEquals(original,prepared.media()[0].getDataAsByteArray());
        var upper=ImageIO.read(new ByteArrayInputStream(prepared.media()[1].getDataAsByteArray()));
        assertTrue(upper.getWidth()<upper.getHeight());assertTrue(Math.max(upper.getWidth(),upper.getHeight())<=1200);
        assertFalse(ReceiptImageViews.prepareDetailed(original,"image/png",false).longReceipt());
        g=image.createGraphics();g.setColor(Color.WHITE);g.fillRect(0,0,800,800);g.dispose();
        assertEquals(1,ReceiptImageViews.prepare(png(image),"image/png",true).length);
    }
    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="sobok.receipt.preview",matches="true")
    void previewUserSpecifiedLongReceiptWithoutNetwork() throws Exception {
        byte[] original=java.nio.file.Files.readAllBytes(java.nio.file.Path.of(System.getProperty("sobok.receipt.user-image")));
        var result=ReceiptImageViews.prepareDetailed(original,"image/png",true);
        for(int i=0;i<result.media().length;i++)java.nio.file.Files.write(java.nio.file.Path.of("target/receipt-long-view-"+i+".png"),result.media()[i].getDataAsByteArray());
        System.out.println("LONG_RECEIPT_PREVIEW views="+result.media().length+" longReceipt="+result.longReceipt());
        assertArrayEquals(original,result.media()[0].getDataAsByteArray());assertTrue(result.longReceipt());assertTrue(result.media().length>=3);
    }
}
