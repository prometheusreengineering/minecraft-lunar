package ing.prometheusreengineer.minecraft.lunar.util;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Lunar's lists, as its launcher downloads them, with what they no longer hold put back. */
class LegacyCosmeticsTest {
    private static final String INDEX = "assets/lunar/cosmetics/cloaks/new.webp aa 10 1\n";
    private static final String EMOTES = "{\"props\":[\"lunar:p1\"],\"actions\":[\"lunar:a1\"],\"meshes\":{\"m1\":{\"visible\":false}},"
            + "\"emotes\":[{\"id\":7,\"name\":\"fresh\"}]}";

    @TempDir
    Path folder;
    private Path gone;

    @BeforeEach
    void lists() throws Exception {
        gone = folder.resolve("gone.json");
        write("cosmetics.json", "[{\"id\":2,\"name\":\"New & old\",\"morphDuration\":null}]");
        write("badges.json", "[{\"id\":3}]");
        write("sprays.json", "[{\"id\":4}]");
        write("emotes/emotes.json", EMOTES);
        write("jit_index", INDEX);
    }

    private void write(String name, String text) throws Exception {
        Files.createDirectories(folder.resolve(name).getParent());
        Files.write(folder.resolve(name), text.getBytes(StandardCharsets.UTF_8));
    }

    private String read(String name) throws Exception {
        return new String(Files.readAllBytes(folder.resolve(name)), StandardCharsets.UTF_8);
    }

    @Test
    void whatLunarNoLongerShipsIsPutBack() throws Exception {
        write("gone.json", "{\"cosmetics/1\":{\"id\":1,\"morphDuration\":null},\"cosmetics/2\":{\"id\":2,\"name\":\"Old\"},"
                + "\"badges/5\":{\"id\":5},\"sprays/6\":{\"id\":6},\"emotes/8\":{\"id\":8},"
                + "\"emotes.props/lunar:p2\":{},\"emotes.actions/lunar:a1\":{},\"emotes.actions/lunar:a2\":{},"
                + "\"emotes.meshes/m1\":{},\"emotes.meshes/m2\":{\"normals\":true},"
                + "\"files/assets/lunar/cosmetics/cloaks/new.webp\":{\"sha1\":\"old\",\"size\":1,\"time\":1},"
                + "\"files/assets/lunar/cosmetics/cloaks/old.webp\":{\"sha1\":\"bb\",\"size\":20,\"time\":1767579521}}");

        LegacyCosmetics.restore(gone, folder);

        assertEquals("[{\"id\":2,\"name\":\"New & old\",\"morphDuration\":null},{\"id\":1,\"morphDuration\":null}]", read("cosmetics.json"),
                "Lunar's own entry stands");
        assertEquals("[{\"id\":3},{\"id\":5}]", read("badges.json"));
        assertEquals("[{\"id\":4},{\"id\":6}]", read("sprays.json"));
        assertEquals("{\"props\":[\"lunar:p1\",\"lunar:p2\"],\"actions\":[\"lunar:a1\",\"lunar:a2\"],"
                + "\"meshes\":{\"m1\":{\"visible\":false},\"m2\":{\"normals\":true}},"
                + "\"emotes\":[{\"id\":7,\"name\":\"fresh\"},{\"id\":8}]}", read("emotes/emotes.json"));
        assertEquals(INDEX + "assets/lunar/cosmetics/cloaks/old.webp bb 20 1767579521\n", read("jit_index"));

        String cosmetics = read("cosmetics.json");
        LegacyCosmetics.restore(gone, folder);
        assertEquals(cosmetics, read("cosmetics.json"), "once");
    }

    @Test
    void filesAreLeftAloneWhenNothingIsGone() throws Exception {
        LegacyCosmetics.restore(gone, folder); // the first start: nothing downloaded yet
        write("gone.json", "{}");
        LegacyCosmetics.restore(gone, folder.resolve("missing"));
        write("gone.json", "{\"cosmetics/2\":{\"id\":2},\"emotes/7\":{\"id\":7},\"emotes.props/lunar:p9\":{}}");
        LegacyCosmetics.restore(gone, folder);

        assertEquals("[{\"id\":2,\"name\":\"New & old\",\"morphDuration\":null}]", read("cosmetics.json"));
        assertEquals(EMOTES, read("emotes/emotes.json"), "a model no missing emote needs isn't added");
        assertEquals(INDEX, read("jit_index"));
    }

    @Test
    void aListItCantReadIsLeftAlone() throws Exception {
        write("cosmetics.json", "{}");
        write("gone.json", "{\"cosmetics/1\":{\"id\":1}}");
        LegacyCosmetics.restore(gone, folder);
        assertEquals("{}", read("cosmetics.json"));
        write("gone.json", "[");
        LegacyCosmetics.restore(gone, folder);
    }

    @Test
    void theDownloadReplacesTheCopyAndAFailedOneKeepsIt() throws Exception {
        AtomicReference<String> served = new AtomicReference<>("{\"cosmetics/1\":{\"id\":1}}");
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = served.get().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/gone.json";
            LegacyCosmetics.download(url, gone);
            assertEquals(served.get(), read("gone.json"));
            served.set("[1");
            LegacyCosmetics.download(url, gone);
        } finally {
            server.stop(0);
        }
        assertEquals("{\"cosmetics/1\":{\"id\":1}}", read("gone.json"));
    }

    @Test
    void texturesAreWhereLunarsLauncherSays() {
        assertEquals(Paths.get("/a b/textures"), LegacyCosmetics.texturesDir("Genesis --gameDir /x --texturesDir /a b/textures --uiDir /u"));
        assertEquals(Paths.get("/a b/textures"), LegacyCosmetics.texturesDir("Genesis --texturesDir /a b/textures"));
        assertEquals(Paths.get(System.getProperty("user.home"), ".lunarclient", "textures"), LegacyCosmetics.texturesDir("Genesis"));
    }

    @Test
    void nothingRunsInTheBackgroundWhileTheGameStarts() {
        LegacyCosmetics.pending = null; // another test may have started the patch
        Set<Thread> before = downloads();
        try {
            LegacyCosmetics.update();
            LegacyCosmetics.start();
            assertTrue(before.containsAll(downloads()), "neither update before start nor start itself downloads");
            assertNotNull(LegacyCosmetics.pending, "the download waits for update");
        } finally {
            LegacyCosmetics.pending = null;
        }
    }

    private static Set<Thread> downloads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.getName().equals("Prometheus - Lunar legacy cosmetics")).collect(Collectors.toSet());
    }
}
