package com.heliosdecompiler.transformerapi.decompilers.jd;

import org.jd.core.v1.util.MethodPatcher;
import org.jd.core.v1.util.ZipLoader;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.heliosdecompiler.transformerapi.StandardTransformers;
import com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers;
import com.heliosdecompiler.transformerapi.common.Loader;
import com.heliosdecompiler.transformerapi.decompilers.Decompiler;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.ToolProvider;

import jd.core.DecompilationResult;
import jd.core.preferences.Preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MethodPatchingTest {

    /** JD-Core V1 gives up on the switch of this class. */
    private static final String FAILS_IN_V1 = """
            package demo;

            public class PatternSwitch {
                public String describe(Object value) {
                    return switch (value) {
                        case null -> "null";
                        case Integer i when i > 5 -> "big " + i;
                        case Integer i -> "int " + i;
                        case String s -> s;
                        default -> "other";
                    };
                }
            }
            """;

    /**
     * What JD-Core V0 writes for a method that it gives up on. No class that javac compiles is known to make it do so, so
     * a test stands this in for its output on a class which JD-Core V1 does decompile.
     */
    private static final String FAILED_IN_V0 = """
            /*    */ package demo;
            /*    */
            /*    */ public class Plain
            /*    */ {
            /*    */   /* Error */
            /*    */   public int twice(int paramInt)
            /*    */   {
            /*    */     // Byte code:
            /*    */     //   0: aload_1
            /*    */   }
            /*    */ }
            """;

    private static final String TYPE = "demo/PatternSwitch";

    @TempDir
    static Path classes;

    private static Path jar;

    @BeforeAll
    static void compile() throws IOException {
        Path sources = Files.createDirectories(classes.resolve("demo"));
        Path source = Files.writeString(sources.resolve("PatternSwitch.java"), FAILS_IN_V1);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", classes.toString(), source.toString()));
        jar = classes.resolve("demo.jar");
        try (OutputStream out = Files.newOutputStream(jar); JarOutputStream zip = new JarOutputStream(out)) {
            zip.putNextEntry(new JarEntry(TYPE + ".class"));
            Files.copy(classes.resolve(TYPE + ".class"), zip);
        }
    }

    private static Loader loader() throws IOException {
        try (var in = Files.newInputStream(jar)) {
            ZipLoader zip = new ZipLoader(in);
            return new Loader(zip::canLoad, zip::load, jar.toUri());
        }
    }

    private static boolean hasFailed(String output) {
        return output.contains(MethodPatcher.BYTE_CODE) || output.contains(MethodPatcher.DECOMPILATION_FAILED_AT_LINE);
    }

    @Test
    void patchesJDCoreV1FromJDCoreV0() throws Exception {
        for (boolean realign : new boolean[] { false, true }) {
            for (boolean write : new boolean[] { false, true }) {
                Map<String, String> preferences = preferences(realign, write);
                String unpatched = StandardTransformers.decompile(loader(), TYPE, preferences, Decompilers.ENGINE_JD_CORE_V1)
                        .getDecompiledOutput();
                assertTrue(hasFailed(unpatched), unpatched);

                assertPatched(StandardTransformers.decompileAndPatch(loader(), TYPE, preferences, Decompilers.ENGINE_JD_CORE_V1),
                        MethodPatcher.Fallback.JD_CORE_V0, realign, write);
            }
        }
    }

    @Test
    void patchesJDCoreV0FromJDCoreV1() throws Exception {
        JDCoreV0Decompiler givesUp = new JDCoreV0Decompiler(Decompilers.ENGINE_JD_CORE_V0) {
            @Override
            public DecompilationResult decompile(Loader loader, String internalName, Preferences preferences) throws IOException {
                return result(preferences.isShowLineNumbers() ? FAILED_IN_V0 : FAILED_IN_V0.replace("/*    */ ", ""));
            }
        };
        Path source = Files.writeString(classes.resolve("demo/Plain.java"), """
                package demo;

                public class Plain {
                    // low enough for the stand-in output to be realigned on it




                    public int twice(int a) {
                        return a * 2;
                    }
                }
                """);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", classes.toString(), source.toString()));
        Loader plain = new Loader(name -> Files.exists(classes.resolve(name + ".class")),
                name -> Files.readAllBytes(classes.resolve(name + ".class")));
        for (boolean realign : new boolean[] { false, true }) {
            for (boolean write : new boolean[] { false, true }) {
                DecompilationResult result = givesUp.decompileAndPatch(plain, "demo/Plain",
                        new Preferences(preferences(realign, write)));

                assertPatched(result, MethodPatcher.Fallback.JD_CORE_V1, realign, write);
                assertTrue(result.getDecompiledOutput().contains("* 2;"), result.getDecompiledOutput());
            }
        }
    }

    @Test
    void patchesWhatIsDecompiledFromALocationOrAnArchive() throws Exception {
        String fromArchive = Decompilers.JD_CORE_V1
                .decompileFromArchiveAndPatch(jar.toString(), "demo", "PatternSwitch.class").getDecompiledOutput();
        assertTrue(fromArchive.contains(MethodPatcher.Fallback.JD_CORE_V0.comment()), fromArchive);

        String fromLocation = Decompilers.JD_CORE_V1
                .decompileAndPatch(classes.toString(), "demo", "PatternSwitch.class").getDecompiledOutput();
        assertTrue(fromLocation.contains(MethodPatcher.Fallback.JD_CORE_V0.comment()), fromLocation);
    }

    @Test
    void patchesThroughEveryNameOfTheJDCoreEngines() throws Exception {
        for (String engine : new String[] { Decompilers.ENGINE_JD_CORE, Decompilers.ENGINE_JD_CORE_V1 }) {
            String output = StandardTransformers.decompileAndPatch(loader(), TYPE, preferences(false, false), engine)
                    .getDecompiledOutput();
            assertTrue(output.contains(MethodPatcher.Fallback.JD_CORE_V0.comment()), output);
        }
        // JD-Core V0 decompiles this class, so there is nothing to patch
        assertEquals(StandardTransformers.decompile(loader(), TYPE, Map.of(), Decompilers.ENGINE_JD_CORE_V0).getDecompiledOutput(),
                StandardTransformers.decompileAndPatch(loader(), TYPE, Map.of(), Decompilers.ENGINE_JD_CORE_V0)
                        .getDecompiledOutput());
    }

    @Test
    void preferencesAreReadBackFromTheirOptions() {
        for (boolean value : new boolean[] { false, true }) {
            Map<String, String> options = Map.of(
                    Preferences.ESCAPE_UNICODE_CHARACTERS, Boolean.toString(value),
                    Preferences.OMIT_THIS_PREFIX, Boolean.toString(value),
                    Preferences.DISPLAY_DEFAULT_CONSTRUCTOR, Boolean.toString(value),
                    Preferences.REALIGN_LINE_NUMBERS, Boolean.toString(value),
                    Preferences.WRITE_LINE_NUMBERS, Boolean.toString(value),
                    Preferences.WRITE_METADATA, Boolean.toString(value));

            assertEquals(options, JDSettings.toMap(new Preferences(options)));
        }
    }

    private static Map<String, String> preferences(boolean realign, boolean write) {
        return Map.of(Preferences.REALIGN_LINE_NUMBERS, Boolean.toString(realign),
                Preferences.WRITE_LINE_NUMBERS, Boolean.toString(write));
    }

    private static void assertPatched(DecompilationResult result, MethodPatcher.Fallback fallback, boolean realign, boolean write) {
        String output = result.getDecompiledOutput();
        assertFalse(hasFailed(output), output);
        assertTrue(output.contains(fallback.comment()), output);
        assertEquals(write, output.startsWith("/*"), output);
        assertFalse(result.getLineNumbers().isEmpty(), output);
        assertTrue(result.getMaxLineNumber() > 0);
        assertTrue(result.getHyperlinks().isEmpty());
        if (realign) {
            result.getLineNumbers().forEach((line, sourceLine) -> assertEquals(sourceLine, line, output));
        }
    }

    @Test
    void otherDecompilersAreNotPatched() throws Exception {
        Decompiler<?> cfr = Decompilers.valueOf(Decompilers.ENGINE_CFR);
        assertEquals(cfr.decompileFromArchive(jar.toString(), "demo", "PatternSwitch.class").getDecompiledOutput(),
                cfr.decompileFromArchiveAndPatch(jar.toString(), "demo", "PatternSwitch.class").getDecompiledOutput());
        assertEquals(StandardTransformers.decompile(loader(), TYPE, Map.of(), Decompilers.ENGINE_CFR).getDecompiledOutput(),
                StandardTransformers.decompileAndPatch(loader(), TYPE, Map.of(), Decompilers.ENGINE_CFR).getDecompiledOutput());
    }

    @Test
    void keepsTheResultWhenNothingCanBePatched() {
        DecompilationResult failed = result("class A {\n    void a() {\n        // Byte code:\n    }\n}\n");
        Map<String, String> options = Map.of();

        // JD-Core V1 may also give up with an assertion
        DecompilationResult asserted = result(
                "class A {\n    void a() {\n        assert false : \"Decompilation failed at line #1\";\n    }\n}\n");
        assertSame(asserted,
                MethodPatching.patch(asserted, options, MethodPatcher.Fallback.JD_CORE_V0, o -> asserted, o -> asserted));
        // the other decompiler has no counterpart for the failed method
        assertSame(failed, MethodPatching.patch(failed, options, MethodPatcher.Fallback.JD_CORE_V1, o -> failed,
                o -> result("class B {\n}\n")));
        // the other decompiler fails too
        assertSame(failed, MethodPatching.patch(failed, options, MethodPatcher.Fallback.JD_CORE_V1, o -> failed, o -> failed));
        // its output is not Java
        assertSame(failed, MethodPatching.patch(failed, options, MethodPatcher.Fallback.JD_CORE_V1, o -> failed, o -> result("{")));
        // it cannot run
        assertSame(failed, MethodPatching.patch(failed, options, MethodPatcher.Fallback.JD_CORE_V1, o -> failed, o -> {
            throw new IOException("unreadable");
        }));
    }

    private static DecompilationResult result(String output) {
        DecompilationResult result = new DecompilationResult();
        result.setDecompiledOutput(output);
        return result;
    }
}
