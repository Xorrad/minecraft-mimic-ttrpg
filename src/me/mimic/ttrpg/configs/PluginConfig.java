package me.mimic.ttrpg.configs;

import me.mimic.lib.configs.Config;

import java.util.List;

// config.yml: the plugin's settings.
public class PluginConfig extends Config {

    private static final String NPC_NAMEPLATES = "npc-nameplates";
    private static final List<String> NAMEPLATE_STATES = List.of("true", "false", "hover");
    private static final String RIDING_SPEED = "riding.speed";
    private static final String RIDING_SPRINT_SPEED = "riding.sprint-speed";
    private static final String SKINS_SYNC_FOLDER = "skins-sync-folder";
    private static final String SKINS_FOLDER = "skins-folder";
    private static final String AMBIENCE_PACK_HOST = "ambience.pack-host", AMBIENCE_PACK_PORT = "ambience.pack-port",
            AMBIENCE_PACK_REQUIRED = "ambience.pack-required", AMBIENCE_PACK_FORMAT = "ambience.pack-format",
            AMBIENCE_AUTO_RELOAD = "ambience.auto-reload", AMBIENCE_FADE_DISTANCE = "ambience.fade-distance",
            AMBIENCE_PACK_SHARE_PORT = "ambience.pack-share-port", AMBIENCE_PACK_TUNNEL = "ambience.pack-tunnel";

    public PluginConfig() {
        super("config.yml");
    }

    @Override
    public void initDefault() {
        // Whether new NPCs show their name: true (always), false (never) or hover.
        // /npcs names changes it, along with the names of every existing NPC.
        set(NPC_NAMEPLATES, "true");
        // Riding NPCs (the Mount button of the NPC menu). Speeds are in blocks per tick (20 ticks a second):
        // 0.22 is about a player's walk, 0.32 a bit more than their sprint.
        set(RIDING_SPEED, 0.22);
        set(RIDING_SPRINT_SPEED, 0.32);
        // A folder whose skin parts (its cultures/ folder) are copied to plugins/MimicTTRPG/skins/cultures/
        // every few seconds while the server runs, e.g. the plugin's src/skins/ while making skins with
        // tools/skin_manager.py. Empty: none.
        set(SKINS_SYNC_FOLDER, "");
        // The folder skins are read from, instead of plugins/MimicTTRPG/skins/ (e.g. the plugin's src/skins/,
        // to use the skins being made with tools/skin_manager.py at once). Empty: plugins/MimicTTRPG/skins/.
        set(SKINS_FOLDER, "");
        // Ambiance areas (/ambience): the plugin serves the resource pack of their sounds itself.
        // pack-host: the address players download it from ("address" or "address:port"); empty (the usual): the
        // address each player joined with, which also works through a tunnel such as playit.
        // pack-share-port: served on the game's own port (nothing else to open); false: on pack-port, which must
        // then be opened or tunnelled too. Through playit: its Minecraft tunnels only carry the game, so add a TCP
        // tunnel to pack-port, set this to false and pack-host to that tunnel's address with its port.
        set(AMBIENCE_PACK_HOST, "");
        set(AMBIENCE_PACK_SHARE_PORT, true);
        set(AMBIENCE_PACK_PORT, 8164);
        // pack-tunnel: a tunnel program started with the server, when players can't reach the server's ports
        // (e.g. playit's free tunnels only carry the game): its public address is given to players. E.g.
        // "cloudflared tunnel --url http://localhost:{port}" ({port}: where the pack is served here). Empty: none.
        set(AMBIENCE_PACK_TUNNEL, "");
        // Whether players must accept the pack to play.
        set(AMBIENCE_PACK_REQUIRED, false);
        // The pack format written in the pack (see the Minecraft wiki for the game's version).
        set(AMBIENCE_PACK_FORMAT, 69);
        // Whether new or changed sounds in plugins/MimicTTRPG/ambience/sounds/ are sent to players at once.
        set(AMBIENCE_AUTO_RELOAD, true);
        // How far outside an area its sound is still heard, fading out evenly to the ear (blocks; 0: it stops at the
        // edge), for areas up to 16 blocks wide; up to 3 times as far for larger ones. At 12: about half as loud 3
        // blocks away, a fifth at 6, faint at 9. Enclosed areas (rooms, caves) carry less through their walls: down to a quarter. Blocks between muffle it more (walls, closed
        // doors), open doors and windows let it out. Mono sounds only: stereo ones don't fade.
        set(AMBIENCE_FADE_DISTANCE, 12);
    }

    public String getAmbiencePackHost() { return getString(AMBIENCE_PACK_HOST, "").trim(); }
    public String getAmbiencePackTunnel() { return getString(AMBIENCE_PACK_TUNNEL, "").trim(); }
    public boolean isAmbiencePackSharePort() { return getBoolean(AMBIENCE_PACK_SHARE_PORT, true); }
    public int getAmbiencePackPort() { return getInt(AMBIENCE_PACK_PORT, 8164); }
    public boolean isAmbiencePackRequired() { return getBoolean(AMBIENCE_PACK_REQUIRED, false); }
    public int getAmbiencePackFormat() { return getInt(AMBIENCE_PACK_FORMAT, 69); }
    public boolean isAmbienceAutoReload() { return getBoolean(AMBIENCE_AUTO_RELOAD, true); }
    public int getAmbienceFadeDistance() { return getInt(AMBIENCE_FADE_DISTANCE, 12); }

    public String getSkinsFolder() {
        return getString(SKINS_FOLDER, "").trim();
    }

    public String getSkinsSyncFolder() {
        return getString(SKINS_SYNC_FOLDER, "").trim();
    }

    public double getRidingSpeed() {
        return Math.max(0, getDouble(RIDING_SPEED, 0.22));
    }

    public double getRidingSprintSpeed() {
        return Math.max(0, getDouble(RIDING_SPRINT_SPEED, 0.32));
    }

    // How new NPCs show their name: "true", "false" or "hover".
    public String getNpcNameplates() {
        String state = getString(NPC_NAMEPLATES, "true").toLowerCase();
        return NAMEPLATE_STATES.contains(state) ? state : "true";
    }

    public void setNpcNameplates(String state) {
        set(NPC_NAMEPLATES, state);
        save();
    }
}
