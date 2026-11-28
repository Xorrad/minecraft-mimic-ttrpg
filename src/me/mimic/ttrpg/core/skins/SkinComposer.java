package me.mimic.ttrpg.core.skins;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;

// Builds a skin by stacking skin parts: one random part per layer, drawn from the first layer to the last.
//
// Every part is a whole 64x64 skin image, transparent except where the part is (a face, hair, a tunic,
// boots...), so a part can use any area of the skin, including the outer layer (hats, jackets...).
//
// The parts of a layer are looked up in the culture's skin folders first, then in the shared parts folder:
//   cultures/<folder>/<layer>/ (for each of the culture's folders, together)   then   parts/<layer>/
// A culture's skin folders are its own (cultures/<culture id>/) unless the "skin" property of cultures.yml
// lists others, so several cultures can share clothes.
// In each of these, the PNGs in the gender's subfolder (male/ or female/) and directly in the layer folder
// (for both genders) are candidates. A culture that has its own parts for a layer only uses those.
//
// Categories (citizen, soldier, noble...): any other subfolder of a layer folder is a category, e.g.
// cultures/medieval/clothes/soldier/male/. For a category, a layer's parts are looked up in this order,
// the first place that has some winning:
//   the culture's folders' category subfolder, the shared category subfolder,
//   then the parts outside any category: the culture's, then the shared ones.
// So bodies, usually outside any category, are used for every category.
//
// Full skins: next to the layers, cultures/<folder>/full/<category>/<gender>/ holds whole skins (the
// originals the parts were cut from), looked up like the layers. A full skin is picked instead of putting
// a skin together as often as any single outfit: with F full skins and C clothes, F / (F + C) of the time.
//
// The body layer ("body") is looked up in the culture's body folders (the "body" property of cultures.yml,
// so cultures of the same skin colour can share bodies), the other layers in its skin folders.
//
// The body's outer layer over the torso, arms and legs is drawn again over the clothes: a dwarf's long beard,
// long hair down the back (to the knees) and over the chest, large braids over the arms.
//
// Where a part covers the base layer, it also hides what the layers below drew on the outer layer there:
// a helmet or a headscarf on the head's base layer hides the hair drawn on the outer layer over it,
// which would otherwise stick out of the helmet.
public class SkinComposer {

    public static final int SIZE = 64;
    // The layer of bodies, looked up in the culture's body folders.
    public static final String BODY_LAYER = "body";
    // The folder of whole skins, next to the layers'.
    public static final String FULL_FOLDER = "full";

    // A layer of the skin. A required layer must have a part, or no skin is made;
    // an optional one gets a part only with the given chance, and only if it has parts.
    public record Layer(String name, boolean required, double chance) {}

    // A composed skin, as PNG bytes, and the parts it was made from (e.g. "parts/body/male/tan.png").
    public record Composed(byte[] png, List<String> parts) {}

    private final File partsFolder;
    private final File culturesFolder;
    private final List<Layer> layers;
    private final Random random;
    private final Consumer<String> warn;

    public SkinComposer(File partsFolder, File culturesFolder, List<Layer> layers, Random random, Consumer<String> warn) {
        this.partsFolder = partsFolder;
        this.culturesFolder = culturesFolder;
        this.layers = layers;
        this.random = random;
        this.warn = warn;
    }

    // Composes a skin from these folders of cultures/ (none: only shared parts), gender folder ("male" or
    // "female") and category (e.g. "soldier"), for the slim or classic arm model: parts drawn for the other
    // model get their arms fitted (see SkinArms). Returns null when a required layer has no usable part.
    public Composed compose(List<String> folders, List<String> bodyFolders, String gender, String category, boolean slim) throws IOException {
        Composed full = this.maybeFull(folders, gender, category, slim);
        BufferedImage body = null;
        if(full != null)
            return full;

        BufferedImage canvas = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = canvas.createGraphics();
        graphics.setComposite(AlphaComposite.SrcOver);
        List<String> used = new ArrayList<>();

        try {
            for(Layer layer : this.layers) {
                if(!layer.required() && this.random.nextDouble() >= layer.chance())
                    continue;

                Part part = this.pickPart(layer.name(), layer.name().equals(BODY_LAYER) ? bodyFolders : folders, gender, category);
                if(part == null) {
                    if(layer.required())
                        return null;
                    continue;
                }
                BufferedImage image = SkinArms.fit(part.image(), slim);
                if(!used.isEmpty())
                    hideOuterLayerUnder(canvas, image);
                graphics.drawImage(image, 0, 0, null);
                used.add(part.label());
                if(layer.name().equals(BODY_LAYER))
                    body = image;
            }
        }
        finally {
            graphics.dispose();
        }

        if(used.isEmpty())
            return null;
        if(body != null)
            chestOverClothes(canvas, body);

        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(canvas, "png", png);
        return new Composed(png.toByteArray(), used);
    }

