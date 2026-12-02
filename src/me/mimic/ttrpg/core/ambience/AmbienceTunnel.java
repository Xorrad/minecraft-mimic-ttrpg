package me.mimic.ttrpg.core.ambience;

import me.mimic.ttrpg.TTRPG;
import org.bukkit.Bukkit;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// A tunnel program started with the server, for when players can't reach the pack's port (e.g. playit's
// free Minecraft tunnels only carry the game): ambience.pack-tunnel in config.yml, a command such as
// "cloudflared tunnel --url http://localhost:{port}" ({port}: where the pack is served). The plugin reads
// the public address the program prints (https://....trycloudflare.com and the like) and gives it to
// players; started again if it stops, and stopped with the server.
final class AmbienceTunnel {

    // The addresses of free tunnels: Cloudflare quick tunnels, localhost.run, ngrok, serveo, localtunnel.
    private static final Pattern ADDRESS = Pattern.compile(
            "https://[-a-zA-Z0-9.]+\\.(?:trycloudflare\\.com|lhr\\.life|ngrok-free\\.app|ngrok-free\\.dev|ngrok\\.app|ngrok\\.io|serveo\\.net|serveousercontent\\.com|loca\\.lt)");

    private static Process process;
    private static String command;
    private static volatile String address;
    private static long startedAt;

    private AmbienceTunnel() {}

    static boolean configured() {
        return command != null;
    }

    // The tunnel's public address ("https://..."), or null while it isn't known yet.
    static String address() {
        return address;
    }

    static synchronized void start(String configured, int port) {
        stop();
        if(configured == null || configured.isBlank()) {
            command = null;
            return;
        }
        command = configured.replace("{port}", String.valueOf(port));
        launch();
    }

    private static synchronized void launch() {
        address = null;
        startedAt = System.currentTimeMillis();
        try {
            process = new ProcessBuilder(split(command)).redirectErrorStream(true).start();
        }
        catch(IOException e) {
            process = null;
            TTRPG.getInstance().getLogger().warning("Could not start the ambience pack's tunnel (ambience.pack-tunnel of config.yml: "
                    + command + "): " + e.getMessage());
            return;
        }
        Process started = process;
        Thread reader = new Thread(() -> read(started), "MimicTTRPG ambience tunnel");
        reader.setDaemon(true);
        reader.start();
    }

    // Reads what the program prints, until its address.
    private static void read(Process started) {
        try(BufferedReader in = new BufferedReader(new InputStreamReader(started.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while((line = in.readLine()) != null) {
                if(address != null || started != process)
                    continue;
                Matcher matcher = ADDRESS.matcher(line);
                if(matcher.find()) {
                    address = matcher.group();
                    TTRPG.getInstance().getLogger().info("Ambience resource pack served through " + address);
                    // Those who joined before the address was known get the pack now.
                    Bukkit.getScheduler().runTask(TTRPG.getInstance(), AmbiencePack::sendAll);
                }
            }
        }
        catch(IOException ignored) {}
    }

    // From the pack's watcher: started again if it stopped (not more than once a minute).
    static synchronized void check() {
        if(command == null || (process != null && process.isAlive()))
            return;
        if(System.currentTimeMillis() - startedAt < 60_000)
            return;
        TTRPG.getInstance().getLogger().warning("The ambience pack's tunnel stopped: starting it again.");
        launch();
    }

    static synchronized void stop() {
        if(process != null) {
            process.descendants().forEach(ProcessHandle::destroy);
            process.destroy();
        }
        process = null;
        address = null;
    }

    // A command line in words; "quoted parts" stay whole.
    static List<String> split(String line) {
        List<String> words = new ArrayList<>();
        StringBuilder word = new StringBuilder();
        boolean quoted = false, any = false;
        for(char c : line.toCharArray()) {
            if(c == '"') {
                quoted = !quoted;
                any = true;
            }
            else if(Character.isWhitespace(c) && !quoted) {
                if(any)
                    words.add(word.toString());
                word.setLength(0);
                any = false;
            }
            else {
                word.append(c);
                any = true;
            }
        }
        if(any)
            words.add(word.toString());
        return words;
    }
}
