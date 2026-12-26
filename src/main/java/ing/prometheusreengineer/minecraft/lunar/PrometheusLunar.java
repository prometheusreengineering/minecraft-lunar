package ing.prometheusreengineer.minecraft.lunar;

import ing.prometheusreengineer.minecraft.lunar.util.LegacyCosmetics;
import ing.prometheusreengineer.minecraft.patch.PatchContext;
import ing.prometheusreengineer.minecraft.patch.PrometheusPatch;

/**
 * The patch's entry point, called by the Prometheus loader's core (declared in {@code META-INF/services}). The core
 * has already added this jar to the class path and registered {@code prometheus.lunar.mixins.json} by then, and
 * everything else starts from the mixins ({@code FileUtils} on first use, {@code StaffMods} at login), but for
 * {@code LegacyCosmetics}, which has to be done before Lunar reads its lists.
 * <br>
 * Runs before Lunar's classes load, so it must never touch them (that includes {@code FileUtils}, which uses Lunar's
 * protobuf types): a class loaded now would miss our mixins.
 */
public class PrometheusLunar implements PrometheusPatch {
    @Override
    public void init(PatchContext context) {
        context.log().info("patch: initialized on %s, core %s", context.platform(), context.coreVersion());
        LegacyCosmetics.start();
    }
}
