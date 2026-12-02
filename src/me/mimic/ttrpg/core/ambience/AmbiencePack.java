package me.mimic.ttrpg.core.ambience;

import com.sun.net.httpserver.HttpServer;
import me.mimic.ttrpg.TTRPG;
import me.mimic.ttrpg.configs.PluginConfig;
import me.mimic.ttrpg.localization.Localization;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.UUID;
import java.util.logging.Level;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

// The resource pack of the ambience sounds: built from the sounds folder (see AmbienceSounds), served by the
// plugin (on the game's own port, see AmbienceHttp, or on a port of its own), and sent to players when they
// join. When the sounds folder changes, the
// pack is built again and sent again to everyone online (when "ambience.auto-reload" is on), so new sounds
// can be added while the server runs.
public final class AmbiencePack {

    // Always the same, so a new version replaces the one players have.
    private static final UUID PACK_ID = UUID.nameUUIDFromBytes("mimic-ambience".getBytes(StandardCharsets.UTF_8));

    private static volatile byte[] zip;
    private static volatile byte[] sha1;
    private static volatile String signature = "";
    private static HttpServer server;
    // Whether the pack is served (on the game's port or the plugin's own).
    private static boolean serving;
    private static BukkitTask watcher;

    private AmbiencePack() {}

    private static PluginConfig config() {
        return (PluginConfig) TTRPG.getInstance().getConfig("config");
    }

    public static void start() {
        rebuild();
        startServer();
        AmbienceTunnel.start(config().getAmbiencePackTunnel(), localPort());
        watcher = Bukkit.getScheduler().runTaskTimerAsynchronously(TTRPG.getInstance(), () -> {
            if(config().isAmbienceAutoReload())
                checkFolder();
            AmbienceTunnel.check();
        }, 100L, 100L);
    }

    // The port the pack is served on here: its own, or the game's.
    private static int localPort() {
        return (server != null) ? config().getAmbiencePackPort() : Bukkit.getPort();
    }

    public static void stop() {
        if(watcher != null)
            watcher.cancel();
        watcher = null;
        if(server != null)
            server.stop(0);
        server = null;
        AmbienceHttp.stop();
        AmbienceTunnel.stop();
        serving = false;
    }

    // Builds the pack again (and reads the sounds again). Returns the number of sounds.
    public static synchronized int rebuild() {
        signature = AmbienceSounds.signature();
        int count = AmbienceSounds.scan();
        try {
            zip = build();
            sha1 = MessageDigest.getInstance("SHA-1").digest(zip);
            Files.write(new File(new File(TTRPG.getInstance().getDataFolder(), "ambience"), "pack.zip").toPath(), zip);
        }
        catch(Exception e) {
            TTRPG.getInstance().getLogger().log(Level.WARNING, "Could not build the ambience resource pack", e);
        }
        return count;
    }

    // From the watcher: when the sounds folder changed, build the pack again and send it to everyone.
    private static void checkFolder() {
        if(AmbienceSounds.signature().equals(signature))
            return;
        int count = rebuild();
        Bukkit.getScheduler().runTask(TTRPG.getInstance(), () -> {
            sendAll();
            Ambience.restartAll();
            TTRPG.getInstance().getLogger().info("Ambience sounds changed: the resource pack was built again (" + count + " sounds).");
        });
    }

