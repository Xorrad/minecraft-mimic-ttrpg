package me.mimic.ttrpg.core.skins;

import java.awt.image.BufferedImage;

// Fits a skin's arms to the arm model it is shown with. A skin drawn for slim arms (3 pixels wide) shown
// with classic arms (4 pixels) has a transparent column on each arm, which Minecraft draws as a black
// stripe: its arms are widened by repeating a middle column, so the stripe gets the neighbouring pixels.
// A skin drawn for classic arms shown with slim ones is narrowed the same way, so its sides and back
// aren't shifted.
public final class SkinArms {

    private SkinArms() {}

    private static final int SIZE = 64;
    // The top-left corners of the four arm areas: right arm and left arm, base and outer layer.
    private static final int[][] ARMS = { {40, 16}, {40, 32}, {32, 48}, {48, 48} };

    // The image with its arms fitted to the model, or the image itself when they already fit
    // (or when the arms are empty, so it can't be told).
    public static BufferedImage fit(BufferedImage image, boolean slim) {
        if(image.getWidth() != SIZE || image.getHeight() != SIZE)
            return image;
        Boolean drawnSlim = drawnSlim(image);
        if(drawnSlim == null || drawnSlim == slim)
            return image;
        return convert(image, drawnSlim ? 3 : 4, slim ? 3 : 4);
    }

    // Whether the arms are drawn for the slim model, or null if the arms are empty.
    // A classic arm's back face ends on the last 2 columns of its area, which a slim arm leaves empty.
    private static Boolean drawnSlim(BufferedImage image) {
        for(int[] arm : new int[][] { {40, 16}, {32, 48} }) {
            boolean lastColumns = false, back = false;
            for(int y = arm[1] + 4; y < arm[1] + 16; y++) {
                for(int x = arm[0] + 14; x < arm[0] + 16; x++)
                    if(opaque(image, x, y)) lastColumns = true;
                for(int x = arm[0] + 11; x < arm[0] + 14; x++)
                    if(opaque(image, x, y)) back = true;
            }
            if(lastColumns)
                return false;
            if(back)
                return true;
        }
        return null;
    }

    private static boolean opaque(BufferedImage image, int x, int y) {
        return (image.getRGB(x, y) >>> 24) != 0;
    }

    // The faces of an arm of the given width (depth 4, height 12), relative to its area's corner,
    // as {x, y, width, height}: top, bottom, right side, front, left side, back.
    private static int[][] faces(int w) {
        return new int[][] {
                {4, 0, w, 4}, {4 + w, 0, w, 4},
                {0, 4, 4, 12}, {4, 4, w, 12}, {4 + w, 4, 4, 12}, {8 + w, 4, w, 12} };
    }

    // Widens (3 -> 4) or narrows (4 -> 3) every arm: the front, back, top and bottom faces are resampled,
    // keeping their edge columns and repeating (or dropping) a middle one; the sides move with them.
    private static BufferedImage convert(BufferedImage image, int fromW, int toW) {
        BufferedImage converted = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        for(int y = 0; y < SIZE; y++)
            for(int x = 0; x < SIZE; x++)
                converted.setRGB(x, y, image.getRGB(x, y));

        int[][] from = faces(fromW), to = faces(toW);
        for(int[] arm : ARMS) {
            int ox = arm[0], oy = arm[1];
            for(int y = 0; y < 16; y++)
                for(int x = 0; x < 16; x++)
                    converted.setRGB(ox + x, oy + y, 0);
            for(int i = 0; i < from.length; i++) {
                int[] a = from[i], b = to[i];
                for(int y = 0; y < b[3]; y++)
                    for(int x = 0; x < b[2]; x++) {
                        int srcX = (a[2] == b[2]) ? x : (int) Math.round((x + 0.5) * a[2] / b[2] - 0.5);
                        converted.setRGB(ox + b[0] + x, oy + b[1] + y, image.getRGB(ox + a[0] + srcX, oy + a[1] + y));
                    }
            }
        }
        return converted;
    }
}
