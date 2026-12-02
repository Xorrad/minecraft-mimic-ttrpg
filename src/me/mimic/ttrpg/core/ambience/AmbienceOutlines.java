package me.mimic.ttrpg.core.ambience;

import me.mimic.ttrpg.TTRPG;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// Box outlines that stay still: thin, full-bright block displays along the edges, seen only by the player
// they're drawn for (and never saved with the world). Each player has a set of boxes by key; drawing a new
// set moves the boxes that changed, and removes the ones no longer wanted.
final class AmbienceOutlines {

    // A box to draw: its block (the colour), its glow through walls (null: none) and the edges' thickness.
    record Look(Material material, Color glow, float thickness) {}

    // Long edges are cut in pieces, each display at its piece: the game only sends entities near the player.
    private static final double PIECE = 16;

    private record Piece(double x, double y, double z, int axis, double length) {}

    private static final class Box {
        AmbienceArea.Part part;
        Look look;
        World world;
        final List<BlockDisplay> displays = new ArrayList<>();
    }

    private static final Map<UUID, Map<String, Box>> drawn = new HashMap<>();

    private AmbienceOutlines() {}

    // Draws these boxes for the player (by key), and removes the others drawn before.
    static void draw(Player player, Map<String, Map.Entry<AmbienceArea.Part, Look>> wanted) {
        Map<String, Box> boxes = drawn.computeIfAbsent(player.getUniqueId(), id -> new HashMap<>());
        for(Iterator<Map.Entry<String, Box>> it = boxes.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Box> entry = it.next();
            if(!wanted.containsKey(entry.getKey())) {
                remove(entry.getValue());
                it.remove();
            }
        }
        World world = player.getWorld();
        for(Map.Entry<String, Map.Entry<AmbienceArea.Part, Look>> entry : wanted.entrySet()) {
            AmbienceArea.Part part = entry.getValue().getKey();
            Look look = entry.getValue().getValue();
            Box box = boxes.get(entry.getKey());
            if(box == null) {
                box = new Box();
                boxes.put(entry.getKey(), box);
            }
            else if(box.world == world && part.equals(box.part) && look.equals(box.look) && box.displays.stream().allMatch(d -> d != null && d.isValid()))
                continue;
            update(player, box, world, part, look);
        }
    }

    static void clear(Player player) {
        Map<String, Box> boxes = drawn.remove(player.getUniqueId());
        if(boxes != null)
            boxes.values().forEach(AmbienceOutlines::remove);
    }

    static void clearAll() {
        drawn.values().forEach(boxes -> boxes.values().forEach(AmbienceOutlines::remove));
        drawn.clear();
    }

    private static void remove(Box box) {
        for(BlockDisplay display : box.displays)
            if(display != null)
                display.remove();
        box.displays.clear();
    }

    // Moves the box's displays to the new edges (the same number of pieces), else draws it again.
    private static void update(Player player, Box box, World world, AmbienceArea.Part part, Look look) {
        List<Piece> pieces = pieces(part);
        if(box.world != world || box.displays.size() != pieces.size())
            remove(box);
        box.world = world;
        box.part = part;
        box.look = look;
        for(int i = 0; i < pieces.size(); i++) {
            Piece piece = pieces.get(i);
            Location location = new Location(world, piece.x(), piece.y(), piece.z());
            BlockDisplay display = (i < box.displays.size()) ? box.displays.get(i) : null;
            if(display != null && display.isValid()) {
                display.teleport(location);
                style(display, piece, look);
                continue;
            }
            // Not in a loaded chunk: drawn on a later pass, once it is.
            if(!world.isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4))
                display = null;
            else {
                display = world.spawn(location, BlockDisplay.class, d -> {
                    d.setVisibleByDefault(false);
                    d.setPersistent(false);
                    d.setBrightness(new Display.Brightness(15, 15));
                    d.setViewRange(4f);
                    style(d, piece, look);
                });
                player.showEntity(TTRPG.getInstance(), display);
            }
            if(i < box.displays.size())
                box.displays.set(i, display);
            else
                box.displays.add(display);
        }
    }

    private static void style(BlockDisplay display, Piece piece, Look look) {
        if(display.getBlock().getMaterial() != look.material())
            display.setBlock(look.material().createBlockData());
        // A rod along the axis, centred on the edge, a little longer to close the corners.
        float t = look.thickness();
        Vector3f scale = new Vector3f(t, t, t);
        scale.setComponent(piece.axis(), (float) piece.length() + t);
        display.setTransformation(new Transformation(new Vector3f(-t / 2, -t / 2, -t / 2), new Quaternionf(), scale, new Quaternionf()));
        display.setGlowing(look.glow() != null);
        if(look.glow() != null)
            display.setGlowColorOverride(look.glow());
    }

    // The 12 edges of a box, cut in pieces of at most PIECE blocks.
    private static List<Piece> pieces(AmbienceArea.Part part) {
        double x0 = part.minX(), y0 = part.minY(), z0 = part.minZ(), x1 = part.maxX() + 1, y1 = part.maxY() + 1, z1 = part.maxZ() + 1;
        double[] size = {x1 - x0, y1 - y0, z1 - z0};
        List<Piece> pieces = new ArrayList<>();
        for(int axis = 0; axis < 3; axis++) {
            for(int a = 0; a < 2; a++) {
                for(int b = 0; b < 2; b++) {
                    // The edge along the axis, at one of the 4 corners of the other two.
                    double[] start = {x0, y0, z0};
                    int u = (axis + 1) % 3, v = (axis + 2) % 3;
                    start[u] += a * size[u];
                    start[v] += b * size[v];
                    int count = (int) Math.ceil(size[axis] / PIECE);
                    double length = size[axis] / count;
                    for(int i = 0; i < count; i++) {
                        double[] at = start.clone();
                        at[axis] += i * length;
                        pieces.add(new Piece(at[0], at[1], at[2], axis, length));
                    }
                }
            }
        }
        return pieces;
    }
}
