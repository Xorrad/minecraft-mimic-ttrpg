package me.mimic.ttrpg.events;

import me.mimic.ttrpg.TTRPG;
import me.mimic.ttrpg.commands.AmbienceCommand;
import me.mimic.ttrpg.core.ambience.Ambience;
import me.mimic.ttrpg.core.ambience.AmbienceArea;
import me.mimic.ttrpg.core.ambience.AmbiencePack;
import me.mimic.lib.ui.Item;
import me.mimic.lib.ui.TextMenu;
import me.mimic.ttrpg.localization.Localization;
import me.mimic.ttrpg.menus.AmbienceMenus;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;

// The ambience wand, and the resource pack sent to players when they join.
//   - Shift+left-click: select the area clicked (or the one you're in; again: the next one there), or none.
//   - Left-click a block: the first corner of a box. Right-click a block: its second corner. With an area
//     selected, the box is added to it at once (cut out of it if sneaking); else the corners stay for
//     /ambience create.
//   - The swap-hands key (F): the selected area's menu, or with none, name a new area (from the corners if set).
public class AmbienceEvents implements Listener {

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if(event.getHand() != EquipmentSlot.HAND || !Ambience.isWand(event.getItem()))
            return;
        Player player = event.getPlayer();
        if(!player.hasPermission(AmbienceCommand.PERMISSION))
            return;
        Action action = event.getAction();
        Block block = event.getClickedBlock();

        if(player.isSneaking() && (action == Action.LEFT_CLICK_AIR || action == Action.LEFT_CLICK_BLOCK)) {
            event.setCancelled(true);
            Block aimed = (block != null) ? block : player.getTargetBlockExact(48);
            select(player, Ambience.nextAreaAt(player, aimed == null ? null : aimed.getLocation(), player.getLocation()));
            return;
        }
        if(block == null || (action != Action.LEFT_CLICK_BLOCK && action != Action.RIGHT_CLICK_BLOCK))
            return;
        event.setCancelled(true);
        String where = block.getX() + " " + block.getY() + " " + block.getZ();

        if(action == Action.LEFT_CLICK_BLOCK) {
            Ambience.clearCorners(player);
            Ambience.setCorner(player, 0, block.getLocation());
            player.sendMessage(Localization.AMBIENCE_CORNER_1.format(where, 1));
            return;
        }

        AmbienceArea area = Ambience.selectedArea(player);
        Location first = Ambience.corner(player, 0);
        if(area != null) {
            if(first == null || first.getWorld() != block.getWorld()) {
                player.sendMessage(Localization.AMBIENCE_FIRST_CORNER_FIRST.format());
                return;
            }
            if(!block.getWorld().getName().equals(area.getWorld())) {
                player.sendMessage(Localization.AMBIENCE_OTHER_WORLD.format(area.getName(), area.getWorld()));
                return;
            }
            boolean subtract = player.isSneaking();
            AmbienceArea.Part part = AmbienceArea.Part.of(first, block.getLocation(), subtract);
            area.getParts().add(part);
            Ambience.clearCorners(player);
            Ambience.save();
            Ambience.restartAll();
            player.sendMessage((subtract ? Localization.AMBIENCE_PART_SUBTRACTED : Localization.AMBIENCE_PART_ADDED)
                    .format(part.volume(), area.getName(), area.getParts().size()));
            return;
        }
        Ambience.setCorner(player, 1, block.getLocation());
        AmbienceArea.Part selection = Ambience.selection(player, false);
        player.sendMessage(Localization.AMBIENCE_CORNER_2.format(where, selection == null ? 0 : selection.volume()));
    }

    private static void select(Player player, AmbienceArea area) {
        Ambience.selectArea(player, area);
        Ambience.clearCorners(player);
        if(area == null)
            player.sendMessage(Localization.AMBIENCE_AREA_DESELECTED.format());
        else
            player.sendMessage(Localization.AMBIENCE_AREA_SELECTED.format(area.getName(), area.getParts().size()));
    }

    // F with the wand: the selected area's menu; with none selected, a new area (named in an anvil), from the
    // two corners if they're set.
    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if(!Ambience.isWand(player.getInventory().getItemInMainHand()) || !player.hasPermission(AmbienceCommand.PERMISSION))
            return;
        event.setCancelled(true);
        AmbienceArea area = Ambience.selectedArea(player);
        if(area != null) {
            AmbienceMenus.openEditor(player, area);
            return;
        }
        new TextMenu()
                .title(Localization.AMBIENCE_MENU_NEW_TITLE.format())
                .text("")
                .item(new Item(Material.NAME_TAG))
                .validate(text -> AmbienceCommand.isValidName(text.trim().toLowerCase()) && Ambience.area(text.trim()) == null,
                        Localization.AMBIENCE_NEW_INVALID.format())
                .onComplete((p, text) -> AmbienceCommand.createArea(p, text, null))
                .open(player);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        // The address the player joined with (Paper's getVirtualHost): the pack is downloaded the same way
        // (see AmbiencePack.url). Not from PlayerLoginEvent: on Paper, listening to it costs every plugin the
        // re-configuration API.
        try {
            Object host = player.getClass().getMethod("getVirtualHost").invoke(player);
            if(host instanceof java.net.InetSocketAddress address)
                AmbiencePack.joined(player, address.getHostString() + ":" + address.getPort());
        }
        catch(ReflectiveOperationException ignored) {}
        // A moment after joining, once the client is ready.
        Bukkit.getScheduler().runTaskLater(TTRPG.getInstance(), () -> {
            if(player.isOnline())
                AmbiencePack.send(player);
        }, 20L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Ambience.forget(event.getPlayer());
        AmbiencePack.forget(event.getPlayer());
    }
}
