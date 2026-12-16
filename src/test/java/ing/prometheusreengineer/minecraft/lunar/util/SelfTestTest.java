package ing.prometheusreengineer.minecraft.lunar.util;

import com.lunarclient.websocket.badge.v1.BadgeService;
import com.lunarclient.websocket.cosmetic.v2.CosmeticService;
import com.lunarclient.websocket.cosmetic.v2.Outfit;
import com.lunarclient.websocket.emote.v1.EmoteService;
import com.lunarclient.websocket.spray.v1.SprayService;
import ing.prometheusreengineer.minecraft.lunar.mixin.com.lunarclient.websocket.badge.v1.MixinBadgeService$Stub;
import ing.prometheusreengineer.minecraft.lunar.mixin.com.lunarclient.websocket.cosmetic.v2.MixinCosmeticService$Stub;
import ing.prometheusreengineer.minecraft.lunar.mixin.com.lunarclient.websocket.emote.v1.MixinEmoteService$Stub;
import ing.prometheusreengineer.minecraft.lunar.mixin.com.lunarclient.websocket.spray.v1.MixinSprayService$Stub;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class SelfTestTest {
    //shaped like lunar's staff mod class (see StaffModsTest), with its own state
    public static final class Mod {
        public static final Mod XRAY = new Mod("Xray");

        private final String name;
        private boolean available;

        Mod(String name) { this.name = name; }

        public String getName() { return name; }
        public int getOrdinal() { return 1; }
        public boolean a() { return available; }
        public void a(boolean available) { this.available = available; }
    }

    @BeforeEach
    void reset() throws Exception {
        Saves.reset();
        StaffMods.found = null;
        SelfTest.replyMillis = 2000;
        SelfTest.staffModsMillis = 500;
    }

    @AfterEach
    void restore() {
        StaffMods.found = null;
        SelfTest.replyMillis = 180000;
        SelfTest.staffModsMillis = 180000;
    }

    /** A service interface answered by our mixin, as in the game, where it overwrites the stub's methods. */
    @SuppressWarnings("unchecked")
    private static <T> T patched(Class<T> type, Object mixin) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            Method target = mixin.getClass().getMethod(method.getName(), method.getParameterTypes());
            try {
                return target.invoke(mixin, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
    }

    private static SelfTest.Services patched(List<StaffMods.StaffMod> staffMods) {
        return new SelfTest.Services(
                patched(CosmeticService.Interface.class, new MixinCosmeticService$Stub()),
                patched(EmoteService.Interface.class, new MixinEmoteService$Stub()),
                patched(SprayService.Interface.class, new MixinSprayService$Stub()),
                patched(BadgeService.Interface.class, new MixinBadgeService$Stub()),
                () -> staffMods);
    }

    @Test
    void writeSavesEverythingAndReadRestoresIt() throws Exception {
        SelfTest.run("write", patched(Collections.emptyList()));

        List<Outfit> outfits = FileUtils.readOutfits();
        Outfit outfit = ours(outfits);
        assertNotNull(outfit);
        assertEquals(2, outfit.getCosmeticsCount());
        assertEquals(outfit.getId(), FileUtils.readOutfitTree(outfits).getDefaultOutfitId());
        assertEquals(SelfTest.LOGO, FileUtils.readLogoColor().getColor());
        assertEquals(SelfTest.PLUS, FileUtils.readLunarPlus().getPlusColor().getColor());
        assertTrue(FileUtils.readLunarPlus().getPlusHidden());
        assertEquals(SelfTest.BADGE, FileUtils.readBadge());
        assertEquals(2, FileUtils.readEquippedEmotes().size());
        assertEquals(1, FileUtils.readEquippedSprays().size());

        SelfTest.run("read", patched(null));
        assertNull(ours(FileUtils.readOutfits()), "the read deletes the outfit");
    }

    @Test
    void readWithNothingSavedDeletesNothing() {
        List<Outfit> before = FileUtils.readOutfits();
        SelfTest.run("read", patched(null));
        assertEquals(before, FileUtils.readOutfits());
    }

    @Test
    void readWithAnotherOutfitLeavesIt() {
        FileUtils.writeOutfits(Collections.singletonList(Outfit.newBuilder().setId(FileUtils.randomUuid()).setName("Mine").build()));
        SelfTest.run("read", patched(null));
        assertEquals(1, FileUtils.readOutfits().size());
    }

    @Test
    void unpatchedStubsReachTheServerAndSaveNothing() {
        //the real stubs, without our mixins: every call goes to the channel
        SelfTest.run("write", SelfTest.Services.lunar());
        assertNull(ours(FileUtils.readOutfits()));
    }

    @Test
    void withoutThePropertyNothingStarts() {
        System.clearProperty(SelfTest.PROPERTY);
        SelfTest.start();
        assertNull(ours(FileUtils.readOutfits()));
    }

    @Test
    void unknownModeDoesNothing() {
        SelfTest.run("other", patched(null));
        assertNull(ours(FileUtils.readOutfits()));
    }

    @Test
    void lockedStaffModsComeBack() throws Exception {
        Mod.XRAY.a(true);
        List<StaffMods.StaffMod> staffMods = StaffMods.fromClass(Mod.class);
        ScheduledExecutorService executor = StaffMods.start(() -> staffMods);
        try {
            SelfTest.relockStaffMods(staffModsOnly(() -> StaffMods.found));
            assertTrue(Mod.XRAY.a(), "unlocked again");
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void staffModsThatStayLockedAreReported() throws Exception {
        List<StaffMods.StaffMod> staffMods = StaffMods.fromClass(Mod.class);
        SelfTest.relockStaffMods(staffModsOnly(() -> staffMods));
        assertFalse(Mod.XRAY.a(), "nothing unlocks them");
    }

    private static Outfit ours(List<Outfit> outfits) {
        for (Outfit outfit : outfits) {
            if (outfit.getName().equals(SelfTest.OUTFIT)) return outfit;
        }
        return null;
    }

    private static SelfTest.Services staffModsOnly(java.util.function.Supplier<List<StaffMods.StaffMod>> staffMods) {
        return new SelfTest.Services(null, null, null, null, staffMods);
    }
}