    // A full skin, F / (F + C) of the time (F full skins, C outfits of the other layers), else null.
    private Composed maybeFull(List<String> folders, String gender, String category, boolean slim) throws IOException {
        List<File> fulls = this.candidates(FULL_FOLDER, folders, gender, category);
        if(fulls.isEmpty())
            return null;
        int outfits = 0;
        for(Layer layer : this.layers)
            if(!layer.name().equals(BODY_LAYER))
                outfits = Math.max(outfits, this.candidates(layer.name(), folders, gender, category).size());
        if(this.random.nextInt(fulls.size() + outfits) >= fulls.size())
            return null;
        Part part = this.pickPart(FULL_FOLDER, folders, gender, category);
        return (part == null) ? null : this.composeImages(List.of(part), slim);
    }

    // Stacks these part files, first at the bottom (e.g. a body, then clothes; or a single full skin).
    // Null if one of them can't be read.
    public Composed composeFiles(List<File> files, boolean slim) throws IOException {
        List<Part> parts = new ArrayList<>();
        for(File file : files) {
            BufferedImage image = ImageIO.read(file);
            if(image == null || image.getWidth() != SIZE || image.getHeight() != SIZE) {
                this.warn.accept("Skipped skin part " + this.label(file) + ": not a 64x64 skin image.");
                return null;
            }
            parts.add(new Part(image, this.label(file)));
        }
        return this.composeImages(parts, slim);
    }

    private Composed composeImages(List<Part> parts, boolean slim) throws IOException {
        BufferedImage canvas = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = canvas.createGraphics();
        List<String> used = new ArrayList<>();
        BufferedImage first = null;
        try {
            for(Part part : parts) {
                BufferedImage image = SkinArms.fit(part.image(), slim);
                if(!used.isEmpty())
                    hideOuterLayerUnder(canvas, image);
                graphics.drawImage(image, 0, 0, null);
                used.add(part.label());
                if(first == null)
                    first = image;
            }
        }
        finally {
            graphics.dispose();
        }
        // The first of several parts is the body (body, then clothes).
        if(parts.size() > 1)
            chestOverClothes(canvas, first);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(canvas, "png", png);
        return new Composed(png.toByteArray(), used);
    }

    // The parts of a layer (or full skins, with FULL_FOLDER) for these folders, gender and category,
    // looked up as for putting a skin together.
    public List<File> partsOf(String layer, List<String> folders, String gender, String category) {
        return this.candidates(layer, folders, gender, category);
    }

    // Draws the body's outer layer over the torso and the arms over the clothes: a dwarf's long beard, long
    // hair, braids.
    private static void chestOverClothes(BufferedImage canvas, BufferedImage body) {
        // torso, right arm, left arm, right leg, left leg
        int[][] areas = { {16, 32, 24, 16}, {40, 32, 16, 16}, {48, 48, 16, 16}, {0, 32, 16, 16}, {0, 48, 16, 16} };
        for(int[] a : areas)
            for(int y = a[1]; y < a[1] + a[3]; y++)
                for(int x = a[0]; x < a[0] + a[2]; x++) {
                    int p = body.getRGB(x, y);
                    if((p >>> 24) != 0)
                        canvas.setRGB(x, y, p);
                }
    }

    // Clears the outer layer of the canvas wherever the part covers the base layer under it.
    private static void hideOuterLayerUnder(BufferedImage canvas, BufferedImage part) {
        if(part.getWidth() != SIZE || part.getHeight() != SIZE)
            return;
        for(int y = 0; y < SIZE; y++)
            for(int x = 0; x < SIZE; x++) {
                if((part.getRGB(x, y) >>> 24) == 0)
                    continue;
                int[] outer = outerOf(x, y);
                if(outer != null)
                    canvas.setRGB(outer[0], outer[1], 0);
            }
    }

    // The pixel of the outer layer over a pixel of the base layer, or null if it isn't on the base layer.
    private static int[] outerOf(int x, int y) {
        if(y < 16 && x < 32) return new int[] { x + 32, y };                    // head -> hat
        if(y >= 16 && y < 32 && x < 56) return new int[] { x, y + 16 };         // right leg, body, right arm
        if(y >= 48 && x >= 16 && x < 32) return new int[] { x - 16, y };        // left leg
        if(y >= 48 && x >= 32 && x < 48) return new int[] { x + 16, y };        // left arm
        return null;
    }

