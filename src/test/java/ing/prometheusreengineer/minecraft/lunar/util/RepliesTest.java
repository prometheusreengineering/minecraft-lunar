package ing.prometheusreengineer.minecraft.lunar.util;

import com.google.protobuf.RpcCallback;
import com.lunarclient.websocket.cosmetic.v2.CosmeticService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RepliesTest {
    /** Stands in for Lunar's helper: hands the reply over as Lunar would, from another call. */
    public static final List<Object> handed = new ArrayList<>();

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void submit(Object response, RpcCallback callback) {
        handed.add(response);
        callback.run(response);
    }

    public static void broken(Object response, RpcCallback<?> callback) {
        throw new IllegalStateException("the helper broke");
    }

    @AfterEach
    void reset() {
        handed.clear();
        Replies.useHelper(null);
    }

    @Test
    void lunarsMainThreadHelperIsFoundByItsShapeInTheMockJar() {
        Method helper = Replies.find(CosmeticService.class.getClassLoader());
        assertNotNull(helper, "exactly one candidate in lib/lunar.mock.jar");
        int modifiers = helper.getModifiers();
        assertTrue(Modifier.isPublic(modifiers) && Modifier.isStatic(modifiers));
        assertEquals(void.class, helper.getReturnType());
        assertArrayEquals(new Class<?>[]{Object.class, RpcCallback.class}, helper.getParameterTypes());
        assertTrue(helper.getDeclaringClass().getName().startsWith("com.moonsworth.lunar."),
                helper.getDeclaringClass().getName());
    }

    @Test
    void aLunarWithoutTheHelperHasNone(@TempDir Path dir) throws IOException {
        assertNull(Replies.find(ChangedLunar.gone()));
        try (URLClassLoader unpacked = ChangedLunar.unpacked(dir.resolve("classes")); URLClassLoader jar = ChangedLunar.withoutHelpers(dir)) {
            assertNull(Replies.find(unpacked));
            assertNull(Replies.find(jar));
        }
    }

    @Test
    void repliesGoThroughTheHelper() throws NoSuchMethodException {
        Replies.useHelper(RepliesTest.class.getMethod("submit", Object.class, RpcCallback.class));
        Capture<String> callback = new Capture<>();
        Replies.reply(callback, "response");
        assertEquals("response", callback.only());
        assertEquals(1, handed.size());
    }

    @Test
    void aFailingHelperStillDeliversTheReplyHere() throws NoSuchMethodException {
        Replies.useHelper(RepliesTest.class.getMethod("broken", Object.class, RpcCallback.class));
        Capture<String> callback = new Capture<>();
        Replies.reply(callback, "response");
        assertEquals("response", callback.only());
    }

    @Test
    void withoutAHelperRepliesRunOnTheCallingThread() {
        Replies.useHelper(null);
        Thread caller = Thread.currentThread();
        List<Thread> ranOn = new ArrayList<>();
        Replies.reply(response -> ranOn.add(Thread.currentThread()), "response");
        assertEquals(1, ranOn.size());
        assertSame(caller, ranOn.get(0));
    }
}
