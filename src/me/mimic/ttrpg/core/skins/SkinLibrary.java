package me.mimic.ttrpg.core.skins;

import me.mimic.ttrpg.TTRPG;
import me.mimic.ttrpg.core.Culture;
import me.mimic.ttrpg.core.Gender;
import me.mimic.ttrpg.core.traits.CultureTrait;
import me.mimic.ttrpg.core.traits.GenderTrait;
import me.mimic.ttrpg.localization.Localization;
import me.mimic.ttrpg.util.MathUtil;
import net.citizensnpcs.Citizens;
import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.trait.SkinTrait;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.logging.Level;

// The skins of NPCs, in plugins/MimicTTRPG/skins (see README.txt there):
//  - put together from skin parts, shared (parts/) or cultural (cultures/<folder>/, the culture's own folder
//    or those of its "skin" property in cultures.yml), see SkinComposer;
//  - or whole skins of each gender (male/, female/), used when no skin can be put together.
// Skins come in categories (citizen, soldier, noble...): subfolders of the layer folders of parts, and of
// male/ and female/ for whole skins. The categories' names and icons, and the default one, are in layers.yml.
//
// Player NPCs need a skin signed by Mojang, so each image is uploaded once through Citizens (to MineSkin),
// and the signed texture is cached in skins/cache.yml by the image's hash, then reused.
public final class SkinLibrary {

    public static final String FOLDER = "skins";
    private static final String CACHE_FILE = "cache.yml";
    private static final String LAYERS_FILE = "layers.yml";
    private static final String README_FILE = "README.txt";
    private static final String PARTS_FOLDER = "parts";
    private static final String CULTURES_FOLDER = "cultures";
    private static final String GENERATED_FOLDER = "generated";
    // The skin parts bundled in the plugin's jar (made with tools/skin_manager.py), and the record of the
    // ones copied to the server.
    private static final String BUNDLED_PREFIX = FOLDER + "/" + CULTURES_FOLDER + "/";
    // The skin manager's settings and tags, bundled too.
    private static final List<String> BUNDLED_FILES = List.of(FOLDER + "/skins.json", FOLDER + "/tags.json");
    private static final String BUNDLED_FILE = "bundled.yml";

    // A category of skins: its folder name, and its name and icon in menus.
    public record Category(String id, String name, Material icon) {}

    // Used when layers.yml has no categories.
    private static final String DEFAULT_CATEGORY = "citizen";
    private static final Map<String, Category> DEFAULT_CATEGORIES = categoryMap(List.of(
            new Category("citizen", "Citizen", Material.BREAD),
            new Category("soldier", "Soldier", Material.IRON_SWORD),
            new Category("noble", "Noble", Material.GOLDEN_HELMET),
            new Category("businessman", "Businessman", Material.PAPER),
            new Category("clergy", "Clergy", Material.BOOK)));

    private static Map<String, Category> categoryMap(List<Category> categories) {
        Map<String, Category> map = new LinkedHashMap<>();
        for(Category category : categories)
            map.put(category.id(), category);
        return map;
    }

    // Used when layers.yml has no layers. Matches the parts made by tools/SkinPartsGenerator.java.
    private static final List<SkinComposer.Layer> DEFAULT_LAYERS = List.of(
            new SkinComposer.Layer("body", true, 1),
            new SkinComposer.Layer("clothes", true, 1));

    // NPCs whose skin is being created, so a second request doesn't upload again.
    private static final Set<Integer> pending = new HashSet<>();

    private SkinLibrary() {}

    public enum Result {
        // The skin was cached and is applied: onDone was already called with its description.
        APPLIED,
        // The skin is being uploaded: onDone will be called later with its description, or null if it failed.
        UPLOADING,
        ALREADY_HAS_SKIN,
        NO_SKINS,
        BUSY,
        FAILED,
        // Setting a skin by id: no skin file has that id, or no part was found to go with it.
        NOT_FOUND,
        NO_MATCH
    }

    // The skins: "skins-folder" of config.yml if set (e.g. the plugin's src/skins/, or another server's
    // folder), else plugins/MimicTTRPG/skins/.
    public static File skinsFolder() {
        String setting = ((me.mimic.ttrpg.configs.PluginConfig) TTRPG.getInstance().getConfig("config")).getSkinsFolder();
        return setting.isBlank() ? dataFolder() : new File(setting);
    }

