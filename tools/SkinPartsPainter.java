import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.*;

/**
 * Paints new skins from scratch, to add variety to the skins cut into parts by SkinPartsGenerator
 * (see src/skins/README.txt):
 *
 *   bodies   a person with no clothes: skin tone, face (eyes, brows, mouth, beard...) and a hairstyle on
 *            both layers of the head, painted for each culture with its skin tones (CULTURE_TONES).
 *            Dwarf men always have big beards (some braided), dwarf women braids or buns.
 *            About a quarter of women wear the hair of a reference skin from tools/hair/female/ (hair
 *            bases: skins with only hair), recoloured to their hair colour or in its own colours.
 *            Cultures can also share bodies with the "body" property in cultures.yml.
 *   clothes  everyday clothes of a culture and nothing else (no face): medieval tunics, dresses and aprons,
 *            modern shirts and jeans, Arab thobes and abayas, Roman tunics and stolas, Japanese kimonos,
 *            dwarven tunics with chainmail, big belts, aprons and heavy boots, Greek chitons and himations,
 *            and kurtas, turbans, saris and salwar kameez (greek), American Indian buckskin, beadwork,
 *            breechcloths, moccasins and blankets (indian), Viking tunics, furs and apron dresses with
 *            oval brooches, Celtic and Scottish kilts, plaids and tartan shawls (breizhat).
 *            Bare skin (hands, neck, legs under a skirt) is left transparent. Only Arab clothes cover the
 *            head (keffiyehs and hijabs), on some of them. They're "citizen" clothes.
 *
 * Every skin is drawn for its gender's arm model (classic for male, slim for female, as in layers.yml).
 * The same seed paints the same skins.
 *
 * Usage (tools/skin_manager.py runs it, then files the skins among the source skins, tagged "generated"):
 *   java tools/SkinPartsPainter.java <output folder> [bodies per culture and gender] [clothes per culture and gender]
 *        [seed] [previews folder] [cultures, e.g. dwarf or medieval,roman; all if left out]
 * Each culture is painted with its own random numbers from the seed, so painting one culture alone paints
 * the same skins as painting it with the others.
 * Output, in the output folder (emptied first):
 *   <n>.png and manifest.tsv, one line per skin: file, culture, category, gender, and how to cut it
 *   (body-only for bodies, clothes-only for clothes: SkinPartsGenerator keeps them whole).
 *   Previews (bodies, and each culture's clothes on bodies) go to the previews folder as painted_*.png.
 */
public class SkinPartsPainter {

