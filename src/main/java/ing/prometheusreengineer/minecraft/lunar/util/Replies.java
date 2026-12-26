package ing.prometheusreengineer.minecraft.lunar.util;

import com.google.protobuf.RpcCallback;
import com.lunarclient.websocket.cosmetic.v2.CosmeticService;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.JarURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import static ing.prometheusreengineer.minecraft.lunar.util.ServiceLog.log;

/**
 * Hands our responses to Lunar the way it handles a server's: Lunar runs every RPC callback on the game's main thread,
 * and some must run there (the sprays login uploads textures, which 1.21 only allows on the render thread). Its helper
 * for that is obfuscated, so it's found by its structure: the one class in Lunar's jar declaring a public static
 * {@code void (Object, com.google.protobuf.RpcCallback)}. Without it, callbacks run on the calling thread, as before.
 */
public final class Replies {
    private static final byte[] DESCRIPTOR =
            "(Ljava/lang/Object;Lcom/google/protobuf/RpcCallback;)V".getBytes(StandardCharsets.UTF_8);

    private static Method submit;
    private static boolean searched;

    private Replies() {}

    /** Runs {@code callback} with {@code response} on the game's main thread, as Lunar does with a server's reply. */
    public static <T> void reply(RpcCallback<T> callback, T response) {
        Method method = submit();
        if (method != null) {
            try {
                method.invoke(null, response, callback);
                return;
            } catch (IllegalAccessException | InvocationTargetException | RuntimeException e) {
                log.error("replies: lunar's main-thread helper failed, running the callback here instead", e);
            }
        }
        callback.run(response);
    }

    /** Tests only: use {@code helper} instead of searching Lunar's jar; null runs callbacks on the calling thread. */
    static synchronized void useHelper(Method helper) {
        searched = true;
        submit = helper;
    }

    private static synchronized Method submit() {
        if (!searched) {
            searched = true;
            submit = find(CosmeticService.class.getClassLoader());
        }
        return submit;
    }

    /** Lunar's helper, in the jar {@code classLoader} has Lunar's classes from; null when it isn't there. */
    static Method find(ClassLoader classLoader) {
        List<Method> found = new ArrayList<>();
        try (JarFile jar = openLunarJar(classLoader)) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.startsWith("com/moonsworth/lunar/") || !name.endsWith(".class")) {
                    continue;
                }
                byte[] bytes;
                try (InputStream is = jar.getInputStream(entry)) {
                    bytes = readAll(is);
                }
                if (!contains(bytes, DESCRIPTOR)) {
                    continue;
                }
                String className = name.substring(0, name.length() - ".class".length()).replace('/', '.');
                Method[] methods;
                try {
                    methods = Class.forName(className, false, classLoader).getDeclaredMethods();
                } catch (LinkageError e) {
                    // its methods name a class this class path doesn't have: whatever it is, it can't be called
                    log.debug("replies: skipped %s: %s", className, e.toString());
                    continue;
                }
                for (Method method : methods) {
                    int modifiers = method.getModifiers();
                    Class<?>[] parameters = method.getParameterTypes();
                    if (Modifier.isStatic(modifiers) && Modifier.isPublic(modifiers) && method.getReturnType() == void.class
                            && parameters.length == 2 && parameters[0] == Object.class
                            && parameters[1] == RpcCallback.class) {
                        found.add(method);
                    }
                }
            }
        } catch (Throwable e) {
            log.error("replies: search for lunar's main-thread helper failed, callbacks run on the calling thread", e);
            return null;
        }
        if (found.size() != 1) {
            log.warn("replies: found %d candidates for lunar's main-thread helper instead of 1, most likely because lunar "
                    + "changed; callbacks run on the calling thread", found.size());
            return null;
        }
        Method method = found.get(0);
        method.setAccessible(true);
        log.debug("replies: lunar's main-thread helper is %s.%s", method.getDeclaringClass().getName(), method.getName());
        return method;
    }

    private static JarFile openLunarJar(ClassLoader classLoader) throws IOException {
        URL url = classLoader.getResource(CosmeticService.class.getName().replace('.', '/') + ".class");
        if (url == null) {
            throw new IOException("Could not locate Lunar's classes.");
        }
        URLConnection connection = url.openConnection();
        if (!(connection instanceof JarURLConnection)) {
            throw new IOException("Lunar's classes are not in a jar: " + url);
        }
        //our own copy, the cached one is shared with the class loader and must not be closed
        connection.setUseCaches(false);
        return ((JarURLConnection) connection).getJarFile();
    }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int read;
        while ((read = is.read(buffer)) != -1) {
            os.write(buffer, 0, read);
        }
        return os.toByteArray();
    }

    private static boolean contains(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) continue outer;
            }
            return true;
        }
        return false;
    }
}
