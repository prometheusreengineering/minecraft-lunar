package ing.prometheusreengineer.minecraft.lunar;

import ing.prometheusreengineer.minecraft.patch.PatchContext;
import ing.prometheusreengineer.minecraft.patch.PrometheusPatch;
import ing.prometheusreengineer.minecraft.util.os.OS;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

import static org.junit.jupiter.api.Assertions.*;

class PrometheusLunarTest {
    @Test
    void theLoaderFindsThePatchThroughServiceLoader() {
        List<Class<?>> patches = new ArrayList<>();
        for (PrometheusPatch patch : ServiceLoader.load(PrometheusPatch.class)) patches.add(patch.getClass());
        assertEquals(1, patches.size(), patches.toString());
        assertEquals(PrometheusLunar.class, patches.get(0));
    }

    @Test
    void initOnlyLogsWhereItRuns() throws Exception {
        PatchContext context = new PatchContext("lunar", "fabric", "9.9.9");
        new PrometheusLunar().init(context);

        //the logs live in the prometheus folder, next to the patches' own folders
        Path log = OS.getConfigFolder().resolve("logs").resolve("lunar.log");
        assertTrue(Files.exists(log), log.toString());
        String text = new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
        assertTrue(text.contains("patch: initialized on fabric, core 9.9.9"), text);
    }
}
