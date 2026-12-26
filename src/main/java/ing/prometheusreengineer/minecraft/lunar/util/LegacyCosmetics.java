package ing.prometheusreengineer.minecraft.lunar.util;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import ing.prometheusreengineer.minecraft.log.Log;
import ing.prometheusreengineer.minecraft.util.http.Http;
import ing.prometheusreengineer.minecraft.util.io.AtomicFiles;
import ing.prometheusreengineer.minecraft.util.os.OS;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps the cosmetics, emotes, sprays and badges Lunar stops shipping. Lunar's launcher downloads the lists of them as
 * files the game reads when it starts, so this puts the missing entries back into those files first. The launcher
 * downloads a changed list again before the next launch, so nothing is left behind without the patch.
 * <p>
 * What's gone comes from minecraft-lunar-data, whose record workflow compares Lunar's lists several times a day.
 * {@code OS.getConfigFolder()/lunar/gone.json} is the last copy downloaded: a launch uses that one and downloads the next
 * in the background once Lunar logs in, so it never waits for the network.
 * <p>
 * Runs before Lunar's classes load, so it must never touch them.
 */
public final class LegacyCosmetics {
    private static final Log log = Log.get("lunar", "cosmetics");
    static final String DOWNLOAD_URL =
            "https://raw.githubusercontent.com/prometheusreengineering/minecraft-lunar-data/main/gone.json";
    /** Lunar's own argument; a path may have spaces, so it ends where the next argument starts. */
    private static final Pattern TEXTURES_DIR = Pattern.compile("--texturesDir (.+?)(?= --|$)");
    //the lists that are one array of entries with an id
    private static final String[] LISTS = {"cosmetics", "badges", "sprays"};
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();

    private LegacyCosmetics() {}

    /** Where {@link #update} saves the list, from {@link #start} until then. */
    static Path pending;

    /** Puts back what was gone at the last download. */
    public static synchronized void start() {
        Path gone = OS.getConfigFolder().resolve("lunar").resolve("gone.json");
        restore(gone, texturesDir(System.getProperty("sun.java.command", "")).resolve("assets").resolve("lunar"));
        pending = gone;
    }

    /**
     * Downloads the current list, in the background; only the first call after {@link #start} does. For when the game
     * is up: while it starts, a second thread loading classes breaks Mixin, which then loses those classes for good.
     */
    public static synchronized void update() {
        Path file = pending;
        if (file == null) return;
        pending = null;
        Thread thread = new Thread(() -> download(DOWNLOAD_URL, file), "Prometheus - Lunar legacy cosmetics");
        thread.setDaemon(true);
        thread.start();
    }

    /** Where Lunar reads its textures: its launcher's {@code --texturesDir}, or where that always is. */
    static Path texturesDir(String command) {
        Matcher argument = TEXTURES_DIR.matcher(command);
        if (argument.find()) return Paths.get(argument.group(1));
        return Paths.get(System.getProperty("user.home"), ".lunarclient", "textures");
    }

    static void download(String url, Path gone) {
        try {
            byte[] json = Http.get(url);
            int count = parse(json).entrySet().size();
            AtomicFiles.write(gone, json);
            log.info("downloaded gone.json: %d entries lunar no longer ships", count);
        } catch (IOException | RuntimeException e) {
            log.warn("downloaded gone.json: failed, keeping the last copy: %s", e.toString());
        }
    }

    /** Puts what's gone back into the lists in {@code lunar}, Lunar's own assets; touches nothing when nothing is. */
    static void restore(Path gone, Path lunar) {
        if (!Files.exists(gone)) return;
        try {
            JsonObject entries = parse(Files.readAllBytes(gone));
            if (entries.entrySet().isEmpty()) return;
            int restored = 0;
            //first the files, so an entry is never listed without the ones it needs
            files(lunar.resolve("jit_index"), entries);
            for (String name : LISTS) {
                restored += list(lunar.resolve(name + ".json"), of(entries, name));
            }
            restored += emotes(lunar.resolve("emotes").resolve("emotes.json"), entries);
            if (restored > 0) log.info("lunar's lists: put back %d it no longer ships", restored);
        } catch (IOException | RuntimeException e) {
            log.warn("lunar's lists: not every entry it no longer ships was put back: %s", e.toString());
        }
    }