    // The plugin's own skins folder, plugins/MimicTTRPG/skins/, which also keeps what the plugin makes and
    // records (cache.yml, generated/, bundled.yml, synced.yml), even when "skins-folder" is set elsewhere.
    private static File dataFolder() {
        return new File(TTRPG.getInstance().getDataFolder(), FOLDER);
    }

    private static boolean hasOwnFolder() {
        return !skinsFolder().getAbsoluteFile().equals(dataFolder().getAbsoluteFile());
    }

    // Creates the skins folders, with the README and layers.yml, so server owners know where to put their images.
    // With "skins-folder" set elsewhere, that folder is used as it is: nothing is created nor copied into it.
    public static void createFolders(Collection<Culture> cultures) {
        dataFolder().mkdirs();
        new File(dataFolder(), GENERATED_FOLDER).mkdirs();
        if(hasOwnFolder()) {
            TTRPG.getInstance().getLogger().info("Skins are read from " + skinsFolder().getAbsolutePath() + " (skins-folder of config.yml).");
            if(!new File(skinsFolder(), CULTURES_FOLDER).isDirectory())
                TTRPG.getInstance().getLogger().warning("The skins folder " + skinsFolder().getAbsolutePath() + " has no cultures/ folder.");
            startFolderSync();
            return;
        }
        File skins = skinsFolder();
        skins.mkdirs();
        for(String file : List.of(README_FILE, LAYERS_FILE)) {
            if(!new File(skins, file).exists())
                TTRPG.saveDefaultResource(FOLDER + "/" + file);
        }
        syncBundledParts();
        startFolderSync();

        for(Gender gender : Gender.values())
            new File(skins, genderFolder(gender)).mkdirs();
        for(SkinComposer.Layer layer : loadLayers().layers()) {
            for(Gender gender : Gender.values())
                new File(new File(new File(skins, PARTS_FOLDER), layer.name()), genderFolder(gender)).mkdirs();
        }
        for(Culture culture : cultures)
            for(String folder : culture.getSkinFolders())
                new File(new File(skins, CULTURES_FOLDER), folder).mkdirs();
        new File(skins, GENERATED_FOLDER).mkdirs();
    }

    // Copies the skin parts bundled in the plugin to skins/cultures/, once per plugin version: the parts the
    // server doesn't have, and new versions of the parts copied before that weren't changed since. Parts
    // copied before that aren't bundled anymore are removed, unless they were changed. Parts added or
    // changed on the server are never touched. skins/bundled.yml keeps the hash of each copied part.
    private static void syncBundledParts() {
        File skins = skinsFolder();
        File recordFile = new File(skins, BUNDLED_FILE);
        YamlConfiguration record = YamlConfiguration.loadConfiguration(recordFile);
        String version = TTRPG.getInstance().getDescription().getVersion();
        if(version.equals(record.getString("version")))
            return;

        // path -> hash of the copy made before
        Map<String, String> copied = new java.util.HashMap<>();
        for(String line : record.getStringList("files")) {
            int space = line.lastIndexOf(' ');
            if(space > 0)
                copied.put(line.substring(0, space), line.substring(space + 1));
        }

        Map<String, String> now = new java.util.TreeMap<>();
        int added = 0, updated = 0, removed = 0;
        try(java.util.jar.JarFile jar = new java.util.jar.JarFile(new File(TTRPG.class.getProtectionDomain().getCodeSource().getLocation().toURI()))) {
            for(java.util.jar.JarEntry entry : java.util.Collections.list(jar.entries())) {
                String name = entry.getName();
                boolean part = name.startsWith(BUNDLED_PREFIX) && name.toLowerCase().endsWith(".png");
                if(entry.isDirectory() || !(part || BUNDLED_FILES.contains(name)))
                    continue;
                String path = name.substring(FOLDER.length() + 1);
                byte[] bytes;
                try(java.io.InputStream in = jar.getInputStream(entry)) {
                    bytes = in.readAllBytes();
                }
                String hash = sha1(bytes);
                File file = new File(skins, path);
                if(!file.exists()) {
                    file.getParentFile().mkdirs();
                    Files.write(file.toPath(), bytes);
                    added++;
                }
                else if(!hash.equals(sha1(Files.readAllBytes(file.toPath())))) {
                    // Another version: replaced only if it's the copy made before, unchanged.
                    String before = copied.get(path);
                    if(before == null || !before.equals(sha1(Files.readAllBytes(file.toPath())))) {
                        now.put(path, before);
                        continue;
                    }
                    Files.write(file.toPath(), bytes);
                    updated++;
                }
                now.put(path, hash);
            }
        }
        catch(Exception e) {
            TTRPG.getInstance().getLogger().log(Level.WARNING, "Could not copy the skin parts bundled in the plugin", e);
            return;
        }

        for(Map.Entry<String, String> old : copied.entrySet()) {
            if(now.containsKey(old.getKey()))
                continue;
            File file = new File(skins, old.getKey());
            try {
                if(file.exists() && old.getValue().equals(sha1(Files.readAllBytes(file.toPath())))) {
                    Files.delete(file.toPath());
                    removed++;
                }
            }
            catch(IOException e) {
                TTRPG.getInstance().getLogger().warning("Could not remove the old skin part " + old.getKey() + ": " + e.getMessage());
            }
        }

        record.set("version", version);
        record.set("files", now.entrySet().stream().filter(e -> e.getValue() != null).map(e -> e.getKey() + " " + e.getValue()).toList());
        record.options().setHeader(List.of("The skin parts copied from the plugin, so updates only replace the unchanged ones.",
                "Delete this file to have every bundled part copied again (changed ones are kept)."));
        try {
            record.save(recordFile);
        }
        catch(IOException e) {
            TTRPG.getInstance().getLogger().warning("Could not save " + BUNDLED_FILE + ": " + e.getMessage());
        }
        if(added + updated + removed > 0)
            TTRPG.getInstance().getLogger().info(String.format("Skin parts from the plugin: %d added, %d updated, %d removed.", added, updated, removed));
    }