    static final int SIZE = 64;
    static final List<String> THEMES = List.of("medieval", "modern", "arab", "roman", "japan", "dwarf",
            "greek", "indian", "vikinn", "breizhat");
    static final List<String> GENDERS = List.of("male", "female");
    // The skin tones of each culture's bodies: the palest and darkest index in Bodies.SKIN_TONES.
    static final Map<String, int[]> CULTURE_TONES = Map.of(
            "medieval", new int[] {0, 3}, "modern", new int[] {0, 10}, "arab", new int[] {5, 8},
            "roman", new int[] {3, 7}, "japan", new int[] {2, 5}, "dwarf", new int[] {1, 5},
            "greek", new int[] {2, 6}, "indian", new int[] {4, 7}, "vikinn", new int[] {0, 2}, "breizhat", new int[] {0, 3});

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("Usage: java tools/SkinPartsPainter.java <output folder> [bodies] [clothes] [seed] [previews folder] [cultures]");
            System.exit(1);
        }
        File out = new File(args[0]);
        int bodies = args.length > 1 ? Integer.parseInt(args[1]) : 12;
        int clothes = args.length > 2 ? Integer.parseInt(args[2]) : 24;
        long seed = args.length > 3 ? Long.parseLong(args[3]) : 1234;
        File previews = args.length > 4 ? new File(args[4]) : new File(out, "previews");
        List<String> cultures = new ArrayList<>();
        if (args.length > 5 && !args[5].isBlank() && !args[5].equalsIgnoreCase("all")) {
            for (String culture : args[5].toLowerCase().split("[,\\s]+"))
                if (THEMES.contains(culture)) cultures.add(culture);
                else System.out.println("Unknown culture, left out: " + culture + " (cultures: " + String.join(", ", THEMES) + ")");
        }
        else cultures.addAll(THEMES);

        deleteRecursively(out);
        out.mkdirs();
        previews.mkdirs();
        // The previews of the cultures painted again (and those of older versions, per gender only).
        File[] oldPreviews = previews.listFiles((dir, name) -> name.startsWith("painted_") && (name.matches("painted_bodies_(male|female)\\.png")
                || cultures.stream().anyMatch(c -> name.startsWith("painted_" + c + "_") || name.startsWith("painted_bodies_" + c + "_"))));
        if (oldPreviews != null)
            for (File f : oldPreviews) f.delete();
        List<String> manifest = new ArrayList<>();

        int number = 0;
        for (String culture : cultures) {
            Random random = new Random(seed ^ culture.hashCode());
            int[] tones = CULTURE_TONES.get(culture);
            for (String gender : GENDERS) {
                boolean female = gender.equals("female");
                List<BufferedImage> people = new ArrayList<>();
                for (int i = 0; i < bodies; i++) {
                    BufferedImage body = Bodies.paint(female, new Random(random.nextLong()), tones[0], tones[1], culture);
                    people.add(body);
                    String name = (++number) + ".png";
                    write(body, new File(out, name));
                    manifest.add(name + "\t" + culture + "\tcitizen\t" + gender + "\tbody-only");
                }
                writeSheet(people, List.of(), new File(previews, "painted_bodies_" + culture + "_" + gender + ".png"), female, random);

                List<BufferedImage> outfits = new ArrayList<>();
                for (int i = 0; i < clothes; i++) {
                    BufferedImage part = Outfits.paint(culture, female, new Random(random.nextLong()));
                    outfits.add(part);
                    String name = (++number) + ".png";
                    write(part, new File(out, name));
                    manifest.add(name + "\t" + culture + "\tcitizen\t" + gender + "\tclothes-only");
                }
                writeSheet(people, outfits, new File(previews, "painted_" + culture + "_" + gender + ".png"), female, random);
            }
        }
        java.nio.file.Files.write(new File(out, "manifest.tsv").toPath(), manifest, java.nio.charset.StandardCharsets.UTF_8);
        System.out.println("Painted " + bodies + " bodies and " + clothes + " clothes per culture and gender, for "
                + String.join(", ", cultures) + ", to " + out);
    }

    // ---- Colours ----

    static int rgb(int r, int g, int b) {
        return 0xFF000000 | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
    }

    static int clamp(int v) { return Math.max(0, Math.min(255, v)); }
    static int r(int c) { return (c >> 16) & 255; }
    static int g(int c) { return (c >> 8) & 255; }
    static int b(int c) { return c & 255; }

    static int mul(int c, double f) {
        return rgb((int) Math.round(r(c) * f), (int) Math.round(g(c) * f), (int) Math.round(b(c) * f));
    }

    static int mix(int a, int b, double t) {
        return rgb((int) Math.round(r(a) + (r(b) - r(a)) * t), (int) Math.round(g(a) + (g(b) - g(a)) * t),
                (int) Math.round(b(a) + (b(b) - b(a)) * t));
    }

    // The colour, a little lighter or darker at random, so flat areas look like cloth or skin.
    static int jitter(int c, double amount, Random random) {
        return mul(c, 1 + (random.nextDouble() * 2 - 1) * amount);
    }

    static int hex(int rgb) { return 0xFF000000 | rgb; }

    static <T> T pick(Random random, List<T> list) { return list.get(random.nextInt(list.size())); }

    static boolean chance(Random random, double p) { return random.nextDouble() < p; }

    // ---- Skin layout ----

    // A box of the model on the skin: its area starts at (u, v); it is w wide, h high and d deep.
    // Its four sides are side by side on the skin, in a ring: right, front, left, back.
    record Box(int u, int v, int w, int h, int d) {
        int ring() { return 2 * (w + d); }
    }

    static final int RIGHT = 0, FRONT = 1, LEFT = 2, BACK = 3, TOP = 4, BOTTOM = 5;

    static final Box HEAD = new Box(0, 0, 8, 8, 8), HAT = new Box(32, 0, 8, 8, 8);
    static final Box BODY = new Box(16, 16, 8, 12, 4), JACKET = new Box(16, 32, 8, 12, 4);
    static final Box RLEG = new Box(0, 16, 4, 12, 4), RPANTS = new Box(0, 32, 4, 12, 4);
    static final Box LLEG = new Box(16, 48, 4, 12, 4), LPANTS = new Box(0, 48, 4, 12, 4);

    static Box rightArm(int aw) { return new Box(40, 16, aw, 12, 4); }
    static Box rightSleeve(int aw) { return new Box(40, 32, aw, 12, 4); }
    static Box leftArm(int aw) { return new Box(32, 48, aw, 12, 4); }
    static Box leftSleeve(int aw) { return new Box(48, 48, aw, 12, 4); }

    // The colour of a pixel of a box, or 0 to leave it as it is.
    // col goes from the box's right to its left seen from the front (on the back, from its left to its
    // right, as on the skin); row goes down. On the top and bottom, row goes from the back to the front.
    interface Paint { int at(int side, int col, int row, int width); }

    // A new colour for a pixel already painted (argb), or 0 to clear it.
    interface Recolor { int at(int side, int col, int row, int argb); }

    static final class Canvas {
        final BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        final boolean slim;
        final Random random;

        Canvas(boolean slim, Random random) {
            this.slim = slim;
            this.random = random;
        }

        int aw() { return slim ? 3 : 4; }
        List<Box> arms() { return List.of(rightArm(aw()), leftArm(aw())); }
        List<Box> sleeves() { return List.of(rightSleeve(aw()), leftSleeve(aw())); }

        void set(int x, int y, int c) {
            if ((c >>> 24) != 0) image.setRGB(x, y, c);
        }

        // Paints the sides of a box, from row r0 to row r1 (included).
        // Changes the pixels already painted on the sides of a box (0 clears one).
        void recolor(Box b, int r0, int r1, Recolor f) {
            for (int row = Math.max(0, r0); row <= Math.min(b.h() - 1, r1); row++)
                for (int s = 0; s < b.ring(); s++) {
                    int side, col;
                    if (s < b.d()) { side = RIGHT; col = s; }
                    else if (s < b.d() + b.w()) { side = FRONT; col = s - b.d(); }
                    else if (s < 2 * b.d() + b.w()) { side = LEFT; col = s - b.d() - b.w(); }
                    else { side = BACK; col = s - 2 * b.d() - b.w(); }
                    int x = b.u() + s, y = b.v() + b.d() + row, p = image.getRGB(x, y);
                    if ((p >>> 24) != 0) image.setRGB(x, y, f.at(side, col, row, p));
                }
        }

        // Changes the pixels already painted on the top of a box (0 clears one).
        void recolorTop(Box b, Recolor f) {
            for (int row = 0; row < b.d(); row++)
                for (int col = 0; col < b.w(); col++) {
                    int x = b.u() + b.d() + col, y = b.v() + row, p = image.getRGB(x, y);
                    if ((p >>> 24) != 0) image.setRGB(x, y, f.at(TOP, col, row, p));
                }
        }

        void sides(Box b, int r0, int r1, Paint p) {
            for (int row = Math.max(0, r0); row <= Math.min(b.h() - 1, r1); row++)
                for (int s = 0; s < b.ring(); s++) {
                    int side, col, width;
                    if (s < b.d()) { side = RIGHT; col = s; width = b.d(); }
                    else if (s < b.d() + b.w()) { side = FRONT; col = s - b.d(); width = b.w(); }
                    else if (s < 2 * b.d() + b.w()) { side = LEFT; col = s - b.d() - b.w(); width = b.d(); }
                    else { side = BACK; col = s - 2 * b.d() - b.w(); width = b.w(); }
                    set(b.u() + s, b.v() + b.d() + row, p.at(side, col, row, width));
                }
        }

        void top(Box b, Paint p) {
            for (int row = 0; row < b.d(); row++)
                for (int col = 0; col < b.w(); col++)
                    set(b.u() + b.d() + col, b.v() + row, p.at(TOP, col, row, b.w()));
        }

        void bottom(Box b, Paint p) {
            for (int row = 0; row < b.d(); row++)
                for (int col = 0; col < b.w(); col++)
                    set(b.u() + b.d() + b.w() + col, b.v() + row, p.at(BOTTOM, col, row, b.w()));
        }

        // Paints a box from row r0 to r1, with its top if r0 is the first row and its bottom if r1 is the last.
        void wrap(Box b, int r0, int r1, Paint p) {
            sides(b, r0, r1, p);
            if (r0 <= 0) top(b, p);
            if (r1 >= b.h() - 1) bottom(b, p);
        }

        // Sets one pixel of a side of a box.
        void at(Box b, int side, int col, int row, int c) {
            int x = switch (side) {
                case RIGHT -> col;
                case FRONT -> b.d() + col;
                case LEFT -> b.d() + b.w() + col;
                default -> 2 * b.d() + b.w() + col;
            };
            set(b.u() + x, b.v() + b.d() + row, c);
        }
    }

    // ---- Bodies: skin, face and hair ----

    static final class Bodies {

        static final int[] SKIN_TONES = {
                0xF4D6BE, 0xECC4A6, 0xE0B28E, 0xD4A27E, 0xC69070, 0xB88260,
                0xA87250, 0x946244, 0x7E5238, 0x68422C, 0x553624 };

        // Hair colours, and how often they are picked for the palest (first number) and darkest skins.
        static final int[][] HAIR_COLOURS = {
                {0x231E1E, 12, 55}, {0x3C2A1E, 22, 30}, {0x5A3C26, 20, 10}, {0x7A5636, 12, 3},
                {0x9C7A4E, 8, 1}, {0xC8A468, 7, 1}, {0xE0CC9C, 2, 0}, {0x7A3220, 5, 1}, {0xA85428, 5, 0} };

        static final int[][] EYE_COLOURS = {
                {0x5A3C28, 30, 50}, {0x32231A, 15, 45}, {0x4A72AA, 20, 1}, {0x56845A, 12, 1},
                {0x7A6034, 13, 3}, {0x6E7884, 10, 0} };

        static final int WHITE = hex(0xEDEDEA);

        // A hairstyle: how many rows of the head each column of hair covers, on the base layer (front, sides
        // from the face to the back, back) and on the outer layer (0 = none). top: 0 hair, 1 balding, 2 bald.
        record Style(String name, int[] front, int[] side, int back, int[] hatFront, int[] hatSide, int hatBack,
                     boolean hatTop, int top, double holes, int extra, boolean thin) {}

        static final int NO_EXTRA = 0, TAIL = 1, BUN = 2, BRAID = 3;
        // Hair longer than the head, on the outer layer of the body (drawn over the clothes by the plugin):
        // down the back, one braid down the back, two braids over the chest, a long ponytail.
        static final int LONG_BACK = 4, BACK_BRAID = 5, FRONT_BRAIDS = 6, LONG_TAIL = 7;
        // Barber's work: sides fading into the skin (all the way up, or only at the bottom), shaved sides
        // under long hair, volume at the front (pompadour, quiff), combed back, combed over a bald top,
        // a long back (mullet), layered ends down the back, a part in the middle or on the side.
        static final int FADE = 8, TAPER = 9, UNDERCUT = 10, POMPADOUR = 11, QUIFF = 12, SLICK = 13, COMBOVER = 14,
                MULLET = 15, LAYERS = 16, PART_MIDDLE = 17, PART_SIDE = 18;
        // Very long hair down to the knees, one thick braid over a shoulder down to the leg, twin tails,
        // long waves with lighter ends.
        static final int VERY_LONG = 19, SIDE_BRAID = 20, TWIN_TAILS = 21, OMBRE_LONG = 22;
        // Ponytails (high on the crown, low at the nape, over one shoulder), a braid on one side, buns (low
        // at the nape, two on top, one on the crown), wavy locks with a pointed back.
        static final int HIGH_PONYTAIL = 23, LOW_PONYTAIL = 24, SIDE_PONYTAIL = 25, ONE_BRAID = 26,
                LOW_BUN = 27, SPACE_BUNS = 28, TOP_KNOT = 29, CURLY_LOCKS = 30;
        static final int[] ZERO = new int[8];

        static int[] a(int... v) { return v; }
        static int[] all(int v) { int[] x = new int[8]; Arrays.fill(x, v); return x; }

        // Whether a style is long: hair down to the bottom of the head all around, or past it.
        static boolean isLong(Style style) {
            return (style.back() >= 8 && style.hatBack() >= 7)
                    || List.of(LONG_BACK, LAYERS, BACK_BRAID, FRONT_BRAIDS, LONG_TAIL, VERY_LONG, SIDE_BRAID, TWIN_TAILS, OMBRE_LONG,
                               HIGH_PONYTAIL, LOW_PONYTAIL, SIDE_PONYTAIL, ONE_BRAID, CURLY_LOCKS).contains(style.extra());
        }

        // Whether a style is worn up: buns and knots.
        static boolean isUpdo(Style style) {
            return List.of(BUN, LOW_BUN, SPACE_BUNS, TOP_KNOT).contains(style.extra());
        }

        static final List<Style> MALE_STYLES = List.of(
                new Style("buzz cut", all(1), a(3, 2, 2, 2, 3, 3, 3, 3), 4, ZERO, ZERO, 0, false, 0, 0, NO_EXTRA, true),
                new Style("crew cut", all(1), a(3, 2, 2, 2, 3, 3, 3, 3), 4, a(0, 1, 1, 1, 1, 1, 1, 0), ZERO, 0, true, 0, 0, TAPER, false),
                new Style("fade", a(2, 1, 1, 1, 1, 1, 1, 2), all(6), 7, all(1), ZERO, 0, true, 0, 0, FADE, false),
                new Style("taper fade", a(2, 2, 1, 1, 1, 1, 2, 2), all(6), 7, all(1), all(1), 1, true, 0, 0, TAPER, false),
                new Style("undercut", all(2), all(6), 7, all(2), ZERO, 0, true, 0, 0, UNDERCUT, false),
                new Style("french crop", all(2), a(4, 3, 3, 3, 4, 4, 4, 4), 5, all(1), all(1), 1, true, 0, 0, TAPER, false),
                new Style("textured crop", a(2, 3, 2, 2, 3, 2, 3, 2), a(4, 3, 3, 3, 4, 4, 4, 4), 5, a(1, 2, 1, 2, 1, 2, 1, 1), all(1), 1, true, 0, 0.25, TAPER, false),
                new Style("slick back", all(1), a(3, 3, 3, 4, 4, 4, 5, 5), 6, ZERO, ZERO, 0, false, 0, 0, SLICK, false),
                new Style("side part", a(2, 2, 2, 2, 1, 1, 1, 2), a(4, 3, 3, 3, 4, 4, 5, 5), 6, a(1, 1, 1, 1, 0, 0, 0, 1), all(1), 1, true, 0, 0, PART_SIDE, false),
                new Style("middle part", a(3, 2, 2, 1, 1, 2, 2, 3), a(5, 4, 4, 5, 5, 6, 6, 6), 7, a(1, 1, 1, 0, 0, 1, 1, 1), a(1, 1, 2, 2, 2, 2, 2, 2), 2, true, 0, 0, PART_MIDDLE, false),
                new Style("pompadour", all(1), a(3, 3, 3, 3, 4, 4, 4, 4), 5, all(2), all(1), 1, true, 0, 0, POMPADOUR, false),
                new Style("quiff", all(1), a(3, 3, 3, 3, 4, 4, 4, 4), 5, a(0, 1, 2, 2, 2, 2, 1, 0), ZERO, 0, true, 0, 0, QUIFF, false),
                new Style("mullet", a(2, 1, 1, 1, 1, 1, 1, 2), a(3, 3, 4, 5, 6, 7, 8, 8), 8, all(1), a(0, 0, 0, 2, 4, 6, 8, 8), 8, true, 0, 0, MULLET, false),
                new Style("caesar cut", all(2), a(3, 3, 3, 3, 4, 4, 4, 4), 5, all(1), all(1), 1, true, 0, 0, NO_EXTRA, false),
                new Style("comb over", a(1, 1, 0, 0, 0, 0, 0, 0), a(3, 3, 3, 4, 4, 4, 4, 4), 5, ZERO, ZERO, 0, false, 1, 0, COMBOVER, false),
                new Style("short", a(2, 1, 1, 1, 1, 1, 1, 2), a(4, 3, 3, 3, 4, 4, 4, 4), 5, all(1), all(1), 1, true, 0, 0, NO_EXTRA, false),
                new Style("fringe", a(3, 2, 2, 2, 2, 2, 2, 3), a(4, 3, 3, 4, 4, 5, 5, 5), 6, all(2), all(1), 2, true, 0, 0, NO_EXTRA, false),
                new Style("medium", a(4, 3, 2, 2, 2, 2, 3, 4), a(6, 5, 5, 5, 6, 6, 7, 7), 7, all(1), a(3, 3, 4, 4, 4, 4, 5, 5), 6, true, 0, 0, NO_EXTRA, false),
                new Style("long", a(7, 2, 2, 1, 1, 2, 2, 7), all(8), 8, a(7, 1, 0, 0, 0, 0, 1, 7), all(8), 8, true, 0, 0, NO_EXTRA, false),
                new Style("balding", ZERO, a(3, 3, 3, 4, 4, 4, 4, 4), 5, ZERO, ZERO, 0, false, 1, 0, NO_EXTRA, false),
                new Style("bald", ZERO, ZERO, 0, ZERO, ZERO, 0, false, 2, 0, NO_EXTRA, false),
                new Style("ponytail", all(1), a(4, 3, 3, 4, 4, 5, 5, 6), 8, ZERO, ZERO, 0, true, 0, 0, TAIL, false),
                new Style("curly", all(2), a(4, 4, 4, 5, 5, 5, 6, 6), 7, all(2), a(4, 4, 5, 5, 5, 5, 6, 6), 7, true, 0, 0.18, NO_EXTRA, false));

        static final List<Style> FEMALE_STYLES = List.of(
                new Style("long", a(7, 3, 2, 2, 2, 2, 3, 7), all(8), 8, a(7, 1, 1, 0, 0, 1, 1, 7), all(8), 8, true, 0, 0, NO_EXTRA, false),
                new Style("long layers", a(7, 3, 2, 2, 2, 2, 3, 7), all(8), 8, a(7, 2, 1, 0, 0, 1, 2, 7), all(8), 8, true, 0, 0.05, LAYERS, false),
                new Style("bob cut", a(6, 3, 2, 2, 2, 2, 3, 6), all(6), 6, a(6, 1, 1, 1, 1, 1, 1, 6), all(6), 6, true, 0, 0, NO_EXTRA, false),
                new Style("pixie cut", a(3, 3, 2, 2, 2, 2, 3, 3), a(4, 3, 3, 4, 4, 5, 5, 5), 6, all(1), ZERO, 0, true, 0, 0, TAPER, false),
                new Style("butterfly cut", a(7, 4, 3, 2, 2, 3, 4, 7), all(8), 8, a(6, 3, 1, 0, 0, 1, 3, 6), all(8), 8, true, 0, 0.05, LAYERS, false),
                new Style("wolf cut", a(4, 3, 3, 3, 3, 3, 3, 4), a(6, 5, 5, 6, 6, 7, 7, 8), 8, all(2), a(4, 4, 5, 5, 6, 6, 7, 7), 8, true, 0, 0.2, MULLET, false),
                new Style("shag cut", a(6, 3, 3, 3, 3, 3, 3, 6), all(7), 7, a(6, 2, 2, 2, 2, 2, 2, 6), all(7), 7, true, 0, 0.2, NO_EXTRA, false),
                new Style("blunt cut", a(7, 1, 1, 1, 1, 1, 1, 7), all(8), 8, a(7, 0, 0, 0, 0, 0, 0, 7), all(8), 8, true, 0, 0, NO_EXTRA, false),
                new Style("curtain bangs", a(7, 4, 3, 2, 2, 3, 4, 7), all(8), 8, a(7, 3, 2, 0, 0, 2, 3, 7), all(8), 8, true, 0, 0, PART_MIDDLE, false),
                new Style("side part", a(7, 3, 3, 3, 2, 1, 2, 7), all(8), 8, a(7, 3, 2, 2, 1, 0, 1, 7), all(8), 8, true, 0, 0, PART_SIDE, false),
                new Style("middle part", a(7, 3, 2, 1, 1, 2, 3, 7), all(8), 8, a(7, 2, 1, 0, 0, 1, 2, 7), all(8), 8, true, 0, 0, PART_MIDDLE, false),
                new Style("lob", a(7, 2, 2, 1, 1, 2, 2, 7), all(7), 7, a(7, 1, 0, 0, 0, 0, 1, 7), all(7), 7, true, 0, 0, NO_EXTRA, false),
                new Style("mullet", a(3, 2, 2, 2, 2, 2, 2, 3), a(4, 4, 5, 6, 7, 8, 8, 8), 8, all(1), a(0, 0, 2, 4, 6, 8, 8, 8), 8, true, 0, 0, MULLET, false),
                new Style("long bangs", a(7, 3, 3, 3, 3, 3, 3, 7), all(8), 8, a(7, 2, 2, 2, 2, 2, 2, 7), all(8), 8, true, 0, 0, NO_EXTRA, false),
                new Style("bun", a(3, 2, 1, 1, 1, 1, 2, 3), a(4, 3, 3, 4, 4, 5, 5, 5), 7, ZERO, ZERO, 0, true, 0, 0, BUN, false),
                new Style("ponytail", a(3, 2, 1, 1, 1, 1, 2, 3), a(4, 3, 3, 4, 4, 5, 5, 6), 8, ZERO, ZERO, 0, true, 0, 0, TAIL, false),
                new Style("braid", a(4, 2, 1, 1, 1, 1, 2, 4), a(6, 5, 5, 6, 6, 7, 7, 7), 8, ZERO, ZERO, 0, true, 0, 0, BRAID, false),
                new Style("curly", a(7, 3, 2, 2, 2, 2, 3, 7), all(8), 8, a(7, 2, 2, 2, 2, 2, 2, 7), all(8), 8, true, 0, 0.15, NO_EXTRA, false),
                new Style("waist length", a(7, 3, 2, 2, 2, 2, 3, 7), all(8), 8, a(7, 1, 1, 0, 0, 1, 1, 7), all(8), 8, true, 0, 0, LONG_BACK, false),
                new Style("side-swept", a(7, 4, 3, 3, 2, 1, 2, 7), all(8), 8, a(7, 3, 2, 1, 0, 0, 1, 7), all(8), 8, true, 0, 0, LONG_BACK, false),
                new Style("long wavy", a(7, 3, 2, 2, 2, 2, 3, 7), all(8), 8, a(7, 2, 2, 1, 1, 2, 2, 7), all(8), 8, true, 0, 0.1, LONG_BACK, false),
                new Style("long braid", a(4, 2, 1, 1, 1, 1, 2, 4), a(6, 5, 5, 6, 6, 7, 7, 7), 8, ZERO, ZERO, 0, true, 0, 0, BACK_BRAID, false),
                new Style("two braids", a(5, 2, 1, 1, 1, 1, 2, 5), all(7), 8, ZERO, a(0, 0, 0, 0, 0, 0, 0, 0), 0, true, 0, 0, FRONT_BRAIDS, false),
                new Style("long ponytail", a(3, 2, 1, 1, 1, 1, 2, 3), a(4, 3, 3, 4, 4, 5, 5, 6), 8, ZERO, ZERO, 0, true, 0, 0, LONG_TAIL, false),
                new Style("knee length", a(7, 3, 2, 2, 2, 2, 3, 7), all(8), 8, a(7, 2, 1, 0, 0, 1, 2, 7), all(8), 8, true, 0, 0, VERY_LONG, false),
                new Style("knee length bangs", a(7, 3, 3, 3, 3, 3, 3, 7), all(8), 8, a(7, 3, 2, 2, 2, 2, 3, 7), all(8), 8, true, 0, 0, VERY_LONG, false),
                new Style("big side braid", a(5, 2, 1, 1, 1, 1, 2, 5), a(6, 5, 5, 6, 6, 7, 7, 7), 8, ZERO, ZERO, 0, true, 0, 0, SIDE_BRAID, false),
                new Style("twin tails", a(3, 2, 2, 2, 2, 2, 2, 3), a(4, 3, 3, 4, 4, 5, 5, 6), 7, all(1), ZERO, 0, true, 0, 0, TWIN_TAILS, false),
                new Style("ombre waves", a(7, 3, 2, 2, 2, 2, 3, 7), all(8), 8, a(7, 2, 2, 1, 1, 2, 2, 7), all(8), 8, true, 0, 0.08, OMBRE_LONG, false),
                new Style("high ponytail", a(3, 2, 2, 2, 2, 2, 2, 3), a(4, 3, 3, 3, 4, 4, 4, 4), 6, ZERO, ZERO, 0, true, 0, 0, HIGH_PONYTAIL, false),
                new Style("low ponytail", a(3, 2, 1, 1, 1, 1, 2, 3), a(4, 3, 3, 4, 4, 5, 5, 6), 8, ZERO, ZERO, 0, true, 0, 0, LOW_PONYTAIL, false),
                new Style("side ponytail", a(4, 2, 1, 1, 1, 1, 2, 4), a(4, 3, 3, 4, 4, 5, 5, 5), 7, ZERO, ZERO, 0, true, 0, 0, SIDE_PONYTAIL, false),
                new Style("one-sided braid", a(5, 2, 1, 1, 1, 1, 2, 3), a(5, 4, 4, 5, 5, 6, 6, 6), 7, ZERO, ZERO, 0, true, 0, 0, ONE_BRAID, false),
                new Style("low bun", a(3, 2, 1, 1, 1, 1, 2, 3), a(4, 3, 3, 4, 4, 5, 5, 6), 7, ZERO, ZERO, 0, true, 0, 0, LOW_BUN, false),
                new Style("space buns", a(3, 2, 2, 2, 2, 2, 2, 3), a(4, 3, 3, 4, 4, 5, 5, 5), 6, ZERO, ZERO, 0, false, 0, 0, SPACE_BUNS, false),
                new Style("top knot", a(2, 1, 1, 1, 1, 1, 1, 2), a(4, 3, 3, 3, 4, 4, 4, 4), 6, ZERO, ZERO, 0, false, 0, 0, TOP_KNOT, false),
                new Style("curly locks", a(7, 3, 2, 2, 2, 2, 3, 7), all(8), 8, a(7, 2, 1, 0, 0, 1, 2, 7), all(8), 8, true, 0, 0.08, CURLY_LOCKS, false));

        // The skin tone (index in SKIN_TONES) of the last body painted.
        static int lastTone;

        // Hair bases of tools/hair/female/: skins with only hair (and sometimes eyes), drawn by others.
        static final class ReferenceHair {
            private static List<BufferedImage> female;

            static List<BufferedImage> female() {
                if (female == null) {
                    female = new ArrayList<>();
                    File[] files = new File(System.getProperty("hair.folder", "tools/hair") + "/female")
                            .listFiles((dir, name) -> name.toLowerCase().endsWith(".png"));
                    if (files != null) {
                        Arrays.sort(files);
                        for (File file : files) {
                            try {
                                BufferedImage image = javax.imageio.ImageIO.read(file);
                                if (image != null && image.getWidth() == SIZE && image.getHeight() == SIZE) {
                                    BufferedImage argb = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
                                    argb.createGraphics().drawImage(image, 0, 0, null);
                                    female.add(argb);
                                }
                            }
                            catch (IOException e) {
                                System.out.println("Could not read the hair " + file + ": " + e.getMessage());
                            }
                        }
                    }
                }
                return female;
            }

            // Puts a reference's hair on the body: the head as it is (without the middle of the face, where
            // a base may have eyes), and the hair it has on the base layer of the body, arms and legs on the
            // outer layer instead, so it shows over the clothes. Recoloured, the hair takes the body's hair
            // colour and keeps its shading; otherwise it keeps its own colours (gradients...).
            static void apply(Canvas c, BufferedImage reference, int hair, boolean recolour) {
                double average = 0;
                int count = 0;
                for (int y = 0; y < SIZE; y++)
                    for (int x = 0; x < SIZE; x++) {
                        int p = reference.getRGB(x, y);
                        if ((p >>> 24) == 0) continue;
                        average += luminance(p);
                        count++;
                    }
                average = count == 0 ? 1 : Math.max(1, average / count);
                boolean armsMatch = isSlim(reference) == c.slim;
                for (int y = 0; y < SIZE; y++)
                    for (int x = 0; x < SIZE; x++) {
                        int p = reference.getRGB(x, y);
                        if ((p >>> 24) == 0) continue;
                        int lx = x % 32;
                        if (y < 16 && lx >= 9 && lx <= 14 && y >= 11) continue;   // the middle of the face
                        if (!armsMatch && isArm(x, y)) continue;                  // drawn for the other arm model
                        int colour = recolour ? mul(hair, luminance(p) / average) : p;
                        int[] to = (y >= 16) ? toOuterLayer(x, y) : new int[] {x, y};
                        if (to == null) continue;
                        // The reference's own outer layer wins over its base layer moved there.
                        if ((to[0] != x || to[1] != y) && (reference.getRGB(to[0], to[1]) >>> 24) != 0) continue;
                        c.image.setRGB(to[0], to[1], colour | 0xFF000000);
                    }
            }

            static double luminance(int p) {
                return 0.3 * r(p) + 0.59 * g(p) + 0.11 * b(p);
            }

            // Slim skins leave the 4th column of the right arm's front and back faces empty.
            static boolean isSlim(BufferedImage image) {
                for (int y = 20; y < 32; y++)
                    for (int x = 54; x < 56; x++)
                        if ((image.getRGB(x, y) >>> 24) != 0) return false;
                return true;
            }

            static boolean isArm(int x, int y) {
                return (x >= 40 && x < 56 && y >= 16 && y < 48) || (x >= 32 && x < 64 && y >= 48);
            }

            // The pixel of the outer layer over a body, arm or leg pixel of the base layer (itself if it's
            // already on the outer layer), or null.
            static int[] toOuterLayer(int x, int y) {
                if (y >= 16 && y < 32 && x < 56) return new int[] {x, y + 16};   // right leg, body, right arm
                if (y >= 48 && x >= 16 && x < 32) return new int[] {x - 16, y};   // left leg
                if (y >= 48 && x >= 32 && x < 48) return new int[] {x + 16, y};   // left arm
                return new int[] {x, y};
            }
        }

        // Dwarves' hair: ginger, auburn, browns, black and blond, ginger more often.
        static final List<Integer> DWARF_HAIR = List.of(0xA85428, 0xA85428, 0x7A3220, 0x5A3C26, 0x3C2A1E, 0x231E1E, 0x9C7A4E, 0xC8A468);
        static final List<String> DWARF_FEMALE_STYLES = List.of("braid", "braid", "bun", "ponytail", "long", "curly");

        // A body with a skin tone between these indexes of SKIN_TONES (a dwarf: big beard or braids).
        static BufferedImage paint(boolean female, Random random, int minTone, int maxTone, String culture) {
            boolean dwarf = culture.equals("dwarf");
            Canvas c = new Canvas(female, random);
            int toneIndex = minTone + random.nextInt(Math.max(1, maxTone - minTone + 1));
            lastTone = toneIndex;
            double darkness = toneIndex / (double) (SKIN_TONES.length - 1);
            int skin = hex(SKIN_TONES[toneIndex]);
            if (dwarf) skin = mix(skin, hex(0xD07860), 0.12);   // ruddy cheeks and nose of the mountains
            boolean old = chance(random, female ? 0.1 : (dwarf ? 0.25 : 0.15));
            int young = dwarf ? hex(pick(random, DWARF_HAIR)) : weighted(random, HAIR_COLOURS, darkness);
            int hair = old ? oldHair(random, young) : young;
            Style style = pick(random, female ? FEMALE_STYLES : MALE_STYLES);
            if (culture.equals("indian")) {
                // American Indians: black or very dark hair, long or braided.
                hair = old ? oldHair(random, hex(0x231E1E)) : hex(pick(random, List.of(0x1E1A1A, 0x231E1E, 0x231E1E, 0x2A2420, 0x3C2A1E)));
                List<String> wanted = female ? List.of("two braids", "long", "long braid", "middle part", "knee length", "waist length")
                        : List.of("long", "long", "ponytail", "middle part", "medium");
                String name = pick(random, wanted);
                style = (female ? FEMALE_STYLES : MALE_STYLES).stream().filter(st -> st.name().equals(name)).findFirst().orElse(style);
            }
            else if (female && !dwarf) {
                // Long hair for most women.
                boolean elaborate = chance(random, 0.8);
                List<Style> pool = FEMALE_STYLES.stream().filter(st -> (isLong(st) || isUpdo(st)) == elaborate).toList();
                if (!pool.isEmpty()) style = pick(random, pool);
            }
            if (dwarf && female) {
                String wanted = pick(random, DWARF_FEMALE_STYLES);
                style = FEMALE_STYLES.stream().filter(st -> st.name().equals(wanted)).findFirst().orElse(style);
            }

            paintSkin(c, skin);
            // Japanese faces only have eyes 1 pixel high.
            paintFace(c, skin, hair, female, old, darkness, !culture.equals("japan"));
            // Some women wear the hair of a reference skin instead of a painted style.
            List<BufferedImage> references = ReferenceHair.female();
            if (female && !dwarf && !references.isEmpty() && chance(random, 0.25)) {
                ReferenceHair.apply(c, pick(random, references), hair, chance(random, 0.5));
                return c.image;
            }
            paintHair(c, style, hair, skin);
            // Long styles that stop at the head go on past it: down the back, and some over the chest.
            if (female && isLong(style) && (style.extra() == NO_EXTRA || style.extra() == PART_MIDDLE || style.extra() == PART_SIDE))
                longHair(c, style.thin() ? mix(hair, skin, 0.35) : hair, 3 + random.nextInt(8),
                        chance(random, 0.5) ? 2 + random.nextInt(6) : 0, random);
            // Some long hair is worn in large braids over the shoulders, down the arms.
            if (female && isLong(style) && List.of(NO_EXTRA, PART_MIDDLE, PART_SIDE, LONG_BACK, VERY_LONG, OMBRE_LONG, LAYERS).contains(style.extra())
                    && chance(random, 0.15))
                armBraids(c, hair, 4 + random.nextInt(6), pick(random, List.of(hex(0x2A2A2A), hex(0x8A2A2A), hex(0x2A3A6A), hex(0xC8A040))), random);
            int beard = old ? mix(hair, hex(0xB4B4B0), 0.3) : mul(hair, 0.95);
            if (!female && dwarf) {
                paintDwarfBeard(c, beard, random);
                paintLongBeard(c, beard, random);
            }
            else if (!female && chance(random, style.top() > 0 ? 0.7 : 0.5))
                paintBeard(c, skin, beard, random);
            return c.image;
        }

        static BufferedImage paint(boolean female, Random random) {
            return paint(female, random, 0, SKIN_TONES.length - 1, "");
        }

        // A dwarf's long beard, hanging down the chest: on the outer layer of the front of the body, which the
        // plugin draws over the clothes. Full and pointed, forked, in two braids or in one.
        static void paintLongBeard(Canvas c, int beard, Random random) {
            int dark = mul(beard, 0.78), light = mul(beard, 1.12);
            int ring = hex(pick(random, List.of(0xC8A040, 0xB8B8B8, 0xA0682A)));
            int length = 3 + random.nextInt(6);   // the last row, 3 to 8
            int type = random.nextInt(4);
            for (int row = 0; row <= length; row++)
                for (int col = 0; col < 8; col++) {
                    boolean on;
                    boolean braid = false;
                    switch (type) {
                        case 0 -> {   // full, narrowing to a point
                            int inset = 1 + (row * 3) / Math.max(1, length + 1);
                            on = col >= inset && col <= 7 - inset;
                        }
                        case 1 -> {   // forked: two points at the bottom
                            on = row < length - 1 ? col >= 1 && col <= 6 : (col == 1 || col == 2 || col == 5 || col == 6);
                        }
                        case 2 -> {   // two braids
                            on = row <= 1 ? col >= 1 && col <= 6 : (col == 2 || col == 5);
                            braid = row > 1;
                        }
                        default -> {  // one braid down the middle
                            on = row <= 1 ? col >= 1 && col <= 6 : (col == 3 || col == 4);
                            braid = row > 1;
                        }
                    }
                    if (!on) continue;
                    int colour;
                    if (braid && row == length) colour = ring;
                    else if (braid) colour = (row + col) % 2 == 0 ? dark : light;
                    else colour = col % 2 == 0 ? beard : (Math.floorMod(row + col, 3) == 0 ? dark : mul(beard, 0.9));
                    c.at(JACKET, FRONT, col, row, jitter(colour, 0.04, random));
                }
            // Under the chin, on the top of the chest, so the beard joins the face.
            for (int col = 1; col <= 6; col++)
                c.set(JACKET.u() + JACKET.d() + col, JACKET.v() + JACKET.d() - 1, jitter(beard, 0.04, random));
        }

        // A dwarf's beard: from the cheeks down over the whole chin and the sides of the face, with a thick
        // moustache, on both layers for volume; sometimes braided, with a metal ring.
        static void paintDwarfBeard(Canvas c, int beard, Random random) {
            int dark = mul(beard, 0.78), light = mul(beard, 1.15);
            boolean braided = chance(random, 0.5);
            int ring = hex(pick(random, List.of(0xC8A040, 0xB8B8B8, 0xA0682A)));
            for (int row = 4; row < 8; row++)
                for (int col = 0; col < 8; col++) {
                    boolean eyes = row == 4 && col >= 1 && col <= 6;
                    if (eyes) continue;
                    int colour = Math.floorMod(col * 3 + row, 4) == 0 ? dark : (row == 5 && col >= 2 && col <= 5 ? light : beard);
                    face(c, col, row, jitter(colour, 0.04, random));
                }
            // Both sides, from the temples down, and under the chin.
            for (int row = 3; row < 8; row++)
                for (int f = 0; f < (row >= 5 ? 4 : 2); f++) {
                    c.at(HEAD, RIGHT, 7 - f, row, jitter(beard, 0.04, random));
                    c.at(HEAD, LEFT, f, row, jitter(beard, 0.04, random));
                }
            c.bottom(HEAD, (side, col, row, w) -> jitter(mul(beard, 0.9), 0.04, random));
            // Volume on the outer layer: the front of the beard, braided down the middle or full.
            for (int row = 5; row < 8; row++)
                for (int col = 0; col < 8; col++) {
                    int colour;
                    if (braided && (col == 3 || col == 4))
                        colour = (row == 7) ? ring : ((row + col) % 2 == 0 ? dark : light);
                    else if (braided && (col == 2 || col == 5) && row == 7)
                        continue;
                    else
                        colour = Math.floorMod(col + row * 2, 3) == 0 ? dark : beard;
                    c.at(HAT, FRONT, col, row, jitter(colour, 0.04, random));
                }
            for (int row = 6; row < 8; row++)
                for (int f = 0; f < 2; f++) {
                    c.at(HAT, RIGHT, 7 - f, row, jitter(beard, 0.04, random));
                    c.at(HAT, LEFT, f, row, jitter(beard, 0.04, random));
                }
        }

        static int weighted(Random random, int[][] table, double darkness) {
            double total = 0;
            double[] weights = new double[table.length];
            for (int i = 0; i < table.length; i++) {
                weights[i] = table[i][1] + (table[i][2] - table[i][1]) * darkness;
                total += weights[i];
            }
            double x = random.nextDouble() * total;
            for (int i = 0; i < table.length; i++) {
                x -= weights[i];
                if (x <= 0) return hex(table[i][0]);
            }
            return hex(table[0][0]);
        }

        static int oldHair(Random random, int hair) {
            return switch (random.nextInt(3)) {
                case 0 -> hex(0x8C8C8A);                      // grey
                case 1 -> hex(0xD2D2CC);                      // white
                default -> mix(hair, hex(0xA0A0A0), 0.5);     // salt and pepper
            };
        }

        // The whole body in the skin colour, sides a little darker.
        static void paintSkin(Canvas c, int skin) {
            Paint body = (side, col, row, w) -> jitter(mul(skin, side == FRONT || side == TOP ? 1 : side == BACK ? 0.96 : 0.93), 0.015, c.random);
            for (Box b : List.of(BODY, RLEG, LLEG)) c.wrap(b, 0, 11, body);
            for (Box b : c.arms()) c.wrap(b, 0, 11, body);
            c.wrap(HEAD, 0, 7, (side, col, row, w) -> {
                double f = side == FRONT || side == TOP ? 1 : side == BACK ? 0.96 : 0.94;
                if (side == FRONT && (col == 0 || col == 7) && row >= 5) f *= 0.94;   // jaw
                if (side == BOTTOM) f = 0.85;                                         // under the chin
                return jitter(mul(skin, f), 0.012, c.random);
            });
            // Ears, on the middle of the sides.
            int ear = mul(skin, 0.88);
            for (int row = 4; row <= 5; row++) {
                c.at(HEAD, RIGHT, 3, row, ear);
                c.at(HEAD, LEFT, 4, row, ear);
            }
        }

        static void face(Canvas c, int col, int row, int colour) {
            c.set(8 + col, 8 + row, colour);
        }

        static void paintFace(Canvas c, int skin, int hair, boolean female, boolean old, double darkness, boolean tallEyes) {
            Random random = c.random;
            int iris = weighted(random, EYE_COLOURS, darkness);
            int brow = female ? mix(skin, mul(hair, 0.8), 0.7) : mul(hair, 0.8);
            if (r(hair) > 150) brow = mul(hair, 0.65);   // blond or grey brows a little darker to show

            // Eyes 2 pixels wide and 1 high (row 4) or 2 high (rows 3 and 4), with the brows (and lashes)
            // just above them. Brows can be hidden by a fringe.
            boolean tall = tallEyes && chance(random, 0.35);
            int eyeTop = tall ? 3 : 4;
            int browRow = eyeTop - (female ? 2 : 1);
            // Brows: none for about a third of faces, faint short ones for some, full ones for the others.
            double brows = random.nextDouble();
            if (brows >= 0.35 && brows < 0.6) {
                int faint = mix(brow, skin, 0.45);
                for (int col : random.nextBoolean() ? new int[] {2, 5} : new int[] {1, 6}) face(c, col, browRow, faint);
            }
            else if (brows >= 0.6)
                for (int col : new int[] {1, 2, 5, 6}) face(c, col, browRow, brow);
            if (female) {
                int lash = mix(mul(hair, 0.5), hex(0x1E1A1A), 0.6);
                face(c, 1, eyeTop - 1, lash);
                face(c, 6, eyeTop - 1, lash);
            }
            if (tall) {
                // White on the outside, the iris inside: lighter on top, its pupil below.
                face(c, 1, 3, WHITE); face(c, 2, 3, mul(iris, 1.15));
                face(c, 1, 4, WHITE); face(c, 2, 4, mul(iris, 0.6));
                face(c, 5, 3, mul(iris, 1.15)); face(c, 6, 3, WHITE);
                face(c, 5, 4, mul(iris, 0.6)); face(c, 6, 4, WHITE);
            }
            else if (chance(random, 0.3)) {
                // Iris with a dark pupil inside.
                int pupil = mul(iris, 0.45);
                face(c, 1, 4, iris); face(c, 2, 4, pupil);
                face(c, 5, 4, pupil); face(c, 6, 4, iris);
            }
            else {
                face(c, 1, 4, WHITE); face(c, 2, 4, iris);
                face(c, 5, 4, iris); face(c, 6, 4, WHITE);
            }

            // Nose, then mouth.
            // The nose: no lone dark pixel, just, on some faces, a faint even shadow under it.
            if (chance(random, 0.4)) {
                face(c, 3, 5, mul(skin, 0.96));
                face(c, 4, 5, mul(skin, 0.96));
            }
            // A mouth on about two faces out of three (sometimes wider for men).
            int mouth = female ? mix(skin, hex(0xC0505A), 0.45) : mix(skin, hex(0x5A2D28), 0.45);
            if (chance(random, 0.65)) {
                face(c, 3, 6, mouth);
                face(c, 4, 6, mouth);
                if (!female && chance(random, 0.3)) {
                    face(c, 2, 6, mix(skin, mouth, 0.5));
                    face(c, 5, 6, mix(skin, mouth, 0.5));
                }
            }

            if (female && chance(random, 0.5)) {
                int blush = mix(skin, hex(0xE07A7A), 0.18);
                face(c, 1, 5, blush);
                face(c, 6, 5, blush);
            }
            if (chance(random, darkness < 0.4 ? 0.15 : 0.03))
                for (int i = 0; i < 3; i++)
                    face(c, pick(random, List.of(1, 2, 5, 6)), 5, mul(skin, 0.86));
            if (old) {
                int wrinkle = mul(skin, 0.88);
                face(c, 1, 5, wrinkle);
                face(c, 6, 5, wrinkle);
                face(c, 3, 2, mul(skin, 0.94));
                face(c, 4, 2, mul(skin, 0.94));
            }
        }

        // A pixel of hair: strands of a darker and a lighter shade, darker ends.
        static int hairShade(int hair, int side, int col, int row, int depth, Random random) {
            int dark = mul(hair, 0.78), light = mul(hair, 1.18);
            int strand = Math.floorMod(col * 5 + side * 3 + row / 3, 4);
            int c = strand == 0 ? dark : (strand == 2 && row < 3) ? light : hair;
            if (side == TOP) c = Math.floorMod(col * 3 + row * 2, 7) == 0 ? mul(hair, 0.88) : (row >= 3 && row <= 4 && col % 3 == 1) ? mul(hair, 1.08) : hair;
            if (depth < 8 && row == depth - 1 && side != TOP) c = mix(c, dark, 0.5);
            return jitter(c, 0.04, random);
        }

        static void paintHair(Canvas c, Style s, int hair, int skin) {
            Random random = c.random;
            int colour = s.thin() ? mix(hair, skin, 0.2) : hair;

            // Base layer: top, then each side down to its depth.
            if (s.top() == 0)
                c.top(HEAD, (side, col, row, w) -> hairShade(colour, TOP, col, row, 8, random));
            else if (s.top() == 1)
                c.top(HEAD, (side, col, row, w) -> (row < 2 || col == 0 || col == 7) ? hairShade(colour, TOP, col, row, 8, random) : 0);
            c.sides(HEAD, 0, 7, (side, col, row, w) -> {
                int depth = depth(s.front(), s.side(), s.back(), side, col);
                return row < depth ? hairShade(colour, side, col, row, depth, random) : 0;
            });

            // Outer layer, for volume, with holes for curls.
            if (s.hatTop())
                c.top(HAT, (side, col, row, w) -> (s.holes() > 0 && chance(random, s.holes())) ? 0 : hairShade(mul(colour, 1.05), TOP, col, row, 8, random));
            c.sides(HAT, 0, 7, (side, col, row, w) -> {
                int depth = depth(s.hatFront(), s.hatSide(), s.hatBack(), side, col);
                if (row >= depth || (s.holes() > 0 && chance(random, s.holes()))) return 0;
                return hairShade(mul(colour, 1.05), side, col, row, depth, random);
            });

            int tie = pick(random, List.of(hex(0x2A2A2A), hex(0x8A2A2A), hex(0x2A3A6A), mul(hair, 0.55)));
            switch (s.extra()) {
                case TAIL -> {
                    for (int row = 2; row < 8; row++)
                        for (int col = 3; col <= 4; col++)
                            c.at(HAT, BACK, col, row, row == 2 ? tie : hairShade(colour, BACK, col, row, 8, random));
                }
                case BUN -> {
                    for (int row = 0; row < 3; row++)
                        for (int col = 2; col <= 5; col++)
                            c.set(HAT.u() + HAT.d() + col, HAT.v() + row, hairShade(mul(colour, row == 1 && (col == 3 || col == 4) ? 1.12 : 1), TOP, col, row, 8, random));
                    for (int row = 0; row < 3; row++)
                        for (int col = 2; col <= 5; col++)
                            c.at(HAT, BACK, col, row, hairShade(colour, BACK, col, row, 8, random));
                }
                case FADE, TAPER -> {
                    // The sides and back fade into the skin: from the temples down (fade), or only at the
                    // bottom (taper); the outer layer is cut short there.
                    int from = s.extra() == FADE ? 2 : 4;
                    c.recolor(HEAD, from, 7, (side, col, row, p) -> side == FRONT ? p
                            : mix(p, skin, Math.min(0.45, 0.45 * (row - from + 1) / (8.0 - from))));
                    c.recolor(HAT, from - 1, 7, (side, col, row, p) -> side == FRONT ? p : 0);
                }
                case UNDERCUT -> {
                    // Shaved sides and back under the long top.
                    c.recolor(HEAD, 2, 7, (side, col, row, p) -> side == FRONT ? p : mix(p, skin, 0.3));
                    c.recolor(HAT, 1, 7, (side, col, row, p) -> side == FRONT ? p : 0);
                }
                case POMPADOUR -> {
                    // A high, light roll of hair over the forehead, swept back.
                    c.top(HAT, (side, col, row, w) -> row >= 3 ? hairShade(mul(colour, 1.15), TOP, col, row, 8, random) : 0);
                    c.recolor(HAT, 0, 1, (side, col, row, p) -> side == FRONT ? mul(p, 1.1) : p);
                    c.recolor(HEAD, 3, 7, (side, col, row, p) -> side == FRONT ? p : mix(p, skin, 0.15));
                }
                case QUIFF -> {
                    // A tuft brushed up over the middle of the forehead.
                    c.top(HAT, (side, col, row, w) -> row >= 5 && col >= 2 && col <= 5 ? hairShade(mul(colour, 1.15), TOP, col, row, 8, random) : 0);
                    c.recolorTop(HAT, (side, col, row, p) -> row >= 5 && col >= 2 && col <= 5 ? p : 0);
                    c.recolor(HEAD, 3, 7, (side, col, row, p) -> side == FRONT ? p : mix(p, skin, 0.15));
                }
                case SLICK -> {
                    // Combed straight back: long shiny strands from the front to the back.
                    c.top(HEAD, (side, col, row, w) -> jitter(col % 2 == 0 ? mul(colour, 1.08) : mul(colour, 0.94), 0.02, random));
                }
                case COMBOVER -> {
                    // Thin strands combed across the bald top.
                    c.top(HEAD, (side, col, row, w) -> row % 2 == 1 && row <= 6 && col <= 6 ? jitter(mix(colour, skin, 0.3), 0.04, random) : 0);
                }
                case MULLET -> {
                    // Short at the front, long at the back: down the nape.
                    int length = 1 + random.nextInt(3);
                    c.sides(JACKET, 0, length, (side, col, row, w) -> side != BACK || col == 0 || col == 7 || (row == length && chance(random, 0.4))
                            ? 0 : hairShade(colour, BACK, col, row, length + 1, random));
                    c.top(JACKET, (side, col, row, w) -> row <= 1 && col >= 1 && col <= 6 ? hairShade(colour, TOP, col, row, 8, random) : 0);
                }
                case LAYERS -> {
                    if (chance(random, 0.4)) longHair(c, colour, 0, 2 + random.nextInt(4), random);
                    // Layered ends down the back: longest in the middle.
                    int length = 2 + random.nextInt(3);
                    c.sides(JACKET, 0, length, (side, col, row, w) -> {
                        if (side != BACK) return 0;
                        int end = (col == 0 || col == 7) ? length - 2 : (col == 1 || col == 6) ? length - 1 : length;
                        return row > end ? 0 : hairShade(colour, BACK, col, row, end + 1, random);
                    });
                    c.top(JACKET, (side, col, row, w) -> row <= 1 ? hairShade(colour, TOP, col, row, 8, random) : 0);
                }
                case PART_MIDDLE, PART_SIDE -> {
                    // A part from the forehead back: a line of scalp on the top, on both layers.
                    int partCol = s.extra() == PART_MIDDLE ? 4 : 2;
                    int scalp = mix(colour, skin, 0.6);
                    c.recolorTop(HEAD, (side, col, row, p) -> col == partCol && row >= 2 ? jitter(scalp, 0.03, random) : p);
                    c.recolorTop(HAT, (side, col, row, p) -> col == partCol && row >= 2 ? 0 : p);
                }
                case LONG_BACK -> longHair(c, colour, 4 + random.nextInt(8), chance(random, 0.6) ? 2 + random.nextInt(6) : 0, chance(random, 0.15), random);
                case VERY_LONG -> longHair(c, colour, 14 + random.nextInt(8), chance(random, 0.6) ? 8 + random.nextInt(8) : 0, chance(random, 0.25), random);
                case OMBRE_LONG -> longHair(c, colour, 8 + random.nextInt(8), chance(random, 0.5) ? 4 + random.nextInt(6) : 0, true, random);
                case SIDE_BRAID -> {
                    longHair(c, colour, chance(random, 0.5) ? 3 + random.nextInt(4) : 0, 0, random);
                    sideBraid(c, colour, 9 + random.nextInt(10), random.nextBoolean(), tie, random);
                }
                case TWIN_TAILS -> twinTails(c, colour, 5 + random.nextInt(7), tie, random);
                case HIGH_PONYTAIL -> {
                    // Tied on the crown, full down the back of the head, then narrowing down the back.
                    c.top(HAT, (side, col, row, w) -> (col == 3 || col == 4) && row <= 2 ? (row == 1 ? tie : hairShade(colour, TOP, col, row, 8, random)) : 0);
                    for (int row = 0; row < 8; row++)
                        for (int col = 2; col <= 5; col++)
                            c.at(HAT, BACK, col, row, braidShade(colour, false, col, row, random));
                    int length = 6 + random.nextInt(7);
                    c.sides(JACKET, 0, length, (side, col, row, w) -> {
                        if (side != BACK) return 0;
                        int half = row < length / 2 ? 2 : row < length ? 1 : 0;   // 4, 2, then 1 wide
                        boolean on = half == 2 ? col >= 2 && col <= 5 : half == 1 ? col == 3 || col == 4 : col == 3;
                        return on ? braidShade(colour, false, col, row + 8, random) : 0;
                    });
                    c.top(JACKET, (side, col, row, w) -> row == 0 && col >= 2 && col <= 5 ? hairShade(colour, TOP, col, row, 8, random) : 0);
                }
                case LOW_PONYTAIL -> {
                    // Tied at the nape, hanging down the back.
                    c.at(HAT, BACK, 3, 6, tie);
                    c.at(HAT, BACK, 4, 6, tie);
                    c.at(HAT, BACK, 3, 7, braidShade(colour, false, 3, 7, random));
                    c.at(HAT, BACK, 4, 7, braidShade(colour, false, 4, 7, random));
                    int length = 4 + random.nextInt(7);
                    c.sides(JACKET, 0, length, (side, col, row, w) -> side != BACK || col < 3 || col > 4 || (row == length && col == 4)
                            ? 0 : braidShade(colour, false, col, row + 8, random));
                    c.top(JACKET, (side, col, row, w) -> row == 0 && (col == 3 || col == 4) ? hairShade(colour, TOP, col, row, 8, random) : 0);
                }
                case SIDE_PONYTAIL, ONE_BRAID -> {
                    // Tied on one side of the head, over that shoulder and down the chest: a tail or a braid.
                    boolean right = random.nextBoolean(), braid = s.extra() == ONE_BRAID;
                    for (int row = 3; row < 8; row++)
                        for (int f = 0; f < 2; f++)
                            c.at(HAT, right ? RIGHT : LEFT, right ? 7 - f : f, row,
                                    row == 3 && !braid ? tie : braidShade(colour, braid, f, row, random));
                    int length = 4 + random.nextInt(8);
                    int c0 = right ? 0 : 6;
                    c.sides(JACKET, 0, length, (side, col, row, w) -> side != FRONT || col < c0 || col > c0 + 1 ? 0
                            : row == length ? (braid ? tie : 0) : braidShade(colour, braid, col, row, random));
                    c.top(JACKET, (side, col, row, w) -> row >= 2 && col >= c0 && col <= c0 + 1 ? braidShade(colour, braid, col, row, random) : 0);
                }
                case LOW_BUN -> {
                    // A round bun at the nape: on the back of the head and the top of the back.
                    for (int row = 4; row < 8; row++)
                        for (int col = 2; col <= 5; col++)
                            c.at(HAT, BACK, col, row, bunShade(colour, col - 2, row - 4, random));
                    c.sides(JACKET, 0, 1, (side, col, row, w) -> side == BACK && col >= 2 && col <= 5 ? bunShade(colour, col - 2, row + 2, random) : 0);
                    c.top(JACKET, (side, col, row, w) -> row == 0 && col >= 2 && col <= 5 ? bunShade(colour, col - 2, 2, random) : 0);
                }
                case SPACE_BUNS -> {
                    // Two buns on top of the head, one on each side.
                    c.top(HAT, (side, col, row, w) -> row >= 1 && row <= 4 && (col <= 2 || col >= 5)
                            ? bunShade(colour, col <= 2 ? col : col - 5, row - 1, random) : 0);
                    c.sides(HAT, 0, 1, (side, col, row, w) -> (side == RIGHT || side == LEFT) && col >= 2 && col <= 5
                            ? bunShade(colour, col - 2, row + 2, random) : 0);
                    // Their edges, seen from the front and the back.
                    c.sides(HAT, 0, 0, (side, col, row, w) -> (side == FRONT || side == BACK) && (col <= 1 || col >= 6)
                            ? bunShade(colour, col <= 1 ? col + 1 : col - 5, 3, random) : 0);
                }
                case TOP_KNOT -> {
                    // A bun on the crown, showing over the forehead and the back.
                    c.top(HAT, (side, col, row, w) -> row >= 2 && row <= 5 && col >= 2 && col <= 5 ? bunShade(colour, col - 2, row - 2, random) : 0);
                    c.sides(HAT, 0, 0, (side, col, row, w) -> (side == FRONT || side == BACK) && col >= 2 && col <= 5 ? bunShade(colour, col - 2, 3, random) : 0);
                }
                case CURLY_LOCKS -> curlyLocks(c, colour, random);
                case BACK_BRAID, LONG_TAIL -> {
                    // On the head: the tie, then the braid or the tail; then down the back.
                    for (int row = 2; row < 8; row++)
                        for (int col = 3; col <= 4; col++)
                            c.at(HAT, BACK, col, row, row == 2 ? tie : braidShade(colour, s.extra() == BACK_BRAID, col, row, random));
                    int length = 3 + random.nextInt(6);
                    c.sides(JACKET, 0, length, (side, col, row, w) -> side != BACK || col < 3 || col > 4 ? 0
                            : (row == length && s.extra() == BACK_BRAID) ? tie : braidShade(colour, s.extra() == BACK_BRAID, col, row, random));
                    c.top(JACKET, (side, col, row, w) -> row == 0 && (col == 3 || col == 4) ? hairShade(colour, TOP, col, row, 8, random) : 0);
                }
                case FRONT_BRAIDS -> {
                    // A braid on each side of the face, over the shoulders: down the chest, or, large ones,
                    // resting on the shoulders and down the upper arms.
                    for (int row = 4; row < 8; row++) {
                        c.at(HAT, FRONT, 0, row, braidShade(colour, true, 0, row, random));
                        c.at(HAT, FRONT, 7, row, braidShade(colour, true, 1, row, random));
                    }
                    int length = 4 + random.nextInt(6);
                    if (chance(random, 0.5)) {
                        c.sides(JACKET, 0, length, (side, col, row, w) -> side != FRONT || (col > 1 && col < 6) ? 0
                                : row == length ? tie : braidShade(colour, true, col, row, random));
                        c.top(JACKET, (side, col, row, w) -> row >= 2 && (col <= 1 || col >= 6) ? braidShade(colour, true, col, row, random) : 0);
                    }
                    else {
                        armBraids(c, colour, length, tie, random);
                    }
                }
                case BRAID -> {
                    for (int row = 2; row < 8; row++) {
                        boolean even = row % 2 == 0;
                        c.at(HAT, BACK, 3, row, jitter(even ? mul(colour, 0.78) : mul(colour, 1.1), 0.03, random));
                        c.at(HAT, BACK, 4, row, jitter(even ? mul(colour, 1.1) : mul(colour, 0.78), 0.03, random));
                    }
                    c.at(HAT, BACK, 3, 7, tie);
                    c.at(HAT, BACK, 4, 7, tie);
                }
                default -> {}
            }
        }

        // Large braids over the shoulders: on the shoulder, then down the front of the upper arm, on the side
        // next to the body, for `length` rows, ending with a tie.
        static void armBraids(Canvas c, int colour, int length, int tie, Random random) {
            int aw = c.aw();
            for (Box sleeve : c.sleeves()) {
                boolean right = sleeve.u() == 40;   // the right arm: the body is on its left side
                int near = right ? aw - 1 : 0, next = right ? aw - 2 : 1;
                c.top(sleeve, (side, col, row, w) -> braidShade(colour, true, col, row, random));
                int armLength = Math.min(9, length);
                c.sides(sleeve, 0, armLength, (side, col, row, w) -> side != FRONT || (col != near && col != next) ? 0
                        : row == armLength ? tie : braidShade(colour, true, col, row, random));
            }
            c.top(JACKET, (side, col, row, w) -> (col == 0 || col == 7) ? braidShade(colour, true, col, row, random) : 0);
        }

        // Long hair on the body's outer layer (drawn over the clothes by the plugin): down the back for `back`
        // rows (0: none), around the sides of the shoulders, and over the shoulders down the chest for
        // `front` rows (0: none), the ends uneven.
        static void longHair(Canvas c, int colour, int back, int front, Random random) {
            longHair(c, colour, back, front, false, random);
        }

        // Long hair on the body's outer layer (drawn over the clothes by the plugin): down the back for `back`
        // rows (0: none; past 12, on down the backs of the legs), around the sides of the shoulders, and over
        // the shoulders down the chest for `front` rows (past 12, on down the front of the thighs). With
        // ombre, the ends get lighter.
        static void longHair(Canvas c, int colour, int back, int front, boolean ombre, Random random) {
            int total = Math.max(back, front);
            Recolor shade = (side, col, row, p) -> {
                if (!ombre || total == 0) return p;
                double t = Math.max(0, (row - total * 0.45) / (total * 0.55));
                return mix(p, mix(mul(colour, 1.4), hex(0xE8D8B0), 0.4), Math.min(0.6, t * 0.6));
            };
            if (back > 0) {
                int length = Math.min(11, back);
                c.sides(JACKET, 0, length, (side, col, row, w) -> {
                    if (side == BACK)
                        return row == back && chance(random, 0.4) ? 0 : shade.at(side, col, row, hairShade(colour, BACK, col, row, back + 1, random));
                    // The sides of the shoulders, nearest the back: the right side's first columns, the left's last.
                    boolean nearBack = side == RIGHT ? col <= 1 : side == LEFT && col >= 2;
                    int sideLength = Math.min(length, back > 8 ? 8 : 4);
                    return nearBack && row <= sideLength ? shade.at(side, col, row, hairShade(colour, side, col, row, sideLength + 1, random)) : 0;
                });
                c.top(JACKET, (side, col, row, w) -> row <= 1 ? hairShade(colour, TOP, col, row, 8, random) : 0);
                if (back > 11) {
                    // On down the backs of the legs.
                    int legs = Math.min(11, back - 12);
                    for (Box leg : List.of(RPANTS, LPANTS))
                        c.sides(leg, 0, legs, (side, col, row, w) -> side != BACK || (row == legs && chance(random, 0.4)) ? 0
                                : shade.at(side, col, row + 12, hairShade(colour, BACK, col, row + 12, back + 1, random)));
                }
            }
            if (front > 0) {
                int length = Math.min(11, front);
                c.sides(JACKET, 0, length, (side, col, row, w) -> {
                    if (side != FRONT || (col > 1 && col < 6)) return 0;
                    // Tapered: the outer column longer.
                    int end = (col == 0 || col == 7) ? front : front - 1;
                    return row > end ? 0 : shade.at(side, col, row, hairShade(colour, FRONT, col, row, end + 1, random));
                });
                c.top(JACKET, (side, col, row, w) -> row >= 2 && (col <= 1 || col >= 6) ? hairShade(colour, TOP, col, row, 8, random) : 0);
                if (front > 11) {
                    // On down the outer side of the front of the thighs.
                    int legs = Math.min(5, front - 12);
                    c.sides(RPANTS, 0, legs, (side, col, row, w) -> side == FRONT && col == 0 ? shade.at(side, col, row + 12, hairShade(colour, FRONT, col, row + 12, front + 1, random)) : 0);
                    c.sides(LPANTS, 0, legs, (side, col, row, w) -> side == FRONT && col == 3 ? shade.at(side, col, row + 12, hairShade(colour, FRONT, col, row + 12, front + 1, random)) : 0);
                }
            }
        }

        // One thick braid over a shoulder, down the front of the body and on down the leg on that side,
        // ending with a tie.
        static void sideBraid(Canvas c, int colour, int length, boolean right, int tie, Random random) {
            int c0 = right ? 0 : 5;
            // From the side of the face, on the head's outer layer.
            for (int row = 3; row < 8; row++) {
                c.at(HAT, FRONT, right ? 0 : 7, row, braidShade(colour, true, 0, row, random));
                c.at(HAT, right ? RIGHT : LEFT, right ? 7 : 0, row, braidShade(colour, true, 1, row, random));
            }
            int torso = Math.min(11, length);
            c.sides(JACKET, 0, torso, (side, col, row, w) -> side != FRONT || col < c0 || col > c0 + 2 ? 0
                    : row == length ? tie : braidShade(colour, true, col, row, random));
            c.top(JACKET, (side, col, row, w) -> row >= 2 && col >= c0 && col <= c0 + 2 ? braidShade(colour, true, col, row, random) : 0);
            if (length > 11) {
                int legs = Math.min(11, length - 12);
                Box leg = right ? RPANTS : LPANTS;
                int l0 = right ? 0 : 1;
                c.sides(leg, 0, legs, (side, col, row, w) -> side != FRONT || col < l0 || col > l0 + 2 ? 0
                        : row == legs ? tie : braidShade(colour, true, col, row, random));
            }
        }

        // Two tails tied high on the sides of the head, hanging down the back.
        static void twinTails(Canvas c, int colour, int length, int tie, Random random) {
            for (int row = 2; row < 8; row++)
                for (int f = 5; f < 8; f++) {
                    int colourAt = row == 2 ? tie : braidShade(colour, false, f, row, random);
                    c.at(HAT, RIGHT, 7 - f, row, colourAt);
                    c.at(HAT, LEFT, f, row, colourAt);
                }
            int torso = Math.min(11, length);
            c.sides(JACKET, 0, torso, (side, col, row, w) -> {
                boolean tail = (side == BACK && (col <= 1 || col >= 6)) || (side == RIGHT && col == 0) || (side == LEFT && col == 3);
                return tail && !(row == torso && chance(random, 0.5)) ? braidShade(colour, false, col, row, random) : 0;
            });
            c.top(JACKET, (side, col, row, w) -> row == 0 && (col <= 1 || col >= 6) ? braidShade(colour, false, col, row, random) : 0);
        }

        // A pixel of a round bun, 4 by 4: lighter in the middle, darker at the edges, with a curl.
        static int bunShade(int hair, int x, int y, Random random) {
            boolean edge = x == 0 || x == 3 || y == 0 || y == 3;
            int c = edge ? mul(hair, 0.82) : (x + y) % 2 == 0 ? mul(hair, 1.15) : hair;
            return jitter(c, 0.03, random);
        }

        // Long wavy hair: curling locks down the front on both sides, and down the back to a point, with
        // ends of another shade (lighter, or deeper and redder).
        static void curlyLocks(Canvas c, int colour, Random random) {
            int tips = chance(random, 0.5) ? mix(mul(colour, 1.4), hex(0xE8D8B0), 0.4) : mix(mul(colour, 0.8), hex(0x9A2A3A), 0.35);
            int front = 6 + random.nextInt(5), back = 7 + random.nextInt(6);
            // Front: each lock 2 wide, swinging in and out every two rows.
            c.sides(JACKET, 0, front, (side, col, row, w) -> {
                if (side != FRONT) return 0;
                int swing = (row / 2) % 2;
                boolean on = col == swing || col == swing + 1 || col == 6 - swing || col == 7 - swing;
                if (!on || (row == front && chance(random, 0.5))) return 0;
                return mix(hairShade(colour, FRONT, col, row, front + 1, random), tips, Math.max(0, (row - front * 0.4) / (front * 0.6)) * 0.7);
            });
            c.top(JACKET, (side, col, row, w) -> row >= 2 && (col <= 1 || col >= 6) ? hairShade(colour, TOP, col, row, 8, random) : 0);
            // Back: full at the top, narrowing to a point, the edges curling.
            c.sides(JACKET, 0, back, (side, col, row, w) -> {
                if (side != BACK) return 0;
                int inset = Math.max(0, (row - back / 3) * 4 / Math.max(1, back - back / 3));
                int wobble = (row % 3 == 1) ? 1 : 0;
                if (col < inset - wobble || col > 7 - inset + wobble) return 0;
                return mix(hairShade(colour, BACK, col, row, back + 1, random), tips, Math.max(0, (row - back * 0.4) / (back * 0.6)) * 0.7);
            });
            c.top(JACKET, (side, col, row, w) -> row <= 1 ? hairShade(colour, TOP, col, row, 8, random) : 0);
        }

        // A pixel of a braid (alternating shades, crossing) or of a tail (strands).
        static int braidShade(int hair, boolean braid, int col, int row, Random random) {
            if (braid)
                return jitter((row + col) % 2 == 0 ? mul(hair, 0.78) : mul(hair, 1.1), 0.03, random);
            return jitter(Math.floorMod(col + row / 2, 3) == 0 ? mul(hair, 0.82) : hair, 0.04, random);
        }

        // How deep the hair goes on a column of a side of the head. Sides are measured from the face:
        // on the right side, the face is at its last column, on the left side at its first.
        static int depth(int[] front, int[] side, int back, int s, int col) {
            return switch (s) {
                case FRONT -> front[col];
                case RIGHT -> side[7 - col];
                case LEFT -> side[col];
                default -> back;
            };
        }

        static void paintBeard(Canvas c, int skin, int beard, Random random) {
            int type = random.nextInt(5);
            List<int[]> pixels = new ArrayList<>();   // front pixels (col, row)
            boolean sides = false, under = false;
            switch (type) {
                case 0 -> {   // stubble: an even, faint shadow over the jaw, the chin and the upper lip
                    int stubble = mix(skin, beard, 0.22), lip = mix(skin, beard, 0.15);
                    for (int row = 5; row < 8; row++)
                        for (int col = 0; col < 8; col++) {
                            boolean jaw = row == 7 || col == 0 || col == 7 || (row == 6 && (col == 1 || col == 2 || col == 5 || col == 6));
                            boolean upperLip = row == 5 && (col == 2 || col == 5);
                            if (jaw) face(c, col, row, jitter(stubble, 0.012, random));
                            else if (upperLip) face(c, col, row, jitter(lip, 0.012, random));
                        }
                    return;
                }
                case 1 -> {   // short beard: along the jaw, with a moustache
                    for (int row = 5; row < 8; row++) { pixels.add(new int[] {0, row}); pixels.add(new int[] {7, row}); }
                    pixels.add(new int[] {1, 6}); pixels.add(new int[] {6, 6});
                    for (int col = 1; col <= 6; col++) pixels.add(new int[] {col, 7});
                    for (int col = 2; col <= 5; col++) pixels.add(new int[] {col, 5});
                    sides = true;
                }
                case 2 -> {   // full beard
                    for (int row = 4; row < 8; row++) { pixels.add(new int[] {0, row}); pixels.add(new int[] {7, row}); }
                    for (int row = 5; row < 8; row++)
                        for (int col = 1; col <= 6; col++)
                            if (!(row == 6 && (col == 3 || col == 4))) pixels.add(new int[] {col, row});
                    sides = true;
                    under = true;
                }
                case 3 -> {   // moustache and a beard on the chin
                    for (int col = 2; col <= 5; col++) pixels.add(new int[] {col, 5});
                    for (int col = 3; col <= 4; col++) pixels.add(new int[] {col, 7});
                }
                default -> {  // moustache
                    for (int col = 2; col <= 5; col++) pixels.add(new int[] {col, 5});
                }
            }
            for (int[] p : pixels)
                face(c, p[0], p[1], jitter(Math.floorMod(p[0] * 3 + p[1], 4) == 0 ? mul(beard, 0.82) : beard, 0.04, random));
            if (sides) {
                // Sideburns down to the jaw, on the sides next to the face.
                for (int row = 3; row < 8; row++)
                    for (int f = 0; f < (row >= 6 ? 2 : 1); f++) {
                        c.at(HEAD, RIGHT, 7 - f, row, jitter(beard, 0.04, random));
                        c.at(HEAD, LEFT, f, row, jitter(beard, 0.04, random));
                    }
            }
            if (under)
                c.bottom(HEAD, (side, col, row, w) -> row >= 4 ? jitter(mul(beard, 0.9), 0.04, random) : 0);
        }
    }

    // ---- Clothes ----

    // A cloth: its colour, its texture and a second colour (checks, stripes, flowers).
    record Fabric(int colour, int texture, int colour2) {
        Fabric(int colour, int texture) { this(colour, texture, colour); }
    }

    static final int PLAIN = 0, WOOL = 1, LINEN = 2, DENIM = 3, KNIT = 4, LEATHER = 5, CHECK = 6, STRIPES = 7,
            FLORAL = 8, SILK = 9, PLEATS = 10;

    // A pixel of cloth, sides a little darker, with the texture's pattern and grain.
    static int cloth(Fabric f, int side, int col, int row, Random random) {
        double light = switch (side) {
            case FRONT, TOP -> 1;
            case BACK -> 0.93;
            case BOTTOM -> 0.8;
            default -> 0.9;
        };
        int c = f.colour();
        double grain = 0.04;
        switch (f.texture()) {
            case WOOL -> grain = 0.06;
            case LINEN -> { grain = 0.035; if (Math.floorMod(col * 7 + row * 3, 11) == 0) c = mul(c, 1.06); }
            case DENIM -> { grain = 0.05; if (Math.floorMod(col + row, 3) == 0) c = mul(c, 1.1); }
            case KNIT -> { grain = 0.03; if (col % 2 == 1) c = mul(c, 0.92); }
            case LEATHER -> { grain = 0.07; if (Math.floorMod(col * 5 + row * 7, 13) == 0) c = mul(c, 0.85); }
            case CHECK -> {
                boolean a = Math.floorMod(col, 4) < 2, b = Math.floorMod(row, 4) < 2;
                c = (a && b) ? mix(c, f.colour2(), 0.7) : (a || b) ? mix(c, f.colour2(), 0.35) : c;
                grain = 0.03;
            }
            case STRIPES -> c = Math.floorMod(row, 3) == 0 ? f.colour2() : c;
            case FLORAL -> {
                int k = Math.floorMod(col * 7 + row * 13 + side * 5, 11);
                if (k == 0) c = f.colour2();
                else if (k == 1 && row > 0) c = mix(c, f.colour2(), 0.4);
                grain = 0.025;
            }
            case SILK -> grain = 0.02;
            case PLEATS -> { if (col % 2 == 1) c = mul(c, 0.86); grain = 0.04; }
            default -> {}
        }
        return jitter(mul(c, light), grain, random);
    }

    // Necklines: which pixels of the front of the body are left bare (rows from the top, columns 0-7).
    static final int HIGH = 0, ROUND = 1, V = 2, DEEP_V = 3, SCOOP = 4, SQUARE = 5;

    static boolean neckline(int type, int col, int row) {
        return switch (type) {
            case ROUND -> row == 0 && (col == 3 || col == 4);
            case V -> (row == 0 && col >= 2 && col <= 5) || (row == 1 && (col == 3 || col == 4));
            case DEEP_V -> (row == 0 && col >= 2 && col <= 5) || (row <= 2 && (col == 3 || col == 4));
            case SCOOP -> (row == 0 && col >= 1 && col <= 6) || (row == 1 && col >= 2 && col <= 5);
            case SQUARE -> row <= 1 && col >= 1 && col <= 6;
            default -> false;
        };
    }

    static final class Outfit {
        final Canvas c;
        final Random random;
        final boolean female;

        Outfit(boolean female, Random random) {
            this.c = new Canvas(female, random);
            this.random = random;
            this.female = female;
        }

        Paint fabric(Fabric f) { return (side, col, row, w) -> cloth(f, side, col, row, random); }

        // The same cloth with its last row (a hem or a cuff) darker.
        Paint hemmed(Fabric f, int hemRow) {
            return (side, col, row, w) -> {
                int p = cloth(f, side, col, row, random);
                return (row == hemRow && side != TOP && side != BOTTOM) ? mul(p, 0.82) : p;
            };
        }

        void torso(Fabric f, int r0, int r1, int neck) {
            Paint p = fabric(f);
            c.wrap(BODY, r0, r1, (side, col, row, w) -> (side == FRONT && neckline(neck, col, row)) ? 0 : p.at(side, col, row, w));
        }

        // A thin band of a second cloth along the neckline (an undershirt, a chemise, a collar).
        void neckTrim(int neck, int colour) {
            for (int row = 0; row < 3; row++)
                for (int col = 0; col < 8; col++)
                    if (!neckline(neck, col, row) && (neckline(neck, col, row - 1) || neckline(neck, col - 1, row) || neckline(neck, col + 1, row)))
                        c.at(BODY, FRONT, col, row, jitter(colour, 0.03, random));
        }

        // Sleeves from row r0 to r1 (hands are rows 10 and 11).
        void sleeves(Fabric f, int r0, int r1, boolean outer, boolean cuff) {
            Paint p = cuff ? hemmed(f, r1) : fabric(f);
            for (Box b : outer ? c.sleeves() : c.arms()) {
                c.sides(b, r0, r1, p);
                if (r0 == 0) c.top(b, p);
            }
        }

        void legs(Fabric f, int r0, int r1, boolean outer, boolean hem) {
            Paint p = hem ? hemmed(f, r1) : fabric(f);
            for (Box b : outer ? List.of(RPANTS, LPANTS) : List.of(RLEG, LLEG))
                c.wrap(b, r0, r1, p);
        }

        // A skirt on the outer layer of the legs, with folds.
        void skirt(Fabric f, int r1) {
            Paint p = hemmed(f, r1);
            for (Box b : List.of(RPANTS, LPANTS))
                c.wrap(b, 0, r1, (side, col, row, w) -> {
                    int px = p.at(side, col, row, w);
                    return (side != TOP && side != BOTTOM && Math.floorMod(col * 3 + side, 4) == 0 && row > 1) ? mul(px, 0.9) : px;
                });
        }

        void shoes(Fabric f, int from) {
            for (Box b : List.of(RLEG, LLEG))
                c.wrap(b, from, 11, (side, col, row, w) -> {
                    int p = cloth(f, side, col, row, random);
                    return row == 11 || side == BOTTOM ? mul(p, 0.7) : p;
                });
        }

        void sneakers(int colour, int sole) {
            for (Box b : List.of(RLEG, LLEG))
                c.wrap(b, 10, 11, (side, col, row, w) -> {
                    if (side == BOTTOM || row == 11) return jitter(sole, 0.03, random);
                    if (side == FRONT && (col == 1 || col == 2)) return jitter(mix(colour, sole, 0.6), 0.03, random);
                    return jitter(mul(colour, side == FRONT ? 1 : 0.9), 0.04, random);
                });
        }

        // Sandals: a sole and straps, the foot left bare.
        void sandals(int leather, boolean high) {
            for (Box b : List.of(RLEG, LLEG)) {
                c.bottom(b, (side, col, row, w) -> jitter(mul(leather, 0.7), 0.05, random));
                c.sides(b, 11, 11, (side, col, row, w) -> jitter(mul(leather, 0.8), 0.05, random));
                c.sides(b, 9, 9, (side, col, row, w) -> jitter(leather, 0.05, random));
                if (high) c.sides(b, 7, 7, (side, col, row, w) -> jitter(leather, 0.05, random));
                c.sides(b, high ? 7 : 9, 10, (side, col, row, w) -> side == FRONT && (col == 1 || col == 2) ? jitter(leather, 0.05, random) : 0);
            }
        }

        void belt(int row, int leather, int buckle) {
            c.sides(BODY, row, row, (side, col, r, w) -> (side == FRONT && (col == 3 || col == 4)) ? jitter(buckle, 0.03, random) : jitter(leather, 0.05, random));
        }

        // A plain colour block on one side of a box.
        void block(Box b, int side, int c0, int c1, int r0, int r1, Paint p) {
            c.sides(b, r0, r1, (s, col, row, w) -> (s == side && col >= c0 && col <= c1) ? p.at(s, col, row, w) : 0);
        }

        // An apron on the front of the body and legs, outer layer.
        void apron(Fabric f, int from, int down) {
            Paint p = hemmed(f, down);
            block(JACKET, FRONT, 1, 6, from, 11, fabric(f));
            block(RPANTS, FRONT, 1, 3, 0, down, p);
            block(LPANTS, FRONT, 0, 2, 0, down, p);
            // Ties around the waist.
            c.sides(JACKET, from, from, (s, col, row, w) -> jitter(mul(f.colour(), 0.85), 0.03, random));
        }

        // A cloak hanging from the shoulders: back, sides and arms, open at the front, with a clasp.
        void cloak(Fabric f, int down, int clasp) {
            Paint p = fabric(f);
            c.wrap(JACKET, 0, 11, (side, col, row, w) -> (side == FRONT && col >= 1 && col <= 6) ? 0 : p.at(side, col, row, w));
            for (Box b : c.sleeves()) {
                c.sides(b, 0, 1, p);
                c.top(b, p);
            }
            Paint low = hemmed(f, down);
            for (Box b : List.of(RPANTS, LPANTS))
                c.sides(b, 0, down, (side, col, row, w) -> side == BACK || (b == RPANTS ? side == RIGHT : side == LEFT) ? low.at(side, col, row, w) : 0);
            c.at(JACKET, FRONT, 1, 1, clasp);
            c.at(JACKET, FRONT, 6, 1, clasp);
        }

        // A hood lying down on the back.
        void hoodDown(Fabric f) {
            Paint p = fabric(f);
            c.top(JACKET, p);
            c.sides(JACKET, 0, 2, (side, col, row, w) -> side == BACK || (side != FRONT && row == 0) ? mul(p.at(side, col, row, w), row == 2 ? 0.85 : 1) : 0);
        }

        // Laces down the front of the body, on the outer layer, from r0 to r1.
        void lacing(int r0, int r1, int lace, int under) {
            for (int row = r0; row <= r1; row++) {
                c.at(JACKET, FRONT, 3, row, row % 2 == 0 ? lace : under);
                c.at(JACKET, FRONT, 4, row, row % 2 == 0 ? under : lace);
            }
        }
    }

    // ---- Outfits of each theme ----

    static final class Outfits {

        static BufferedImage paint(String theme, boolean female, Random random) {
            Outfit o = new Outfit(female, random);
            switch (theme) {
                case "medieval" -> { if (female) medievalFemale(o); else medievalMale(o); }
                case "modern" -> { if (female) modernFemale(o); else modernMale(o); }
                case "arab" -> { if (female) arabFemale(o); else arabMale(o); }
                case "roman" -> { if (female) romanFemale(o); else romanMale(o); }
                case "japan" -> { if (female) japanFemale(o); else japanMale(o); }
                case "dwarf" -> { if (female) dwarfFemale(o); else dwarfMale(o); }
                case "greek" -> {
                    // Half chitons and himations, half kurtas, saris and salwar kameez.
                    if (chance(random, 0.5)) { if (female) greekFemale(o); else greekMale(o); }
                    else { if (female) southAsianFemale(o); else southAsianMale(o); }
                }
                case "indian" -> { if (female) nativeFemale(o); else nativeMale(o); }
                case "vikinn" -> { if (female) vikingFemale(o); else vikingMale(o); }
                case "breizhat" -> { if (female) celticFemale(o); else celticMale(o); }
                default -> throw new IllegalArgumentException(theme);
            }
            return o.c.image;
        }

        // Plant-dyed wool and linen, rather dull.
        static final List<Integer> MEDIEVAL_DYES = List.of(
                0x7A5A3A, 0x6A4A30, 0x8A3A2A, 0x6E2E26, 0x3E5A7A, 0x34486A, 0x4E6A3A, 0x3E5232,
                0x8A7A4A, 0x6E6A62, 0x5A5450, 0xA08A60, 0x7A4A5A, 0x9A6A3A);
        static final List<Integer> MEDIEVAL_DARK = List.of(
                0x4A3A2A, 0x3A3028, 0x5A4A3A, 0x3A3A3E, 0x4A4A42, 0x2E3A2A, 0x3A2A22, 0x56463A);
        static final List<Integer> LINENS = List.of(0xD8CCB0, 0xCFC4A6, 0xE2DAC6, 0xC4B89A, 0xBEB4A0);
        static final List<Integer> LEATHERS = List.of(0x5A3A22, 0x4A2E1C, 0x6E4628, 0x3A261A, 0x7A5432, 0x2E2018);
        static final List<Integer> METALS = List.of(0xB8A050, 0xA8A8A8, 0x8A7A5A, 0xC8B060);

        static Fabric f(Random random, List<Integer> colours, int texture) {
            return new Fabric(hex(pick(random, colours)), texture);
        }

        static void medievalMale(Outfit o) {
            Random random = o.random;
            Fabric tunic = f(random, MEDIEVAL_DYES, WOOL), hose = f(random, MEDIEVAL_DARK, WOOL);
            Fabric leather = f(random, LEATHERS, LEATHER), linen = f(random, LINENS, LINEN);
            int neck = pick(random, List.of(ROUND, ROUND, V, HIGH, DEEP_V));

            o.legs(hose, 0, 11, false, false);
            if (chance(random, 0.35)) {
                // Leg wraps over the hose.
                Fabric wraps = f(random, LINENS, LINEN);
                o.c.sides(RLEG, 5, 9, (s, col, row, w) -> Math.floorMod(col + row, 3) == 0 ? mul(cloth(wraps, s, col, row, random), 0.8) : cloth(wraps, s, col, row, random));
                o.c.sides(LLEG, 5, 9, (s, col, row, w) -> Math.floorMod(col + row, 3) == 0 ? mul(cloth(wraps, s, col, row, random), 0.8) : cloth(wraps, s, col, row, random));
                o.shoes(leather, 10);
            }
            else o.shoes(leather, pick(random, List.of(7, 8, 10)));

            o.torso(tunic, 0, 11, neck);
            if (neck == DEEP_V) {
                o.c.at(BODY, FRONT, 3, 1, mul(leather.colour(), 0.9));
                o.c.at(BODY, FRONT, 4, 2, mul(leather.colour(), 0.9));
            }
            if (chance(random, 0.3) && neck != HIGH) o.neckTrim(neck, linen.colour());
            boolean shortSleeves = chance(random, 0.3);
            if (shortSleeves) {
                o.sleeves(linen, 0, 9, false, true);
                o.sleeves(tunic, 0, 4, false, true);
            }
            else o.sleeves(tunic, 0, 9, false, true);
            int hem = pick(random, List.of(3, 4, 5, 6));
            o.skirt(tunic, hem);
            o.legs(tunic, 0, Math.min(hem, 3), false, false);

            double extra = random.nextDouble();
            if (extra < 0.3) {
                // A sleeveless leather or wool jerkin, laced.
                Fabric jerkin = chance(random, 0.6) ? leather : f(random, MEDIEVAL_DARK, WOOL);
                o.c.wrap(JACKET, 0, 10, o.hemmed(jerkin, 10));
                if (chance(random, 0.5)) o.lacing(1, 6, hex(0xD8CCB0), mul(jerkin.colour(), 0.7));
                o.skirt(jerkin, Math.min(hem, 2));
            }
            else if (extra < 0.45) {
                o.apron(leather, 3, 7);
                o.c.at(JACKET, FRONT, 2, 1, leather.colour());
                o.c.at(JACKET, FRONT, 5, 1, leather.colour());
            }
            if (chance(random, 0.75)) o.belt(pick(random, List.of(8, 9)), leather.colour(), hex(pick(random, METALS)));
            if (chance(random, 0.35)) {
                // A pouch on the belt.
                o.block(RPANTS, FRONT, 1, 2, 0, 2, o.fabric(leather));
            }
            if (chance(random, 0.25)) o.cloak(f(random, MEDIEVAL_DYES, WOOL), 8, hex(pick(random, METALS)));
            else if (chance(random, 0.25)) o.hoodDown(f(random, MEDIEVAL_DYES, WOOL));
        }

        // Deep, earthy dyes of the halls under the mountains.
        static final List<Integer> DWARF_DYES = List.of(0x7A2A22, 0x5A2A1E, 0x2E4A2E, 0x2A3450, 0x6A5A2A, 0x4A3A2A, 0x5A5A5E, 0x8A5A2A);
        static final List<Integer> FURS = List.of(0x8A6A4A, 0x6A5038, 0xA08868, 0x4A3A2E);

        // A wide belt over two rows, with a big buckle.
        static void bigBelt(Outfit o, int row, int leather, int buckle) {
            o.c.sides(BODY, row, row + 1, (side, col, r, w) -> side == FRONT && col >= 2 && col <= 5
                    ? jitter(((col == 2 || col == 5) || r == row) ? buckle : mul(buckle, 0.75), 0.03, o.random)
                    : jitter(mul(leather, r == row ? 1 : 0.85), 0.05, o.random));
        }

        // Heavy boots up the shins, with a fur cuff and a metal-capped toe.
        static void heavyBoots(Outfit o, Fabric leather, int from, int metal) {
            o.shoes(leather, from);
            int fur = hex(pick(o.random, FURS));
            for (Box b : List.of(RLEG, LLEG)) {
                o.c.sides(b, from, from, (s, col, row, w) -> jitter(fur, 0.08, o.random));
                o.c.sides(b, 10, 11, (s, col, row, w) -> s == FRONT ? jitter(row == 11 ? mul(metal, 0.8) : metal, 0.04, o.random) : 0);
            }
        }

        // Chainmail on the outer layer: rings of grey, a shirt down the thighs with short sleeves.
        static void chainmail(Outfit o, int down) {
            int iron = hex(pick(o.random, List.of(0x9A9AA0, 0x8A8A8E, 0xA8A8A8)));
            Paint mail = (side, col, row, w) -> jitter(mul(iron, Math.floorMod(col + row, 2) == 0 ? 1.08 : 0.82), 0.05, o.random);
            o.c.wrap(JACKET, 0, 11, mail);
            for (Box b : o.c.sleeves()) {
                o.c.sides(b, 0, 4, mail);
                o.c.top(b, mail);
            }
            for (Box b : List.of(RPANTS, LPANTS))
                o.c.sides(b, 0, down, mail);
        }

        // A band of two-coloured knotwork (embroidery) on a row of a box: the hem of a tunic, a cuff.
        static void knotwork(Outfit o, Box box, int row, int colour, int colour2) {
            o.c.sides(box, row, row, (side, col, r, w) -> jitter(Math.floorMod(col, 2) == 0 ? colour : colour2, 0.03, o.random));
        }

        // Simple leather boots, or wrapped legs over low shoes.
        static void plainBoots(Outfit o, Fabric leather) {
            if (chance(o.random, 0.5)) {
                o.shoes(leather, pick(o.random, List.of(8, 9)));
                return;
            }
            Fabric wraps = f(o.random, LINENS, LINEN);
            for (Box b : List.of(RLEG, LLEG))
                o.c.sides(b, 5, 9, (side, col, row, w) -> Math.floorMod(col + row, 3) == 0
                        ? mul(cloth(wraps, side, col, row, o.random), 0.8) : cloth(wraps, side, col, row, o.random));
            o.shoes(leather, 10);
        }

        // A furred hide coat, open at the front, with a thick collar, over the arms.
        static void furCoat(Outfit o) {
            Fabric hide = f(o.random, LEATHERS, LEATHER);
            int fur = hex(pick(o.random, FURS));
            Paint coat = (side, col, row, w) -> row <= 1 || (side == FRONT && (col == 2 || col == 5))
                    ? jitter(mul(fur, Math.floorMod(col * 3 + row, 4) == 0 ? 0.8 : 1), 0.1, o.random)
                    : cloth(hide, side, col, row, o.random);
            o.c.wrap(JACKET, 0, 11, (side, col, row, w) -> side == FRONT && (col == 3 || col == 4) ? 0 : coat.at(side, col, row, w));
            for (Box b : o.c.sleeves()) {
                o.c.sides(b, 0, 9, (side, col, row, w) -> row >= 8 ? jitter(fur, 0.1, o.random) : cloth(hide, side, col, row, o.random));
                o.c.top(b, o.fabric(hide));
            }
            o.skirt(hide, 4);
        }

        // A waistcoat of a second cloth, with metal buttons down the front.
        static void waistcoat(Outfit o, int metal) {
            Fabric vest = f(o.random, DWARF_DYES, WOOL);
            o.c.sides(JACKET, 0, 9, (side, col, row, w) -> side == FRONT && col == 4 ? 0 : cloth(vest, side, col, row, o.random));
            for (int row = 1; row <= 8; row += 2) o.c.at(JACKET, FRONT, 3, row, jitter(metal, 0.04, o.random));
        }

        // A quilted, padded jacket: stitched lines across it.
        static void gambeson(Outfit o) {
            Fabric padding = f(o.random, List.of(0xC8B48A, 0xA08A60, 0x8A7A5A, 0x6A5A42, 0x7A2A22), LINEN);
            Paint quilt = (side, col, row, w) -> {
                int px = cloth(padding, side, col, row, o.random);
                return (row % 3 == 2 || (side == FRONT && col == 4)) ? mul(px, 0.82) : px;
            };
            o.c.wrap(JACKET, 0, 11, quilt);
            for (Box b : o.c.sleeves()) {
                o.c.sides(b, 0, 9, quilt);
                o.c.top(b, quilt);
            }
            o.skirt(padding, 4);
        }

        static void dwarfMale(Outfit o) {
            Random random = o.random;
            Fabric tunic = f(random, DWARF_DYES, WOOL), leather = f(random, LEATHERS, LEATHER);
            Fabric trousers = chance(random, 0.3)
                    ? new Fabric(hex(pick(random, MEDIEVAL_DARK)), STRIPES, hex(pick(random, DWARF_DYES)))
                    : f(random, MEDIEVAL_DARK, WOOL);
            int metal = hex(pick(random, METALS));
            int embroidery = hex(pick(random, List.of(0xC8A040, 0xD8CCB0, 0x7A2A22, 0x2E4A2E, 0x2A3450)));

            o.legs(trousers, 0, 11, false, false);
            if (chance(random, 0.5)) heavyBoots(o, leather, pick(random, List.of(6, 7)), metal);
            else plainBoots(o, leather);

            boolean bareArms = chance(random, 0.2);
            o.torso(tunic, 0, 11, pick(random, List.of(HIGH, ROUND, V)));
            if (bareArms) {
                // A sleeveless tunic, with leather bracers.
                for (Box b : o.c.arms()) o.c.sides(b, 6, 9, o.fabric(leather));
            }
            else {
                o.sleeves(tunic, 0, pick(random, List.of(9, 9, 6)), false, true);
                if (chance(random, 0.3)) for (Box b : o.c.arms()) o.c.sides(b, 6, 9, o.fabric(leather));
            }
            int hem = pick(random, List.of(2, 3, 4));
            o.skirt(tunic, hem);
            o.legs(tunic, 0, Math.min(hem, 2), false, false);
            if (chance(random, 0.45)) {
                // Knotwork on the hem and the cuffs.
                int second = mul(embroidery, 0.6);
                for (Box b : List.of(RPANTS, LPANTS)) knotwork(o, b, hem, embroidery, second);
                if (!bareArms) for (Box b : o.c.arms()) knotwork(o, b, 9, embroidery, second);
            }

            double over = random.nextDouble();
            if (over < 0.12) chainmail(o, pick(random, List.of(3, 4)));
            else if (over < 0.27) {
                o.c.wrap(JACKET, 0, 10, o.hemmed(leather, 10));
                o.lacing(1, 5, hex(0xD8CCB0), mul(leather.colour(), 0.7));
            }
            else if (over < 0.42) o.apron(leather, 2, 8);
            else if (over < 0.54) waistcoat(o, metal);
            else if (over < 0.64) furCoat(o);
            else if (over < 0.72) gambeson(o);
            // Else just the tunic.

            if (chance(random, 0.7)) bigBelt(o, 7, mul(leather.colour(), 0.9), metal);
            else {
                // A sash, knotted at the side.
                int sash = hex(pick(random, DWARF_DYES));
                o.c.sides(BODY, 7, 8, (side, col, row, w) -> jitter(mul(sash, row == 8 ? 0.85 : 1), 0.04, random));
                o.block(RPANTS, RIGHT, 1, 2, 0, 3, (side, col, row, w) -> jitter(sash, 0.04, random));
            }
            if (chance(random, 0.4)) o.block(LPANTS, FRONT, 0, 1, 0, 2, o.fabric(leather));   // pouch
            if (chance(random, 0.2)) o.block(RPANTS, FRONT, 2, 3, 0, 3, o.fabric(leather));   // tool pouch

            double top = random.nextDouble();
            if (top < 0.15) {
                Fabric fur = new Fabric(hex(pick(random, FURS)), WOOL);
                o.c.sides(JACKET, 0, 1, (s2, col, row, w) -> jitter(mul(fur.colour(), Math.floorMod(col * 3 + row, 4) == 0 ? 0.8 : 1), 0.1, random));
                o.c.top(JACKET, (s2, col, row, w) -> jitter(fur.colour(), 0.1, random));
                for (Box b : o.c.sleeves()) {
                    o.c.sides(b, 0, 1, (s2, col, row, w) -> jitter(fur.colour(), 0.1, random));
                    o.c.top(b, (s2, col, row, w) -> jitter(fur.colour(), 0.1, random));
                }
            }
            else if (top < 0.3) o.cloak(f(random, DWARF_DYES, WOOL), 9, metal);
            else if (top < 0.45) o.hoodDown(f(random, DWARF_DYES, WOOL));
        }

        static void dwarfFemale(Outfit o) {
            Random random = o.random;
            Fabric dress = f(random, DWARF_DYES, WOOL), linen = f(random, LINENS, LINEN), leather = f(random, LEATHERS, LEATHER);
            int metal = hex(pick(random, METALS));
            int embroidery = hex(pick(random, List.of(0xC8A040, 0xD8CCB0, 0x7A2A22, 0x2E4A2E, 0x2A3450)));

            o.legs(dress, 0, 10, false, false);
            if (chance(random, 0.5)) heavyBoots(o, leather, 8, metal);
            else o.shoes(leather, pick(random, List.of(9, 10, 11)));
            int neck = pick(random, List.of(ROUND, SQUARE, SCOOP));
            o.torso(dress, 0, 11, neck);
            o.neckTrim(neck, linen.colour());
            if (chance(random, 0.35)) {
                o.sleeves(linen, 0, 9, false, true);
                o.sleeves(dress, 0, 5, false, true);
            }
            else o.sleeves(dress, 0, 9, false, true);
            int hem = pick(random, List.of(8, 9, 10));
            o.skirt(dress, hem);
            if (chance(random, 0.45)) for (Box b : List.of(RPANTS, LPANTS)) knotwork(o, b, hem, embroidery, mul(embroidery, 0.6));

            double over = random.nextDouble();
            if (over < 0.3) {
                Fabric bodice = chance(random, 0.6) ? leather : f(random, MEDIEVAL_DARK, WOOL);
                o.c.sides(JACKET, 2, 8, o.fabric(bodice));
                o.lacing(2, 7, linen.colour(), mul(bodice.colour(), 0.7));
            }
            else if (over < 0.5) waistcoat(o, metal);
            else if (over < 0.6) furCoat(o);
            if (chance(random, 0.35)) o.apron(chance(random, 0.5) ? leather : linen, 8, Math.min(hem, 8));
            if (chance(random, 0.65)) bigBelt(o, 7, mul(leather.colour(), 0.9), metal);
            else o.belt(7, hex(pick(random, DWARF_DYES)), metal);
            if (chance(random, 0.3)) o.block(LPANTS, FRONT, 0, 1, 0, 2, o.fabric(leather));   // pouch
            double top = random.nextDouble();
            if (top < 0.2) {
                Fabric shawl = f(random, DWARF_DYES, WOOL);
                o.c.wrap(JACKET, 0, 2, o.hemmed(shawl, 2));
                o.sleeves(shawl, 0, 2, true, true);
            }
            else if (top < 0.35) o.cloak(f(random, DWARF_DYES, WOOL), 10, metal);
            else if (top < 0.45) o.hoodDown(f(random, DWARF_DYES, WOOL));
        }

        static void medievalFemale(Outfit o) {
            Random random = o.random;
            Fabric dress = f(random, MEDIEVAL_DYES, chance(random, 0.5) ? WOOL : LINEN);
            Fabric linen = f(random, LINENS, LINEN), leather = f(random, LEATHERS, LEATHER);
            int neck = pick(random, List.of(ROUND, SCOOP, SQUARE, SCOOP));

            o.legs(dress, 0, 10, false, false);
            o.shoes(leather, 11);
            o.torso(dress, 0, 11, neck);
            if (neck != ROUND || chance(random, 0.5)) o.neckTrim(neck, linen.colour());
            if (chance(random, 0.35)) {
                o.sleeves(linen, 0, 9, false, true);
                o.sleeves(dress, 0, 6, false, true);
            }
            else o.sleeves(dress, 0, 9, false, true);
            o.skirt(dress, 10);

            if (chance(random, 0.4)) {
                // A laced bodice on the outer layer.
                Fabric bodice = chance(random, 0.5) ? f(random, MEDIEVAL_DARK, WOOL) : f(random, MEDIEVAL_DYES, WOOL);
                o.c.sides(JACKET, 2, 8, o.fabric(bodice));
                o.lacing(2, 7, linen.colour(), mul(bodice.colour(), 0.7));
            }
            if (chance(random, 0.4)) o.apron(linen, 7, 9);
            else if (chance(random, 0.5)) o.belt(7, chance(random, 0.5) ? leather.colour() : mul(dress.colour(), 0.6), hex(pick(random, METALS)));
            if (chance(random, 0.2)) {
                // A shawl over the shoulders.
                Fabric shawl = f(random, MEDIEVAL_DYES, WOOL);
                o.c.wrap(JACKET, 0, 2, o.hemmed(shawl, 2));
                o.sleeves(shawl, 0, 2, true, true);
            }
            else if (chance(random, 0.2)) o.cloak(f(random, MEDIEVAL_DYES, WOOL), 10, hex(pick(random, METALS)));
        }

        static final List<Integer> MODERN_COLOURS = List.of(
                0xE8E8E8, 0x2A2A2E, 0x6A6E74, 0x3A4A7A, 0x8A2A2A, 0x2E5A3A, 0xC8B48A, 0x4A6A9A,
                0xD8A030, 0x6A3A6A, 0xE0E0D0, 0x3A6A6A, 0xB85A3A, 0x9AB0C8, 0x2A3A4A);
        static final List<Integer> DENIMS = List.of(0x3A5480, 0x2E4468, 0x4A6A98, 0x24304A, 0x5A7AA8, 0x2A2A30);
        static final List<Integer> CHINOS = List.of(0xB8A57E, 0x8A7A5A, 0x3A4458, 0x5A5A5E, 0x6A5A40, 0x2E2E32);

        static void modernTop(Outfit o, boolean allowJacket) {
            Random random = o.random;
            Fabric plain = f(random, MODERN_COLOURS, PLAIN);
            Fabric top = chance(random, 0.25) ? new Fabric(plain.colour(), STRIPES, hex(pick(random, MODERN_COLOURS))) : plain;
            double kind = random.nextDouble();
            if (kind < 0.35) {
                // T-shirt, sometimes printed or striped.
                o.torso(top, 0, 11, ROUND);
                o.sleeves(top, 0, 3, false, true);
                if (top.texture() == PLAIN && chance(random, 0.35)) {
                    int print = hex(pick(random, MODERN_COLOURS));
                    for (int row = 3; row <= 5; row++)
                        for (int col = 2; col <= 5; col++)
                            if (row != 4 || col == 2 || col == 5 || chance(random, 0.5)) o.c.at(BODY, FRONT, col, row, jitter(print, 0.03, random));
                }
            }
            else if (kind < 0.55) {
                // Shirt with a collar and buttons, sleeves rolled up or not.
                Fabric shirt = chance(random, 0.25)
                        ? new Fabric(hex(pick(random, MODERN_COLOURS)), CHECK, hex(pick(random, MODERN_COLOURS)))
                        : new Fabric(hex(pick(random, List.of(0xF0F0EE, 0xB8CCE4, 0xE8D0D0, 0xD8D8D0, 0x8AA0C0))), LINEN);
                o.torso(shirt, 0, 11, ROUND);
                o.sleeves(shirt, 0, chance(random, 0.4) ? 5 : 9, false, true);
                o.c.sides(JACKET, 0, 0, (s, col, row, w) -> (s == FRONT && (col == 3 || col == 4)) ? 0 : mul(cloth(shirt, s, col, row, random), 1.04));
                for (int row = 1; row < 11; row += 2) o.c.at(BODY, FRONT, 3, row, mul(shirt.colour(), 0.8));
            }
            else if (kind < 0.72) {
                // Hoodie, with its hood down, a pocket and strings.
                Fabric hoodie = plain;
                o.torso(hoodie, 0, 11, HIGH);
                o.sleeves(hoodie, 0, 9, false, true);
                o.c.sides(BODY, 11, 11, (s, col, row, w) -> mul(cloth(hoodie, s, col, row, random), 0.85));
                o.hoodDown(top);
                for (int col = 1; col <= 6; col++) o.c.at(BODY, FRONT, col, 7, mul(hoodie.colour(), 0.82));
                for (int row = 8; row <= 10; row++) { o.c.at(BODY, FRONT, 1, row, mul(hoodie.colour(), 0.82)); o.c.at(BODY, FRONT, 6, row, mul(hoodie.colour(), 0.82)); }
                int string = hex(0xE8E8E8);
                o.c.at(BODY, FRONT, 2, 1, string); o.c.at(BODY, FRONT, 2, 2, string);
                o.c.at(BODY, FRONT, 5, 1, string); o.c.at(BODY, FRONT, 5, 2, string);
                allowJacket = false;
            }
            else if (kind < 0.88) {
                // Knitted sweater, sometimes with a band.
                Fabric knit = new Fabric(plain.colour(), KNIT);
                o.torso(knit, 0, 11, ROUND);
                o.sleeves(knit, 0, 9, false, true);
                if (chance(random, 0.4)) {
                    int band = hex(pick(random, MODERN_COLOURS));
                    o.c.sides(BODY, 3, 4, (s, col, row, w) -> Math.floorMod(col + row, 2) == 0 ? jitter(band, 0.03, random) : 0);
                }
            }
            else {
                // Polo shirt.
                o.torso(plain, 0, 11, ROUND);
                o.sleeves(plain, 0, 3, false, true);
                o.c.sides(JACKET, 0, 0, (s, col, row, w) -> (s == FRONT && (col == 3 || col == 4)) ? 0 : mul(cloth(plain, s, col, row, random), 1.05));
                o.c.at(BODY, FRONT, 3, 1, mul(plain.colour(), 0.8));
                o.c.at(BODY, FRONT, 3, 2, mul(plain.colour(), 0.8));
            }

            if (allowJacket && chance(random, 0.3)) {
                // An open jacket: leather, denim, a blazer or a bomber.
                Fabric jacket = pick(random, List.of(
                        new Fabric(hex(0x1E1E20), LEATHER), new Fabric(hex(0x4A3020), LEATHER), new Fabric(hex(0x3A5480), DENIM),
                        new Fabric(hex(0x2A3048), WOOL), new Fabric(hex(0x4A4A30), PLAIN), new Fabric(hex(0x3A3A3E), WOOL)));
                o.c.wrap(JACKET, 0, 11, (s, col, row, w) -> (s == FRONT && col >= 2 && col <= 5) ? 0 : cloth(jacket, s, col, row, random));
                o.sleeves(jacket, 0, 9, true, true);
            }
        }

        static void modernShoes(Outfit o) {
            Random random = o.random;
            double kind = random.nextDouble();
            if (kind < 0.5) o.sneakers(hex(pick(random, List.of(0xE8E8E8, 0x2A2A2E, 0x6A6E74, 0x8A2A2A, 0x3A4A7A, 0xC8C8C0))), hex(pick(random, List.of(0xF0F0F0, 0xE8E4DA, 0x2A2A2A))));
            else if (kind < 0.75) o.shoes(f(random, LEATHERS, LEATHER), 8);
            else o.shoes(new Fabric(hex(pick(random, List.of(0x1A1A1C, 0x3A2418))), SILK), 10);
        }

        static void modernMale(Outfit o) {
            Random random = o.random;
            double bottoms = random.nextDouble();
            if (bottoms < 0.5) o.legs(f(random, DENIMS, DENIM), 0, 11, false, false);
            else if (bottoms < 0.75) o.legs(f(random, CHINOS, PLAIN), 0, 11, false, false);
            else if (bottoms < 0.88) {
                o.legs(new Fabric(hex(pick(random, List.of(0x6A6A6E, 0x2A2A2E, 0x2A3A5A))), KNIT), 0, 9, false, true);
            }
            else {
                // Shorts and socks.
                o.legs(f(random, chance(random, 0.5) ? DENIMS : CHINOS, PLAIN), 0, 5, false, true);
                o.c.sides(RLEG, 9, 9, (s, col, row, w) -> hex(0xE8E8E8));
                o.c.sides(LLEG, 9, 9, (s, col, row, w) -> hex(0xE8E8E8));
            }
            modernShoes(o);
            modernTop(o, true);
            if (chance(random, 0.3)) o.belt(11, hex(pick(random, List.of(0x2A1E18, 0x5A3A22, 0x1A1A1A))), hex(0xA8A8A8));
        }

        static void modernFemale(Outfit o) {
            Random random = o.random;
            double bottoms = random.nextDouble();
            boolean dress = false;
            if (bottoms < 0.35) o.legs(f(random, DENIMS, DENIM), 0, 11, false, false);
            else if (bottoms < 0.6) {
                // A skirt, with tights or bare legs.
                Fabric skirt = chance(random, 0.3) ? new Fabric(hex(pick(random, MODERN_COLOURS)), CHECK, hex(pick(random, MODERN_COLOURS))) : f(random, MODERN_COLOURS, PLAIN);
                if (chance(random, 0.4)) o.legs(new Fabric(hex(pick(random, List.of(0x1E1E22, 0x3A2E2A, 0x2A2A3A))), SILK), 0, 11, false, false);
                o.legs(skirt, 0, 3, false, false);
                o.skirt(skirt, pick(random, List.of(4, 5, 6, 7)));
            }
            else if (bottoms < 0.8) {
                // A dress: same cloth on the body and the skirt.
                Fabric cloth = chance(random, 0.3) ? new Fabric(hex(pick(random, MODERN_COLOURS)), FLORAL, hex(pick(random, MODERN_COLOURS))) : f(random, MODERN_COLOURS, PLAIN);
                o.torso(cloth, 0, 11, pick(random, List.of(ROUND, SCOOP, V)));
                o.sleeves(cloth, 0, pick(random, List.of(1, 3, 9)), false, true);
                o.legs(cloth, 0, 3, false, false);
                o.skirt(cloth, pick(random, List.of(5, 6, 8, 10)));
                if (chance(random, 0.4)) o.belt(7, mul(cloth.colour(), 0.6), mul(cloth.colour(), 0.6));
                dress = true;
            }
            else if (bottoms < 0.9) o.legs(new Fabric(hex(pick(random, List.of(0x1A1A1E, 0x2A2A3A, 0x3A3A40))), SILK), 0, 11, false, false);
            else o.legs(f(random, CHINOS, PLAIN), 0, 11, false, false);

            double shoes = random.nextDouble();
            if (shoes < 0.4) o.sneakers(hex(pick(random, List.of(0xE8E8E8, 0x2A2A2E, 0xE8B4B4, 0x9AB0C8))), hex(0xF0F0F0));
            else if (shoes < 0.7) o.shoes(new Fabric(hex(pick(random, List.of(0x1A1A1C, 0x5A3A22, 0x8A2A2A, 0xC8B48A))), SILK), 11);
            else o.shoes(f(random, LEATHERS, LEATHER), 7);

            if (!dress) {
                if (chance(random, 0.25)) {
                    // Blouse.
                    Fabric blouse = new Fabric(hex(pick(random, List.of(0xF4F0EA, 0xE8D4DC, 0xD4E0EC, 0xF0E4C8, 0xE0E8D8))), SILK);
                    o.torso(blouse, 0, 11, pick(random, List.of(SCOOP, V, ROUND)));
                    o.sleeves(blouse, 0, pick(random, List.of(3, 6, 9)), false, true);
                }
                else modernTop(o, true);
                if (chance(random, 0.15)) {
                    // Cardigan.
                    Fabric cardigan = new Fabric(hex(pick(random, MODERN_COLOURS)), KNIT);
                    o.c.wrap(JACKET, 0, 11, (s, col, row, w) -> (s == FRONT && col >= 2 && col <= 5) ? 0 : cloth(cardigan, s, col, row, random));
                    o.sleeves(cardigan, 0, 9, true, true);
                }
            }
        }

        static final List<Integer> THOBES = List.of(0xF2F2EE, 0xF2F2EE, 0xEAE4D4, 0xD8D8D4, 0xD8CCB0, 0xC8D4DC, 0x8A7A62, 0x3A3E4A);
        static final List<Integer> SCARVES = List.of(0x1A1A1E, 0xD8CCB0, 0xF0EEE8, 0xC8A0A0, 0x2A3048, 0x5A6440, 0x6A2A34, 0x8A7A9A, 0x3A5A6A);

        static void arabMale(Outfit o) {
            Random random = o.random;
            Fabric thobe = f(random, THOBES, LINEN);
            int leather = hex(pick(random, LEATHERS));
            o.legs(thobe, 0, 10, false, false);
            o.sandals(leather, false);
            o.torso(thobe, 0, 11, HIGH);
            for (int row = 0; row < 5; row++) o.c.at(BODY, FRONT, 3, row, mul(thobe.colour(), row % 2 == 0 ? 0.8 : 0.9));
            o.sleeves(thobe, 0, 9, false, true);
            o.skirt(thobe, 10);

            if (chance(random, 0.35)) {
                // A bisht: an open cloak with golden edges.
                Fabric bisht = new Fabric(hex(pick(random, List.of(0x1A1A1E, 0x3A2A1E, 0x6A5232, 0xC8B48A, 0x2A2A3A))), WOOL);
                int gold = hex(0xC8A040);
                o.c.wrap(JACKET, 0, 11, (s, col, row, w) -> {
                    if (s == FRONT && col >= 2 && col <= 5) return 0;
                    if (s == FRONT && (col == 1 || col == 6)) return jitter(gold, 0.04, random);
                    return cloth(bisht, s, col, row, random);
                });
                o.sleeves(bisht, 0, 7, true, true);
                for (Box b : List.of(RPANTS, LPANTS))
                    o.c.sides(b, 0, 10, (s, col, row, w) -> s == BACK || (b == RPANTS ? s == RIGHT : s == LEFT) ? cloth(bisht, s, col, row, random) : 0);
            }
            if (chance(random, 0.45)) {
                // A keffiyeh held by a black agal, over the head and the shoulders.
                Fabric cloth = chance(random, 0.5)
                        ? new Fabric(hex(0xF0EEE8), PLAIN)
                        : new Fabric(hex(0xF0EEE8), CHECK, hex(pick(random, List.of(0xA02A2A, 0x1E1E22))));
                headscarf(o, cloth, true);
                int agal = hex(0x1A1A1C);
                o.c.sides(HAT, 1, 1, (s, col, row, w) -> (s == FRONT && col >= 1 && col <= 6) ? 0 : jitter(agal, 0.05, random));
                o.c.sides(JACKET, 0, 3, (s, col, row, w) -> s == BACK ? cloth(cloth, s, col, row, random) : 0);
            }
        }

        // A scarf over the hair, the ears and the neck, on both layers of the head, leaving the face bare.
        static void headscarf(Outfit o, Fabric cloth, boolean forehead) {
            Paint p = o.fabric(cloth);
            for (Box b : List.of(HEAD, HAT)) {
                o.c.top(b, p);
                o.c.sides(b, 0, 7, (s, col, row, w) -> {
                    if (s != FRONT) return p.at(s, col, row, w);
                    boolean frame = row == 0 || (forehead && row == 1) || col == 0 || col == 7;
                    return frame ? p.at(s, col, row, w) : 0;
                });
            }
            o.c.bottom(HAT, p);
        }

        static void arabFemale(Outfit o) {
            Random random = o.random;
            Fabric abaya = new Fabric(hex(pick(random, List.of(0x1A1A1E, 0x1A1A1E, 0x1E2234, 0x2E2420, 0x2E2E30, 0x3A2A3A, 0x2A3A30))), SILK);
            o.legs(abaya, 0, 10, false, false);
            o.shoes(new Fabric(hex(0x1A1A1C), LEATHER), 11);
            o.torso(abaya, 0, 11, HIGH);
            o.sleeves(abaya, 0, 9, false, true);
            o.sleeves(abaya, 5, 9, true, true);
            o.skirt(abaya, 10);
            if (chance(random, 0.4)) {
                // Embroidered edges.
                int trim = hex(pick(random, List.of(0xC8A040, 0xA02A3A, 0x3A8A8A, 0xC8C8C8)));
                for (int row = 0; row < 12; row++) o.c.at(BODY, FRONT, 4, row, jitter(trim, 0.04, random));
                for (Box b : o.c.arms()) o.c.sides(b, 9, 9, (s, col, row, w) -> jitter(trim, 0.04, random));
                for (Box b : List.of(RPANTS, LPANTS)) o.c.sides(b, 10, 10, (s, col, row, w) -> jitter(trim, 0.04, random));
            }
            if (chance(random, 0.7)) {
                Fabric hijab = new Fabric(hex(pick(random, SCARVES)), SILK);
                headscarf(o, hijab, false);
                o.c.wrap(JACKET, 0, 1, o.fabric(hijab));
            }
        }

        static final List<Integer> ROMAN_TUNICS = List.of(0xEAE2CC, 0xE0D6BA, 0xD8CCB0, 0x9A3A2A, 0x8A6A44, 0x6A7A9A, 0xB08A48, 0x7A8A5A, 0xA0522D);
        static final List<Integer> ROMAN_STOLAS = List.of(0xA8C0D8, 0xE0B050, 0xD8A0A0, 0x9AB08A, 0xEAE2CC, 0xB8A0C8, 0xC87A50, 0x7A9AB0);

        // ---- Greek ----

        static final List<Integer> GREEK_CLOTHS = List.of(0xF0ECE0, 0xEAE2CC, 0xE0D6BA, 0xC8A060, 0x6A88B0, 0xA84A3A, 0x7A9A7A, 0xD8B890, 0x9A6A9A);

        // A band of Greek key (meander) on two rows of a box, from row `row`.
        static void meander(Outfit o, Box box, int row, int colour) {
            o.c.sides(box, row, row + 1, (side, col, r, w) -> {
                int k = Math.floorMod(col, 4), top = r - row;
                boolean on = top == 0 ? k != 3 : (k == 0 || k == 2);
                return on ? jitter(colour, 0.03, o.random) : 0;
            });
        }

        // A himation: a large cloth draped across the body, over the left shoulder and arm.
        static void himation(Outfit o, Fabric cloth, int down) {
            Random random = o.random;
            o.c.sides(JACKET, 0, 11, (s, col, row, w) -> {
                boolean on = switch (s) {
                    case FRONT -> col + row >= 5 && col + row <= 12;
                    case BACK -> (7 - col) + row >= 3;
                    case LEFT -> true;
                    default -> row >= 5;
                };
                return on ? cloth(cloth, s, col, row, random) : 0;
            });
            o.c.top(JACKET, (s, col, row, w) -> col >= 4 ? cloth(cloth, s, col, row, random) : 0);
            Box leftSleeve = leftSleeve(o.c.aw());
            o.c.sides(leftSleeve, 0, 5, o.hemmed(cloth, 5));
            o.c.top(leftSleeve, o.fabric(cloth));
            o.c.sides(LPANTS, 0, down, o.hemmed(cloth, down));
        }

        static void greekMale(Outfit o) {
            Random random = o.random;
            Fabric chiton = f(random, GREEK_CLOTHS, LINEN);
            int leather = hex(pick(random, LEATHERS));
            o.sandals(leather, chance(random, 0.6));
            o.legs(chiton, 0, 3, false, false);
            o.torso(chiton, 0, 11, ROUND);
            o.sleeves(chiton, 0, pick(random, List.of(1, 2, 3)), false, true);
            int hem = pick(random, List.of(4, 5, 6));
            o.skirt(chiton, hem);
            int border = hex(pick(random, List.of(0x2A3458, 0x8A2A22, 0xC8A040, 0x2A2A2A)));
            if (chance(random, 0.4)) for (Box b : List.of(RPANTS, LPANTS)) meander(o, b, hem - 1, border);
            // A cord around the waist.
            o.c.sides(BODY, 7, 7, (s, col, row, w) -> jitter(mul(chiton.colour(), 0.7), 0.04, random));
            if (chance(random, 0.45)) himation(o, f(random, GREEK_CLOTHS, WOOL), 8);
            else if (chance(random, 0.25)) o.cloak(f(random, GREEK_CLOTHS, WOOL), 5, hex(0xC8A040));   // chlamys
        }

        static void greekFemale(Outfit o) {
            Random random = o.random;
            Fabric peplos = f(random, GREEK_CLOTHS, LINEN);
            o.sandals(hex(pick(random, LEATHERS)), false);
            o.legs(peplos, 0, 10, false, false);
            o.torso(peplos, 0, 11, pick(random, List.of(ROUND, V, SCOOP)));
            o.sleeves(peplos, 0, chance(random, 0.6) ? 2 : 4, false, true);
            o.skirt(peplos, 10);
            // A girdle under the bust, and folds of the overfold at the waist.
            int girdle = chance(random, 0.5) ? hex(0xC8A040) : mul(peplos.colour(), 0.6);
            o.c.sides(BODY, 3, 3, (s, col, row, w) -> jitter(girdle, 0.03, random));
            o.c.sides(JACKET, 6, 7, (s, col, row, w) -> s == FRONT || s == BACK ? jitter(mul(peplos.colour(), row == 7 ? 0.85 : 1.03), 0.03, random) : 0);
            if (chance(random, 0.4))
                for (Box b : List.of(RPANTS, LPANTS)) meander(o, b, 8, hex(pick(random, List.of(0x2A3458, 0x8A2A22, 0xC8A040))));
            if (chance(random, 0.45)) himation(o, f(random, GREEK_CLOTHS, WOOL), 9);
        }

        // ---- South Asian (painted for "greek", with the chitons) ----

        static final List<Integer> INDIAN_BRIGHT = List.of(0xE07A10, 0xC81E5A, 0x1E8A5A, 0x1E8AA8, 0xB01E1E, 0xE0B020, 0x6A2A8A, 0xF0E0C0, 0x2A3A8A);
        static final int GOLD = 0xFFC8A040;

        static void southAsianMale(Outfit o) {
            Random random = o.random;
            Fabric kurta = new Fabric(hex(pick(random, List.of(0xF0ECE0, 0xE8E0C8, 0xD8C8A0, 0xE07A10, 0x1E8AA8, 0x6A2A8A, 0xB01E1E, 0x8A7A5A))), SILK);
            Fabric pyjama = new Fabric(hex(pick(random, List.of(0xF0ECE0, 0xEAE2CC, 0xD8D0C0, 0xC8B890))), LINEN);
            o.legs(pyjama, 0, 10, false, false);
            o.shoes(new Fabric(hex(pick(random, List.of(0x8A5A2A, 0xC8A040, 0x5A2A1E))), LEATHER), 11);   // mojari
            o.torso(kurta, 0, 11, HIGH);
            for (int row = 0; row < 5; row++) o.c.at(BODY, FRONT, 3, row, mul(kurta.colour(), row % 2 == 0 ? 0.75 : 0.9));
            o.sleeves(kurta, 0, 9, false, true);
            o.skirt(kurta, pick(random, List.of(5, 6, 7)));   // the kurta down to the knees
            if (chance(random, 0.35)) {
                // A short sleeveless jacket.
                Fabric vest = new Fabric(hex(pick(random, INDIAN_BRIGHT)), SILK);
                o.c.sides(JACKET, 0, 8, (s, col, row, w) -> s == FRONT && (col == 3 || col == 4) ? 0
                        : s == FRONT && (col == 2 || col == 5) ? jitter(GOLD, 0.04, random) : cloth(vest, s, col, row, random));
            }
            if (chance(random, 0.35)) {
                // A turban, wrapped around the head.
                int turban = hex(pick(random, INDIAN_BRIGHT));
                Paint wrap = (side, col, row, w) -> jitter(mul(turban, Math.floorMod(col + row * 2, 3) == 0 ? 0.85 : 1.05), 0.03, random);
                o.c.top(HAT, wrap);
                o.c.sides(HAT, 0, 2, wrap);
                o.c.top(HEAD, wrap);
                o.c.sides(HEAD, 0, 1, wrap);
                if (chance(random, 0.5)) o.c.at(HAT, FRONT, 4, 1, GOLD);   // a jewel
            }
        }

        static void southAsianFemale(Outfit o) {
            Random random = o.random;
            int main = hex(pick(random, INDIAN_BRIGHT)), second = hex(pick(random, INDIAN_BRIGHT));
            o.shoes(new Fabric(hex(pick(random, List.of(0xC8A040, 0x8A5A2A, 0xB01E1E))), SILK), 11);
            if (chance(random, 0.55)) {
                // A sari: a short blouse (choli), the bare midriff, the long skirt, and the pallu draped
                // across the body over the left shoulder, with a gold border.
                Fabric choli = new Fabric(second, SILK), sari = new Fabric(main, SILK);
                o.torso(choli, 0, 4, SCOOP);
                o.sleeves(choli, 0, 2, false, true);
                o.torso(sari, 9, 11, HIGH);
                o.legs(sari, 0, 10, false, false);
                o.skirt(sari, 10);
                for (Box b : List.of(RPANTS, LPANTS)) o.c.sides(b, 10, 10, (s, col, row, w) -> jitter(GOLD, 0.04, random));
                o.c.sides(JACKET, 0, 11, (s, col, row, w) -> {
                    boolean on = switch (s) {
                        case FRONT -> col + row >= 6 && col + row <= 11;
                        case BACK -> (7 - col) + row >= 2 && (7 - col) + row <= 9;
                        case LEFT -> row <= 9;
                        default -> false;
                    };
                    if (!on) return 0;
                    boolean edge = s == FRONT && (col + row == 6 || col + row == 11);
                    return edge ? jitter(GOLD, 0.04, random) : cloth(sari, s, col, row, random);
                });
                o.c.top(JACKET, (s, col, row, w) -> col >= 4 ? cloth(sari, s, col, row, random) : 0);
                Box leftSleeve = leftSleeve(o.c.aw());
                o.c.sides(leftSleeve, 0, 3, o.fabric(sari));
                o.c.top(leftSleeve, o.fabric(sari));
            }
            else {
                // Salwar kameez: a long tunic, loose trousers, a dupatta over the shoulders.
                Fabric kameez = new Fabric(main, chance(random, 0.4) ? FLORAL : SILK, GOLD);
                Fabric salwar = new Fabric(second, SILK);
                o.legs(salwar, 0, 10, false, false);
                o.torso(kameez, 0, 11, pick(random, List.of(ROUND, V)));
                o.sleeves(kameez, 0, pick(random, List.of(6, 9)), false, true);
                o.skirt(kameez, pick(random, List.of(5, 6, 7)));
                int dupatta = hex(pick(random, INDIAN_BRIGHT));
                o.c.sides(JACKET, 0, 2, (s, col, row, w) -> s == BACK || row == 0 ? jitter(dupatta, 0.03, random) : 0);
                o.c.sides(JACKET, 0, 9, (s, col, row, w) -> s == FRONT && (col == 0 || col == 7) ? jitter(row == 9 ? GOLD : dupatta, 0.03, random) : 0);
            }
        }

        // ---- American Indian (indian) ----

        static final List<Integer> BUCKSKIN = List.of(0xC8A47A, 0xB8946A, 0xA8845A, 0xD4B48A, 0x9A7450);
        static final List<Integer> BEADS = List.of(0x2AA8A0, 0xB01E1E, 0xF0ECE0, 0x1E1E22, 0xE0B020, 0x2A4AA8);

        // A band of beadwork on a row: a repeating pattern of three colours.
        static void beadwork(Outfit o, Box box, int row, int[] colours) {
            o.c.sides(box, row, row, (side, col, r, w) -> jitter(colours[Math.floorMod(col, colours.length)], 0.02, o.random));
        }

        // Fringes: every other pixel of a row of the outer layer, a shade darker.
        static void fringe(Outfit o, Box box, int row, int colour) {
            o.c.sides(box, row, row, (side, col, r, w) -> col % 2 == 0 ? jitter(mul(colour, 0.85), 0.04, o.random) : 0);
        }

        // Moccasins, with a beaded top.
        static void moccasins(Outfit o, int leather, int[] beads) {
            for (Box b : List.of(RLEG, LLEG)) {
                o.c.wrap(b, 10, 11, (side, col, row, w) -> jitter(mul(leather, row == 11 || side == BOTTOM ? 0.8 : 1), 0.04, o.random));
                o.c.sides(b, 10, 10, (side, col, row, w) -> side == FRONT ? jitter(beads[col % beads.length], 0.02, o.random) : 0);
            }
        }

        // A woven blanket: bands and zigzags of a few colours.
        static Paint blanket(Outfit o) {
            int[] colours = { hex(pick(o.random, List.of(0xB01E1E, 0x8A2A22, 0x2A3458))), hex(0xF0ECE0), hex(0x1E1E22),
                    hex(pick(o.random, List.of(0xE0B020, 0x2AA8A0, 0x7A5A3A))) };
            return (side, col, row, w) -> {
                int band = Math.floorMod(row, 6);
                int c = band < 2 ? colours[0] : band == 2 ? colours[2] : Math.floorMod(col + row, 4) == 0 ? colours[3] : colours[1];
                return jitter(mul(c, side == FRONT ? 1 : 0.92), 0.03, o.random);
            };
        }

        static void nativeMale(Outfit o) {
            Random random = o.random;
            Fabric buckskin = new Fabric(hex(pick(random, BUCKSKIN)), LEATHER);
            int[] beads = { hex(pick(random, BEADS)), hex(pick(random, BEADS)), hex(pick(random, BEADS)) };
            // Buckskin leggings with a fringe down the outer side, and moccasins.
            o.legs(buckskin, 0, 9, false, false);
            o.c.sides(RPANTS, 2, 9, (side, col, row, w) -> side == RIGHT && col == 0 && row % 2 == 0 ? jitter(mul(buckskin.colour(), 0.85), 0.04, random) : 0);
            o.c.sides(LPANTS, 2, 9, (side, col, row, w) -> side == LEFT && col == 3 && row % 2 == 0 ? jitter(mul(buckskin.colour(), 0.85), 0.04, random) : 0);
            moccasins(o, mul(buckskin.colour(), 0.85), beads);
            // A breechcloth hanging in front and behind.
            int cloth = hex(pick(random, List.of(0xB01E1E, 0x2A3458, 0x1E1E22, 0xF0ECE0, 0x2AA8A0)));
            for (Box b : List.of(RPANTS, LPANTS))
                o.c.sides(b, 0, 6, (side, col, row, w) -> (side == FRONT && (b == RPANTS ? col >= 2 : col <= 1)) || (side == BACK && (b == RPANTS ? col <= 1 : col >= 2))
                        ? jitter(mul(cloth, row == 6 ? 0.85 : 1), 0.04, random) : 0);
            if (chance(random, 0.7)) {
                // A buckskin shirt, fringed along the arms, with a beaded band across the chest.
                o.torso(buckskin, 0, 11, V);
                o.sleeves(buckskin, 0, 9, false, true);
                for (Box b : o.c.sleeves()) o.c.sides(b, 1, 9, (side, col, row, w) -> side == BACK && row % 2 == 1 ? jitter(mul(buckskin.colour(), 0.85), 0.04, random) : 0);
                beadwork(o, BODY, 3, beads);
                for (Box b : o.c.arms()) beadwork(o, b, 2, beads);
            }
            else {
                // Bare-chested, with a breastplate of bone beads.
                o.c.sides(BODY, 9, 11, o.fabric(buckskin));
                for (int row = 1; row <= 7; row++)
                    for (int col = 1; col <= 6; col++)
                        o.c.at(JACKET, FRONT, col, row, jitter(col % 2 == 1 ? hex(0xE8DCC0) : mul(buckskin.colour(), 0.7), 0.03, random));
            }
            o.belt(8, mul(buckskin.colour(), 0.6), hex(0xB8B8B8));
            if (chance(random, 0.6)) {
                // A cloth headband (Apache), tied at the back.
                int band = hex(pick(random, List.of(0xB01E1E, 0xF0ECE0, 0x2A3458, 0xE0B020)));
                o.c.sides(HAT, 1, 2, (side, col, row, w) -> jitter(mul(band, row == 2 ? 0.85 : 1), 0.03, random));
                o.c.at(HAT, BACK, 3, 3, band);
                o.c.at(HAT, BACK, 4, 4, band);
            }
            if (chance(random, 0.3)) {
                // A feather at the back of the head.
                for (int row = 0; row <= 3; row++) o.c.at(HAT, BACK, 5, row, jitter(row == 0 ? hex(0x1E1E22) : hex(0xF0ECE0), 0.03, random));
            }
            if (chance(random, 0.2)) {
                // A blanket over the shoulders.
                Paint wool = blanket(o);
                o.c.wrap(JACKET, 0, 9, (side, col, row, w) -> side == FRONT && col >= 2 && col <= 5 ? 0 : wool.at(side, col, row, w));
                for (Box b : o.c.sleeves()) o.c.sides(b, 0, 5, wool);
            }
        }

        static void nativeFemale(Outfit o) {
            Random random = o.random;
            Fabric buckskin = new Fabric(hex(pick(random, BUCKSKIN)), LEATHER);
            int[] beads = { hex(pick(random, BEADS)), hex(pick(random, BEADS)), hex(pick(random, BEADS)) };
            // A buckskin dress down to the calves, fringed at the hem and the sleeves, with a beaded yoke.
            o.legs(buckskin, 0, 7, false, false);
            o.torso(buckskin, 0, 11, ROUND);
            o.sleeves(buckskin, 0, pick(random, List.of(4, 6)), false, true);
            o.skirt(buckskin, 7);
            for (Box b : List.of(RPANTS, LPANTS)) fringe(o, b, 8, buckskin.colour());
            for (Box b : o.c.sleeves()) o.c.sides(b, 0, 5, (side, col, row, w) -> side == BACK || (side != FRONT && row >= 4) ? (row % 2 == 1 ? jitter(mul(buckskin.colour(), 0.85), 0.04, random) : 0) : 0);
            for (int row = 0; row <= 2; row++) beadwork(o, JACKET, row, row == 1 ? new int[] {beads[1], beads[2]} : beads);
            o.c.top(JACKET, (side, col, row, w) -> jitter(beads[Math.floorMod(col, 3)], 0.02, random));
            // Leggings or bare legs, and moccasins or tall moccasin boots.
            if (chance(random, 0.5)) o.legs(new Fabric(mul(buckskin.colour(), 0.9), LEATHER), 8, 9, false, false);
            moccasins(o, mul(buckskin.colour(), 0.85), beads);
            if (chance(random, 0.6)) {
                // A belt of silver conchos.
                o.c.sides(BODY, 7, 7, (side, col, row, w) -> jitter(col % 3 == 1 ? hex(0xC8C8C8) : hex(0x3A2A1E), 0.03, random));
            }
            if (chance(random, 0.3)) {
                // A blanket shawl.
                Paint wool = blanket(o);
                o.c.wrap(JACKET, 0, 8, (side, col, row, w) -> side == FRONT && col >= 2 && col <= 5 && row > 0 ? 0 : wool.at(side, col, row, w));
                for (Box b : o.c.sleeves()) o.c.sides(b, 0, 4, wool);
            }
        }

        // ---- Viking ----

        static final List<Integer> VIKING_WOOL = List.of(0x6A5A44, 0x5A4A3A, 0x7A2A22, 0x3E4A5A, 0x4A5A3A, 0x8A7A5A, 0x5A5450, 0x7A5A3A);

        // A tablet-woven band on a row: small repeating diamonds of two colours.
        static void wovenBand(Outfit o, Box box, int row, int colour, int colour2) {
            o.c.sides(box, row, row, (side, col, r, w) -> jitter(Math.floorMod(col, 3) == 1 ? colour2 : colour, 0.03, o.random));
        }

        static void vikingMale(Outfit o) {
            Random random = o.random;
            Fabric tunic = f(random, VIKING_WOOL, WOOL), trousers = f(random, MEDIEVAL_DARK, WOOL);
            Fabric leather = f(random, LEATHERS, LEATHER), linen = f(random, LINENS, LINEN);
            int band = hex(pick(random, List.of(0xC8A040, 0x8A2A22, 0x2A3458, 0xD8CCB0))), band2 = hex(pick(random, List.of(0x2A2A2A, 0xD8CCB0, 0x2E4A2E)));
            o.legs(trousers, 0, 11, false, false);
            // Leg wraps (winingas) from the knee down.
            for (Box b : List.of(RLEG, LLEG))
                o.c.sides(b, 5, 9, (s, col, row, w) -> Math.floorMod(col + row, 3) == 0 ? mul(cloth(linen, s, col, row, random), 0.78) : cloth(linen, s, col, row, random));
            o.shoes(leather, 10);
            o.torso(tunic, 0, 11, pick(random, List.of(ROUND, V)));
            o.sleeves(tunic, 0, 9, false, true);
            int hem = pick(random, List.of(3, 4, 5));
            o.skirt(tunic, hem);
            o.legs(tunic, 0, 2, false, false);
            if (chance(random, 0.6)) {
                for (Box b : List.of(RPANTS, LPANTS)) wovenBand(o, b, hem, band, band2);
                for (Box b : o.c.arms()) wovenBand(o, b, 9, band, band2);
                o.c.sides(BODY, 0, 0, (s, col, row, w) -> s == FRONT && !(col == 3 || col == 4) ? jitter(band, 0.03, random) : 0);
            }
            o.belt(8, leather.colour(), hex(pick(random, METALS)));
            if (chance(random, 0.5)) for (Box b : o.c.arms()) o.c.sides(b, 4, 4, (s, col, row, w) -> jitter(GOLD, 0.04, random));   // arm rings
            double over = random.nextDouble();
            if (over < 0.3) {
                // A fur cloak over the shoulders.
                int fur = hex(pick(random, FURS));
                o.c.wrap(JACKET, 0, 11, (s, col, row, w) -> s == FRONT && col >= 1 && col <= 6 && row > 1 ? 0
                        : jitter(mul(fur, Math.floorMod(col * 3 + row, 4) == 0 ? 0.8 : 1), 0.1, random));
                for (Box b : o.c.sleeves()) { o.c.sides(b, 0, 2, (s, col, row, w) -> jitter(fur, 0.1, random)); o.c.top(b, (s, col, row, w) -> jitter(fur, 0.1, random)); }
            }
            else if (over < 0.5) o.cloak(f(random, VIKING_WOOL, WOOL), 9, hex(pick(random, METALS)));
            else if (over < 0.6) chainmail(o, 3);
        }

        static void vikingFemale(Outfit o) {
            Random random = o.random;
            Fabric under = f(random, LINENS, LINEN), dress = f(random, VIKING_WOOL, WOOL);
            int brooch = hex(pick(random, List.of(0xC8A040, 0xB8A050, 0xA8A8A8)));
            o.legs(under, 0, 10, false, false);
            o.shoes(f(random, LEATHERS, LEATHER), 11);
            o.torso(under, 0, 11, ROUND);
            o.sleeves(under, 0, 9, false, true);
            // The apron dress (hangerock): straps over the shoulders, front and back panels to the ankles.
            o.c.sides(JACKET, 1, 11, (s, col, row, w) -> s == FRONT || s == BACK ? cloth(dress, s, col, row, random) : 0);
            o.c.sides(JACKET, 0, 0, (s, col, row, w) -> (s == FRONT || s == BACK) && (col == 1 || col == 6) ? cloth(dress, s, col, row, random) : 0);
            for (Box b : List.of(RPANTS, LPANTS))
                o.c.sides(b, 0, 9, (s, col, row, w) -> s == FRONT || s == BACK ? o.hemmed(dress, 9).at(s, col, row, w) : 0);
            // Two oval brooches, with strings of beads between them.
            for (int row = 1; row <= 2; row++) {
                o.c.at(JACKET, FRONT, 1, row, jitter(brooch, 0.04, random));
                o.c.at(JACKET, FRONT, 6, row, jitter(brooch, 0.04, random));
            }
            int[] beads = {hex(0x2A8A8A), hex(0xB01E1E), hex(0xE0B020), hex(0x2A3A8A)};
            for (int col = 2; col <= 5; col++) o.c.at(JACKET, FRONT, col, 3 + (col == 2 || col == 5 ? 0 : 1), beads[col - 2]);
            if (chance(random, 0.5)) for (Box b : List.of(RPANTS, LPANTS)) wovenBand(o, b, 9, hex(0xC8A040), mul(dress.colour(), 0.6));
            if (chance(random, 0.35)) {
                Fabric shawl = f(random, VIKING_WOOL, WOOL);
                o.c.wrap(JACKET, 0, 2, o.hemmed(shawl, 2));
                o.sleeves(shawl, 0, 2, true, true);
            }
        }

        // ---- Celtic and Scottish (Breizhat) ----

        static final List<int[]> TARTANS = List.of(
                new int[] {0x2A3A6A, 0x1E5A3A, 0xB01E1E},   // blue, green, a red line
                new int[] {0xA01E1E, 0x1E1E2A, 0xE0C040},   // red, black, a yellow line
                new int[] {0x1E4A2E, 0x2A2A4A, 0xE8E0D0},   // green, navy, a white line
                new int[] {0x6A4A2A, 0x3A4A3A, 0xC88A3A},   // brown hunting tartan
                new int[] {0x5A5A62, 0x2A2A30, 0xB01E1E},   // grey, a red line
                new int[] {0x7A2A4A, 0x2A3A5A, 0xD8D8D8});

        // A tartan: crossing stripes of two colours, the crossings darker, with a thin line of a third.
        static Paint tartan(Outfit o, int[] colours) {
            return (side, col, row, w) -> {
                boolean v = Math.floorMod(col, 4) < 2, h = Math.floorMod(row, 4) < 2;
                int c = v && h ? mul(colours[1], 0.85) : (v || h) ? mix(colours[0], colours[1], 0.5) : colours[0];
                if (Math.floorMod(col, 8) == 6 || Math.floorMod(row, 8) == 6) c = mix(c, colours[2], 0.7);
                double light = side == FRONT || side == TOP ? 1 : side == BACK ? 0.93 : 0.9;
                return jitter(mul(c, light), 0.03, o.random);
            };
        }

        static void celticMale(Outfit o) {
            Random random = o.random;
            Paint plaid = tartan(o, pick(random, TARTANS));
            Fabric shirt = f(random, LINENS, LINEN), leather = f(random, LEATHERS, LEATHER);
            // Long socks to the knee with a garter flash, and brogues.
            Fabric socks = new Fabric(hex(pick(random, List.of(0xE8E0D0, 0x5A5A5E, 0x3A4A3A, 0x7A2A22))), KNIT);
            o.legs(socks, 5, 9, false, false);
            for (Box b : List.of(RLEG, LLEG)) o.c.sides(b, 6, 6, (s, col, row, w) -> s == RIGHT || s == LEFT ? jitter(hex(0xB01E1E), 0.03, random) : 0);
            o.shoes(leather, 10);
            // The kilt, from the waist to the knee, pleated at the back.
            o.c.sides(BODY, 10, 11, plaid);
            o.c.bottom(BODY, plaid);
            for (Box b : List.of(RLEG, LLEG)) o.c.wrap(b, 0, 4, plaid);
            for (Box b : List.of(RPANTS, LPANTS))
                o.c.wrap(b, 0, 4, (s, col, row, w) -> {
                    int p = plaid.at(s, col, row, w);
                    return s == BACK && col % 2 == 1 ? mul(p, 0.85) : row == 4 ? mul(p, 0.9) : p;
                });
            // A sporran on the front of the kilt.
            o.block(RPANTS, FRONT, 2, 3, 0, 2, o.fabric(leather));
            o.block(LPANTS, FRONT, 0, 1, 0, 2, o.fabric(leather));
            o.torso(shirt, 0, 9, pick(random, List.of(ROUND, V, DEEP_V)));
            o.sleeves(shirt, 0, 9, false, true);
            o.belt(9, leather.colour(), hex(pick(random, METALS)));
            double over = random.nextDouble();
            if (over < 0.45) {
                // The plaid: the same tartan over the left shoulder, across the chest and down the back.
                o.c.sides(JACKET, 0, 9, (s, col, row, w) -> {
                    boolean on = switch (s) {
                        case FRONT -> col + row >= 7 && col + row <= 11;
                        case BACK -> true;
                        case LEFT -> true;
                        default -> false;
                    };
                    return on ? plaid.at(s, col, row, w) : 0;
                });
                o.c.top(JACKET, (s, col, row, w) -> col >= 4 ? plaid.at(s, col, row, w) : 0);
                o.c.at(JACKET, FRONT, 6, 1, hex(0xB8B8B8));   // the brooch
            }
            else if (over < 0.7) waistcoat(o, hex(pick(random, METALS)));
            else if (over < 0.85) o.c.sides(JACKET, 0, 9, (s, col, row, w) -> s == FRONT && col >= 2 && col <= 5 ? 0
                    : jitter(mul(hex(0x3A3A40), s == FRONT ? 1 : 0.92), 0.04, random));   // a dark jacket
        }

        static void celticFemale(Outfit o) {
            Random random = o.random;
            int[] colours = pick(random, TARTANS);
            Paint plaid = tartan(o, colours);
            Fabric blouse = f(random, LINENS, LINEN), leather = f(random, LEATHERS, LEATHER);
            o.shoes(leather, 11);
            o.torso(blouse, 0, 11, pick(random, List.of(SCOOP, ROUND)));
            o.sleeves(blouse, 0, 9, false, true);
            if (chance(random, 0.6)) {
                // A long tartan skirt.
                for (Box b : List.of(RLEG, LLEG)) o.c.wrap(b, 0, 10, plaid);
                for (Box b : List.of(RPANTS, LPANTS)) o.c.wrap(b, 0, 10, plaid);
                o.c.sides(BODY, 9, 11, plaid);
            }
            else {
                Fabric dress = new Fabric(colours[0], WOOL);
                o.legs(dress, 0, 10, false, false);
                o.skirt(dress, 10);
                o.c.sides(BODY, 9, 11, o.fabric(dress));
            }
            // A laced bodice.
            Fabric bodice = chance(random, 0.5) ? new Fabric(colours[1], WOOL) : f(random, MEDIEVAL_DARK, WOOL);
            o.c.sides(JACKET, 2, 8, o.fabric(bodice));
            o.lacing(2, 7, blouse.colour(), mul(bodice.colour(), 0.7));
            if (chance(random, 0.55)) {
                // An arisaid: a tartan shawl over the shoulders, held by a brooch.
                o.c.wrap(JACKET, 0, 3, (s, col, row, w) -> s == FRONT && col >= 2 && col <= 5 && row > 0 ? 0 : plaid.at(s, col, row, w));
                o.sleeves(new Fabric(colours[0], WOOL), 0, 2, true, false);
                o.c.at(JACKET, FRONT, 1, 2, hex(0xB8B8B8));
            }
            if (chance(random, 0.3)) o.apron(blouse, 9, 8);
        }

        static void romanMale(Outfit o) {
            Random random = o.random;
            Fabric tunic = f(random, ROMAN_TUNICS, WOOL);
            int leather = hex(pick(random, LEATHERS));
            o.sandals(leather, chance(random, 0.5));
            o.legs(tunic, 0, 3, false, false);
            o.torso(tunic, 0, 11, ROUND);
            o.sleeves(tunic, 0, pick(random, List.of(2, 3)), false, true);
            o.skirt(tunic, pick(random, List.of(4, 5)));
            if (chance(random, 0.4)) {
                // Clavi: two stripes down the front and back.
                int stripe = hex(pick(random, List.of(0x8A2A2A, 0x5A2A5A, 0x6A2A2A)));
                o.c.sides(BODY, 0, 11, (s, col, row, w) -> (s == FRONT || s == BACK) && (col == 2 || col == 5) ? jitter(stripe, 0.04, random) : 0);
            }
            if (chance(random, 0.8)) o.belt(pick(random, List.of(7, 8)), mul(leather, 1.1), hex(pick(random, METALS)));

            double extra = random.nextDouble();
            if (extra < 0.3) {
                // A toga, over the left shoulder and around the body.
                Fabric toga = new Fabric(hex(pick(random, List.of(0xF0ECE0, 0xEAE2CC))), WOOL);
                boolean praetexta = chance(random, 0.3);
                o.c.sides(JACKET, 0, 11, (s, col, row, w) -> {
                    boolean on = switch (s) {
                        case FRONT -> col + row >= 6 && col + row <= 13;
                        case BACK -> (7 - col) + row >= 4;
                        case LEFT -> true;
                        default -> row >= 6;
                    };
                    if (!on) return 0;
                    if (praetexta && s == FRONT && col + row == 6) return jitter(hex(0x5A2A5A), 0.04, random);
                    return cloth(toga, s, col, row, random);
                });
                o.c.top(JACKET, (s, col, row, w) -> col >= 4 ? cloth(toga, s, col, row, random) : 0);
                Box leftSleeve = leftSleeve(o.c.aw());
                o.c.sides(leftSleeve, 0, 6, o.hemmed(toga, 6));
                o.c.top(leftSleeve, o.fabric(toga));
                o.c.sides(LPANTS, 0, 8, o.hemmed(toga, 8));
            }
            else if (extra < 0.5) o.cloak(new Fabric(hex(pick(random, List.of(0x8A2A22, 0x6A4A2A, 0x5A3A2A))), WOOL), 6, hex(0xC8A040));
        }

        static void romanFemale(Outfit o) {
            Random random = o.random;
            Fabric stola = f(random, ROMAN_STOLAS, LINEN);
            o.sandals(hex(pick(random, LEATHERS)), false);
            o.legs(stola, 0, 10, false, false);
            o.torso(stola, 0, 11, pick(random, List.of(ROUND, SCOOP)));
            o.sleeves(stola, 0, chance(random, 0.6) ? 2 : 9, false, true);
            o.skirt(stola, 10);
            int girdle = chance(random, 0.5) ? hex(0xC8A040) : mul(stola.colour(), 0.6);
            o.c.sides(BODY, 4, 4, (s, col, row, w) -> jitter(girdle, 0.04, random));
            if (chance(random, 0.4)) {
                // A palla: a shawl over the back and the left shoulder.
                Fabric palla = f(random, ROMAN_STOLAS, WOOL);
                o.c.sides(JACKET, 0, 9, (s, col, row, w) -> s == BACK || s == LEFT || (s == FRONT && col >= 5 && row >= col - 5) ? cloth(palla, s, col, row, random) : 0);
                Box leftSleeve = leftSleeve(o.c.aw());
                o.c.sides(leftSleeve, 0, 5, o.hemmed(palla, 5));
                o.c.top(leftSleeve, o.fabric(palla));
            }
        }

        static final List<Integer> KIMONOS_MALE = List.of(0x2A3450, 0x3A3A3E, 0x4A3A2A, 0x1E1E22, 0x2E4232, 0x4A5260, 0x5A4A3A);
        static final List<Integer> KIMONOS_FEMALE = List.of(0xB02A3A, 0xE0A0B0, 0x8AB0D0, 0xA890C0, 0x5A8A5A, 0x2A3458, 0xE8DCC0, 0xC85A3A);

        // The front of a kimono: the left panel over the right one, with a collar band along its edge.
        static void kimonoFront(Outfit o, int collar, int obiTop) {
        for (int row = 0; row < obiTop; row++) {
            int edge = Math.max(1, 5 - Math.round(row * 4f / Math.max(1, obiTop - 1)));
            o.c.at(BODY, FRONT, edge, row, jitter(collar, 0.03, o.random));
            o.c.at(BODY, FRONT, edge + 1, row, jitter(mul(collar, 0.9), 0.03, o.random));
        }
        // The collar of the panel underneath, on the other side of the neck.
        o.c.at(BODY, FRONT, 2, 0, jitter(collar, 0.03, o.random));
    }

    static void japanMale(Outfit o) {
            Random random = o.random;
            Fabric kimono = f(random, KIMONOS_MALE, WOOL);
            int collar = hex(pick(random, List.of(0xE8E4D8, 0x1A1A1C, 0x6A6A6A)));
            o.torso(kimono, 0, 11, ROUND);
            kimonoFront(o, collar, 7);
            o.sleeves(kimono, 0, 9, false, true);
            o.sleeves(kimono, 0, 8, true, true);
            int obi = hex(pick(random, List.of(0x1A1A1C, 0x4A3A2A, 0x6A6A6A, 0x8A7A5A)));
            o.c.sides(BODY, 7, 8, (s, col, row, w) -> jitter(obi, 0.04, random));

            if (chance(random, 0.6)) {
                // Hakama: wide pleated trousers.
                Fabric hakama = new Fabric(hex(pick(random, List.of(0x3A3A40, 0x1E1E22, 0x4A3A30, 0x2A3048, 0x5A5A5E))), PLEATS);
                o.legs(hakama, 0, 10, false, false);
                o.skirt(hakama, 10);
                o.c.sides(BODY, 9, 11, o.fabric(hakama));
                o.c.bottom(BODY, o.fabric(hakama));
            }
            else {
                o.legs(kimono, 0, 10, false, false);
                o.skirt(kimono, 10);
            }
            tabi(o);
        }

        static void tabi(Outfit o) {
            int sock = hex(0xF0EEE8);
            for (Box b : List.of(RLEG, LLEG)) {
                o.c.sides(b, 11, 11, (s, col, row, w) -> jitter(sock, 0.02, o.random));
                o.c.bottom(b, (s, col, row, w) -> hex(0x3A2A1E));
            }
        }

        static void japanFemale(Outfit o) {
            Random random = o.random;
            Fabric kimono = new Fabric(hex(pick(random, KIMONOS_FEMALE)), FLORAL, hex(pick(random, List.of(0xF4F0E8, 0xF0C0D0, 0xE0C060, 0xC8E0F0))));
            o.torso(kimono, 0, 11, ROUND);
            kimonoFront(o, hex(pick(random, List.of(0xF4F0E8, 0xD84050, 0xE0C060))), 5);
            o.sleeves(kimono, 0, 9, false, true);
            o.sleeves(kimono, 0, 9, true, true);
            o.legs(kimono, 0, 10, false, false);
            o.skirt(kimono, 10);

            // A wide obi with a cord, and its bow on the back.
            int obi = hex(pick(random, List.of(0xE0C060, 0xD84050, 0xF4F0E8, 0x3A8A6A, 0x2A3458, 0xC87A30)));
            int cord = hex(pick(random, List.of(0xD84050, 0xF4F0E8, 0x2A3458, 0xE0C060)));
            o.c.sides(BODY, 5, 8, (s, col, row, w) -> row == 7 && s == FRONT ? jitter(cord, 0.03, random) : jitter(mul(obi, row == 5 || row == 8 ? 0.88 : 1), 0.03, random));
            o.c.sides(JACKET, 4, 9, (s, col, row, w) -> s == BACK && col >= 1 && col <= 6 ? jitter(mul(obi, (col == 3 || col == 4) ? 0.85 : 1), 0.04, random) : 0);
            tabi(o);
        }
    }

    // ---- Files and previews ----

    static void write(BufferedImage image, File file) throws IOException {
        file.getParentFile().mkdirs();
        ImageIO.write(image, "png", file);
    }

    static final int SCALE = 4, VIEW_W = 16 * SCALE, CELL_W = 2 * VIEW_W + 16, CELL_H = 32 * SCALE + 12;

    // Random combinations of a body and clothes (or bodies alone), each from the front and the back.
    static void writeSheet(List<BufferedImage> bodies, List<BufferedImage> clothes, File file, boolean slim, Random random) throws IOException {
        if (bodies.isEmpty()) return;
        int count = 16, cols = 8;
        BufferedImage sheet = new BufferedImage(cols * CELL_W, (count / cols) * CELL_H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sheet.createGraphics();
        g.setColor(new java.awt.Color(90, 110, 130));
        g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
        for (int i = 0; i < count; i++) {
            BufferedImage skin = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
            Graphics2D sg = skin.createGraphics();
            BufferedImage body = bodies.get(clothes.isEmpty() ? i % bodies.size() : random.nextInt(bodies.size()));
            sg.drawImage(body, 0, 0, null);
            if (!clothes.isEmpty()) {
                // As the plugin does: clothes on the base layer hide the outer layer of the body over them.
                BufferedImage part = clothes.get(i % clothes.size());
                hideOuterLayerUnder(skin, part);
                sg.drawImage(part, 0, 0, null);
                chestOverClothes(skin, body);
            }
            sg.dispose();
            int x = (i % cols) * CELL_W + 6, y = (i / cols) * CELL_H + 6;
            g.drawImage(view(skin, slim, false), x, y, VIEW_W, 32 * SCALE, null);
            g.drawImage(view(skin, slim, true), x + VIEW_W + 4, y, VIEW_W, 32 * SCALE, null);
        }
        g.dispose();
        write(sheet, file);
    }

    // Same as the plugin's SkinComposer: where a part covers the base layer, the outer layer below is hidden.
    static void hideOuterLayerUnder(BufferedImage canvas, BufferedImage part) {
        for (int y = 0; y < SIZE; y++)
            for (int x = 0; x < SIZE; x++) {
                if ((part.getRGB(x, y) >>> 24) == 0) continue;
                int ox = -1, oy = y;
                if (y < 16 && x < 32) ox = x + 32;
                else if (y >= 16 && y < 32 && x < 56) { ox = x; oy = y + 16; }
                else if (y >= 48 && x >= 16 && x < 32) ox = x - 16;
                else if (y >= 48 && x >= 32 && x < 48) ox = x + 16;
                if (ox >= 0) canvas.setRGB(ox, oy, 0);
            }
    }

    // Same as the plugin's SkinComposer: the body's outer layer over the torso, arms and legs (a dwarf's long
    // beard, long hair and braids) is drawn over the clothes.
    static void chestOverClothes(BufferedImage canvas, BufferedImage body) {
        // torso, right arm, left arm, right leg, left leg
        int[][] areas = { {16, 32, 24, 16}, {40, 32, 16, 16}, {48, 48, 16, 16}, {0, 32, 16, 16}, {0, 48, 16, 16} };
        for (int[] a : areas)
            for (int y = a[1]; y < a[1] + a[3]; y++)
                for (int x = a[0]; x < a[0] + a[2]; x++) {
                    int p = body.getRGB(x, y);
                    if ((p >>> 24) != 0) canvas.setRGB(x, y, p);
                }
    }

    // A 16x32 view of a skin from the front or the back, outer layer over the base layer.
    static BufferedImage view(BufferedImage s, boolean slim, boolean back) {
        BufferedImage v = new BufferedImage(16, 32, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = v.createGraphics();
        int aw = slim ? 3 : 4;
        int[][] draws = back
                ? new int[][] {
                        {24, 8, 8, 8, 4, 0}, {56, 8, 8, 8, 4, 0},
                        {32, 20, 8, 12, 4, 8}, {32, 36, 8, 12, 4, 8},
                        {48 + aw, 20, aw, 12, 12, 8}, {48 + aw, 36, aw, 12, 12, 8},         // right arm, on the right
                        {40 + aw, 52, aw, 12, 4 - aw, 8}, {56 + aw, 52, aw, 12, 4 - aw, 8}, // left arm, on the left
                        {12, 20, 4, 12, 8, 20}, {12, 36, 4, 12, 8, 20},
                        {28, 52, 4, 12, 4, 20}, {12, 52, 4, 12, 4, 20} }
                : new int[][] {
                        {8, 8, 8, 8, 4, 0}, {40, 8, 8, 8, 4, 0},
                        {20, 20, 8, 12, 4, 8}, {20, 36, 8, 12, 4, 8},
                        {44, 20, aw, 12, 4 - aw, 8}, {44, 36, aw, 12, 4 - aw, 8},
                        {36, 52, aw, 12, 12, 8}, {52, 52, aw, 12, 12, 8},
                        {4, 20, 4, 12, 4, 20}, {4, 36, 4, 12, 4, 20},
                        {20, 52, 4, 12, 8, 20}, {4, 52, 4, 12, 8, 20} };
        for (int[] d : draws)
            g.drawImage(s.getSubimage(d[0], d[1], d[2], d[3]), d[4], d[5], null);
        g.dispose();
        return v;
    }

    static void deleteRecursively(File file) {
        File[] children = file.listFiles();
        if (children != null)
            for (File child : children) deleteRecursively(child);
        file.delete();
    }
}
