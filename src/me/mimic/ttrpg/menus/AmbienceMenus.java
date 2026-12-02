package me.mimic.ttrpg.menus;

import me.mimic.lib.ui.ConfirmMenu;
import me.mimic.lib.ui.Item;
import me.mimic.lib.ui.ItemClickResult;
import me.mimic.lib.ui.Menu;
import me.mimic.lib.ui.PaginatedMenu;
import me.mimic.ttrpg.TTRPG;
import me.mimic.ttrpg.core.ambience.Ambience;
import me.mimic.ttrpg.core.ambience.AmbienceArea;
import me.mimic.ttrpg.core.ambience.AmbienceSounds;
import me.mimic.ttrpg.localization.Localization;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemFlag;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

// The menus of ambiance: the list of areas, an area's editor (type, volume, sound slider, priority, sounds),
// the sound picker, and the players' menu to turn ambiance and tracks on or off (/sounds).
public final class AmbienceMenus {

    // The volume slider of the player's options a sound plays under.
    private static final List<SoundCategory> CATEGORIES = List.of(SoundCategory.AMBIENT, SoundCategory.MUSIC,
            SoundCategory.RECORDS, SoundCategory.WEATHER, SoundCategory.NEUTRAL, SoundCategory.MASTER);
    // Music discs, picked by a sound's id, to show sounds.
    private static final List<String> DISCS = List.of("MUSIC_DISC_13", "MUSIC_DISC_CAT", "MUSIC_DISC_BLOCKS", "MUSIC_DISC_CHIRP",
            "MUSIC_DISC_FAR", "MUSIC_DISC_MALL", "MUSIC_DISC_MELLOHI", "MUSIC_DISC_STAL", "MUSIC_DISC_STRAD", "MUSIC_DISC_WARD",
            "MUSIC_DISC_11", "MUSIC_DISC_WAIT", "MUSIC_DISC_OTHERSIDE", "MUSIC_DISC_PIGSTEP", "MUSIC_DISC_RELIC", "MUSIC_DISC_CREATOR");

    private AmbienceMenus() {}

    private static Material disc(String id) {
        Material disc = Material.matchMaterial(DISCS.get(Math.floorMod(id.hashCode(), DISCS.size())));
        return (disc == null) ? Material.NOTE_BLOCK : disc;
    }

    private static Item soundItem(String id) {
        return new Item(disc(id)).name("§e" + id).flags(ItemFlag.values());
    }

    // Opens a menu on the next tick, once the click on the menu open now is handled.
    private static void later(Runnable open) {
        Bukkit.getScheduler().runTask(TTRPG.getInstance(), open);
    }

    // A 6-row menu: its content from slot `first` to the last row, which holds the page arrows.
    private static PaginatedMenu paginated(String title, int first) {
        PaginatedMenu menu = new PaginatedMenu().size(6).title(title).onClick((p, item, event) -> true);
        menu.contentSlots(IntStream.range(first, 45).toArray());
        menu.previousButton(45, new Item(Material.ARROW).name(Localization.AMBIENCE_PREVIOUS.format()));
        menu.nextButton(53, new Item(Material.ARROW).name(Localization.AMBIENCE_NEXT.format()));
        return menu;
    }

    // ---- Areas ----

    public static void openAreas(Player player) {
        PaginatedMenu menu = paginated(Localization.AMBIENCE_MENU_AREAS_TITLE.format(), 0);
        List<Item> items = new ArrayList<>();
        for(AmbienceArea area : Ambience.areas()) {
            items.add(new Item(area.getType() == AmbienceArea.Type.LOOP ? Material.REPEATER : Material.JUKEBOX)
                    .name("§e" + area.getName())
                    .lore(Localization.AMBIENCE_AREA_ENTRY.format(typeName(area.getType()), area.getSounds().size(), area.getParts().size(), area.getWorld()),
                            Localization.AMBIENCE_AREA_CLICK.format())
                    .leftClick((p, m) -> { later(() -> openEditor(p, area)); return ItemClickResult.NO_RESULT; })
                    .rightClick((p, m) -> {
                        World world = Bukkit.getWorld(area.getWorld());
                        Location center = (world == null) ? null : area.center(world);
                        if(center != null)
                            p.teleport(center.add(0, 1, 0), PlayerTeleportEvent.TeleportCause.COMMAND);
                        return ItemClickResult.CLOSE_INVENTORY;
                    }));
        }
        if(items.isEmpty())
            menu.set(22, new Item(Material.BARRIER).name(Localization.AMBIENCE_NO_AREAS.format()));
        menu.content(items);
        menu.open(player);
    }

