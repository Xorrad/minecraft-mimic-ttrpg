package me.mimic.ttrpg.core.ambience;

import me.mimic.ttrpg.TTRPG;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

// The custom sounds: the .ogg (Ogg Vorbis) files of plugins/MimicTTRPG/ambience/sounds/, subfolders included.
// Each one's id is its path without ".ogg", in lowercase (e.g. "tavern/crowd" for tavern/Crowd.ogg); in the
// resource pack, it's the sound "mimic_ambience:tavern/crowd". Its length is read from the file, so loops
// and playlists know when it ends.
public final class AmbienceSounds {

    public static final String NAMESPACE = "mimic_ambience";
    // Used for a sound whose length can't be read.
    private static final double DEFAULT_SECONDS = 60;

    // channels: 1 (mono) or 2 (stereo); the game only places mono sounds, so only they fade with the distance.
    public record Sound(String id, File file, double seconds, int channels) {
        public String key() {
            return NAMESPACE + ":" + this.id;
        }

        // "1:05"
        public String length() {
            int s = (int) Math.round(this.seconds);
            return (s / 60) + ":" + String.format("%02d", s % 60);
        }
    }

    // Replaced as a whole on each scan, so it can be read while a scan runs.
    private static volatile Map<String, Sound> sounds = Map.of();

    private AmbienceSounds() {}

    public static File folder() {
        return new File(new File(TTRPG.getInstance().getDataFolder(), "ambience"), "sounds");
    }

    public static Sound get(String id) {
        return sounds.get(id);
    }

    public static Collection<Sound> all() {
        return sounds.values();
    }

    // Reads the folder again. Returns the number of sounds.
    public static synchronized int scan() {
        File folder = folder();
        folder.mkdirs();
        Map<String, Sound> found = new LinkedHashMap<>();
        for(File file : files(folder)) {
            String id = idOf(folder.toPath().relativize(file.toPath()));
            if(id.isEmpty() || found.containsKey(id))
                continue;
            found.put(id, new Sound(id, file, seconds(file), channels(file)));
        }
        sounds = Collections.unmodifiableMap(found);
        return found.size();
    }

    // What the folder holds (names, sizes, dates), to see when it changes.
    public static String signature() {
        StringBuilder signature = new StringBuilder();
        for(File file : files(folder()))
            signature.append(file.getPath()).append(':').append(file.length()).append(':').append(file.lastModified()).append('\n');
        return signature.toString();
    }

    private static List<File> files(File folder) {
        if(!folder.isDirectory())
            return List.of();
        try(Stream<Path> walk = Files.walk(folder.toPath())) {
            return walk.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().toLowerCase().endsWith(".ogg"))
                    .sorted().map(Path::toFile).toList();
        }
        catch(IOException e) {
            TTRPG.getInstance().getLogger().warning("Could not list the ambience sounds: " + e.getMessage());
            return new ArrayList<>();
        }
    }

    // "Tavern/Crowd Noise.ogg" -> "tavern/crowd_noise": the characters sound names allow.
    static String idOf(Path relative) {
        String id = relative.toString().replace(File.separatorChar, '/');
        id = id.substring(0, id.length() - 4).toLowerCase().replace(' ', '_');
        return id.replaceAll("[^a-z0-9/._-]", "");
    }

    // The length of an Ogg Vorbis file: the last page's granule position (samples) over the sample rate.
    static double seconds(File file) {
        try(RandomAccessFile in = new RandomAccessFile(file, "r")) {
            long length = in.length();
            if(length < 64)
                return DEFAULT_SECONDS;
            // The identification header, in the first page: "\1vorbis", version (4), channels (1), sample rate (4).
            byte[] head = new byte[(int) Math.min(length, 512)];
            in.readFully(head);
            int segments = head[26] & 0xFF;
            int packet = 27 + segments;
            if(head[packet] != 1 || head[packet + 1] != 'v')
                return DEFAULT_SECONDS;
            long rate = readLittleEndian(head, packet + 12, 4);
            if(rate <= 0)
                return DEFAULT_SECONDS;
            // The last page: search back from the end for "OggS".
            int window = (int) Math.min(length, 65536);
            byte[] tail = new byte[window];
            in.seek(length - window);
            in.readFully(tail);
            for(int i = window - 27; i >= 0; i--) {
                if(tail[i] == 'O' && tail[i + 1] == 'g' && tail[i + 2] == 'g' && tail[i + 3] == 'S') {
                    long granule = readLittleEndian(tail, i + 6, 8);
                    if(granule > 0)
                        return granule / (double) rate;
                }
            }
        }
        catch(IOException | IndexOutOfBoundsException e) {
            TTRPG.getInstance().getLogger().warning("Could not read the length of " + file.getName() + ": " + e.getMessage());
        }
        return DEFAULT_SECONDS;
    }

    // The number of channels of an Ogg Vorbis file (1 if it can't be read).
    static int channels(File file) {
        try(RandomAccessFile in = new RandomAccessFile(file, "r")) {
            byte[] head = new byte[(int) Math.min(in.length(), 512)];
            in.readFully(head);
            int packet = 27 + (head[26] & 0xFF);
            if(head[packet] == 1 && head[packet + 1] == 'v')
                return Math.max(1, head[packet + 11] & 0xFF);
        }
        catch(IOException | IndexOutOfBoundsException ignored) {}
        return 1;
    }

    private static long readLittleEndian(byte[] bytes, int offset, int count) {
        long value = 0;
        for(int i = count - 1; i >= 0; i--)
            value = (value << 8) | (bytes[offset + i] & 0xFF);
        return value;
    }
}
