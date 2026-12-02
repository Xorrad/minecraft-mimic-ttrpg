package me.mimic.ttrpg.core.ambience;

import me.mimic.lib.ui.Item;
import me.mimic.ttrpg.TTRPG;
import me.mimic.ttrpg.configs.PluginConfig;
import me.mimic.ttrpg.localization.Localization;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.SoundCategory;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

// Ambiance areas: areas made of boxes (see AmbienceArea) where players hear a looped sound or a playlist,
// with custom sounds sent in a resource pack (see AmbiencePack, AmbienceSounds).
//   - Areas are kept in plugins/MimicTTRPG/ambience/areas.yml, and made with the ambience wand: left-click a
//     block for the first corner, right-click for the second, then /ambience create. Shift+left-click an area
//     to select it: then each box clicked (two corners) is added to it, or cut out if sneaking on the second.
//   - Each player hears the area they're in (the one of highest priority where areas overlap): a loop starts
//     again when it ends, a playlist plays its sounds in random order. Leaving the area stops the sound.
//   - Players can turn ambiance off, or some tracks only (/sounds), kept on the player.
public final class Ambience {

    private static final String FOLDER = "ambience", AREAS_FILE = "areas.yml";
    private static final Map<String, AmbienceArea> areas = new LinkedHashMap<>();

    private Ambience() {}

    public static File folder() {
        return new File(TTRPG.getInstance().getDataFolder(), FOLDER);
    }

    public static void start() {
        File folder = folder();
        folder.mkdirs();
        if(!new File(folder, "README.txt").exists())
            TTRPG.saveDefaultResource(FOLDER + "/README.txt");
        load();
        AmbiencePack.start();
        startTasks();
    }

    public static void stop() {
        stopTasks();
        for(Player player : Bukkit.getOnlinePlayers())
            stopFor(player);
        AmbienceOutlines.clearAll();
        AmbiencePack.stop();
    }

    // ---- Areas ----

    public static Collection<AmbienceArea> areas() {
        return Collections.unmodifiableCollection(areas.values());
    }

    public static AmbienceArea area(String name) {
        return areas.get(name.toLowerCase());
    }

    public static AmbienceArea create(String name, String world) {
        AmbienceArea area = new AmbienceArea(name.toLowerCase(), world);
        areas.put(area.getName(), area);
        return area;
    }

    public static void delete(AmbienceArea area) {
        areas.remove(area.getName());
        save();
        restartAll();
    }

    // The area playing at a place: the one of highest priority (the first made, if equal).
    public static AmbienceArea areaAt(Location location) {
        AmbienceArea best = null;
        for(AmbienceArea area : areas.values())
            if((best == null || area.getPriority() > best.getPriority()) && area.contains(location))
                best = area;
        return best;
    }

    public static void load() {
        areas.clear();
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(new File(folder(), AREAS_FILE));
        for(String name : yaml.getKeys(false)) {
            ConfigurationSection section = yaml.getConfigurationSection(name);
            if(section != null)
                areas.put(name.toLowerCase(), AmbienceArea.load(name.toLowerCase(), section));
        }
    }

