package me.mimic.ttrpg.commands;

import me.mimic.lib.commands.CommandGroup;
import me.mimic.lib.commands.CommandParameter;
import me.mimic.ttrpg.core.ambience.Ambience;
import me.mimic.ttrpg.core.ambience.AmbienceArea;
import me.mimic.ttrpg.core.ambience.AmbiencePack;
import me.mimic.ttrpg.localization.Localization;
import me.mimic.ttrpg.menus.AmbienceMenus;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Collections;
import java.util.List;

// /ambience: ambiance areas (see Ambience). Making and editing areas needs mimic.ambience.admin;
// /ambience sounds (and /sounds) lets every player turn ambiance and tracks on or off.
public class AmbienceCommand extends CommandGroup {

    public static final String PERMISSION = "mimic.ambience.admin";

    public AmbienceCommand() {
        super("ambience");

        newDefaultCommand()
                .playerOnly(true)
                .execute((sender, args) -> {
                    Player player = (Player) sender;
                    if(player.hasPermission(PERMISSION)) AmbienceMenus.openAreas(player);
                    else AmbienceMenus.openToggles(player);
                });

        newSubCommand("wand")
                .description("Get the ambience wand: left-click and right-click blocks for the corners")
                .permission(PERMISSION)
                .playerOnly(true)
                .execute((sender, args) -> {
                    ((Player) sender).getInventory().addItem(Ambience.wand());
                    sender.sendMessage(Localization.AMBIENCE_WAND_GIVEN.format());
                });

        newSubCommand("create")
                .description("Make an area (from your two corners, if set)")
                .permission(PERMISSION)
                .playerOnly(true)
                .param(CommandParameter.of("name", CommandParameter.Type.STRING))
                .param(CommandParameter.of("type", CommandParameter.Type.STRING).optional())
                .complete((sender, args) -> args.length == 2 ? List.of("loop", "playlist") : Collections.emptyList())
                .execute(AmbienceCommand::create);

        newSubCommand("select")
                .description("Select an area to edit with the wand (none if no name)")
                .permission(PERMISSION)
                .playerOnly(true)
                .param(CommandParameter.of("name", CommandParameter.Type.STRING).optional())
                .complete(AmbienceCommand::completeAreas)
                .execute((sender, args) -> {
                    Player player = (Player) sender;
                    AmbienceArea area = null;
                    if(args[0] != null && (area = find(player, (String) args[0])) == null)
                        return;
                    Ambience.selectArea(player, area);
                    Ambience.clearCorners(player);
                    player.sendMessage(area == null ? Localization.AMBIENCE_AREA_DESELECTED.format()
                            : Localization.AMBIENCE_AREA_SELECTED.format(area.getName(), area.getParts().size()));
                });

        newSubCommand("add")
                .description("Add your selection to an area")
                .permission(PERMISSION)
                .playerOnly(true)
                .param(CommandParameter.of("name", CommandParameter.Type.STRING))
                .complete(AmbienceCommand::completeAreas)
                .execute((sender, args) -> addPart((Player) sender, (String) args[0], false));

        newSubCommand("subtract")
                .aliases("sub", "cut")
                .description("Cut your selection out of an area")
                .permission(PERMISSION)
                .playerOnly(true)
                .param(CommandParameter.of("name", CommandParameter.Type.STRING))
                .complete(AmbienceCommand::completeAreas)
                .execute((sender, args) -> addPart((Player) sender, (String) args[0], true));

        newSubCommand("edit")
                .description("Edit an area (the one you're in if no name)")
                .permission(PERMISSION)
                .playerOnly(true)
                .param(CommandParameter.of("name", CommandParameter.Type.STRING).optional())
                .complete(AmbienceCommand::completeAreas)
                .execute(AmbienceCommand::edit);

        newSubCommand("list")
                .description("The areas")
                .permission(PERMISSION)
                .playerOnly(true)
                .execute((sender, args) -> AmbienceMenus.openAreas((Player) sender));

        newSubCommand("show")
                .description("Show an area's boxes for 30 seconds")
                .permission(PERMISSION)
                .playerOnly(true)
                .param(CommandParameter.of("name", CommandParameter.Type.STRING))
                .complete(AmbienceCommand::completeAreas)
                .execute((sender, args) -> {
                    AmbienceArea area = find(sender, (String) args[0]);
                    if(area == null) return;
                    Ambience.show((Player) sender, area, 30);
                    sender.sendMessage(Localization.AMBIENCE_SHOWING.format(area.getName()));
                });

        newSubCommand("delete")
                .description("Delete an area")
                .permission(PERMISSION)
                .param(CommandParameter.of("name", CommandParameter.Type.STRING))
                .complete(AmbienceCommand::completeAreas)
                .execute((sender, args) -> {
                    AmbienceArea area = find(sender, (String) args[0]);
                    if(area == null) return;
                    Ambience.delete(area);
                    sender.sendMessage(Localization.AMBIENCE_AREA_DELETED.format(area.getName()));
                });

        newSubCommand("reload")
                .description("Read the areas and sounds again, and send the new resource pack")
                .permission(PERMISSION)
                .execute((sender, args) -> {
                    Ambience.load();
                    int sounds = AmbiencePack.rebuild();
                    AmbiencePack.sendAll();
                    Ambience.restartAll();
                    sender.sendMessage(Localization.AMBIENCE_RELOADED.format(sounds, Ambience.areas().size(), String.valueOf(AmbiencePack.url())));
                });

        newSubCommand("sounds")
                .aliases("music", "settings")
                .description("Turn ambiance and its tracks on or off")
                .playerOnly(true)
                .execute((sender, args) -> AmbienceMenus.openToggles((Player) sender));
    }

