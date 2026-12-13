package ing.prometheusreengineer.minecraft.lunar.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

/**
 * Test state shared by every package: our save folder (under surefire's {@code PROMETHEUS_FOLDER}, never the real one)
 * and replies run on the calling thread, since no game is there to run them.
 */
public final class Saves {
    private Saves() {}

    public static Path folder() {
        return FileUtils.basePath;
    }

    /** Empties the save folder and makes {@link Replies} run callbacks right away. */
    public static void reset() throws IOException {
        Replies.useHelper(null);
        Path folder = folder();
        if (Files.exists(folder)) {
            List<Path> paths = new ArrayList<>();
            try (Stream<Path> walk = Files.walk(folder)) {
                walk.forEach(paths::add);
            }
            //children first
            Collections.reverse(paths);
            for (Path path : paths) {
                if (!path.equals(folder)) Files.delete(path);
            }
        }
        Files.createDirectories(folder);
    }
}
