package ing.prometheusreengineer.minecraft.lunar.util;

import com.lunarclient.common.v1.Color;
import com.lunarclient.websocket.cosmetic.v2.LogoColor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The colors Lunar's server would offer. Lunar has none built in: the cosmetic login's response is the only list,
 * so we send the store's own (store.lunarclient.com/category/plus).
 */
public class LunarPlus {
    //lunar's logo above your head (F5) and in tab, which it draws black when the login sends no color
    public static final int PINK_LOGO = 0xFF45D6;
    public static final int WHITE_LOGO = 0xFFFFFF;
    public static final List<LogoColor> LOGO_COLORS = Collections.unmodifiableList(logoColors());

    private static List<LogoColor> logoColors() {
        List<LogoColor> colors = new ArrayList<>();
        //the pink logo is what every lunar+ subscriber gets, white the one before it
        colors.add(LogoColor.newBuilder().setName("Lunar+").setColor(color(PINK_LOGO)).build());
        colors.add(LogoColor.newBuilder().setName("Default").setColor(color(WHITE_LOGO)).build());
        return colors;
    }

    public static boolean isLogoColor(int rgb) {
        for (LogoColor logoColor : LOGO_COLORS) {
            if (logoColor.getColor().getColor() == rgb) {
                return true;
            }
        }
        return false;
    }

    public static Color color(int rgb) {
        return Color.newBuilder().setColor(rgb).build();
    }

    public static String hex(int rgb) {
        return String.format("#%06X", rgb & 0xFFFFFF);
    }
}