    // ---- Skins by id ----

    // A skin file of skins/cultures/: its id (its 7-digit number, and b, c or f for a body, clothes or full
    // skin, e.g. 0000042c; leading zeros can be left out when typing it),
    // its kind (body, clothes, full), culture, category (none for bodies) and gender.
    public record SkinFile(File file, int number, String id, String kind, String culture, String category, String gender) {}

    private static final String CLOTHES_LAYER = "clothes";
    private static final java.util.regex.Pattern ID_PATTERN = java.util.regex.Pattern.compile("^0*(\\d+)([bcf]?)$");

    // Every skin file of skins/cultures/ named by a number, read from disk each time, so new ones count at once.
    public static List<SkinFile> skinFiles() {
        List<SkinFile> list = new ArrayList<>();
        File[] cultures = new File(skinsFolder(), CULTURES_FOLDER).listFiles(File::isDirectory);
        if(cultures == null)
            return list;
        for(File culture : cultures) {
            for(String kind : List.of(SkinComposer.BODY_LAYER, CLOTHES_LAYER, SkinComposer.FULL_FOLDER)) {
                File root = new File(culture, kind);
                if(!root.isDirectory())
                    continue;
                try(java.util.stream.Stream<java.nio.file.Path> walk = Files.walk(root.toPath())) {
                    walk.filter(path -> path.getFileName().toString().toLowerCase().endsWith(".png")).forEach(path -> {
                        String name = path.getFileName().toString();
                        String stem = name.substring(0, name.length() - 4);
                        if(stem.isEmpty() || !stem.chars().allMatch(Character::isDigit))
                            return;
                        int number = Integer.parseInt(stem);
                        // Between the kind's folder and the file: [category/]gender/
                        String gender = "", category = "";
                        for(java.nio.file.Path part : root.toPath().relativize(path.getParent())) {
                            String folder = part.toString().toLowerCase();
                            if(folder.equals("male") || folder.equals("female"))
                                gender = folder;
                            else if(category.isEmpty())
                                category = folder;
                        }
                        list.add(new SkinFile(path.toFile(), number, String.format("%07d", number) + kind.substring(0, 1), kind,
                                culture.getName().toLowerCase(), category, gender));
                    });
                }
                catch(IOException e) {
                    TTRPG.getInstance().getLogger().warning("Could not list the skins of " + root + ": " + e.getMessage());
                }
            }
        }
        list.sort(java.util.Comparator.comparingInt(SkinFile::number).thenComparing(SkinFile::id));
        return list;
    }

    // Whether this looks like a skin id: a number, optionally followed by b, c or f.
    public static boolean isSkinId(String id) {
        return id != null && ID_PATTERN.matcher(id.trim().toLowerCase()).matches();
    }