    /** What's gone from one list, by its key there: {@code cosmetics/10032} is {@code 10032} of {@code cosmetics}. */
    private static JsonObject of(JsonObject entries, String list) {
        JsonObject found = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : entries.entrySet()) {
            if (entry.getKey().startsWith(list + "/")) {
                found.add(entry.getKey().substring(list.length() + 1), entry.getValue());
            }
        }
        return found;
    }

    /** Lunar's index of the files it downloads when it needs them, a {@code <path> <sha1> <size> <time>} line each. */
    private static void files(Path index, JsonObject entries) throws IOException {
        JsonObject files = of(entries, "files");
        if (files.entrySet().isEmpty()) return;
        String text = read(index);
        Set<String> known = new HashSet<>();
        for (String line : text.split("\n")) {
            known.add(line.split(" ", 2)[0]);
        }
        StringBuilder lines = new StringBuilder(text);
        if (lines.length() > 0 && lines.charAt(lines.length() - 1) != '\n') lines.append('\n');
        int before = lines.length();
        for (Map.Entry<String, JsonElement> file : files.entrySet()) {
            if (known.contains(file.getKey())) continue;
            JsonObject entry = file.getValue().getAsJsonObject();
            lines.append(file.getKey()).append(' ').append(entry.get("sha1").getAsString()).append(' ')
                    .append(entry.get("size").getAsLong()).append(' ').append(entry.get("time").getAsLong()).append('\n');
        }
        if (lines.length() > before) AtomicFiles.writeString(index, lines.toString());
    }

    private static int list(Path file, JsonObject gone) throws IOException {
        if (gone.entrySet().isEmpty()) return 0;
        JsonArray list = new JsonParser().parse(read(file)).getAsJsonArray();
        int added = add(list, gone);
        if (added > 0) AtomicFiles.writeString(file, GSON.toJson(list));
        return added;
    }

    private static int add(JsonArray list, JsonObject gone) {
        Set<String> known = new HashSet<>();
        for (JsonElement entry : list) {
            known.add(entry.getAsJsonObject().get("id").getAsString());
        }
        int added = 0;
        for (Map.Entry<String, JsonElement> entry : gone.entrySet()) {
            if (known.contains(entry.getKey())) continue;
            list.add(entry.getValue());
            added++;
        }
        return added;
    }

    /** The emotes, with the models they play and the meshes' textures, which are listed next to them. */
    private static int emotes(Path file, JsonObject entries) throws IOException {
        JsonObject gone = of(entries, "emotes");
        if (gone.entrySet().isEmpty()) return 0;
        JsonObject emotes = parse(read(file));
        int added = add(emotes.getAsJsonArray("emotes"), gone);
        if (added == 0) return 0;
        for (String name : new String[]{"props", "actions"}) {
            JsonArray files = emotes.getAsJsonArray(name);
            Set<String> known = new HashSet<>();
            for (JsonElement model : files) known.add(model.getAsString());
            for (Map.Entry<String, JsonElement> model : of(entries, "emotes." + name).entrySet()) {
                if (!known.contains(model.getKey())) files.add(new JsonPrimitive(model.getKey()));
            }
        }
        JsonObject meshes = emotes.getAsJsonObject("meshes");
        for (Map.Entry<String, JsonElement> mesh : of(entries, "emotes.meshes").entrySet()) {
            if (!meshes.has(mesh.getKey())) meshes.add(mesh.getKey(), mesh.getValue());
        }
        AtomicFiles.writeString(file, GSON.toJson(emotes));
        return added;
    }

    private static JsonObject parse(byte[] json) {
        return parse(new String(json, StandardCharsets.UTF_8));
    }

    private static JsonObject parse(String json) {
        //not parseString: the game may have its own, older gson
        return new JsonParser().parse(json).getAsJsonObject();
    }

    private static String read(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }
}
