package me.mimic.ttrpg.configs;

import me.mimic.lib.configs.Config;

import java.util.List;

// config.yml: the plugin's settings.
public class PluginConfig extends Config {

    private static final String NPC_NAMEPLATES = "npc-nameplates";
    private static final List<String> NAMEPLATE_STATES = List.of("true", "false", "hover");
    private static final String RIDING_SPEED = "riding.speed";
    private static final String RIDING_SPRINT_SPEED = "riding.sprint-speed";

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
