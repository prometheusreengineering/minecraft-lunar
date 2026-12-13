package ing.prometheusreengineer.minecraft.lunar.util;

import com.lunarclient.common.v1.Color;
import com.lunarclient.websocket.cosmetic.v2.LogoColor;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class LunarPlusTest {
    @Test
    void everyStoreMilestoneHasAPlusColorInOrder() {
        //store.lunarclient.com/category/plus: included, then every 3 months up to 4 years 6 months
        assertEquals(19, LunarPlus.PLUS_COLORS.size());
        assertEquals(0x00E519, LunarPlus.PLUS_COLORS.get(0).getColor());
        assertEquals(0xFF6347, LunarPlus.PLUS_COLORS.get(18).getColor());
        assertEquals(LunarPlus.DEFAULT_PLUS, LunarPlus.PLUS_COLORS.get(0).getColor());
    }

    @Test
    void plusColorsAreDistinctAndNeverZero() {
        Set<Integer> seen = new HashSet<>();
        for (Color color : LunarPlus.PLUS_COLORS) {
            //lunar turns lunar+ off for a plus color of 0
            assertTrue(color.getColor() > 0, LunarPlus.hex(color.getColor()));
            assertTrue(seen.add(color.getColor()), "duplicate " + LunarPlus.hex(color.getColor()));
            assertTrue(LunarPlus.isPlusColor(color.getColor()));
        }
        assertFalse(LunarPlus.isPlusColor(0));
        assertFalse(LunarPlus.isPlusColor(0x123456));
    }

    @Test
    void theListsCannotBeChanged() {
        assertThrows(UnsupportedOperationException.class, () -> LunarPlus.PLUS_COLORS.add(LunarPlus.color(1)));
        assertThrows(UnsupportedOperationException.class, () -> LunarPlus.LOGO_COLORS.clear());
    }

    @Test
    void logoColorsArePinkThenWhiteWithNames() {
        assertEquals(2, LunarPlus.LOGO_COLORS.size());
        LogoColor pink = LunarPlus.LOGO_COLORS.get(0);
        LogoColor white = LunarPlus.LOGO_COLORS.get(1);
        assertEquals("Lunar+", pink.getName());
        assertEquals(LunarPlus.PINK_LOGO, pink.getColor().getColor());
        assertEquals("Default", white.getName());
        assertEquals(LunarPlus.WHITE_LOGO, white.getColor().getColor());
        assertTrue(LunarPlus.isLogoColor(LunarPlus.PINK_LOGO));
        assertTrue(LunarPlus.isLogoColor(LunarPlus.WHITE_LOGO));
        assertFalse(LunarPlus.isLogoColor(0));
    }

    @Test
    void hexIsSixUpperCaseDigitsWithoutAlpha() {
        assertEquals("#00E519", LunarPlus.hex(0x00E519));
        assertEquals("#FF45D6", LunarPlus.hex(0xFFFF45D6));
        assertEquals("#000000", LunarPlus.hex(0));
    }

    @Test
    void colorWrapsTheRgbValue() {
        assertEquals(0xABCDEF, LunarPlus.color(0xABCDEF).getColor());
    }
}
