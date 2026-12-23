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
import com.heliosdecompiler.transformerapi.decompilers.cfr.CFRSettings;
import com.heliosdecompiler.transformerapi.decompilers.fernflower.FernflowerSettings;
import com.heliosdecompiler.transformerapi.decompilers.jadx.MapJadxArgs;
import com.heliosdecompiler.transformerapi.decompilers.jd.JDSettings;
import com.heliosdecompiler.transformerapi.decompilers.procyon.MapDecompilerSettings;
import com.heliosdecompiler.transformerapi.decompilers.vineflower.VineflowerSettings;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.tools.ToolProvider;
import java.util.TreeMap;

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
        TreeMap<Integer, Integer> lineNumbers = new TreeMap<>();
        lineNumbers.put(1, 10);
        lineNumbers.put(2, null);
        lineNumbers.put(3, 30);
        lineNumbers.put(0, 40);
        lineNumbers.put(4, -1);

        TestDecompiler.putLineNumbers(result, lineNumbers);

        assertEquals(Integer.valueOf(10), result.getLineNumbers().get(1));
        assertFalse(result.getLineNumbers().containsKey(2));
        assertFalse(result.getLineNumbers().containsKey(0));
        assertFalse(result.getLineNumbers().containsKey(4));
        assertEquals(Integer.valueOf(30), result.getLineNumbers().get(3));
        assertEquals(30, result.getMaxLineNumber());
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
