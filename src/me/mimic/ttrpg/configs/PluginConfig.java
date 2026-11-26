package me.mimic.ttrpg.configs;

import me.mimic.lib.configs.Config;

import java.util.List;

// config.yml: the plugin's settings.
public class PluginConfig extends Config {

    private static final String NPC_NAMEPLATES = "npc-nameplates";
    private static final List<String> NAMEPLATE_STATES = List.of("true", "false", "hover");

    public PluginConfig() {
        super("config.yml");
    }

    @Override
    public void initDefault() {
        // Whether new NPCs show their name: true (always), false (never) or hover.
        // /npcs names changes it, along with the names of every existing NPC.
        set(NPC_NAMEPLATES, "true");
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