    private record Part(BufferedImage image, String label) {}

    // A random valid part of the layer. Invalid images are reported and skipped.
    private Part pickPart(String layer, List<String> folders, String gender, String category) {
        List<File> candidates = new ArrayList<>(this.candidates(layer, folders, gender, category));
        Collections.shuffle(candidates, this.random);

        for(File file : candidates) {
            try {
                BufferedImage image = ImageIO.read(file);
                if(image == null) {
                    this.warn.accept("Skipped skin part " + this.label(file) + ": not a readable image.");
                    continue;
                }
                if(image.getWidth() != SIZE || image.getHeight() != SIZE) {
                    this.warn.accept("Skipped skin part " + this.label(file) + ": it is " + image.getWidth() + "x"
                            + image.getHeight() + ", but parts must be " + SIZE + "x" + SIZE + ".");
                    continue;
                }
                return new Part(image, this.label(file));
            }
            catch(IOException e) {
                this.warn.accept("Skipped skin part " + this.label(file) + ": " + e.getMessage());
            }
        }
        return null;
    }

    // The parts of this layer for the category (see the order at the top of this class).
    private List<File> candidates(String layer, List<String> folders, String gender, String category) {
        List<File> layerFolders = new ArrayList<>();
        for(String folder : folders)
            layerFolders.add(new File(new File(this.culturesFolder, folder), layer));
        File shared = new File(this.partsFolder, layer);

        if(category != null && !category.isEmpty() && !isGenderFolder(category)) {
            List<File> cultural = new ArrayList<>();
            for(File layerFolder : layerFolders)
                cultural.addAll(pngsIn(new File(layerFolder, category), gender));
            if(!cultural.isEmpty())
                return cultural;
            List<File> sharedCategory = pngsIn(new File(shared, category), gender);
            if(!sharedCategory.isEmpty())
                return sharedCategory;
        }

        List<File> cultural = new ArrayList<>();
        for(File layerFolder : layerFolders)
            cultural.addAll(pngsIn(layerFolder, gender));
        if(!cultural.isEmpty())
            return cultural;
        return pngsIn(shared, gender);
    }

    // The categories that have parts for this gender in these folders of cultures/ or in the shared parts,
    // in any layer, sorted by name.
    public List<String> categories(List<String> folders, String gender) {
        java.util.TreeSet<String> found = new java.util.TreeSet<>();
        List<String> names = new ArrayList<>();
        for(Layer layer : this.layers)
            names.add(layer.name());
        names.add(FULL_FOLDER);
        for(String name : names) {
            List<File> layerFolders = new ArrayList<>();
            for(String folder : folders)
                layerFolders.add(new File(new File(this.culturesFolder, folder), name));
            layerFolders.add(new File(this.partsFolder, name));
            for(File layerFolder : layerFolders) {
                File[] subfolders = layerFolder.listFiles(File::isDirectory);
                if(subfolders == null)
                    continue;
                for(File sub : subfolders)
                    if(!isGenderFolder(sub.getName()) && !pngsIn(sub, gender).isEmpty())
                        found.add(sub.getName().toLowerCase());
            }
        }
        return new ArrayList<>(found);
    }

    // male/ and female/ hold parts of a gender; any other subfolder is a category.
    private static boolean isGenderFolder(String name) {
        return name.equalsIgnoreCase("male") || name.equalsIgnoreCase("female");
    }

    // The PNGs in the gender's subfolder and directly in the folder.
    private static List<File> pngsIn(File layerFolder, String gender) {
        List<File> files = new ArrayList<>();
        files.addAll(pngs(new File(layerFolder, gender)));
        files.addAll(pngs(layerFolder));
        return files;
    }

    private static List<File> pngs(File folder) {
        File[] files = folder.listFiles((dir, name) -> name.toLowerCase().endsWith(".png"));
        if(files == null)
            return List.of();
        Arrays.sort(files);
        return Arrays.asList(files);
    }

    // The part's path from the skins folder, e.g. "cultures/roman/torso/male/tunic.png".
    private String label(File file) {
        File skins = this.partsFolder.getParentFile();
        String path = skins.toPath().relativize(file.toPath()).toString();
        return path.replace(File.separatorChar, '/');
    }
}