    // Gives the NPC the skin with this id, replacing its skin:
    //   <n>f  the full skin n (as it was drawn);
    //   <n>b  the body n, with random clothes of the NPC's culture (else of the body's culture);
    //   <n>c  the clothes n, on a random body of the NPC's culture (else of the clothes' culture);
    //   <n>   the full skin n if there is one, else its body and clothes.
    // Clothes are of the default category; parts are of the gender of the one chosen.
    public static Result setSkinById(NPC npc, String id, Consumer<String> onDone) {
        java.util.regex.Matcher m = ID_PATTERN.matcher(id == null ? "" : id.trim().toLowerCase());
        if(!m.matches())
            return Result.NOT_FOUND;
        if(pending.contains(npc.getId()))
            return Result.BUSY;
        int number = Integer.parseInt(m.group(1));
        String letter = m.group(2);
        SkinFile body = null, clothes = null, full = null;
        for(SkinFile file : skinFiles()) {
            if(file.number() != number)
                continue;
            switch(file.kind()) {
                case SkinComposer.BODY_LAYER -> body = (body == null) ? file : body;
                case CLOTHES_LAYER -> clothes = (clothes == null) ? file : clothes;
                default -> full = (full == null) ? file : full;
            }
        }

        LayersConfig config = loadLayers();
        SkinComposer composer = new SkinComposer(new File(skinsFolder(), PARTS_FOLDER), new File(skinsFolder(), CULTURES_FOLDER),
                config.layers(), MathUtil.random, message -> TTRPG.getInstance().getLogger().warning(message));
        Culture culture = npc.getOrAddTrait(CultureTrait.class).getCulture();
        List<File> files;
        SkinFile chosen;
        switch(letter) {
            case "f" -> { chosen = full; files = (full == null) ? null : List.of(full.file()); }
            case "b" -> { chosen = body; files = (body == null) ? null : withClothes(composer, body, culture, config); }
            case "c" -> { chosen = clothes; files = (clothes == null) ? null : withBody(composer, clothes, culture); }
            default -> {
                if(full != null) { chosen = full; files = List.of(full.file()); }
                else if(body != null && clothes != null && body.gender().equals(clothes.gender())) { chosen = body; files = List.of(body.file(), clothes.file()); }
                else if(body != null) { chosen = body; files = withClothes(composer, body, culture, config); }
                else if(clothes != null) { chosen = clothes; files = withBody(composer, clothes, culture); }
                else { chosen = null; files = null; }
            }
        }
        if(chosen == null)
            return Result.NOT_FOUND;
        if(files == null)
            return Result.NO_MATCH;

        Gender gender = "female".equals(chosen.gender()) ? Gender.FEMALE : Gender.MALE;
        SkinComposer.Composed composed;
        try {
            composed = composer.composeFiles(files, config.isSlim(gender));
        }
        catch(IOException e) {
            TTRPG.getInstance().getLogger().log(Level.WARNING, "Could not put the skin " + id + " together", e);
            return Result.FAILED;
        }
        if(composed == null)
            return Result.FAILED;

        removeSkin(npc);
        String hash = sha1(composed.png());
        saveGenerated(hash, composed.png());
        return applyImage(npc, composed.png(), hash, config.isSlim(gender), "id " + chosen.id() + ": " + String.join(", ", composed.parts()), onDone);
    }

    // The body, then random clothes to go with it, or null if there are none.
    private static List<File> withClothes(SkinComposer composer, SkinFile body, Culture culture, LayersConfig config) {
        List<File> options = (culture == null) ? List.of()
                : composer.partsOf(CLOTHES_LAYER, culture.getSkinFolders(), body.gender(), config.defaultCategory());
        if(options.isEmpty())
            options = composer.partsOf(CLOTHES_LAYER, List.of(body.culture()), body.gender(), config.defaultCategory());
        if(options.isEmpty())
            return null;
        return List.of(body.file(), options.get(MathUtil.random.nextInt(options.size())));
    }

    // A random body to go under the clothes, then the clothes, or null if there are none.
    private static List<File> withBody(SkinComposer composer, SkinFile clothes, Culture culture) {
        List<File> options = (culture == null) ? List.of()
                : composer.partsOf(SkinComposer.BODY_LAYER, culture.getBodyFolders(), clothes.gender(), null);
        if(options.isEmpty())
            options = composer.partsOf(SkinComposer.BODY_LAYER, List.of(clothes.culture()), clothes.gender(), null);
        if(options.isEmpty())
            return null;
        return List.of(options.get(MathUtil.random.nextInt(options.size())), clothes.file());
    }

    // ---- Syncing a folder of skins while the server runs ----

