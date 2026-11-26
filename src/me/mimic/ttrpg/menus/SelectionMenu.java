package me.mimic.ttrpg.menus;

import me.mimic.lib.ui.Item;
import me.mimic.lib.ui.ItemClickResult;
import me.mimic.lib.ui.Menu;
import me.mimic.ttrpg.commands.NpcsCommand;
import me.mimic.ttrpg.core.NpcSelection;
import me.mimic.ttrpg.localization.Localization;
import net.citizensnpcs.api.npc.NPC;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

// What can be done with a player's selected NPCs, opened by left-clicking with the wand or the brush.
// Each button does the same as its /npcs command, with that command's default sizes.
//
//    +--------+--------+---------+---+----------+---+--------+
//    |        |        |         |   | Selected |   |        |   row 0: how many NPCs, and who
//    +--------+--------+---------+---+----------+---+--------+
//    |  Line  | Circle | Scatter |   |  Follow  |   | Clear  |   row 1: actions
//    +--------+--------+---------+---+----------+---+--------+
public class SelectionMenu {

    // How many NPC names the selection item lists before "and N more".
    private static final int MAX_LISTED_NAMES = 10;

    private SelectionMenu() {}

    public static void open(Player player) {
        List<NPC> selected = NpcSelection.get(player);
        if(selected.isEmpty()) {
            player.sendMessage(Localization.CMD_NPCS_NONE_SELECTED.format());
            return;
        }

        List<String> names = new ArrayList<>();
        for(int i = 0; i < Math.min(MAX_LISTED_NAMES, selected.size()); i++)
            names.add("§7- §f" + selected.get(i).getName());
        if(selected.size() > MAX_LISTED_NAMES)
            names.add(Localization.SELECTION_MENU_MORE.format(selected.size() - MAX_LISTED_NAMES));

        Menu menu = new Menu()
                .title(Localization.SELECTION_MENU_TITLE.format(selected.size()))
                .size(3)
                .onClick((p, item, event) -> true);

        menu.set(4, new Item(Material.NAME_TAG)
                .name(Localization.SELECTION_MENU_SELECTED.format(selected.size()))
                .lore(names));

        menu.set(1, 1, action(Material.RAIL, Localization.SELECTION_MENU_LINE, Localization.SELECTION_MENU_LINE_DESC,
                p -> NpcsCommand.tphere(p, new Object[] { "--line", null })));
        menu.set(1, 2, action(Material.CLOCK, Localization.SELECTION_MENU_CIRCLE, Localization.SELECTION_MENU_CIRCLE_DESC,
                p -> NpcsCommand.tphere(p, new Object[] { "--circle", null })));
        menu.set(1, 3, action(Material.WHEAT_SEEDS, Localization.SELECTION_MENU_SCATTER, Localization.SELECTION_MENU_SCATTER_DESC,
                p -> NpcsCommand.tphere(p, new Object[] { "--scatter", null })));
        menu.set(1, 5, action(Material.LEAD, Localization.SELECTION_MENU_FOLLOW, Localization.SELECTION_MENU_FOLLOW_DESC,
                p -> NpcsCommand.follow(p, new Object[0])));
        menu.set(1, 7, action(Material.BARRIER, Localization.SELECTION_MENU_CLEAR, Localization.SELECTION_MENU_CLEAR_DESC,
                p -> NpcsCommand.clear(p, new Object[0])));

        menu.open(player);
    }

    // A button that closes the menu and runs the action.
    private static Item action(Material icon, Localization name, Localization description, Consumer<Player> action) {
        return new Item(icon)
                .name(name.format())
                .lore(description.format().split("\n"))
                .hideAttributes()
                .click((p, m) -> {
                    action.accept(p);
                    return ItemClickResult.CLOSE_INVENTORY;
                });
    }
}
