package me.mimic.ttrpg.core.ambience;

import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;

// An area with an ambiance: made of boxes of blocks added and subtracted in order (like WorldEdit cuboids,
// a subtracted box cuts a hole in the boxes added before it), and the sounds played to players inside.
public class AmbienceArea {

    // LOOP plays one sound again and again; PLAYLIST plays its sounds one after the other in random order.
    public enum Type { LOOP, PLAYLIST }

    // A box of blocks, from min to max included, added to the area or subtracted from it.
    public record Part(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, boolean subtract) {

        public static Part of(Location a, Location b, boolean subtract) {
            return new Part(Math.min(a.getBlockX(), b.getBlockX()), Math.min(a.getBlockY(), b.getBlockY()), Math.min(a.getBlockZ(), b.getBlockZ()),
                    Math.max(a.getBlockX(), b.getBlockX()), Math.max(a.getBlockY(), b.getBlockY()), Math.max(a.getBlockZ(), b.getBlockZ()), subtract);
        }

        public boolean contains(int x, int y, int z) {
            return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
        }

        public long volume() {
            return (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        }

        // "+ 0 64 0 10 70 10": added (+) or subtracted (-), then the corners.
        String serialize() {
            return (subtract ? "-" : "+") + " " + minX + " " + minY + " " + minZ + " " + maxX + " " + maxY + " " + maxZ;
        }

        static Part parse(String line) {
            String[] p = line.trim().split("\\s+");
            if(p.length != 7)
                return null;
            try {
                return new Part(Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]),
                        Integer.parseInt(p[4]), Integer.parseInt(p[5]), Integer.parseInt(p[6]), p[0].equals("-"));
            }
            catch(NumberFormatException e) {
                return null;
            }
        }
    }

    private final String name;
    private String world;
    private final List<Part> parts = new ArrayList<>();
    private Type type = Type.LOOP;
    private final List<String> sounds = new ArrayList<>();
    private float volume = 1f;
    private SoundCategory category = SoundCategory.AMBIENT;
    private int priority = 0;

    public AmbienceArea(String name, String world) {
        this.name = name;
        this.world = world;
    }

    public String getName() { return name; }
    public String getWorld() { return world; }
    public List<Part> getParts() { return parts; }
    public Type getType() { return type; }
    public void setType(Type type) { this.type = type; }
    // The sounds' ids (see AmbienceSounds), in order. A loop plays the first one.
    public List<String> getSounds() { return sounds; }
    public float getVolume() { return volume; }
    public void setVolume(float volume) { this.volume = Math.max(0.05f, Math.min(1f, volume)); }
    public SoundCategory getCategory() { return category; }
    public void setCategory(SoundCategory category) { this.category = category; }
    // Where areas overlap, the one with the highest priority plays.
    public int getPriority() { return priority; }
    public void setPriority(int priority) { this.priority = priority; }

    public boolean contains(Location location) {
        if(location.getWorld() == null || !location.getWorld().getName().equals(this.world))
            return false;
        int x = location.getBlockX(), y = location.getBlockY(), z = location.getBlockZ();
        boolean inside = false;
        for(Part part : this.parts)
            if(part.contains(x, y, z))
                inside = !part.subtract();
        return inside;
    }

    // The width of the area: the longest side, along x or z, of the space its added boxes take up.
    public int width() {
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for(Part part : this.parts) {
            if(part.subtract())
                continue;
            minX = Math.min(minX, part.minX());
            minZ = Math.min(minZ, part.minZ());
            maxX = Math.max(maxX, part.maxX());
            maxZ = Math.max(maxZ, part.maxZ());
        }
        return (minX > maxX) ? 0 : Math.max(maxX - minX, maxZ - minZ) + 1;
    }

    // The nearest point of the area to a place (the place itself if inside), or null (another world, empty).
    // Candidates: the place brought into each box added; then those of them (and the place) that fall in a
    // box cut out, pushed out through each of its faces (and kept in their box). The nearest one in the area
    // wins.
    public Location nearest(Location place) {
        if(place.getWorld() == null || !place.getWorld().getName().equals(this.world))
            return null;
        if(this.contains(place))
            return place.clone();
        final double e = 0.001;
        List<double[]> bases = new ArrayList<>();
        // {x, y, z, index of the box added it was brought into, or -1}
        bases.add(new double[] { place.getX(), place.getY(), place.getZ(), -1 });
        for(int i = 0; i < this.parts.size(); i++) {
            Part part = this.parts.get(i);
            if(!part.subtract())
                bases.add(new double[] { clamp(place.getX(), part.minX() + e, part.maxX() + 1 - e),
                        clamp(place.getY(), part.minY() + e, part.maxY() + 1 - e), clamp(place.getZ(), part.minZ() + e, part.maxZ() + 1 - e), i });
        }
        Location best = null;
        double bestDistance = Double.MAX_VALUE;
        for(double[] base : bases) {
            List<double[]> candidates = new ArrayList<>();
            candidates.add(base);
            for(Part hole : this.parts) {
                if(!hole.subtract() || !hole.contains((int) Math.floor(base[0]), (int) Math.floor(base[1]), (int) Math.floor(base[2])))
                    continue;
                double[][] faces = {
                        { hole.minX() - e, base[1], base[2] }, { hole.maxX() + 1 + e, base[1], base[2] },
                        { base[0], hole.minY() - e, base[2] }, { base[0], hole.maxY() + 1 + e, base[2] },
                        { base[0], base[1], hole.minZ() - e }, { base[0], base[1], hole.maxZ() + 1 + e } };
                for(double[] face : faces) {
                    if(base[3] >= 0) {
                        Part in = this.parts.get((int) base[3]);
                        face = new double[] { clamp(face[0], in.minX() + e, in.maxX() + 1 - e),
                                clamp(face[1], in.minY() + e, in.maxY() + 1 - e), clamp(face[2], in.minZ() + e, in.maxZ() + 1 - e) };
                    }
                    candidates.add(face);
                }
            }
            for(double[] c : candidates) {
                Location candidate = new Location(place.getWorld(), c[0], c[1], c[2]);
                double distance = candidate.distanceSquared(place);
                if(distance < bestDistance && this.contains(candidate)) {
                    best = candidate;
                    bestDistance = distance;
                }
            }
        }
        return best;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    // The middle of the first box added, to go to the area.
    public Location center(org.bukkit.World world) {
        for(Part part : this.parts)
            if(!part.subtract())
                return new Location(world, (part.minX() + part.maxX() + 1) / 2.0, part.minY(), (part.minZ() + part.maxZ() + 1) / 2.0);
        return null;
    }

    void save(ConfigurationSection section) {
        section.set("world", this.world);
        section.set("type", this.type.name().toLowerCase());
        section.set("sounds", new ArrayList<>(this.sounds));
        section.set("volume", (double) this.volume);
        section.set("category", this.category.name().toLowerCase());
        section.set("priority", this.priority);
        section.set("parts", this.parts.stream().map(Part::serialize).toList());
    }

    static AmbienceArea load(String name, ConfigurationSection section) {
        AmbienceArea area = new AmbienceArea(name, section.getString("world", "world"));
        try {
            area.type = Type.valueOf(section.getString("type", "loop").toUpperCase());
        }
        catch(IllegalArgumentException ignored) {}
        area.sounds.addAll(section.getStringList("sounds"));
        area.setVolume((float) section.getDouble("volume", 1));
        try {
            area.category = SoundCategory.valueOf(section.getString("category", "ambient").toUpperCase());
        }
        catch(IllegalArgumentException ignored) {}
        area.priority = section.getInt("priority", 0);
        for(String line : section.getStringList("parts")) {
            Part part = Part.parse(line);
            if(part != null)
                area.parts.add(part);
        }
        return area;
    }
}