    // The record of the files copied from the sync folder, so those removed there are removed here too.
    private static final String SYNCED_FILE = "synced.yml";
    private static org.bukkit.scheduler.BukkitTask syncTask;

    // With "skins-sync-folder" set in config.yml (e.g. the plugin's src/skins/ folder, or its cultures/),
    // the parts of that folder's cultures/ are copied to skins/cultures/ every few seconds while the server
    // runs: new and changed ones are copied, and those removed there are removed here. NPCs get them at once.
    private static void startFolderSync() {
        if(syncTask != null)
            syncTask.cancel();
        syncTask = Bukkit.getScheduler().runTaskTimerAsynchronously(TTRPG.getInstance(), SkinLibrary::syncFolder, 40L, 100L);
    }

    private static synchronized void syncFolder() {
        String setting = ((me.mimic.ttrpg.configs.PluginConfig) TTRPG.getInstance().getConfig("config")).getSkinsSyncFolder();
        if(setting.isBlank())
            return;
        File folder = new File(setting);
        File source = new File(folder, CULTURES_FOLDER).isDirectory() ? new File(folder, CULTURES_FOLDER) : folder;
        if(!source.isDirectory())
            return;
        File target = new File(skinsFolder(), CULTURES_FOLDER);
        File recordFile = new File(dataFolder(), SYNCED_FILE);
        YamlConfiguration record = YamlConfiguration.loadConfiguration(recordFile);
        Set<String> before = new HashSet<>(record.getStringList("files"));
        Set<String> now = new HashSet<>();
        int copied = 0, removed = 0;
        try(java.util.stream.Stream<java.nio.file.Path> walk = Files.walk(source.toPath())) {
            for(java.nio.file.Path path : (Iterable<java.nio.file.Path>) walk::iterator) {
                if(!Files.isRegularFile(path) || !path.toString().toLowerCase().endsWith(".png"))
                    continue;
                String rel = source.toPath().relativize(path).toString().replace(File.separatorChar, '/');
                now.add(rel);
                java.nio.file.Path to = new File(target, rel).toPath();
                if(Files.exists(to) && Files.size(to) == Files.size(path)
                        && Files.getLastModifiedTime(to).equals(Files.getLastModifiedTime(path)))
                    continue;
                Files.createDirectories(to.getParent());
                Files.copy(path, to, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.COPY_ATTRIBUTES);
                copied++;
            }
        }
        catch(IOException e) {
            TTRPG.getInstance().getLogger().warning("Could not sync the skins of " + source + ": " + e.getMessage());
            return;
        }
        for(String rel : before) {
            if(now.contains(rel))
                continue;
            try {
                if(Files.deleteIfExists(new File(target, rel).toPath()))
                    removed++;
            }
            catch(IOException e) {
                TTRPG.getInstance().getLogger().warning("Could not remove the synced skin " + rel + ": " + e.getMessage());
            }
        }
        if(copied + removed == 0 && before.equals(now))
            return;
        record.set("folder", source.getAbsolutePath());
        record.set("files", new ArrayList<>(new java.util.TreeSet<>(now)));
        try {
            record.save(recordFile);
        }
        catch(IOException e) {
            TTRPG.getInstance().getLogger().warning("Could not save " + SYNCED_FILE + ": " + e.getMessage());
        }
        if(copied + removed > 0)
            TTRPG.getInstance().getLogger().info(String.format("Skins synced from %s: %d copied, %d removed.", source, copied, removed));
    }

    public static boolean hasSkin(NPC npc) {
        SkinTrait skin = npc.getTraitNullable(SkinTrait.class);
        return skin != null && skin.getTexture() != null;
    }

    public static void removeSkin(NPC npc) {
        SkinTrait skin = npc.getTraitNullable(SkinTrait.class);
        if(skin != null)
            skin.clearTexture();
        saveNPCs();
    }

    // The default category of skins, from layers.yml (citizen unless changed).
    public static String defaultCategory() {
        return loadLayers().defaultCategory();
    }