    private static byte[] build() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try(ZipOutputStream out = new ZipOutputStream(bytes)) {
            int format = config().getAmbiencePackFormat();
            entry(out, "pack.mcmeta", ("{\"pack\": {\"pack_format\": " + format + ", \"supported_formats\": [1, 999], "
                    + "\"min_format\": 1, \"max_format\": 999, \"description\": \"MimicTTRPG ambience sounds\"}}").getBytes(StandardCharsets.UTF_8));

            // How far the sounds are heard from what plays them: the plugin places it to set their loudness.
            int attenuation = Ambience.SOUND_RANGE;
            StringBuilder json = new StringBuilder("{\n");
            boolean first = true;
            for(AmbienceSounds.Sound sound : AmbienceSounds.all()) {
                if(!first)
                    json.append(",\n");
                first = false;
                // Streamed: long sounds play without being loaded whole.
                json.append("  \"").append(sound.id()).append("\": {\"sounds\": [{\"name\": \"")
                        .append(sound.key()).append("\", \"stream\": true, \"attenuation_distance\": ").append(attenuation).append("}]}");
                entry(out, "assets/" + AmbienceSounds.NAMESPACE + "/sounds/" + sound.id() + ".ogg", Files.readAllBytes(sound.file().toPath()));
            }
            json.append("\n}\n");
            entry(out, "assets/" + AmbienceSounds.NAMESPACE + "/sounds.json", json.toString().getBytes(StandardCharsets.UTF_8));
        }
        return bytes.toByteArray();
    }

    private static void entry(ZipOutputStream out, String name, byte[] data) throws IOException {
        out.putNextEntry(new ZipEntry(name));
        out.write(data);
        out.closeEntry();
    }

    private static void startServer() {
        if(config().isAmbiencePackSharePort()) {
            serving = AmbienceHttp.start(() -> zip);
            if(serving)
                return;
            TTRPG.getInstance().getLogger().warning("Serving the ambience resource pack on its own port instead: "
                    + config().getAmbiencePackPort() + " (ambience.pack-port of config.yml).");
        }
        int port = config().getAmbiencePackPort();
        try {
            server = HttpServer.create(new InetSocketAddress(port), 0);
            server.createContext("/", exchange -> {
                byte[] body = zip;
                if(body == null || !exchange.getRequestURI().getPath().endsWith(".zip")) {
                    exchange.sendResponseHeaders(404, -1);
                    exchange.close();
                    return;
                }
                exchange.getResponseHeaders().add("Content-Type", "application/zip");
                exchange.sendResponseHeaders(200, body.length);
                try(OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            });
            server.start();
            serving = true;
        }
        catch(IOException e) {
            server = null;
            TTRPG.getInstance().getLogger().warning("Could not start the ambience resource pack server on port " + port
                    + " (ambience.pack-port of config.yml): " + e.getMessage());
        }
    }

    // The address each player joined with ("host:port", as their game sent it), by player.
    private static final Map<UUID, String> joinedWith = new ConcurrentHashMap<>();

    // From the login: the address the player's game connected to. Through a tunnel (e.g. playit), it's the
    // tunnel's public address and port, the same way back to the server for the download.
    public static void joined(Player player, String hostname) {
        if(hostname == null)
            return;
        // Some clients and proxies add data after a NUL; a name from a DNS lookup may end with a dot.
        int nul = hostname.indexOf('\0');
        String address = (nul >= 0) ? hostname.substring(0, nul) : hostname;
        address = address.trim().replace(".:", ":");
        if(address.endsWith("."))
            address = address.substring(0, address.length() - 1);
        if(!address.isEmpty())
            joinedWith.put(player.getUniqueId(), address);
    }

    public static void forget(Player player) {
        joinedWith.remove(player.getUniqueId());
    }

    public static String url() {
        return url(null);
    }

    // Where a player downloads the pack: ambience.pack-host if set ("address" or "address:port"), else the
    // address they joined with, else the server's IP, else localhost; with no port, the port the pack is
    // served on. On its own port (not the game's), that port replaces the one they joined with. The file's
    // name changes with its content, so clients don't use an old copy.
    public static String url(Player player) {
        String version = (sha1 == null) ? "0" : HexFormat.of().formatHex(sha1).substring(0, 10);
        // Through a tunnel program: its address (null until it's known).
        if(AmbienceTunnel.configured())
            return (AmbienceTunnel.address() == null) ? null : AmbienceTunnel.address() + "/ambience-" + version + ".zip";
        String host = config().getAmbiencePackHost();
        if(host.startsWith("http://"))
            host = host.substring(7);
        while(host.endsWith("/"))
            host = host.substring(0, host.length() - 1);
        int ownPort = (server == null) ? -1 : config().getAmbiencePackPort();
        if(host.isBlank() && player != null && joinedWith.containsKey(player.getUniqueId())) {
            host = joinedWith.get(player.getUniqueId());
            if(ownPort > 0 && host.contains(":"))
                host = host.substring(0, host.lastIndexOf(':'));
        }
        if(host.isBlank())
            host = Bukkit.getIp().isBlank() ? "localhost" : Bukkit.getIp();
        if(!host.contains(":"))
            host += ":" + (ownPort > 0 ? ownPort : Bukkit.getPort());
        return "http://" + host + "/ambience-" + version + ".zip";
    }

    public static void send(Player player) {
        if(!serving || zip == null || sha1 == null || AmbienceSounds.all().isEmpty())
            return;
        String url = url(player);
        // A tunnel whose address isn't known yet: sent to everyone once it is.
        if(url == null)
            return;
        player.addResourcePack(PACK_ID, url, sha1, Localization.AMBIENCE_PACK_PROMPT.format(), config().isAmbiencePackRequired());
    }

    public static void sendAll() {
        for(Player player : Bukkit.getOnlinePlayers())
            send(player);
    }
}