    // Lore lines, without the empty ones (the lines that don't apply).
    private static String[] lines(String... lines) {
        return java.util.Arrays.stream(lines).filter(line -> !line.isEmpty()).toArray(String[]::new);
    }

    static String typeName(AmbienceArea.Type type) {
        return (type == AmbienceArea.Type.LOOP ? Localization.AMBIENCE_TYPE_LOOP : Localization.AMBIENCE_TYPE_PLAYLIST).format();
    }

    // ---- An area ----

    // Row 1: the area, its type, volume, sound slider, priority, outline and deletion.
    // Rows 2 to 5: its sounds. Row 6: back, add a sound.
    public static void openEditor(Player player, AmbienceArea area) {
        Menu menu = new Menu().size(6).title(Localization.AMBIENCE_MENU_EDIT_TITLE.format(area.getName())).onClick((p, item, event) -> true);
        Runnable changed = () -> {
            Ambience.save();
            Ambience.restartAll();
            later(() -> openEditor(player, area));
        };

        menu.set(0, new Item(Material.FILLED_MAP).name("§e" + area.getName()).flags(ItemFlag.values())
                .lore(Localization.AMBIENCE_AREA_ENTRY.format(typeName(area.getType()), area.getSounds().size(), area.getParts().size(), area.getWorld())));

        boolean loop = area.getType() == AmbienceArea.Type.LOOP;
        menu.set(2, new Item(loop ? Material.REPEATER : Material.JUKEBOX)
                .name(Localization.AMBIENCE_TYPE.format(typeName(area.getType())))
                .lore((loop ? Localization.AMBIENCE_TYPE_LOOP_DESC : Localization.AMBIENCE_TYPE_PLAYLIST_DESC).format(), Localization.AMBIENCE_TYPE_CLICK.format())
                .click((p, m) -> {
                    area.setType(loop ? AmbienceArea.Type.PLAYLIST : AmbienceArea.Type.LOOP);
                    // Songs go on the music slider, a loop on the ambient one, unless chosen otherwise.
                    if(area.getCategory() == (loop ? SoundCategory.AMBIENT : SoundCategory.MUSIC))
                        area.setCategory(loop ? SoundCategory.MUSIC : SoundCategory.AMBIENT);
                    changed.run();
                    return ItemClickResult.NO_RESULT;
                }));

        menu.set(3, new Item(Material.NOTE_BLOCK)
                .name(Localization.AMBIENCE_VOLUME.format(Math.round(area.getVolume() * 100)))
                .lore(Localization.AMBIENCE_VOLUME_DESC.format())
                .leftClick((p, m) -> { area.setVolume(area.getVolume() - 0.1f); changed.run(); return ItemClickResult.NO_RESULT; })
                .rightClick((p, m) -> { area.setVolume(area.getVolume() + 0.1f); changed.run(); return ItemClickResult.NO_RESULT; }));

        menu.set(4, new Item(Material.COMPARATOR)
                .name(Localization.AMBIENCE_CATEGORY.format(area.getCategory().name().toLowerCase()))
                .lore(Localization.AMBIENCE_CATEGORY_DESC.format())
                .click((p, m) -> {
                    int i = CATEGORIES.indexOf(area.getCategory());
                    area.setCategory(CATEGORIES.get((i + 1) % CATEGORIES.size()));
                    changed.run();
                    return ItemClickResult.NO_RESULT;
                }));

        menu.set(5, new Item(Material.GOLD_NUGGET)
                .name(Localization.AMBIENCE_PRIORITY.format(area.getPriority()))
                .lore(Localization.AMBIENCE_PRIORITY_DESC.format())
                .leftClick((p, m) -> { area.setPriority(area.getPriority() + 1); changed.run(); return ItemClickResult.NO_RESULT; })
                .rightClick((p, m) -> { area.setPriority(area.getPriority() - 1); changed.run(); return ItemClickResult.NO_RESULT; }));

        menu.set(7, new Item(Material.ENDER_EYE).name(Localization.AMBIENCE_SHOW.format())
                .click((p, m) -> { Ambience.show(p, area, 30); return ItemClickResult.CLOSE_INVENTORY; }));

        menu.set(8, new Item(Material.BARRIER).name(Localization.AMBIENCE_DELETE.format())
                .click((p, m) -> { later(() -> confirmDelete(p, area)); return ItemClickResult.NO_RESULT; }));

        for(int i = 9; i < 18; i++)
            menu.set(i, new Item(Material.GRAY_STAINED_GLASS_PANE).name(" "));

        // The sounds: a loop plays the first one.
        List<String> sounds = area.getSounds();
        for(int i = 0; i < sounds.size() && i < 27; i++) {
            String id = sounds.get(i);
            AmbienceSounds.Sound sound = AmbienceSounds.get(id);
            Item item = soundItem(id).lore(lines(
                    (sound == null) ? Localization.AMBIENCE_SOUND_MISSING.format() : Localization.AMBIENCE_LENGTH.format(sound.length()),
                    (sound != null && sound.channels() > 1) ? Localization.AMBIENCE_STEREO.format() : "",
                    (loop && i > 0) ? Localization.AMBIENCE_NOT_PLAYED.format() : "",
                    Localization.AMBIENCE_SOUND_ENTRY_DESC.format()));
            item.leftClick((p, m) -> {
                if(sound != null) Ambience.preview(p, sound);
                return ItemClickResult.NO_RESULT;
            });
            item.rightClick((p, m) -> {
                sounds.remove(id);
                Ambience.stopPreview(p);
                changed.run();
                return ItemClickResult.NO_RESULT;
            });
            if(loop && i == 0)
                item.glow();
            menu.set(18 + i, item);
        }
        if(sounds.isEmpty())
            menu.set(31, new Item(Material.PAPER).name(Localization.AMBIENCE_NO_SOUND_YET.format()));

        menu.set(45, new Item(Material.ARROW).name(Localization.AMBIENCE_BACK.format())
                .click((p, m) -> { later(() -> openAreas(p)); return ItemClickResult.NO_RESULT; }));
        menu.set(49, new Item(Material.LIME_DYE)
                .name((loop ? Localization.AMBIENCE_CHOOSE_SOUND : Localization.AMBIENCE_ADD_SOUND).format())
                .click((p, m) -> { later(() -> openPicker(p, area)); return ItemClickResult.NO_RESULT; }));
        menu.onClose(Ambience::stopPreview);
        menu.open(player);
    }