    // The categories of skins there are for a culture (null: only shared parts) and gender, the default
    // first, then those of layers.yml in its order, then the others by name. Empty when the skins aren't
    // sorted in categories.
    public static List<Category> categories(Culture culture, Gender gender) {
        LayersConfig config = loadLayers();
        File skins = skinsFolder();
        SkinComposer composer = new SkinComposer(new File(skins, PARTS_FOLDER), new File(skins, CULTURES_FOLDER),
                config.layers(), MathUtil.random, message -> {});
        Set<String> ids = new HashSet<>(composer.categories((culture == null) ? List.of() : culture.getSkinFolders(), genderFolder(gender)));
        File[] wholeSkinFolders = new File(skins, genderFolder(gender)).listFiles(File::isDirectory);
        if(wholeSkinFolders != null)
            for(File folder : wholeSkinFolders)
                if(hasPngs(folder))
                    ids.add(folder.getName().toLowerCase());

        List<Category> categories = new ArrayList<>();
        if(ids.remove(config.defaultCategory()))
            categories.add(config.category(config.defaultCategory()));
        for(String id : config.categories().keySet())
            if(ids.remove(id))
                categories.add(config.category(id));
        ids.stream().sorted().forEach(id -> categories.add(config.category(id)));
        return categories;
    }

    // The category of skins with this id: its name and icon from layers.yml, or made up from its id.
    public static Category category(String id) {
        return loadLayers().category(id);
    }

    private static boolean hasPngs(File folder) {
        File[] files = folder.listFiles((dir, name) -> name.toLowerCase().endsWith(".png"));
        return files != null && files.length > 0;
    }

    // Gives the NPC a skin of the default category (see below).
    public static Result pickSkin(NPC npc, Culture culture, Gender gender, Consumer<String> onDone) {
        return pickSkin(npc, culture, gender, null, onDone);
    }

    // Gives the NPC a skin of a category (null: the default one), unless it already has one: put together
    // from the parts of its culture's skin folders (or the shared parts if culture is null) and gender, or
    // else a whole skin of its gender.
    // onDone runs on the main thread, with a description of the skin, or null if it failed.
    public static Result pickSkin(NPC npc, Culture culture, Gender gender, String category, Consumer<String> onDone) {
        if(hasSkin(npc))
            return Result.ALREADY_HAS_SKIN;
        if(pending.contains(npc.getId()))
            return Result.BUSY;

        LayersConfig config = loadLayers();
        String chosen = (category == null || category.isBlank()) ? config.defaultCategory() : category.toLowerCase();
        File skins = skinsFolder();
        SkinComposer composer = new SkinComposer(new File(skins, PARTS_FOLDER), new File(skins, CULTURES_FOLDER),
                config.layers(), MathUtil.random, message -> TTRPG.getInstance().getLogger().warning(message));

        SkinComposer.Composed composed;
        try {
            composed = composer.compose((culture == null) ? List.of() : culture.getSkinFolders(),
                    (culture == null) ? List.of() : culture.getBodyFolders(), genderFolder(gender), chosen, config.isSlim(gender));
        }
        catch(IOException e) {
            TTRPG.getInstance().getLogger().log(Level.WARNING, "Could not put a skin together", e);
            return Result.FAILED;
        }

        if(composed == null)
            return applyWholeSkin(npc, gender, chosen, onDone);

        String hash = sha1(composed.png());
        saveGenerated(hash, composed.png());
        String description = String.join(", ", composed.parts());
        return applyImage(npc, composed.png(), hash, config.isSlim(gender), description, onDone);
    }

    // Gives the NPC a skin for its culture and gender (see pickSkin), telling the player how it goes.
    // onApplied runs once the skin is applied. With quietIfNoSkins, nothing is said when no skins are set up,
    // e.g. when creating NPCs on a server that doesn't use this.
    public static void pickSkinFor(NPC npc, Player player, boolean quietIfNoSkins, Runnable onApplied) {
        pickSkinFor(npc, player, quietIfNoSkins, null, onApplied);
    }

    // The same, for a category of skins (null: the default one).
    public static void pickSkinFor(NPC npc, Player player, boolean quietIfNoSkins, String category, Runnable onApplied) {
        Culture culture = npc.getOrAddTrait(CultureTrait.class).getCulture();
        Gender gender = npc.getOrAddTrait(GenderTrait.class).getGender();

        Result result = pickSkin(npc, culture, gender, category, description -> {
            if(description == null) {
                player.sendMessage(Localization.SKIN_FAILED.format());
                return;
            }
            player.sendMessage(Localization.SKIN_APPLIED.format(npc.getName(), description));
            onApplied.run();
        });

        switch(result) {
            case UPLOADING -> player.sendMessage(Localization.SKIN_UPLOADING.format());
            case ALREADY_HAS_SKIN -> player.sendMessage(Localization.SKIN_ALREADY.format(npc.getName()));
            case NO_SKINS -> {
                if(!quietIfNoSkins)
                    player.sendMessage(Localization.SKIN_NONE_AVAILABLE.format(npc.getName(),
                            new File(skinsFolder(), README_FILE).getPath()));
            }
            case BUSY -> player.sendMessage(Localization.SKIN_BUSY.format(npc.getName()));
            case FAILED -> player.sendMessage(Localization.SKIN_FAILED.format());
            case APPLIED -> {}
        }
    }

