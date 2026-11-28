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
    }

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
