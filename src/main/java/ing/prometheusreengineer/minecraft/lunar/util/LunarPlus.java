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
    //lunar counts you as a lunar+ subscriber when your plus color isn't 0, which also unlocks cloth cloaks.
    //one color per subscription milestone, in order: lunar names the first "Original", then one every 3 months
    private static final int[] PLUS_RGB = {
            0x00E519, 0xFFFF55, 0x55FFFF, 0xFFAA00, 0x5555FF, 0xFF55FF, 0x00AAAA, 0x008000, 0xFD349C, 0xBC243C,
            0xFFFFFF, 0xC4FC18, 0x111174, 0xFC3D03, 0xFF8AFF, 0x7B68EE, 0xFFD700, 0x20B2AA, 0xFF6347
    };
    public static final int DEFAULT_PLUS = PLUS_RGB[0];
    public static final List<Color> PLUS_COLORS = Collections.unmodifiableList(plusColors());

    private static List<Color> plusColors() {
        List<Color> colors = new ArrayList<>();
        for (int rgb : PLUS_RGB) {
            colors.add(color(rgb));
        }
        return colors;
    }

    public static boolean isPlusColor(int rgb) {
        for (int plus : PLUS_RGB) {
            if (plus == rgb) {
                return true;
            }
        }
        return false;
    }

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
