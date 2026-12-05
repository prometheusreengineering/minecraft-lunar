package ing.prometheusreengineer.minecraft.lunar.util;

import ing.prometheusreengineer.minecraft.log.Log;

/**
 * The websocket service mixins' logger: mixins can't declare their own static fields.
 */
public final class ServiceLog {
    private ServiceLog() {}

    public static final Log log = Log.get("lunar", "services");
}