    public static void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for(AmbienceArea area : areas.values())
            area.save(yaml.createSection(area.getName()));
        yaml.options().setHeader(List.of("Ambiance areas, made with /ambience. Parts: + (added) or - (subtracted),",
                "then the two corners of the box (x y z x y z), in order: a subtracted box cuts the boxes before it."));
        try {
            yaml.save(new File(folder(), AREAS_FILE));
        }
        catch(IOException e) {
            TTRPG.getInstance().getLogger().warning("Could not save the ambience areas: " + e.getMessage());
        }
    }

    // The ids of the sounds used by an area, for /sounds.
    public static Set<String> usedSounds() {
        Set<String> used = new TreeSet<>();
        for(AmbienceArea area : areas.values())
            used.addAll(area.getSounds());
        return used;
    }

    // ---- The wand and the selection ----

    private static final Map<UUID, Location[]> selections = new HashMap<>();

    private static NamespacedKey wandKey() {
        return new NamespacedKey(TTRPG.getInstance(), "ambience_wand");
    }

    public static ItemStack wand() {
        return new Item(Material.BLAZE_ROD)
                .name(Localization.AMBIENCE_WAND_NAME.format())
                .lore(Localization.AMBIENCE_WAND_LORE.format().split("\n"))
                .glow()
                .meta(meta -> meta.getPersistentDataContainer().set(wandKey(), PersistentDataType.BYTE, (byte) 1));
    }

    public static boolean isWand(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(wandKey(), PersistentDataType.BYTE);
    }

    // Sets a corner of the player's selection (0: first, 1: second).
    public static void setCorner(Player player, int corner, Location location) {
        Location[] selection = selections.computeIfAbsent(player.getUniqueId(), id -> new Location[2]);
        selection[corner] = location.getBlock().getLocation();
        // A corner in another world than the other one starts a new selection.
        Location other = selection[1 - corner];
        if(other != null && other.getWorld() != location.getWorld())
            selection[1 - corner] = null;
    }

    // The player's selection as a box, or null if both corners aren't set.
    public static AmbienceArea.Part selection(Player player, boolean subtract) {
        Location[] selection = selections.get(player.getUniqueId());
        if(selection == null || selection[0] == null || selection[1] == null)
            return null;
        return AmbienceArea.Part.of(selection[0], selection[1], subtract);
    }

    public static org.bukkit.World selectionWorld(Player player) {
        Location[] selection = selections.get(player.getUniqueId());
        return (selection == null || selection[0] == null) ? null : selection[0].getWorld();
    }

    // A corner of the player's selection (0: first, 1: second), or null.
    public static Location corner(Player player, int corner) {
        Location[] selection = selections.get(player.getUniqueId());
        return selection == null ? null : selection[corner];
    }

    public static void clearCorners(Player player) {
        selections.remove(player.getUniqueId());
    }

    // The area the player edits with the wand: the boxes they click are added to it (or cut out of it).
    private static final Map<UUID, String> selectedAreas = new HashMap<>();

    public static AmbienceArea selectedArea(Player player) {
        String name = selectedAreas.get(player.getUniqueId());
        AmbienceArea area = (name == null) ? null : areas.get(name);
        if(area == null)
            selectedAreas.remove(player.getUniqueId());
        return area;
    }

    public static void selectArea(Player player, AmbienceArea area) {
        if(area == null)
            selectedAreas.remove(player.getUniqueId());
        else
            selectedAreas.put(player.getUniqueId(), area.getName());
    }

    // The area to select at some places (the block clicked, where the player stands): the areas there in turn,
    // highest priority first, so clicking again selects the next one where areas overlap. Null if there's none.
    public static AmbienceArea nextAreaAt(Player player, Location... places) {
        List<AmbienceArea> here = new ArrayList<>();
        for(Location place : places)
            if(place != null)
                for(AmbienceArea area : areas.values())
                    if(!here.contains(area) && area.contains(place))
                        here.add(area);
        if(here.isEmpty())
            return null;
        here.sort((a, b) -> Integer.compare(b.getPriority(), a.getPriority()));
        int index = here.indexOf(selectedArea(player));
        return here.get((index + 1) % here.size());
    }

    // ---- Players' settings: all ambiance off, or some tracks ----

    private static NamespacedKey offKey() { return new NamespacedKey(TTRPG.getInstance(), "ambience_off"); }
    private static NamespacedKey mutedKey() { return new NamespacedKey(TTRPG.getInstance(), "ambience_muted"); }

    public static boolean isOn(Player player) {
        return !player.getPersistentDataContainer().has(offKey(), PersistentDataType.BYTE);
    }

    public static void setOn(Player player, boolean on) {
        if(on)
            player.getPersistentDataContainer().remove(offKey());
        else
            player.getPersistentDataContainer().set(offKey(), PersistentDataType.BYTE, (byte) 1);
        restart(player);
    }

    public static Set<String> muted(Player player) {
        String value = player.getPersistentDataContainer().get(mutedKey(), PersistentDataType.STRING);
        Set<String> muted = new HashSet<>();
        if(value != null && !value.isBlank())
            Collections.addAll(muted, value.split("\n"));
        return muted;
    }

    public static boolean isTrackOn(Player player, String sound) {
        return !muted(player).contains(sound);
    }

    public static void setTrackOn(Player player, String sound, boolean on) {
        Set<String> muted = muted(player);
        if(on)
            muted.remove(sound);
        else
            muted.add(sound);
        player.getPersistentDataContainer().set(mutedKey(), PersistentDataType.STRING, String.join("\n", muted));
        restart(player);
    }

    // ---- Playback ----
    // A playing sound's volume can't be changed, but the game lowers it with the distance to what plays it:
    // from full on it to nothing SOUND_RANGE blocks away (the sounds' attenuation_distance in the resource
    // pack). So the sound is played on an emitter, an invisible entity only its player knows, moved every tick
    // to the distance that gives the loudness wanted:
    //   - inside the area, full: a little above the player's head (on the head, it would lag behind them and
    //     swing around them as they move: crackles);
    //   - outside, fading out over the area's fade distance (longer for larger areas: gently at first, then
    //     faster), muffled by the blocks between the player and the area (walls, closed doors; not open doors
    //     or air), a little quieter when the area is behind them. The sound takes the best way: straight to the
    //     nearest point of the area, or a bit aside (an open door, a window), and comes from that way.
    // The loudness and direction change smoothly, and the game glides the emitter between its places.

    public static final int SOUND_RANGE = 24;
    private static final double ABOVE = 2;
    private static final org.bukkit.util.Vector UP = new org.bukkit.util.Vector(0, 1, 0);

    // What a player hears: the area, the emitter (its loudness and direction now), the sound playing and when
    // it ends, and the playlist's next sounds.
    private static final class State {
        AmbienceArea area;
        ItemDisplay emitter;
        long emitterSince;
        Location lastPlace;
        double gain = 1;
        // The best way to the area (how much gets through, its direction), found again every 2 ticks: -1 to find.
        double pathGain = -1;
        org.bukkit.util.Vector pathDirection = UP.clone();
        org.bukkit.util.Vector direction = UP.clone();
        AmbienceSounds.Sound sound;
        SoundCategory category;
        long endsAt;
        final Deque<String> queue = new ArrayDeque<>();
        String last;
    }

    private static final Map<UUID, State> states = new HashMap<>();
    private static BukkitTask playTask, outlineTask;
    private static long ticks;

    private static void startTasks() {
        playTask = Bukkit.getScheduler().runTaskTimer(TTRPG.getInstance(), Ambience::tick, 20L, 1L);
        outlineTask = Bukkit.getScheduler().runTaskTimer(TTRPG.getInstance(), Ambience::drawOutlines, 20L, 2L);
    }

    private static void stopTasks() {
        if(playTask != null) playTask.cancel();
        if(outlineTask != null) outlineTask.cancel();
        playTask = outlineTask = null;
    }

    // How far outside an area its sound is heard (blocks; 0: not at all): the configured distance for areas up
    // to 16 blocks wide, up to 3 times as far for larger ones.
    // That's the distance through an opening (an open door, a window, open air); see fadeThrough.
    public static double fadeDistance(AmbienceArea area) {
        int base = Math.max(0, ((PluginConfig) TTRPG.getInstance().getConfig("config")).getAmbienceFadeDistance());
        return base * Math.max(1, Math.min(3, area.width() / 16.0));
    }

    // The fade distance along a way that lets `passes` of the sound through (1: an opening, nothing in the
    // way): the whole fade distance through an opening, but out of an enclosed area (a room, a cave) through
    // its walls, down to a quarter of it for one closed all around.
    private static double fadeThrough(AmbienceArea area, double passes) {
        double closed = 1 - 0.75 * enclosure(area);
        return fadeDistance(area) * (closed + (1 - closed) * passes);
    }

    // How enclosed areas are (0: open, 1: closed all around), and the openings in their sides and top (doors,
    // gates, trapdoors, holes: where the sound can get out), by area name: measured again when its boxes
    // change, and every 30 seconds (walls are built). Whether a door is open is seen live, on the way.
    private record Enclosure(int shape, long at, double value, List<org.bukkit.util.Vector> openings) {}
    private static final Map<String, Enclosure> enclosures = new HashMap<>();

    public static double enclosure(AmbienceArea area) {
        Enclosure enclosure = measured(area);
        return (enclosure == null) ? 0 : enclosure.value();
    }

    private static List<org.bukkit.util.Vector> openings(AmbienceArea area) {
        Enclosure enclosure = measured(area);
        return (enclosure == null) ? List.of() : enclosure.openings();
    }

    private static Enclosure measured(AmbienceArea area) {
        org.bukkit.World world = Bukkit.getWorld(area.getWorld());
        if(world == null)
            return null;
        int shape = area.getParts().hashCode();
        long now = System.currentTimeMillis();
        Enclosure known = enclosures.get(area.getName());
        if(known != null && known.shape() == shape && now - known.at() < 30_000)
            return known;
        Enclosure enclosure = measureEnclosure(area, world, shape, now);
        enclosures.put(area.getName(), enclosure);
        return enclosure;
    }

    // Across the area's walls and roof (not its floor), the blocks on its edge and just outside it: how much
    // they stop sound (a wall fully, a closed door almost, glass or leaves a little, air and open doors not),
    // on average; and the openings: where both let sound through, or one is a door, a gate or a trapdoor
    // (their middles, on the area's side).
    private static Enclosure measureEnclosure(AmbienceArea area, org.bukkit.World world, int shape, long now) {
        double total = 0;
        int samples = 0;
        List<org.bukkit.util.Vector> openings = new ArrayList<>();
        for(AmbienceArea.Part part : area.getParts()) {
            if(part.subtract())
                continue;
            int[] min = { part.minX(), part.minY(), part.minZ() }, max = { part.maxX(), part.maxY(), part.maxZ() };
            // The faces: x and z both ways (walls), y upwards (roof).
            int[][] faces = { { 0, -1 }, { 0, 1 }, { 2, -1 }, { 2, 1 }, { 1, 1 } };
            for(int[] face : faces) {
                int axis = face[0], out = face[1];
                int u = (axis == 0) ? 1 : 0, v = (axis == 2) ? 1 : 2;
                // Every block, up to 4096 per face (larger faces: spread out).
                long size = (long) (max[u] - min[u] + 1) * (max[v] - min[v] + 1);
                int step = (int) Math.max(1, Math.ceil(Math.sqrt(size / 4096.0)));
                for(int a = min[u]; a <= max[u]; a += step) {
                    for(int b = min[v]; b <= max[v]; b += step) {
                        int[] at = new int[3];
                        at[axis] = (out < 0) ? min[axis] : max[axis];
                        at[u] = a;
                        at[v] = b;
                        int[] beyond = at.clone();
                        beyond[axis] += out;
                        if(!world.isChunkLoaded(at[0] >> 4, at[2] >> 4) || !world.isChunkLoaded(beyond[0] >> 4, beyond[2] >> 4))
                            continue;
                        // Only the area's real edge (not where another of its boxes goes on).
                        if(!area.contains(new Location(world, at[0] + 0.5, at[1] + 0.5, at[2] + 0.5))
                                || area.contains(new Location(world, beyond[0] + 0.5, beyond[1] + 0.5, beyond[2] + 0.5)))
                            continue;
                        org.bukkit.block.Block edge = world.getBlockAt(at[0], at[1], at[2]), outside = world.getBlockAt(beyond[0], beyond[1], beyond[2]);
                        double passes = Math.min(passing(edge), passing(outside));
                        total += Math.min(1, (1 - passes) / 0.55);
                        samples++;
                        if(passes >= 0.95 || edge.getBlockData() instanceof org.bukkit.block.data.Openable
                                || outside.getBlockData() instanceof org.bukkit.block.data.Openable)
                            openings.add(new org.bukkit.util.Vector(at[0] + 0.5, at[1] + 0.5, at[2] + 0.5));
                    }
                }
            }
        }
        return new Enclosure(shape, now, (samples == 0) ? 0 : total / samples, openings);
    }

    // How loud at some distance outside an area: even steps of loudness as heard (the ear hears loudness in
    // ratios, not differences), slower near the area, down to 1% (barely heard) at the fade distance. E.g. at
    // a quarter of it 56%, half 20%, three quarters 5%.
    private static double fadeGain(double distance, double fade) {
        if(fade <= 0 || distance >= fade)
            return 0;
        double x = distance / fade;
        return Math.pow(10, -2 * Math.pow(x, 1.5));
    }

    // The area a player hears: the one they're in (the highest priority where areas overlap), else the one of
    // highest priority (then the nearest) they're within the fade distance of.
    public static AmbienceArea areaHeard(Player player) {
        AmbienceArea inside = areaAt(player.getLocation());
        if(inside != null)
            return inside;
        Location ear = player.getEyeLocation();
        AmbienceArea best = null;
        double bestDistance = 0;
        for(AmbienceArea area : areas.values()) {
            double fade = fadeDistance(area);
            if(fade <= 0)
                continue;
            Location nearest = area.nearest(ear);
            if(nearest == null)
                continue;
            double distance = nearest.distance(ear);
            if(distance >= fade)
                continue;
            if(best == null || area.getPriority() > best.getPriority() || (area.getPriority() == best.getPriority() && distance < bestDistance)) {
                best = area;
                bestDistance = distance;
            }
        }
        return best;
    }

    // Whether the player is within `times` the fade distance of the area.
    private static boolean withinReach(Player player, AmbienceArea area, double times) {
        Location ear = player.getEyeLocation();
        Location nearest = area.nearest(ear);
        return nearest != null && nearest.distance(ear) < fadeDistance(area) * times;
    }

    private static void tick() {
        ticks++;
        long now = System.currentTimeMillis();
        for(Player player : Bukkit.getOnlinePlayers()) {
            State state = states.computeIfAbsent(player.getUniqueId(), id -> new State());
            // The area: looked up every half second.
            if(ticks % 10 == 0) {
                AmbienceArea target = isOn(player) ? areaHeard(player) : null;
                // Out of reach of every area, but the sound hasn't faded out yet (it follows the distance a
                // little late): kept until it has, a little farther, rather than cut.
                if(target == null && state.area != null && isOn(player) && state.gain > 0.02 && withinReach(player, state.area, 1.5))
                    target = state.area;
                if(target != state.area) {
                    stopSound(player, state);
                    state.area = target;
                    state.queue.clear();
                    state.last = null;
                    state.endsAt = 0;
                    state.pathGain = -1;
                    if(target == null)
                        removeEmitter(state);
                }
            }
            if(state.area == null)
                continue;
            if(!moveEmitter(player, state))
                continue;
            // The sound ended (or none yet): again (loop) or the next one (playlist).
            if(now >= state.endsAt)
                next(player, state, now);
        }
    }

    // Puts the emitter where the sound should come from (a new one if needed). False while a new emitter
    // isn't on the player's game yet (a sound played on it would be lost).
    private static boolean moveEmitter(Player player, State state) {
        Location ear = player.getEyeLocation();
        boolean inside = state.area.contains(player.getLocation());
        Location nearest = inside ? null : state.area.nearest(ear);

        // How loud, and from where.
        double target = 1;
        org.bukkit.util.Vector towards = UP;
        if(nearest == null)
            state.pathGain = -1;
        else {
            if(state.pathGain < 0 || ticks % 2 == 0)
                bestPath(state, ear, nearest);
            towards = state.pathDirection;
            // 1 when looking that way, 0.85 with it behind.
            double facing = 0.85 + 0.15 * (ear.getDirection().dot(towards) + 1) / 2;
            target = state.pathGain * facing;
        }
        state.gain += (target - state.gain) * 0.1;
        // From above (inside, near the edge) to the area's direction (farther away).
        org.bukkit.util.Vector direction = UP.clone().multiply(state.gain).add(towards.clone().multiply(1 - state.gain));
        if(direction.lengthSquared() < 1e-6)
            direction = UP.clone();
        state.direction = state.direction.multiply(0.8).add(direction.normalize().multiply(0.2));
        if(state.direction.lengthSquared() < 1e-6)
            state.direction = UP.clone();
        state.direction.normalize();
        double away = ABOVE + (SOUND_RANGE - ABOVE) * (1 - state.gain);
        Location place = ear.clone().add(state.direction.clone().multiply(away));

        // A teleport (or another world): the player's game may forget the emitter, so a new one.
        boolean jumped = state.lastPlace != null
                && (state.lastPlace.getWorld() != ear.getWorld() || state.lastPlace.distanceSquared(ear) > 16 * 16);
        state.lastPlace = ear;
        if(jumped || state.emitter == null || !state.emitter.isValid() || state.emitter.getWorld() != ear.getWorld()) {
            stopSound(player, state);
            removeEmitter(state);
            state.emitter = ear.getWorld().spawn(place, ItemDisplay.class, d -> {
                d.setVisibleByDefault(false);
                d.setPersistent(false);
                // The game glides it to each new place over 2 ticks, instead of jumping.
                d.setTeleportDuration(2);
            });
            player.showEntity(TTRPG.getInstance(), state.emitter);
            state.emitterSince = ticks;
            state.endsAt = 0;
            return false;
        }
        state.emitter.teleport(place);
        return ticks - state.emitterSince >= 3;
    }

    // Ways tried to the area: from its nearest point, aside along it (in blocks) and a block higher.
    private static final double[] ASIDE = { 0, -1, 1, -2, 2, -3.5, 3.5, -5, 5 }, HIGHER = { 0, 1 };

    // The best way for the sound from the area to the ear: the one through which it's loudest (its fade over
    // the distance, times what gets through the blocks on the way). Its loudness and direction go in the state.
    private static void bestPath(State state, Location ear, Location nearest) {
        double fade = fadeDistance(state.area);
        org.bukkit.util.Vector from = ear.toVector();
        org.bukkit.util.Vector to = nearest.toVector().subtract(from);
        // Aside: across the way to the nearest point, horizontally.
        org.bukkit.util.Vector side = new org.bukkit.util.Vector(-to.getZ(), 0, to.getX());
        side = (side.lengthSquared() < 1e-6) ? new org.bukkit.util.Vector(1, 0, 0) : side.normalize();
        double bestGain = 0;
        org.bukkit.util.Vector bestDirection = (to.lengthSquared() < 1e-6) ? UP.clone() : to.clone().normalize();
        for(double higher : HIGHER) {
            for(double aside : ASIDE) {
                Location target = nearest;
                if(aside != 0 || higher != 0) {
                    target = state.area.nearest(nearest.clone().add(side.clone().multiply(aside)).add(0, higher, 0));
                    if(target == null)
                        continue;
                }
                org.bukkit.util.Vector way = target.toVector().subtract(from);
                double distance = way.length();
                // Can't be louder than the best one so far, even with nothing in the way.
                if(fadeGain(distance, fade) <= bestGain)
                    continue;
                double passes = through(ear, way);
                double gain = fadeGain(distance, fadeThrough(state.area, passes)) * passes;
                if(gain > bestGain) {
                    bestGain = gain;
                    if(distance > 1e-3)
                        bestDirection = way.multiply(1 / distance);
                }
            }
        }
        // Through the openings within reach (the nearest 8): an open door lets the sound out at full strength.
        org.bukkit.util.Vector ear3 = from;
        List<org.bukkit.util.Vector> near = new ArrayList<>();
        for(org.bukkit.util.Vector opening : openings(state.area))
            if(opening.distanceSquared(ear3) < fade * fade)
                near.add(opening);
        near.sort(java.util.Comparator.comparingDouble(o -> o.distanceSquared(ear3)));
        for(org.bukkit.util.Vector opening : near.subList(0, Math.min(8, near.size()))) {
            org.bukkit.util.Vector way = opening.clone().subtract(from);
            double distance = way.length();
            if(fadeGain(distance, fade) <= bestGain)
                continue;
            double passes = through(ear, way);
            double gain = fadeGain(distance, fadeThrough(state.area, passes)) * passes;
            if(gain > bestGain) {
                bestGain = gain;
                if(distance > 1e-3)
                    bestDirection = way.multiply(1 / distance);
            }
        }
        state.pathGain = bestGain;
        state.pathDirection = bestDirection;
    }

    // How much of the sound gets through the blocks on a way from the ear (1: all), its last block included
    // (the area's wall, if on its edge).
    private static double through(Location ear, org.bukkit.util.Vector way) {
        double length = way.length();
        if(length < 1e-3)
            return 1;
        org.bukkit.util.Vector step = way.clone().multiply(0.2 / length);
        double through = 1;
        org.bukkit.block.Block last = ear.getBlock();
        Location at = ear.clone();
        for(double travelled = 0.2; travelled <= length + 0.01 && through > 0.05; travelled += 0.2) {
            at.add(step);
            org.bukkit.block.Block block = at.getBlock();
            if(block.equals(last))
                continue;
            last = block;
            through *= passing(block);
        }
        return through;
    }

    // How much sound goes through a block: little through full blocks and closed doors, gates and trapdoors
    // (almost the same), most through glass, leaves, slabs and water; all through air and open doors.
    private static double passing(org.bukkit.block.Block block) {
        Material type = block.getType();
        if(type.isAir())
            return 1;
        if(block.getBlockData() instanceof org.bukkit.block.data.Openable openable)
            return openable.isOpen() ? 1 : 0.5;
        if(block.isLiquid())
            return 0.75;
        if(type.isOccluding())
            return 0.45;
        if(type.isSolid())
            return 0.8;
        return 1;
    }

    private static void removeEmitter(State state) {
        if(state.emitter != null)
            state.emitter.remove();
        state.emitter = null;
    }

    private static void next(Player player, State state, long now) {
        AmbienceArea area = state.area;
        Set<String> muted = muted(player);
        List<String> playable = new ArrayList<>();
        for(String id : area.getSounds())
            if(AmbienceSounds.get(id) != null && !muted.contains(id))
                playable.add(id);

        String id = null;
        if(!playable.isEmpty()) {
            if(area.getType() == AmbienceArea.Type.LOOP)
                id = playable.getFirst();
            else {
                state.queue.removeIf(queued -> !playable.contains(queued));
                if(state.queue.isEmpty()) {
                    // A new random order, not starting with the song that just ended.
                    List<String> order = new ArrayList<>(playable);
                    Collections.shuffle(order);
                    if(order.size() > 1 && order.getFirst().equals(state.last))
                        Collections.swap(order, 0, order.size() - 1);
                    state.queue.addAll(order);
                }
                id = state.queue.poll();
            }
        }

        stopSound(player, state);
        if(id == null) {
            // Nothing to play: look again in a few seconds (sounds may be added).
            state.endsAt = now + 3000;
            return;
        }
        AmbienceSounds.Sound sound = AmbienceSounds.get(id);
        player.playSound(state.emitter, sound.key(), area.getCategory(), area.getVolume(), 1f);
        state.sound = sound;
        state.category = area.getCategory();
        state.last = id;
        state.endsAt = now + Math.max(1000, (long) (sound.seconds() * 1000));
    }

    private static void stopSound(Player player, State state) {
        if(state.sound != null)
            player.stopSound(state.sound.key(), state.category);
        state.sound = null;
    }

    // Starts the player's ambiance again (after changing their settings).
    public static void restart(Player player) {
        State state = states.get(player.getUniqueId());
        if(state != null) {
            stopSound(player, state);
            state.area = null;
            state.endsAt = 0;
        }
    }

    // Starts everyone's ambiance again (after an area or the sounds changed).
    public static void restartAll() {
        for(Player player : Bukkit.getOnlinePlayers())
            restart(player);
    }

    public static void stopFor(Player player) {
        State state = states.remove(player.getUniqueId());
        if(state != null) {
            stopSound(player, state);
            removeEmitter(state);
        }
    }

    public static void forget(Player player) {
        State state = states.remove(player.getUniqueId());
        if(state != null)
            removeEmitter(state);
        selections.remove(player.getUniqueId());
        shown.remove(player.getUniqueId());
        selectedAreas.remove(player.getUniqueId());
        AmbienceOutlines.clear(player);
    }

    // ---- Outlines ----

    // Areas shown to players with /ambience show, until a time (ms).
    private static final Map<UUID, Map<String, Long>> shown = new HashMap<>();

    public static void show(Player player, AmbienceArea area, int seconds) {
        shown.computeIfAbsent(player.getUniqueId(), id -> new HashMap<>()).put(area.getName(), System.currentTimeMillis() + seconds * 1000L);
    }

    // What the outlines look like: the selected area (or one shown with /ambience show), the other areas
    // nearby, the next box (added or cut out), and the block aimed at. Bright ones glow through walls.
    private static final AmbienceOutlines.Look
            ADDED = new AmbienceOutlines.Look(Material.LIME_CONCRETE, Color.LIME, 0.07f),
            SUBTRACTED = new AmbienceOutlines.Look(Material.RED_CONCRETE, Color.RED, 0.07f),
            OTHER_ADDED = new AmbienceOutlines.Look(Material.LIGHT_BLUE_CONCRETE, null, 0.04f),
            OTHER_SUBTRACTED = new AmbienceOutlines.Look(Material.PURPLE_CONCRETE, null, 0.04f),
            NEXT_ADD = new AmbienceOutlines.Look(Material.YELLOW_CONCRETE, Color.YELLOW, 0.06f),
            NEXT_CUT = new AmbienceOutlines.Look(Material.ORANGE_CONCRETE, Color.ORANGE, 0.06f),
            AIM = new AmbienceOutlines.Look(Material.WHITE_CONCRETE, null, 0.03f);
    private static long outlineTicks;

    // Outlines, for players holding the wand: the selected area (green boxes added, red ones cut out), the
    // other areas nearby (blue, purple), the next box from the first corner to the block aimed at (yellow,
    // orange when sneaking to cut it out) and the block aimed at (white); what the wand does in the action
    // bar. Also the areas shown with /ambience show.
    private static void drawOutlines() {
        outlineTicks++;
        long now = System.currentTimeMillis();
        for(Player player : Bukkit.getOnlinePlayers()) {
            boolean holding = isWand(player.getInventory().getItemInMainHand()) && player.hasPermission("mimic.ambience.admin");
            Map<String, Long> showing = shown.getOrDefault(player.getUniqueId(), Map.of());
            showing.values().removeIf(until -> until < now);
            if(!holding && showing.isEmpty()) {
                AmbienceOutlines.clear(player);
                continue;
            }
            Map<String, Map.Entry<AmbienceArea.Part, AmbienceOutlines.Look>> boxes = new HashMap<>();
            AmbienceArea selected = holding ? selectedArea(player) : null;
            for(AmbienceArea area : areas.values()) {
                if(!area.getWorld().equals(player.getWorld().getName()))
                    continue;
                boolean bright = area == selected || showing.containsKey(area.getName());
                if(!bright && !(holding && isNear(player, area)))
                    continue;
                List<AmbienceArea.Part> parts = area.getParts();
                for(int i = 0; i < parts.size(); i++) {
                    AmbienceArea.Part part = parts.get(i);
                    AmbienceOutlines.Look look = bright ? (part.subtract() ? SUBTRACTED : ADDED) : (part.subtract() ? OTHER_SUBTRACTED : OTHER_ADDED);
                    boxes.put("area:" + area.getName() + ":" + i, Map.entry(part, look));
                }
            }
            if(holding)
                wandBoxes(player, selected, boxes);
            AmbienceOutlines.draw(player, boxes);
        }
    }

    private static void wandBoxes(Player player, AmbienceArea selected, Map<String, Map.Entry<AmbienceArea.Part, AmbienceOutlines.Look>> boxes) {
        org.bukkit.block.Block aimed = player.getTargetBlockExact(48);
        Location aim = (aimed == null) ? null : aimed.getLocation();
        Location first = corner(player, 0), second = corner(player, 1);
        if(first != null && first.getWorld() == player.getWorld()) {
            // Without a selected area the two corners stay (for a new area); else the box follows the aim.
            Location end = (selected == null && second != null) ? second : aim;
            if(end == null || end.getWorld() != first.getWorld())
                end = first;
            boolean cut = selected != null && player.isSneaking();
            boxes.put("next", Map.entry(AmbienceArea.Part.of(first, end, cut), cut ? NEXT_CUT : NEXT_ADD));
        }
        if(aim != null)
            boxes.put("aim", Map.entry(AmbienceArea.Part.of(aim, aim, false), AIM));

        // The action bar fades after a while: sent again every second.
        if(outlineTicks % 10 == 0) {
            String bar = (selected == null) ? Localization.AMBIENCE_BAR_NO_AREA.format()
                    : Localization.AMBIENCE_BAR_AREA.format(selected.getName(), selected.getParts().size());
            player.spigot().sendMessage(net.md_5.bungee.api.ChatMessageType.ACTION_BAR, net.md_5.bungee.api.chat.TextComponent.fromLegacyText(bar));
        }
    }

    private static boolean isNear(Player player, AmbienceArea area) {
        Location l = player.getLocation();
        for(AmbienceArea.Part p : area.getParts())
            if(l.getX() > p.minX() - 48 && l.getX() < p.maxX() + 48 && l.getZ() > p.minZ() - 48 && l.getZ() < p.maxZ() + 48)
                return true;
        return false;
    }

    // ---- Previews in menus ----

    private static final Map<UUID, String> previews = new HashMap<>();

    // Plays a sound to the player alone (in a menu); stops the one heard before.
    public static void preview(Player player, AmbienceSounds.Sound sound) {
        String before = previews.put(player.getUniqueId(), sound.key());
        if(before != null)
            player.stopSound(before, SoundCategory.MASTER);
        player.playSound(player, sound.key(), SoundCategory.MASTER, 1f, 1f);
    }

    public static void stopPreview(Player player) {
        String before = previews.remove(player.getUniqueId());
        if(before != null)
            player.stopSound(before, SoundCategory.MASTER);
    }
}
