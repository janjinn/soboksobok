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

/** Keep the original and add bounded, overlapping views for small, tall receipts. */
public final class ReceiptImageViews {
    private ReceiptImageViews() {}

    public record Prepared(Media[] media,boolean longReceipt,boolean middleFocus) {
        public Prepared(Media[] media,boolean longReceipt) { this(media,longReceipt,false); }
    }

    public static Media[] prepare(byte[] original, String contentType, boolean receipt) throws IOException {
        return prepareDetailed(original,contentType,receipt).media();
    }

    public static Prepared prepareDetailed(byte[] original, String contentType, boolean receipt) throws IOException {
        var views = new ArrayList<Media>();
        views.add(new Media(MimeTypeUtils.parseMimeType(contentType), new ByteArrayResource(original)));
        if (!receipt) return new Prepared(views.toArray(Media[]::new),false);

        BufferedImage image = ImageIO.read(new ByteArrayInputStream(original));
        if(image!=null && image.getHeight()<image.getWidth()*1.5) {
            var strip=paperStrip(image);
            if(strip!=null)image=strip;
        }
        boolean longReceipt=image!=null && image.getHeight()>=700 && image.getHeight()>=image.getWidth()*2.5;
        if (image == null || image.getWidth() >= 1000 || image.getHeight() < image.getWidth() * 1.5) {
            return new Prepared(views.toArray(Media[]::new),longReceipt);
        }
        // 20% overlap keeps rows at the boundary visible in at least one full view.
        int height = (int) Math.ceil(image.getHeight() * 0.6);
        for (int top : new int[] {0, image.getHeight() - height}) {
            double scale = Math.min(3.0, 1200.0 / Math.max(image.getWidth(), height));
            int width = Math.max(1, (int) Math.round(image.getWidth() * scale));
            int scaledHeight = Math.max(1, (int) Math.round(height * scale));
            var view = new BufferedImage(width, scaledHeight, BufferedImage.TYPE_INT_RGB);
            var graphics = view.createGraphics();
            try {
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                graphics.drawImage(image, 0, 0, width, scaledHeight,
                        0, top, image.getWidth(), top + height, null);
            } finally {
                graphics.dispose();
            }
            var bytes = new ByteArrayOutputStream();
            if (!ImageIO.write(view, "png", bytes)) throw new IOException("PNG encoder unavailable");
            views.add(new Media(MimeTypeUtils.IMAGE_PNG, new ByteArrayResource(bytes.toByteArray())));
        }
        // Only very narrow originals receive an additional pixel-preserving numerical close-up.
        // Normal receipts retain exactly the same original/upper/lower bytes and image count.
        if (image.getWidth() < 256 && !longReceipt) {
            int left=(int)Math.floor(image.getWidth()*0.35);
            int top=(int)Math.floor(image.getHeight()*0.20);
            int cropWidth=image.getWidth()-left;
            int cropHeight=Math.max(1,(int)Math.ceil(image.getHeight()*0.40));
            double scale=Math.min(6.0,1200.0/Math.max(cropWidth,cropHeight));
            var focus=new BufferedImage(Math.max(1,(int)Math.round(cropWidth*scale)),
                Math.max(1,(int)Math.round(cropHeight*scale)),BufferedImage.TYPE_INT_RGB);
            var graphics=focus.createGraphics();
            try {
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                graphics.drawImage(image,0,0,focus.getWidth(),focus.getHeight(),left,top,left+cropWidth,top+cropHeight,null);
            } finally { graphics.dispose(); }
            var bytes=new ByteArrayOutputStream();
            if(!ImageIO.write(focus,"png",bytes))throw new IOException("PNG encoder unavailable");
            views.add(new Media(MimeTypeUtils.IMAGE_PNG,new ByteArrayResource(bytes.toByteArray())));
        }
        // Compact photographs can contain many tiny product/coupon lines even when
        // the image is not tall enough for the long-receipt budget. Keep the existing
        // three views unchanged and add a full-width, pixel-preserving middle view.
        boolean middleFocus = image.getWidth() >= 256 && image.getWidth() <= 480
                && image.getHeight() >= 500 && image.getHeight() < 700 && !longReceipt;
        if (middleFocus) {
            int top=image.getHeight()/4;
            int cropHeight=(int)Math.ceil(image.getHeight()*0.5);
            double scale=Math.min(3.0,1200.0/Math.max(image.getWidth(),cropHeight));
            var focus=new BufferedImage(Math.max(1,(int)Math.round(image.getWidth()*scale)),
                    Math.max(1,(int)Math.round(cropHeight*scale)),BufferedImage.TYPE_INT_RGB);
            var graphics=focus.createGraphics();
            try {
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                graphics.drawImage(image,0,0,focus.getWidth(),focus.getHeight(),0,top,image.getWidth(),top+cropHeight,null);
            } finally { graphics.dispose(); }
            var bytes=new ByteArrayOutputStream();
            if(!ImageIO.write(focus,"png",bytes))throw new IOException("PNG encoder unavailable");
            views.add(new Media(MimeTypeUtils.IMAGE_PNG,new ByteArrayResource(bytes.toByteArray())));
        }
        return new Prepared(views.toArray(Media[]::new),longReceipt,middleFocus);
    }
    /** Conservative bright vertical paper strip on a dark background; original always remains first. */
    private static BufferedImage paperStrip(BufferedImage image) {
        int width=image.getWidth(),height=image.getHeight();
        if(width<400 || height<700)return null;
        int yStart=height/20,yEnd=height-height/20,step=Math.max(1,height/200);
        int samples=(yEnd-yStart+step-1)/step;
        int bestStart=-1,bestEnd=-1,start=-1;
        for(int x=0;x<=width;x++) {
            int bright=0;
            if(x<width)for(int y=yStart;y<yEnd;y+=step) {
                int rgb=image.getRGB(x,y),r=(rgb>>16)&255,g=(rgb>>8)&255,b=rgb&255;
                if(Math.min(r,Math.min(g,b))>=175 && Math.max(r,Math.max(g,b))-Math.min(r,Math.min(g,b))<85)bright++;
            }
            boolean paper=x<width && bright>=samples*0.65;
            if(paper && start<0)start=x;
            if(!paper && start>=0) {
                if(x-start>bestEnd-bestStart){bestStart=start;bestEnd=x;}
                start=-1;
            }
        }
        int stripWidth=bestEnd-bestStart;
        if(bestStart<0 || stripWidth<width*0.08 || stripWidth>width*0.5)return null;
        // Include the paper's lean/perspective at every sampled row, not just its central overlap.
        int left=bestStart,right=bestEnd,search=Math.max(16,(int)Math.ceil(width*0.12));
        for(int y=yStart;y<yEnd;y+=step)for(int x=Math.max(0,bestStart-search);x<Math.min(width,bestEnd+search);x++) {
            int c=image.getRGB(x,y),r=(c>>16)&255,g=(c>>8)&255,b=c&255;
            if(Math.min(r,Math.min(g,b))>=175 && Math.max(r,Math.max(g,b))-Math.min(r,Math.min(g,b))<85) {
                left=Math.min(left,x);right=Math.max(right,x+1);
            }
        }
        int margin=Math.max(8,(int)Math.ceil(width*0.02));
        left=Math.max(0,left-margin);right=Math.min(width,right+margin);
        // Reject bright full pages and broad light backgrounds, rather than making an aggressive crop.
        int outsideBright=0,outside=0;
        for(int x=0;x<width;x+=Math.max(1,width/100))if(x<left || x>=right)
            for(int y=yStart;y<yEnd;y+=step){int c=image.getRGB(x,y);if(Math.min((c>>16)&255,Math.min((c>>8)&255,c&255))>=175)outsideBright++;outside++;}
        if(outside==0 || outsideBright>outside*0.25 || height<(right-left)*2.5)return null;
        return image.getSubimage(left,0,right-left,height);
    }

}
