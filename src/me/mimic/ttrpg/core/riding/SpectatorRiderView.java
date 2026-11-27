package me.mimic.ttrpg.core.riding;

import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.ProtocolLibrary;
import com.comphenix.protocol.ProtocolManager;
import com.comphenix.protocol.events.PacketContainer;
import com.comphenix.protocol.wrappers.EnumWrappers;
import com.comphenix.protocol.wrappers.PlayerInfoData;
import com.comphenix.protocol.wrappers.WrappedGameProfile;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.EnumSet;
import java.util.List;
import java.util.logging.Level;

// Used when ProtocolLib is installed: while riding, the rider's client believes it's in spectator mode,
// so its camera sees through the blocks it's in and it doesn't draw the hotbar, hearts, hunger or
// experience bar. On the server and for everyone else, the rider stays in their own game mode.
//
// The Minecraft client keeps the player's game mode in two places, and each is sent to the rider only:
//   - their own tab list entry (player info packet) decides whether the client treats them as a spectator,
//     which is what lets a spectator's camera see through blocks;
//   - the game mode change (game state packet) decides the HUD: a spectator has no hotbar or bars.
// (See https://www.spigotmc.org/threads/packet-discovery-spectator-mode-modifications-noclip.319125/,
// which uses the same split the other way round.)
// The server ignores what a spectator client asks for (e.g. teleporting to a player from the spectator
// menu), since it knows the rider isn't one. When they get off, their real game mode, abilities (flying)
// and held item are sent back.
public class SpectatorRiderView implements RiderView {

    // The id of the game state change that sets the game mode, and the game modes' ids.
    private static final int CHANGE_GAME_MODE = 3;

    private final Plugin plugin;
    private final ProtocolManager protocol;
    private boolean warned = false;

    public SpectatorRiderView(Plugin plugin) {
        this.plugin = plugin;
        this.protocol = ProtocolLibrary.getProtocolManager();
    }

    @Override
    public void start(Player rider) {
        if(!this.applies(rider))
            return;
        this.sendTabListMode(rider, GameMode.SPECTATOR);
        this.sendGameMode(rider, GameMode.SPECTATOR);
    }

    @Override
    public void refresh(Player rider) {
        if(this.applies(rider))
            this.sendTabListMode(rider, GameMode.SPECTATOR);
    }

    @Override
    public void stop(Player rider) {
        if(!this.applies(rider))
            return;
        GameMode real = rider.getGameMode();
        this.sendTabListMode(rider, real);
        this.sendGameMode(rider, real);
        // A spectator client thinks it may fly and is flying, and has no held item: send the real ones back.
        boolean allowFlight = rider.getAllowFlight();
        boolean flying = rider.isFlying();
        rider.setAllowFlight(allowFlight);
        rider.setFlying(allowFlight && flying);
        rider.getInventory().setHeldItemSlot(rider.getInventory().getHeldItemSlot());
        rider.updateInventory();
    }

    // A rider who really is a spectator has nothing to fake.
    private boolean applies(Player rider) {
        return rider.isOnline() && rider.getGameMode() != GameMode.SPECTATOR;
    }

    private void sendTabListMode(Player rider, GameMode mode) {
        this.send(() -> {
            PacketContainer packet = this.protocol.createPacket(PacketType.Play.Server.PLAYER_INFO);
            packet.getPlayerInfoActions().write(0, EnumSet.of(EnumWrappers.PlayerInfoAction.UPDATE_GAME_MODE));
            PlayerInfoData entry = new PlayerInfoData(rider.getUniqueId(), rider.getPing(), true,
                    EnumWrappers.NativeGameMode.fromBukkit(mode), WrappedGameProfile.fromPlayer(rider), null);
            // The list of entries is the last list field of the packet.
            int entries = packet.getPlayerInfoDataLists().size() - 1;
            packet.getPlayerInfoDataLists().write(entries, List.of(entry));
            return packet;
        }, rider);
    }

    private void sendGameMode(Player rider, GameMode mode) {
        this.send(() -> {
            PacketContainer packet = this.protocol.createPacket(PacketType.Play.Server.GAME_STATE_CHANGE);
            packet.getGameStateIDs().write(0, CHANGE_GAME_MODE);
            packet.getFloat().write(0, (float) gameModeId(mode));
            return packet;
        }, rider);
    }

    private static int gameModeId(GameMode mode) {
        return switch(mode) {
            case SURVIVAL -> 0;
            case CREATIVE -> 1;
            case ADVENTURE -> 2;
            case SPECTATOR -> 3;
        };
    }

    private interface PacketBuilder {
        PacketContainer build();
    }

    private void send(PacketBuilder builder, Player rider) {
        try {
            this.protocol.sendServerPacket(rider, builder.build());
        }
        catch(RuntimeException e) {
            if(!this.warned) {
                this.warned = true;
                this.plugin.getLogger().log(Level.WARNING, "Could not change the view of a player riding an NPC", e);
            }
        }
    }
}