    private static List<String> completeAreas(CommandSender sender, String[] args) {
        if(args.length != 1)
            return Collections.emptyList();
        return Ambience.areas().stream().map(AmbienceArea::getName).filter(n -> n.startsWith(args[0].toLowerCase())).toList();
    }

    private static AmbienceArea find(CommandSender sender, String name) {
        AmbienceArea area = Ambience.area(name);
        if(area == null)
            sender.sendMessage(Localization.AMBIENCE_AREA_NOT_FOUND.format(name));
        return area;
    }

    private static void create(CommandSender sender, Object[] args) {
        createArea((Player) sender, (String) args[0], (String) args[1]);
    }

    // A new area named so, from the player's two corners if they set them (else empty: boxes are added with
    // the wand), selected for the wand, and its menu. Type: "loop", "playlist" or null (loop).
    public static boolean createArea(Player player, String name, String type) {
        name = name.trim().toLowerCase();
        if(!isValidName(name)) {
            player.sendMessage(Localization.AMBIENCE_BAD_NAME.format(name));
            return false;
        }
        if(Ambience.area(name) != null) {
            player.sendMessage(Localization.AMBIENCE_AREA_EXISTS.format(name));
            return false;
        }
        AmbienceArea.Part part = Ambience.selection(player, false);
        World world = (part == null) ? player.getWorld() : Ambience.selectionWorld(player);
        AmbienceArea area = Ambience.create(name, world.getName());
        if("playlist".equalsIgnoreCase(type)) {
            area.setType(AmbienceArea.Type.PLAYLIST);
            area.setCategory(org.bukkit.SoundCategory.MUSIC);
        }
        if(part != null)
            area.getParts().add(part);
        Ambience.save();
        // The new area is the wand's: the next boxes clicked are added to it.
        Ambience.selectArea(player, area);
        Ambience.clearCorners(player);
        player.sendMessage(Localization.AMBIENCE_AREA_CREATED.format(name, part == null ? 0 : part.volume()));
        AmbienceMenus.openEditor(player, area);
        return true;
    }

    public static boolean isValidName(String name) {
        return name.matches("[a-z0-9_-]+");
    }

    private static void addPart(Player player, String name, boolean subtract) {
        AmbienceArea area = find(player, name);
        if(area == null)
            return;
        AmbienceArea.Part part = Ambience.selection(player, subtract);
        World world = Ambience.selectionWorld(player);
        if(part == null || world == null) {
            player.sendMessage(Localization.AMBIENCE_NO_SELECTION.format());
            return;
        }
        if(!world.getName().equals(area.getWorld())) {
            player.sendMessage(Localization.AMBIENCE_OTHER_WORLD.format(area.getName(), area.getWorld()));
            return;
        }
        area.getParts().add(part);
        Ambience.save();
        Ambience.restartAll();
        player.sendMessage((subtract ? Localization.AMBIENCE_PART_SUBTRACTED : Localization.AMBIENCE_PART_ADDED)
                .format(part.volume(), area.getName(), area.getParts().size()));
    }

    private static void edit(CommandSender sender, Object[] args) {
        Player player = (Player) sender;
        AmbienceArea area = (args[0] != null) ? find(player, (String) args[0]) : Ambience.areaAt(player.getLocation());
        if(area == null) {
            if(args[0] == null)
                player.sendMessage(Localization.AMBIENCE_NO_AREA_HERE.format());
            return;
        }
        AmbienceMenus.openEditor(player, area);
    }

    // /sounds: the same as /ambience sounds.
    public static class Sounds extends CommandGroup {
        public Sounds() {
            super("sounds");
            newDefaultCommand()
                    .playerOnly(true)
                    .execute((sender, args) -> AmbienceMenus.openToggles((Player) sender));
        }
    }
}
