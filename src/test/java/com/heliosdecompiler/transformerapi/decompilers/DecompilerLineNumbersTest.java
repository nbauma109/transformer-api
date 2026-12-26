/*
 * © 2026 Nicolas Baumann (@nbauma109)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.heliosdecompiler.transformerapi.decompilers;

import org.apache.commons.io.IOUtils;
import org.jd.core.v1.util.ZipLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.heliosdecompiler.transformerapi.StandardTransformers;
import com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers;
import com.heliosdecompiler.transformerapi.common.Loader;
import org.benf.cfr.reader.api.OutputSinkFactory.SinkClass;
import org.benf.cfr.reader.api.OutputSinkFactory.SinkType;
import org.benf.cfr.reader.api.SinkReturns.LineNumberMapping;
import com.strobel.decompiler.languages.LineNumberPosition;
import com.heliosdecompiler.transformerapi.decompilers.cfr.CFRDecompiler;
import com.heliosdecompiler.transformerapi.decompilers.cfr.CFROutputStreamFactory;
import com.heliosdecompiler.transformerapi.decompilers.cfr.CFRSettings;
import com.heliosdecompiler.transformerapi.decompilers.fernflower.FernflowerResultSaver;
import com.heliosdecompiler.transformerapi.decompilers.fernflower.FernflowerSettings;
import com.heliosdecompiler.transformerapi.decompilers.jadx.MapJadxArgs;
import com.heliosdecompiler.transformerapi.decompilers.jd.JDSettings;
import com.heliosdecompiler.transformerapi.decompilers.procyon.MapDecompilerSettings;
import com.heliosdecompiler.transformerapi.decompilers.procyon.ProcyonDecompiler;
import com.heliosdecompiler.transformerapi.decompilers.vineflower.VineflowerResultSaver;
import com.heliosdecompiler.transformerapi.decompilers.vineflower.VineflowerSettings;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import javax.tools.ToolProvider;

import jd.core.DecompilationResult;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DecompilerLineNumbersTest {

    private static final String ROOT_LOCATION = "target/test-classes";
    private static final String PACKAGE_NAME = "com/heliosdecompiler/transformerapi";
    private static final String CLASS_NAME = "TestCompact.class";
    private static final String INTERNAL_NAME = "test/TestCompact";

    private static final String MAPPING_CLASS = "test/LineMapping";
    private static final String MAPPING_SOURCE = """
            package test;

            public class LineMapping {




                public static boolean broken(String password) {
                    return password.equals(password);
                }





                public static int badHash(String value) {
                    return Math.abs(value.hashCode()) % 3;
                }
            }
            """;

    @TempDir
    static Path fixtureDirectory;
    private static byte[] mappingClass;
    private static byte[] strippedClass;

    @BeforeAll
    static void compileMappingFixture() throws Exception {
        Path source = fixtureDirectory.resolve("LineMapping.java");
        Files.writeString(source, MAPPING_SOURCE);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "--release", "8", "-g", "-d", fixtureDirectory.toString(), source.toString()));
        mappingClass = Files.readAllBytes(fixtureDirectory.resolve(MAPPING_CLASS + ".class"));
        org.objectweb.asm.ClassWriter writer = new org.objectweb.asm.ClassWriter(0);
        new org.objectweb.asm.ClassReader(mappingClass).accept(writer, org.objectweb.asm.ClassReader.SKIP_DEBUG);
        strippedClass = writer.toByteArray();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {Decompilers.ENGINE_CFR, Decompilers.ENGINE_FERNFLOWER, Decompilers.ENGINE_VINEFLOWER,
            Decompilers.ENGINE_JD_CORE_V0, Decompilers.ENGINE_JD_CORE_V1, Decompilers.ENGINE_PROCYON, Decompilers.ENGINE_JADX})
    void testRealSourceMappingsRespectCallerSettings(String engine) throws Exception {
        for (boolean show : List.of(false, true)) {
            Map<String, String> settings = new HashMap<>(switch (engine) {
                case Decompilers.ENGINE_CFR -> show ? CFRSettings.lineNumbers() : CFRSettings.defaults();
                case Decompilers.ENGINE_FERNFLOWER -> show ? FernflowerSettings.lineNumbers() : FernflowerSettings.defaults();
                case Decompilers.ENGINE_VINEFLOWER -> show ? VineflowerSettings.lineNumbers() : VineflowerSettings.defaults();
                case Decompilers.ENGINE_PROCYON -> show ? MapDecompilerSettings.lineNumbers() : MapDecompilerSettings.defaults();
                case Decompilers.ENGINE_JADX -> show ? MapJadxArgs.lineNumbers() : MapJadxArgs.defaults();
                default -> show ? JDSettings.lineNumbers() : JDSettings.defaults();
            });
            Map<String, String> before = Map.copyOf(settings);
            DecompilationResult result = StandardTransformers.decompile(mappingLoader(mappingClass), MAPPING_CLASS, settings, engine);
            boolean needsMetadata = List.of(Decompilers.ENGINE_CFR, Decompilers.ENGINE_FERNFLOWER,
                    Decompilers.ENGINE_VINEFLOWER, Decompilers.ENGINE_JADX).contains(engine);
            if (show || !needsMetadata) {
                assertMappedStatement(result, 9, ".equals(", engine + " comments=" + show);
                assertMappedStatement(result, 17, ".hashCode()", engine + " comments=" + show);
            } else {
                assertTrue(result.getLineNumbers().isEmpty(), engine);
            }
            assertEquals(before, settings, "caller preferences must not be changed");
            if (!show && Decompilers.ENGINE_CFR.equals(engine)) {
                assertFalse(result.getDecompiledOutput().contains("/*  9 */"));
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {Decompilers.ENGINE_CFR, Decompilers.ENGINE_FERNFLOWER, Decompilers.ENGINE_VINEFLOWER,
            Decompilers.ENGINE_JD_CORE_V0, Decompilers.ENGINE_JD_CORE_V1, Decompilers.ENGINE_PROCYON, Decompilers.ENGINE_JADX})
    void testStrippedBytecodeDoesNotInventSourceLocations(String engine) throws Exception {
        Map<String, String> settings = switch (engine) {
            case Decompilers.ENGINE_CFR -> CFRSettings.lineNumbers();
            case Decompilers.ENGINE_FERNFLOWER -> FernflowerSettings.lineNumbers();
            case Decompilers.ENGINE_VINEFLOWER -> VineflowerSettings.lineNumbers();
            case Decompilers.ENGINE_PROCYON -> MapDecompilerSettings.defaults();
            case Decompilers.ENGINE_JADX -> MapJadxArgs.lineNumbers();
            default -> JDSettings.lineNumbers();
        };
        DecompilationResult result = StandardTransformers.decompile(mappingLoader(strippedClass), MAPPING_CLASS, settings, engine);
        assertNotNull(result.getDecompiledOutput());
        assertTrue(result.getLineNumbers().values().stream().noneMatch(line -> line > 0),
                () -> engine + ": " + result.getLineNumbers());
    }

    @ParameterizedTest
    @ValueSource(strings = {Decompilers.ENGINE_CFR, Decompilers.ENGINE_JADX})
    void testLineNumberSettingsMoveFieldInitializersToDeclarations(String engine) throws Exception {
        String name = "FieldInitializer";
        Path source = fixtureDirectory.resolve(name + ".java");
        Files.writeString(source, "public class " + name + " { private final Object value = new Object(); }");
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "--release", "8", "-g", "-d", fixtureDirectory.toString(), source.toString()));
        byte[] bytes = Files.readAllBytes(fixtureDirectory.resolve(name + ".class"));
        Loader loader = new Loader(type -> type.startsWith(name), type -> type.startsWith(name) ? bytes : null);
        Map<String, String> settings = Decompilers.ENGINE_CFR.equals(engine) ? CFRSettings.lineNumbers() : MapJadxArgs.lineNumbers();

        String output = StandardTransformers.decompile(loader, name, settings, engine).getDecompiledOutput();

        assertTrue(output.contains("value = new Object();"), output);
        assertFalse(output.contains("this.value"), output);
    }

    private static Loader mappingLoader(byte[] bytes) {
        return new Loader(DecompilerLineNumbersTest::isMappingClass, name -> isMappingClass(name) ? bytes : null);
    }

    private static boolean isMappingClass(String name) {
        return MAPPING_CLASS.equals(name) || (MAPPING_CLASS + ".class").equals(name);
    }

    private static void assertMappedStatement(DecompilationResult result, int original, String statement, String context) {
        List<String> rows = result.getDecompiledOutput().lines().toList();
        assertTrue(result.getLineNumbers().entrySet().stream()
                        .anyMatch(entry -> entry.getValue() == original && entry.getKey() > 0
                                && entry.getKey() <= rows.size() && rows.get(entry.getKey() - 1).contains(statement)),
                () -> context + ": " + result.getLineNumbers() + "\n" + result.getDecompiledOutput());
    }

    @Test
    void testCfrHonorsExplicitlyDisabledTracking() throws Exception {
        DecompilationResult result = StandardTransformers.decompile(mappingLoader(mappingClass), MAPPING_CLASS,
                Map.of("trackbytecodeloc", "false"), Decompilers.ENGINE_CFR);
        assertTrue(result.getLineNumbers().isEmpty());
        assertFalse(result.getDecompiledOutput().contains("/*  9 */"));
    }

    @ParameterizedTest
    @ValueSource(strings = {Decompilers.ENGINE_FERNFLOWER, Decompilers.ENGINE_VINEFLOWER, Decompilers.ENGINE_JADX})
    void testMetadataWithoutVisibleLineComments(String engine) throws Exception {
        Map<String, String> settings = switch (engine) {
            case Decompilers.ENGINE_FERNFLOWER -> Map.of(org.jetbrains.java.decompiler.main.extern.IFernflowerPreferences.BYTECODE_SOURCE_MAPPING, "1");
            case Decompilers.ENGINE_VINEFLOWER -> Map.of(org.vineflower.java.decompiler.main.extern.IFernflowerPreferences.BYTECODE_SOURCE_MAPPING, "1");
            default -> Map.of("DebugInfo", "true");
        };
        DecompilationResult result = StandardTransformers.decompile(mappingLoader(mappingClass), MAPPING_CLASS, settings, engine);
        assertMappedStatement(result, 9, ".equals(", engine);
        assertMappedStatement(result, 17, ".hashCode()", engine);
        assertFalse(result.getDecompiledOutput().contains("/* 9 */"));
        assertFalse(result.getDecompiledOutput().contains("// 9"));
    }

    @Test
    void testJadxHonorsExplicitlyDisabledDebugInfo() throws Exception {
        DecompilationResult result = StandardTransformers.decompile(mappingLoader(mappingClass), MAPPING_CLASS,
                Map.of("DebugInfo", "false"), Decompilers.ENGINE_JADX);
        assertTrue(result.getLineNumbers().isEmpty());
    }

    @Test
    void testResultSaverKeepsOnlyTheRequestedClassMapping() {
        for (boolean vineflower : List.of(false, true)) {
            DecompilationResult result = new DecompilationResult();
            com.heliosdecompiler.transformerapi.common.AbstractResultSaver saver = vineflower
                    ? new com.heliosdecompiler.transformerapi.decompilers.vineflower.VineflowerResultSaver(result, MAPPING_CLASS)
                    : new com.heliosdecompiler.transformerapi.decompilers.fernflower.FernflowerResultSaver(result, MAPPING_CLASS);
            saver.saveClassFile(MAPPING_CLASS, "target", new int[] {9, 2, 17, 5});
            saver.saveClassFile("test/Parent", "parent", new int[] {199, 2, 200, 8});
            assertEquals(Map.of(2, 9, 5, 17), result.getLineNumbers());
            assertEquals(17, result.getMaxLineNumber());
        }
    }

    @Test
    void testLiveFixtureIsCompiledForJava25() throws Exception {
        Path fixture = Path.of(ROOT_LOCATION, PACKAGE_NAME, CLASS_NAME);
        assertEquals(69, ClassFile.of().parse(fixture).majorVersion());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {Decompilers.ENGINE_CFR, Decompilers.ENGINE_FERNFLOWER, Decompilers.ENGINE_VINEFLOWER,
        Decompilers.ENGINE_JD_CORE_V0, Decompilers.ENGINE_JD_CORE_V1, Decompilers.ENGINE_PROCYON, Decompilers.ENGINE_JADX})
    void testAllDecompilersPopulateLineNumbersWithLineNumberSettings(String engineName) throws Exception {
        assertProvidesLineNumbers(Decompilers.valueOf(engineName).decompile(ROOT_LOCATION, PACKAGE_NAME, CLASS_NAME));
    }

    @Test
    void testDecompilersPreserveLineNumbersWithoutExplicitLineNumberSettings() throws Exception {
        Loader loader = loader("/test-compact-expand-inline.jar");

        assertTrue(StandardTransformers.decompile(loader, INTERNAL_NAME, CFRSettings.defaults(), Decompilers.ENGINE_CFR).getLineNumbers().isEmpty());
        assertTrue(StandardTransformers.decompile(loader, INTERNAL_NAME, FernflowerSettings.defaults(), Decompilers.ENGINE_FERNFLOWER).getLineNumbers().isEmpty());
        assertTrue(StandardTransformers.decompile(loader, INTERNAL_NAME, VineflowerSettings.defaults(), Decompilers.ENGINE_VINEFLOWER).getLineNumbers().isEmpty());
        assertProvidesLineNumbers(StandardTransformers.decompile(loader, INTERNAL_NAME, JDSettings.defaults(), Decompilers.ENGINE_JD_CORE_V0));
        assertProvidesLineNumbers(StandardTransformers.decompile(loader, INTERNAL_NAME, JDSettings.defaults(), Decompilers.ENGINE_JD_CORE_V1));
        assertProvidesLineNumbers(StandardTransformers.decompile(loader, INTERNAL_NAME, MapDecompilerSettings.defaults(), Decompilers.ENGINE_PROCYON));
        assertTrue(StandardTransformers.decompile(loader, INTERNAL_NAME, MapJadxArgs.defaults(), Decompilers.ENGINE_JADX).getLineNumbers().isEmpty());
    }

    @Test
    void testPutLineNumbersIgnoresNullSourceLines() {
        DecompilationResult result = new DecompilationResult();
        Map<Integer, Integer> lineNumbers = new HashMap<>();
        lineNumbers.put(1, 10);
        lineNumbers.put(2, null);
        lineNumbers.put(3, 30);
        lineNumbers.put(0, 40);
        lineNumbers.put(null, 50);
        lineNumbers.put(4, -1);

        TestDecompiler.putLineNumbers(result, lineNumbers);

        assertEquals(Map.of(1, 10, 3, 30), result.getLineNumbers());
        assertEquals(30, result.getMaxLineNumber());
    }

    @Test
    void testResultSaverIgnoresNullAndInvalidMappingsAndSupportsUnfilteredConstructor() {
        DecompilationResult result = new DecompilationResult();
        FernflowerResultSaver saver = new FernflowerResultSaver(result);
        saver.saveClassFile("any/Class", "src", null);
        assertFalse(saver.hasLineRemapping());
        assertTrue(result.getLineNumbers().isEmpty());

        saver.saveClassFile("any/Class", "src", new int[] {0, 1, 2, 0, -1, 3, 4, -2});
        assertFalse(saver.hasLineRemapping());
        assertTrue(result.getLineNumbers().isEmpty());

        saver.saveClassFile("other/Class", "other", new int[] {0, 1, 9, 2});
        assertTrue(saver.hasLineRemapping());
        assertEquals(Map.of(2, 9), result.getLineNumbers());
        assertEquals(9, result.getMaxLineNumber());

        DecompilationResult vfResult = new DecompilationResult();
        VineflowerResultSaver vfSaver = new VineflowerResultSaver(vfResult);
        vfSaver.saveClassFile("any/VfClass", "src", new int[] {12, 4});
        assertTrue(vfSaver.hasLineRemapping());
        assertEquals(Map.of(4, 12), vfResult.getLineNumbers());
    }

    @Test
    void testCfrOutputStreamFactoryIgnoresMissingAndInvalidLineMappings() {
        CFROutputStreamFactory factory = new CFROutputStreamFactory();
        var sink = factory.getSink(SinkType.LINENUMBER, SinkClass.LINE_NUMBER_MAPPING);

        sink.write(lineNumberMapping(null, new TreeMap<>(Map.of(1, 2))));
        sink.write(lineNumberMapping(new TreeMap<>(Map.of(1, 10)), null));
        sink.write(lineNumberMapping(new TreeMap<>(Map.of(1, 10, 2, 0, 3, -5)),
                new TreeMap<>(Map.of(1, 2, 2, 3, 3, 4, 4, 5))));

        assertEquals(Map.of(2, 10), factory.getLineMapping());
    }

    @Test
    void testCfrAddLineNumberIgnoresNonPositiveSourceLines() throws Exception {
        Method addLineNumber = CFRDecompiler.class.getDeclaredMethod("addLineNumber", String.class, Map.class);
        addLineNumber.setAccessible(true);
        Map<Integer, Integer> mapping = new HashMap<>();
        mapping.put(1, 12);
        mapping.put(2, 0);
        mapping.put(3, -3);
        mapping.put(4, null);
        mapping.put(5, 5);

        String formatted = (String) addLineNumber.invoke(null, "a\nb\nc\nd\ne\n", mapping);
        List<String> lines = formatted.lines().toList();
        assertEquals("/* 12 */ a", lines.get(0));
        assertEquals("         b", lines.get(1));
        assertEquals("         c", lines.get(2));
        assertEquals("         d", lines.get(3));
        assertEquals("/*  5 */ e", lines.get(4));
    }

    @Test
    void testProcyonPutLineNumberPositionsIgnoresNonPositiveLines() throws Exception {
        Method putPositions = ProcyonDecompiler.class.getDeclaredMethod("putLineNumberPositions",
                DecompilationResult.class, List.class);
        putPositions.setAccessible(true);
        DecompilationResult result = new DecompilationResult();
        List<LineNumberPosition> positions = List.of(
                new LineNumberPosition(0, 5, 1),
                new LineNumberPosition(10, 0, 1),
                new LineNumberPosition(-1, 5, 1),
                new LineNumberPosition(10, -2, 1),
                new LineNumberPosition(17, 4, 1)
        );

        putPositions.invoke(null, result, positions);

        assertEquals(Map.of(4, 17), result.getLineNumbers());
        assertEquals(17, result.getMaxLineNumber());
    }

    private static LineNumberMapping lineNumberMapping(NavigableMap<Integer, Integer> classFileMappings,
            NavigableMap<Integer, Integer> mappings) {
        return new LineNumberMapping() {
            @Override
            public String methodName() {
                return "m";
            }

            @Override
            public String methodDescriptor() {
                return "()V";
            }

            @Override
            public NavigableMap<Integer, Integer> getMappings() {
                return mappings;
            }

            @Override
            public NavigableMap<Integer, Integer> getClassFileMappings() {
                return classFileMappings;
            }
        };
    }

    private static void assertProvidesLineNumbers(DecompilationResult result) {
        assertNotNull(result.getDecompiledOutput());
        assertFalse(result.getLineNumbers().isEmpty());
        assertTrue(result.getMaxLineNumber() > 0);
        assertTrue(result.getLineNumbers().keySet().stream().anyMatch(line -> line != null && line > 0));
        assertTrue(result.getLineNumbers().values().stream().anyMatch(line -> line != null && line > 0));
    }

    private static Loader loader(String resourcePath) throws Exception {
        try (InputStream in = DecompilerLineNumbersTest.class.getResourceAsStream(resourcePath)) {
            byte[] data = IOUtils.toByteArray(in);
            ZipLoader zipLoader = new ZipLoader(new ByteArrayInputStream(data));
            return new Loader(zipLoader::canLoad, zipLoader::load, DecompilerLineNumbersTest.class.getResource(resourcePath).toURI());
        }
    }

    private static final class TestDecompiler extends Decompiler.AbstractDecompiler {
        private TestDecompiler() {
            super("test");
        }
    }
}
