package ing.prometheusreengineer.minecraft.lunar.util;

import com.lunarclient.websocket.cosmetic.v2.CosmeticService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class StaffModsTest {
    // Shaped like Lunar's staff mod class: lombok's getName()/getOrdinal(), one obfuscated boolean getter and setter,
    // and its constants as public static final fields of its own type.

    public static final class Shaped {
        public static final Shaped XRAY = new Shaped("Xray", 1);
        public static final Shaped OTHER = new Shaped("Other", 2);
        public static final String NOT_A_MOD = "Xray";

        private final String name;
        private final int ordinal;
        private boolean available;
        int sets;

        Shaped(String name, int ordinal) {
            this.name = name;
            this.ordinal = ordinal;
        }

        public String getName() { return name; }
        public int getOrdinal() { return ordinal; }
        public boolean a() { return available; }
        public void a(boolean available) { this.available = available; sets++; }
        public static boolean staticFlag() { return true; }
    }

    public static final class NoName {
        public static final NoName X = new NoName();
        public int getOrdinal() { return 0; }
        public boolean a() { return false; }
        public void a(boolean b) {}
    }

    public static final class NameIsNotAString {
        public static final NameIsNotAString X = new NameIsNotAString();
        public int getName() { return 0; }
        public int getOrdinal() { return 0; }
        public boolean a() { return false; }
        public void a(boolean b) {}
    }

    public static final class OrdinalIsNotAnInt {
        public static final OrdinalIsNotAnInt X = new OrdinalIsNotAnInt();
        public String getName() { return ""; }
        public long getOrdinal() { return 0; }
        public boolean a() { return false; }
        public void a(boolean b) {}
    }

    public static final class TwoGetters {
        public static final TwoGetters X = new TwoGetters();
        public String getName() { return ""; }
        public int getOrdinal() { return 0; }
        public boolean a() { return false; }
        public boolean b() { return false; }
        public void a(boolean b) {}
    }

    public static final class TwoSetters {
        public static final TwoSetters X = new TwoSetters();
        public String getName() { return ""; }
        public int getOrdinal() { return 0; }
        public boolean a() { return false; }
        public void a(boolean b) {}
        public void b(boolean b) {}
    }

    public static final class NoSetter {
        public static final NoSetter X = new NoSetter();
        public String getName() { return ""; }
        public int getOrdinal() { return 0; }
        public boolean a() { return false; }
    }

    public static final class BrokenGetter {
        public static final BrokenGetter X = new BrokenGetter();
        int calls;
        public String getName() { return ""; }
        public int getOrdinal() { return 0; }
        public boolean a() { calls++; throw new IllegalStateException("lunar changed"); }
        public void a(boolean b) {}
    }

    @Test
    void lunarsStaffModsAreFoundInTheMockJar() throws Exception {
        List<StaffMods.StaffMod> staffMods = StaffMods.find(CosmeticService.class.getClassLoader());
        assertFalse(staffMods.isEmpty(), "Lunar's staff mod class no longer matches its shape in lib/lunar.mock.jar");
        boolean xray = false;
        for (StaffMods.StaffMod staffMod : staffMods) {
            Method getName = staffMod.instance.getClass().getDeclaredMethod("getName");
            getName.setAccessible(true);
            if ("Xray".equals(getName.invoke(staffMod.instance))) xray = true;
        }
        assertTrue(xray, "no Xray among " + staffMods.size() + " staff mod(s)");
    }

    @Test
    void aLunarWithoutStaffModsHasNone(@TempDir Path dir) throws IOException {
        assertTrue(StaffMods.find(ChangedLunar.gone()).isEmpty());
        try (URLClassLoader unpacked = ChangedLunar.unpacked(dir.resolve("classes")); URLClassLoader jar = ChangedLunar.withoutHelpers(dir)) {
            assertTrue(StaffMods.find(unpacked).isEmpty());
            assertTrue(StaffMods.find(jar).isEmpty());
        }
    }

    /** Its own constants, so no other test changes them. */
    public static final class Looped {
        public static final Looped XRAY = new Looped();
        private volatile boolean available;
        public String getName() { return "Xray"; }
        public int getOrdinal() { return 1; }
        public boolean a() { return available; }
        public void a(boolean available) { this.available = available; }
    }

    @Test
    void startedStaffModsAreMadeAvailableAgainAfterLunarLocksThem() throws Exception {
        ScheduledExecutorService executor = StaffMods.start(() -> {
            try {
                return StaffMods.fromClass(Looped.class);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        try {
            awaitAvailable();
            //what lunar does on every disconnect
            Looped.XRAY.a(false);
            awaitAvailable();
        } finally {
            executor.shutdownNow();
        }
    }

    private static void awaitAvailable() throws InterruptedException {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!Looped.XRAY.a()) {
            assertTrue(System.nanoTime() < until, "not made available within 5 s");
            Thread.sleep(20);
        }
    }

    @Test
    void withNoStaffModsTheThreadStops() throws InterruptedException {
        ScheduledExecutorService executor = StaffMods.start(Collections::emptyList);
        assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
    }

    @Test
    void unlockStartsOnlyOnce() {
        //the tests' Saves.reset() marks it started, so logins in tests don't scan lunar's jar
        StaffMods.started = true;
        StaffMods.unlock();
        assertTrue(StaffMods.started);
    }

    @Test
    void everyConstantOfAMatchingClassIsAStaffMod() throws Exception {
        List<StaffMods.StaffMod> staffMods = StaffMods.fromClass(Shaped.class);
        assertEquals(2, staffMods.size());

        for (StaffMods.StaffMod staffMod : staffMods) staffMod.makeAvailable();
        assertTrue(Shaped.XRAY.a());
        assertTrue(Shaped.OTHER.a());
        assertEquals(1, Shaped.XRAY.sets);

        //already available: not set again
        for (StaffMods.StaffMod staffMod : staffMods) staffMod.makeAvailable();
        assertEquals(1, Shaped.XRAY.sets);
    }

    @Test
    void classesOfAnotherShapeAreNotStaffMods() throws Exception {
        assertTrue(StaffMods.fromClass(NoName.class).isEmpty());
        assertTrue(StaffMods.fromClass(NameIsNotAString.class).isEmpty());
        assertTrue(StaffMods.fromClass(OrdinalIsNotAnInt.class).isEmpty());
        assertTrue(StaffMods.fromClass(TwoGetters.class).isEmpty());
        assertTrue(StaffMods.fromClass(TwoSetters.class).isEmpty());
        assertTrue(StaffMods.fromClass(NoSetter.class).isEmpty());
    }

    @Test
    void aStaffModThatFailsIsReportedOnceAndLeftAlone() throws Exception {
        List<StaffMods.StaffMod> staffMods = StaffMods.fromClass(BrokenGetter.class);
        assertEquals(1, staffMods.size());
        staffMods.get(0).makeAvailable();
        staffMods.get(0).makeAvailable();
        assertEquals(1, BrokenGetter.X.calls);
    }
}