    // A random whole skin from male/<category>/ or female/<category>/, else from male/ or female/.
    private static Result applyWholeSkin(NPC npc, Gender gender, String category, Consumer<String> onDone) {
        File genderFolder = new File(skinsFolder(), genderFolder(gender));
        File categoryFolder = new File(genderFolder, category);
        File folder = hasPngs(categoryFolder) ? categoryFolder : genderFolder;
        File[] files = folder.listFiles((dir, name) -> name.toLowerCase().endsWith(".png"));
        if(files == null || files.length == 0)
            return Result.NO_SKINS;
        File file = files[MathUtil.random.nextInt(files.length)];

        byte[] image;
        try {
            image = Files.readAllBytes(file.toPath());
        }
        catch(IOException e) {
            TTRPG.getInstance().getLogger().warning("Could not read the skin " + file.getName() + ": " + e.getMessage());
            return Result.FAILED;
        }
        boolean slim = file.getName().toLowerCase().contains("slim");
        image = fitArms(image, slim, file.getName());
        String path = skinsFolder().toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '/');
        return applyImage(npc, image, sha1(image), slim, path, onDone);
    }

    // The skin with its arms fitted to the model (see SkinArms), e.g. a skin drawn for slim arms without
    // "slim" in its name, which would otherwise have black stripes on its arms.
    private static byte[] fitArms(byte[] png, boolean slim, String name) {
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
            if(image == null)
                return png;
            BufferedImage fitted = SkinArms.fit(image, slim);
            if(fitted == image)
                return png;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(fitted, "png", out);
            return out.toByteArray();
        }
        catch(IOException e) {
            TTRPG.getInstance().getLogger().warning("Could not fit the arms of the skin " + name + ": " + e.getMessage());
            return png;
        }
    }

    // Applies the image as the NPC's skin: right away if it was uploaded before, otherwise after uploading it.
    private static Result applyImage(NPC npc, byte[] image, String hash, boolean slim, String description, Consumer<String> onDone) {
        YamlConfiguration cache = loadCache();
        if(cache.isConfigurationSection(hash)) {
            apply(npc, cache.getString(hash + ".uuid"), cache.getString(hash + ".value"), cache.getString(hash + ".signature"));
            onDone.accept(description);
            return Result.APPLIED;
        }

        pending.add(npc.getId());
        Bukkit.getScheduler().runTaskAsynchronously(TTRPG.getInstance(), () -> {
            String[] texture = upload(image, slim, description);
            Bukkit.getScheduler().runTask(TTRPG.getInstance(), () -> {
                pending.remove(npc.getId());
                if(texture == null) {
                    onDone.accept(null);
                    return;
                }
                YamlConfiguration updated = loadCache();
                updated.set(hash + ".skin", description);
                updated.set(hash + ".uuid", texture[0]);
                updated.set(hash + ".value", texture[1]);
                updated.set(hash + ".signature", texture[2]);
                saveCache(updated);
                apply(npc, texture[0], texture[1], texture[2]);
                onDone.accept(description);
            });
        });
        return Result.UPLOADING;
    }

    private static void apply(NPC npc, String uuid, String value, String signature) {
        npc.getOrAddTrait(SkinTrait.class).setSkinPersistent(uuid, signature, value);
        saveNPCs();
    }

    // Uploads the image through Citizens' skin generator. Returns {uuid, value, signature}, or null.
    // Citizens' generator is called by reflection: it is an internal class whose result type
    // (a JSON object from a library bundled with the server) isn't on the plugin's classpath.
    private static String[] upload(byte[] image, boolean slim, String description) {
        try {
            Class<?> generator = Class.forName("net.citizensnpcs.util.MojangSkinGenerator");
            Method generate = generator.getMethod("generateFromPNG", byte[].class, boolean.class);
            Map<?, ?> data = (Map<?, ?>) generate.invoke(null, image, slim);
            Map<?, ?> texture = (Map<?, ?>) data.get("texture");
            String uuid = String.valueOf(data.get("uuid"));
            String value = (String) texture.get("value");
            String signature = (String) texture.get("signature");
            if(value == null || signature == null)
                throw new IllegalStateException("the response has no signed texture");
            return new String[] { uuid, value, signature };
        }
        catch(Throwable e) {
            TTRPG.getInstance().getLogger().log(Level.WARNING, "Could not create the skin " + description
                    + ". Skins must be 64x64 Minecraft skin images, and MineSkin may limit how often skins are created.", e);
            return null;
        }
    }

    // The layers of put-together skins, the arm model of each gender and the categories, from layers.yml.
    record LayersConfig(List<SkinComposer.Layer> layers, boolean slimMale, boolean slimFemale,
                        String defaultCategory, Map<String, Category> categories) {
        boolean isSlim(Gender gender) {
            return (gender == Gender.FEMALE) ? this.slimFemale : this.slimMale;
        }

        Category category(String id) {
            Category category = this.categories.get(id);
            if(category != null)
                return category;
            String name = id.isEmpty() ? id : Character.toUpperCase(id.charAt(0)) + id.substring(1).replace('_', ' ');
            return new Category(id, name, Material.LEATHER_CHESTPLATE);
        }
    }

    static LayersConfig loadLayers() {
        File file = new File(skinsFolder(), LAYERS_FILE);
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);

        List<SkinComposer.Layer> layers = new ArrayList<>();
        ConfigurationSection section = yaml.getConfigurationSection("layers");
        if(section != null) {
            for(String name : section.getKeys(false)) {
                boolean required = section.getBoolean(name + ".required", false);
                double chance = Math.clamp(section.getDouble(name + ".chance", 1), 0, 1);
                layers.add(new SkinComposer.Layer(name, required, chance));
            }
        }
        if(layers.isEmpty())
            layers = DEFAULT_LAYERS;

        Map<String, Category> categories = new LinkedHashMap<>();
        ConfigurationSection categorySection = yaml.getConfigurationSection("categories");
        if(categorySection != null) {
            for(String id : categorySection.getKeys(false)) {
                String key = id.toLowerCase();
                Category fallback = DEFAULT_CATEGORIES.get(key);
                String name = categorySection.getString(id + ".name", (fallback != null) ? fallback.name() : id);
                Material icon = Material.matchMaterial(categorySection.getString(id + ".icon", ""));
                if(icon == null || !icon.isItem())
                    icon = (fallback != null) ? fallback.icon() : Material.LEATHER_CHESTPLATE;
                categories.put(key, new Category(key, name, icon));
            }
        }
        if(categories.isEmpty())
            categories = DEFAULT_CATEGORIES;
        String defaultCategory = yaml.getString("default-category", DEFAULT_CATEGORY).toLowerCase();

        return new LayersConfig(layers, yaml.getBoolean("slim.male", false), yaml.getBoolean("slim.female", true),
                defaultCategory, categories);
    }

    private static String genderFolder(Gender gender) {
        return gender.name().toLowerCase();
    }

    // Keeps a copy of each put-together skin, so server owners can see how they look.
    private static void saveGenerated(String hash, byte[] png) {
        File file = new File(new File(dataFolder(), GENERATED_FOLDER), hash + ".png");
        if(file.exists())
            return;
        try {
            file.getParentFile().mkdirs();
            Files.write(file.toPath(), png);
        }
        catch(IOException e) {
            TTRPG.getInstance().getLogger().warning("Could not save the skin " + file.getName() + ": " + e.getMessage());
        }
    }

    private static File cacheFile() {
        return new File(dataFolder(), CACHE_FILE);
    }

    private static YamlConfiguration loadCache() {
        return YamlConfiguration.loadConfiguration(cacheFile());
    }

    private static void saveCache(YamlConfiguration cache) {
        try {
            cache.options().setHeader(List.of(
                    "Signed textures of the skins in this folder, so each image is only uploaded once.",
                    "Safe to delete: skins are then uploaded again when used."));
            cache.save(cacheFile());
        }
        catch(IOException e) {
            TTRPG.getInstance().getLogger().warning("Could not save the skin cache: " + e.getMessage());
        }
    }

    private static String sha1(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data));
        }
        catch(NoSuchAlgorithmException e) {
            // Every Java runtime has SHA-1; fall back to something stable anyway.
            return Integer.toHexString(Arrays.hashCode(data));
        }
    }

    private static void saveNPCs() {
        ((Citizens) CitizensAPI.getPlugin()).storeNPCs();
    }
}