    private static void confirmDelete(Player player, AmbienceArea area) {
        new ConfirmMenu()
                .title(Localization.AMBIENCE_DELETE_TITLE.format(area.getName()))
                .info(new Item(Material.BARRIER).name("§e" + area.getName()))
                .confirmItem(new Item(Material.LIME_WOOL).name(Localization.CONFIRM.format()))
                .cancelItem(new Item(Material.RED_WOOL).name(Localization.CANCEL.format()))
                .onConfirm(p -> {
                    Ambience.delete(area);
                    p.sendMessage(Localization.AMBIENCE_AREA_DELETED.format(area.getName()));
                    openAreas(p);
                })
                .onCancel(p -> openEditor(p, area))
                .open(player);
    }

    // ---- Choosing a sound ----

    public static void openPicker(Player player, AmbienceArea area) {
        PaginatedMenu menu = paginated(Localization.AMBIENCE_MENU_PICK_TITLE.format(area.getName()), 0);
        boolean loop = area.getType() == AmbienceArea.Type.LOOP;
        List<Item> items = new ArrayList<>();
        for(AmbienceSounds.Sound sound : AmbienceSounds.all()) {
            boolean chosen = area.getSounds().contains(sound.id());
            Item item = soundItem(sound.id()).lore(lines(Localization.AMBIENCE_LENGTH.format(sound.length()),
                    sound.channels() > 1 ? Localization.AMBIENCE_STEREO.format() : "",
                    chosen ? Localization.AMBIENCE_ALREADY_ADDED.format() : "", Localization.AMBIENCE_PICK_DESC.format()));
            if(chosen) item.glow();
            item.leftClick((p, m) -> {
                // A loop has one sound: it replaces the one before.
                if(loop)
                    area.getSounds().clear();
                if(!area.getSounds().contains(sound.id()))
                    area.getSounds().add(sound.id());
                Ambience.save();
                Ambience.restartAll();
                Ambience.stopPreview(p);
                later(() -> openEditor(p, area));
                return ItemClickResult.NO_RESULT;
            });
            item.rightClick((p, m) -> { Ambience.preview(p, sound); return ItemClickResult.NO_RESULT; });
            items.add(item);
        }
        if(items.isEmpty())
            menu.set(22, new Item(Material.BARRIER).name(Localization.AMBIENCE_NO_SOUNDS_AVAILABLE.format())
                    .lore(Localization.AMBIENCE_NO_SOUNDS_WHERE.format(AmbienceSounds.folder().getPath())));
        menu.content(items);
        menu.set(49, new Item(Material.ARROW).name(Localization.AMBIENCE_BACK.format())
                .click((p, m) -> { later(() -> openEditor(p, area)); return ItemClickResult.NO_RESULT; }));
        menu.onClose(Ambience::stopPreview);
        menu.open(player);
    }

