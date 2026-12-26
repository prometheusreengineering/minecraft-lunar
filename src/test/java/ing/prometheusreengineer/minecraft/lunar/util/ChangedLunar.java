package ing.prometheusreengineer.minecraft.lunar.util;

import com.lunarclient.websocket.cosmetic.v2.CosmeticService;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

/** Class loaders of a Lunar that changed under the patch, for the searches through its jar. */
final class ChangedLunar {
    private static final String SERVICE = CosmeticService.class.getName().replace('.', '/') + ".class";

    private ChangedLunar() {}

    /** Without the classes the patch knows. */
    static ClassLoader gone() {
        return new URLClassLoader(new URL[0], null);
    }

    /** Its classes in a folder, not a jar. */
    static URLClassLoader unpacked(Path dir) throws IOException {
        Path service = dir.resolve(SERVICE);
        Files.createDirectories(service.getParent());
        Files.createFile(service);
        return new URLClassLoader(new URL[] {dir.toUri().toURL()}, null);
    }

    /** In a jar that has nothing the patch searches for. */
    static URLClassLoader withoutHelpers(Path dir) throws IOException {
        Path jar = dir.resolve("lunar.jar");
        try (OutputStream out = Files.newOutputStream(jar); JarOutputStream entries = new JarOutputStream(out)) {
            entries.putNextEntry(new JarEntry(SERVICE));
        }
        return new URLClassLoader(new URL[] {jar.toUri().toURL()}, null);
    }
}
