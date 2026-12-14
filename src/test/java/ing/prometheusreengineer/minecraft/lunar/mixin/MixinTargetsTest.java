package ing.prometheusreengineer.minecraft.lunar.mixin;

import ing.prometheusreengineer.minecraft.lunar.PrometheusLunar;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Scanner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks every mixin against the Lunar build in {@code lib/lunar.mock.jar} without starting a game: the config lists
 * exactly our mixins, each targets the Lunar class its package mirrors, and each {@code @Overwrite} matches a method of
 * that class. The config isn't {@code required} ({@code defaultRequire: 0}), so in game a mismatch only skips that
 * mixin and leaves its feature locked, without crashing: a Lunar update that renames something fails here instead.
 */
class MixinTargetsTest {
    private static final ClassLoader LOADER = MixinTargetsTest.class.getClassLoader();
    private static final String PACKAGE = "ing.prometheusreengineer.minecraft.lunar.mixin";
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String OVERWRITE = "Lorg/spongepowered/asm/mixin/Overwrite;";

    private static ClassNode read(String className) throws IOException {
        try (InputStream in = LOADER.getResourceAsStream(className.replace('.', '/') + ".class")) {
            assertNotNull(in, className + " not on the class path");
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES | ClassReader.SKIP_CODE);
            return node;
        }
    }

    private static String config() throws IOException {
        try (InputStream in = LOADER.getResourceAsStream("prometheus.lunar.mixins.json")) {
            assertNotNull(in, "prometheus.lunar.mixins.json");
            return new Scanner(in, StandardCharsets.UTF_8.name()).useDelimiter("\\A").next();
        }
    }

    /** The config's mixins, as class names. */
    private static List<String> configured() throws IOException {
        String json = config();
        Matcher mixins = Pattern.compile("\"mixins\"\\s*:\\s*\\[([^]]*)]").matcher(json);
        assertTrue(mixins.find(), "no mixins array");
        List<String> names = new ArrayList<>();
        Matcher name = Pattern.compile("\"([^\"]+)\"").matcher(mixins.group(1));
        while (name.find()) names.add(PACKAGE + "." + name.group(1));
        Collections.sort(names);
        return names;
    }

    /** Every class annotated with {@code @Mixin} that we compiled. */
    private static List<String> compiled() throws IOException, URISyntaxException {
        Path classes = Paths.get(PrometheusLunar.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path root = classes.resolve(PACKAGE.replace('.', '/'));
        List<String> mixins = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path file : walk.filter(path -> path.toString().endsWith(".class")).collect(Collectors.toList())) {
                String name = classes.relativize(file).toString().replace('\\', '/');
                name = name.substring(0, name.length() - ".class".length()).replace('/', '.');
                if (annotation(read(name), MIXIN) != null) mixins.add(name);
            }
        }
        Collections.sort(mixins);
        return mixins;
    }

    private static AnnotationNode annotation(ClassNode node, String desc) {
        return annotation(node.invisibleAnnotations, node.visibleAnnotations, desc);
    }

    private static AnnotationNode annotation(MethodNode node, String desc) {
        return annotation(node.invisibleAnnotations, node.visibleAnnotations, desc);
    }

    /** Mixin's annotations are kept in the class file, visible or not depending on its version. */
    private static AnnotationNode annotation(List<AnnotationNode> invisible, List<AnnotationNode> visible, String desc) {
        for (List<AnnotationNode> annotations : java.util.Arrays.asList(invisible, visible)) {
            if (annotations == null) continue;
            for (AnnotationNode annotation : annotations) if (annotation.desc.equals(desc)) return annotation;
        }
        return null;
    }

    private static Object value(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
        for (int i = 0; i < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static List<String> targetsOf(String mixin) throws IOException {
        AnnotationNode annotation = annotation(read(mixin), MIXIN);
        assertNotNull(annotation, mixin + " has no @Mixin");
        List<String> targets = new ArrayList<>();
        for (Type type : (List<Type>) value(annotation, "value")) targets.add(type.getClassName());
        return targets;
    }

    @Test
    void theConfigListsEveryMixinAndNeverCrashesTheGame() throws Exception {
        assertEquals(compiled(), configured());
        String json = config();
        assertTrue(json.matches("(?s).*\"required\"\\s*:\\s*false.*"), "required: false");
        assertTrue(json.matches("(?s).*\"defaultRequire\"\\s*:\\s*0\\b.*"), "defaultRequire: 0");
        assertTrue(json.matches("(?s).*\"package\"\\s*:\\s*\"" + Pattern.quote(PACKAGE) + "\".*"), "package");
    }

    @Test
    void everyMixinIsNotRemappedAndTargetsTheClassItsPackageMirrors() throws Exception {
        for (String mixin : compiled()) {
            AnnotationNode annotation = annotation(read(mixin), MIXIN);
            assertEquals(Boolean.FALSE, value(annotation, "remap"), mixin + ": remap = false");
            String mirrored = mixin.substring(PACKAGE.length() + 1).replace(".Mixin", ".");
            assertEquals(Collections.singletonList(mirrored), targetsOf(mixin), mixin);
        }
    }

    @TestFactory
    List<DynamicTest> everyOverwriteMatchesAMethodInLunar() throws Exception {
        List<DynamicTest> tests = new ArrayList<>();
        for (String mixin : compiled()) {
            ClassNode mixinNode = read(mixin);
            for (String target : targetsOf(mixin)) {
                ClassNode targetNode = read(target);
                for (MethodNode method : mixinNode.methods) {
                    if (method.name.equals("<init>")) continue;
                    String label = mixin.substring(mixin.lastIndexOf('.') + 1) + "." + method.name;
                    tests.add(DynamicTest.dynamicTest(label, () -> {
                        assertNotNull(annotation(method, OVERWRITE),
                                label + " is not an @Overwrite: our mixins only overwrite stub methods");
                        MethodNode found = null;
                        for (MethodNode candidate : targetNode.methods) {
                            if (candidate.name.equals(method.name) && candidate.desc.equals(method.desc)) found = candidate;
                        }
                        assertNotNull(found, "no " + method.name + method.desc + " to overwrite in " + target);
                        assertEquals(found.access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC),
                                method.access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC), label + " access");
                    }));
                }
            }
        }
        assertFalse(tests.isEmpty());
        return tests;
    }
}