    // ---- A player's ambiance: all on or off, and each track ----

    // Where a sound is heard, for players: the first areas playing it ("tavern, old mill, ..."), names with
    // spaces for _ and -.
    private static String heardIn(String id) {
        List<String> names = Ambience.areas().stream().filter(a -> a.getSounds().contains(id))
                .map(a -> a.getName().replace('_', ' ').replace('-', ' ')).toList();
        String shown = String.join(", ", names.subList(0, Math.min(3, names.size())));
        return names.size() > 3 ? shown + ", ..." : shown;
    }

    public static void openToggles(Player player) {
        openToggles(player, 0);
    }

    private static void openToggles(Player player, int page) {
        PaginatedMenu menu = paginated(Localization.AMBIENCE_MENU_TOGGLES_TITLE.format(), 9);
        boolean on = Ambience.isOn(player);
        menu.set(4, new Item(on ? Material.LIME_DYE : Material.GRAY_DYE)
                .name(Localization.AMBIENCE_ALL.format((on ? Localization.AMBIENCE_ON : Localization.AMBIENCE_OFF).format()))
                .lore(Localization.AMBIENCE_TOGGLE_DESC.format())
                .click((p, m) -> {
                    Ambience.setOn(p, !on);
                    int current = (m instanceof PaginatedMenu pm) ? pm.getPage() : 0;
                    later(() -> openToggles(p, current));
                    return ItemClickResult.NO_RESULT;
                }));
        List<Item> items = new ArrayList<>();
        for(String id : Ambience.usedSounds()) {
            boolean trackOn = Ambience.isTrackOn(player, id);
            Item item = (trackOn ? soundItem(id) : new Item(Material.GRAY_DYE).name("§7" + id))
                    .lore(Localization.AMBIENCE_TRACK.format((trackOn ? Localization.AMBIENCE_ON : Localization.AMBIENCE_OFF).format()),
                            Localization.AMBIENCE_HEARD_IN.format(heardIn(id)),
                            Localization.AMBIENCE_TRACK_DESC.format())
                    .leftClick((p, m) -> {
                        AmbienceSounds.Sound sound = AmbienceSounds.get(id);
                        if(sound != null)
                            Ambience.preview(p, sound);
                        return ItemClickResult.NO_RESULT;
                    })
                    .rightClick((p, m) -> {
                        Ambience.setTrackOn(p, id, !trackOn);
                        int current = (m instanceof PaginatedMenu pm) ? pm.getPage() : 0;
                        later(() -> openToggles(p, current));
                        return ItemClickResult.NO_RESULT;
                    });
            items.add(item);
        }
        menu.onClose(Ambience::stopPreview);
        menu.content(items);
        menu.page(page);
        menu.open(player);
    }
}
