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
package com.heliosdecompiler.transformerapi;

import org.apache.commons.io.IOUtils;
import org.jd.core.v1.loader.ClassPathLoader;
import org.jd.core.v1.util.ZipLoader;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers;
import com.heliosdecompiler.transformerapi.common.Loader;
import com.heliosdecompiler.transformerapi.decompilers.Decompiler;
import com.heliosdecompiler.transformerapi.decompilers.cfr.CFRSettings;
import com.heliosdecompiler.transformerapi.decompilers.fernflower.FernflowerSettings;
import com.heliosdecompiler.transformerapi.decompilers.jadx.MapJadxArgs;
import com.heliosdecompiler.transformerapi.decompilers.jd.JDSettings;
import com.heliosdecompiler.transformerapi.decompilers.procyon.MapDecompilerSettings;
import com.heliosdecompiler.transformerapi.decompilers.vineflower.VineflowerSettings;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.Collections;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers.CFR;
import static com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers.ENGINE_CFR;
import static com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers.ENGINE_FERNFLOWER;
import static com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers.ENGINE_JADX;
import static com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers.ENGINE_JD_CORE;
import static com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers.ENGINE_JD_CORE_V0;
import static com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers.ENGINE_JD_CORE_V1;
import static com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers.ENGINE_PROCYON;
import static com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers.ENGINE_VINEFLOWER;
import static com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers.FERNFLOWER;
import static com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers.JADX;
import static com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers.JD_CORE_V0;
import static com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers.JD_CORE_V1;
import static com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers.PROCYON;
import static com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers.VINEFLOWER;
import static com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers.valueOf;
import static org.junit.jupiter.api.Assertions.assertEquals;

import jd.core.DecompilationResult;

public class StandardTransformersTest {

    private static final String COMPACT_CLASS = "test/TestCompact";
    private static final String COMPACT_ARCHIVE = "/test-compact-expand-inline.jar";
    private static final String ROOT_CLASS = "com/heliosdecompiler/transformerapi/TestCompact";

    @TempDir
    static Path legacyRoot;

    @BeforeAll
    static void unpackLegacyRootFixture() throws IOException {
        Path root = legacyRoot;
        String prefix = "BOOT-INF/classes/";
        try (JarFile archive = new JarFile("src/test/resources/test-boot-inf-classes.jar")) {
            Enumeration<JarEntry> entries = archive.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (!entry.isDirectory() && entry.getName().startsWith(prefix)) {
                    extractFixtureEntry(archive, entry, root, prefix);
                }
            }
        }
    }

    private static void extractFixtureEntry(JarFile archive, JarEntry entry, Path root,
            String prefix) throws IOException {
        Path destination = root.resolve(entry.getName().substring(prefix.length())).normalize();
        if (!destination.startsWith(root)) {
            throw new IOException("Invalid fixture entry: " + entry.getName());
        }
        Files.createDirectories(destination.getParent());
        try (InputStream input = archive.getInputStream(entry)) {
            Files.copy(input, destination);
        }
    }

    @Test
    void testNormalizeLineEndings() {
        assertEquals("first\n\nsecond\nlast \t", normalizeLineEndings("first \t\r\n \t\nsecond\nlast \t"));
        assertEquals("first \rsecond\u00a0\n", normalizeLineEndings("first \rsecond\u00a0\r\n"));
        assertEquals("\r\n", normalizeLineEndings("\r\r\n"));
        assertEquals("", normalizeLineEndings(""));
        assertEquals(" \t", normalizeLineEndings(" \t"));
        assertEquals("first\n" + "\t".repeat(100_000),
                normalizeLineEndings("first" + " ".repeat(100_000) + "\r\n" + "\t".repeat(100_000)));
    }

    @Test
    void testValueOf() {
        assertEquals(VINEFLOWER, valueOf(""));
        assertEquals(VINEFLOWER, valueOf(ENGINE_VINEFLOWER));
        assertEquals(FERNFLOWER, valueOf(ENGINE_FERNFLOWER));
        assertEquals(JD_CORE_V0, valueOf(ENGINE_JD_CORE_V0));
        assertEquals(JD_CORE_V1, valueOf(ENGINE_JD_CORE_V1));
        assertEquals(JD_CORE_V1, valueOf(ENGINE_JD_CORE));
        assertEquals(CFR, valueOf(ENGINE_CFR));
        assertEquals(PROCYON, valueOf(ENGINE_PROCYON));
        assertEquals(JADX, valueOf(ENGINE_JADX));
    }

    @Test
    void testGetDefault() {
        assertEquals(VINEFLOWER, Decompilers.getDefault());
    }

    private record DecompilerCase(
            String fixtureName,
            String engineName,
            Decompiler<?> decompiler,
            Supplier<Map<String, String>> defaults,
            Supplier<Map<String, String>> lineNumbers,
            Supplier<Map<String, String>> classPathSettings) {

        String compactFixture(String suffix) {
            return "/TestCompact" + fixtureName + suffix + ".txt";
        }

        String throwableFixture() {
            return "/TestThrowable" + fixtureName + ".txt";
        }
    }

    static Stream<Arguments> decompilerCases() {
        return Stream.of(
            Arguments.argumentSet(ENGINE_CFR, new DecompilerCase(
                "CFR", ENGINE_CFR, CFR,
                CFRSettings::defaults, CFRSettings::lineNumbers, CFRSettings::defaults)),

            Arguments.argumentSet(ENGINE_PROCYON, new DecompilerCase(
                "Procyon", ENGINE_PROCYON, PROCYON,
                MapDecompilerSettings::defaults, MapDecompilerSettings::lineNumbers, MapDecompilerSettings::defaults)),

            Arguments.argumentSet(ENGINE_JADX, new DecompilerCase(
                "JADX", ENGINE_JADX, JADX,
                MapJadxArgs::defaults, MapJadxArgs::lineNumbers, Collections::emptyMap)),

            Arguments.argumentSet(ENGINE_FERNFLOWER, new DecompilerCase(
                "Fernflower", ENGINE_FERNFLOWER, FERNFLOWER,
                Collections::emptyMap, FernflowerSettings::lineNumbers, Collections::emptyMap)),

            Arguments.argumentSet(ENGINE_VINEFLOWER, new DecompilerCase(
                "Vineflower", ENGINE_VINEFLOWER, VINEFLOWER,
                Collections::emptyMap, VineflowerSettings::lineNumbers, Collections::emptyMap)),

            Arguments.argumentSet(ENGINE_JD_CORE_V0, new DecompilerCase(
                "JDCoreV0", ENGINE_JD_CORE_V0, JD_CORE_V0,
                JDSettings::defaults, JDSettings::lineNumbers, JDSettings::defaults)),

            Arguments.argumentSet(ENGINE_JD_CORE_V1, new DecompilerCase(
                "JDCoreV1", ENGINE_JD_CORE_V1, JD_CORE_V1,
                JDSettings::defaults, JDSettings::lineNumbers, JDSettings::defaults))
        );
    }

    @ParameterizedTest(name = "{argumentSetName}")
    @MethodSource("decompilerCases")
    void testDecompile(DecompilerCase decompiler) throws Exception {
        testDecompile(decompiler.compactFixture(""), decompiler.engineName(),
            decompiler.defaults().get(), COMPACT_CLASS, COMPACT_ARCHIVE);
    }

    @ParameterizedTest(name = "{argumentSetName}")
    @MethodSource("decompilerCases")
    void testDecompileWithLineNumbers(DecompilerCase decompiler) throws Exception {
        testDecompile(decompiler.compactFixture("WithLineNumbers"), decompiler.engineName(),
            decompiler.lineNumbers().get(), COMPACT_CLASS, COMPACT_ARCHIVE);
    }

    @ParameterizedTest(name = "{argumentSetName}")
    @MethodSource("decompilerCases")
    void testDecompileBootInf(DecompilerCase decompiler) throws Exception {
        testDecompile(decompiler.compactFixture("FromRootLocation"), decompiler.engineName(),
            decompiler.lineNumbers().get(), "BOOT-INF/classes/" + ROOT_CLASS, "/test-boot-inf-classes.jar");
    }

    @ParameterizedTest(name = "{argumentSetName}")
    @MethodSource("decompilerCases")
    void testDecompileWebInf(DecompilerCase decompiler) throws Exception {
        testDecompile(decompiler.compactFixture("FromRootLocation"), decompiler.engineName(),
            decompiler.lineNumbers().get(), "WEB-INF/classes/" + ROOT_CLASS, "/test-web-inf-classes.jar");
    }

    @ParameterizedTest(name = "{argumentSetName}")
    @MethodSource("decompilerCases")
    void testDecompileFromArchive(DecompilerCase decompiler) throws Exception {
        testDecompileFromArchive(decompiler.compactFixture("WithLineNumbers"), decompiler.decompiler());
    }

    @ParameterizedTest(name = "{argumentSetName}")
    @MethodSource("decompilerCases")
    void testDecompileFromRootLocation(DecompilerCase decompiler) throws Exception {
        testDecompileFromRootLocation(decompiler.compactFixture("FromRootLocation"), decompiler.decompiler());
    }

    @ParameterizedTest(name = "{argumentSetName}")
    @MethodSource("decompilerCases")
    void testDecompileFromClassPath(DecompilerCase decompiler) throws Exception {
        testDecompileFromClassPath(decompiler.throwableFixture(), decompiler.engineName(),
            decompiler.classPathSettings().get());
    }

    @Test
    void testDecompileProcyonByteCode() throws Exception {
        testDecompile("/TestCompactProcyonByteCode.txt", ENGINE_PROCYON,
            MapDecompilerSettings.byteCodeSettings(), COMPACT_CLASS, COMPACT_ARCHIVE);
    }

    private void testDecompile(String path, String engineName, Map<String, String> preferences, String internalName, String jarPath)
            throws IOException, IllegalAccessException, InvocationTargetException, URISyntaxException {
        URI resource = getClass().getResource(jarPath).toURI();
        ZipLoader zipLoader = new ZipLoader(resource.toURL().openStream());
        Loader loader = new Loader(zipLoader::canLoad, zipLoader::load, resource);
        DecompilationResult result = StandardTransformers.decompile(loader, internalName, preferences, engineName);
        assertEqualsIgnoreEOL(getResourceAsString(path), result.getDecompiledOutput());
    }
    
    private void testDecompileFromArchive(String path, Decompiler<?> decompiler)
            throws IOException, IllegalAccessException, InvocationTargetException {
        String archivePath = "src/test/resources/test-compact-expand-inline.jar";
        String pkg = "test";
        String className = "TestCompact.class";
        DecompilationResult result = decompiler.decompileFromArchive(archivePath, pkg, className);
        assertEqualsIgnoreEOL(getResourceAsString(path), result.getDecompiledOutput());
    }
    
    private void testDecompileFromRootLocation(String path, Decompiler<?> decompiler)
            throws IOException, IllegalAccessException, InvocationTargetException {
        String rootLocation = legacyRoot.toString();
        String pkg = "com/heliosdecompiler/transformerapi";
        String className = "TestCompact.class";
        DecompilationResult result = decompiler.decompile(rootLocation, pkg, className);
        assertEqualsIgnoreEOL(getResourceAsString(path), result.getDecompiledOutput());
    }
    
    private void testDecompileFromClassPath(String path, String engineName, Map<String, String> preferences)
            throws IOException, IllegalAccessException, InvocationTargetException {
        ClassPathLoader classPathLoader = new ClassPathLoader();
        Loader loader = new Loader(classPathLoader::canLoad, classPathLoader::load);
        String internalName = "java/lang/Throwable";
        DecompilationResult result = StandardTransformers.decompile(loader, internalName, preferences, engineName);
        assertEqualsIgnoreEOL(getResourceAsString(path), result.getDecompiledOutput());
    }

    private void assertEqualsIgnoreEOL(String expected, String actual) {
        assertEquals(normalizeLineEndings(expected), normalizeLineEndings(actual));
    }

    private static String normalizeLineEndings(String value) {
        StringBuilder normalized = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character == '\n') {
                trimBeforeLineFeed(normalized);
            }
            normalized.append(character);
        }
        return normalized.toString();
    }

    private static void trimBeforeLineFeed(StringBuilder normalized) {
        int end = normalized.length();
        if (end > 0 && normalized.charAt(end - 1) == '\r') {
            end--;
        }
        while (end > 0 && isHorizontalWhitespace(normalized.charAt(end - 1))) {
            end--;
        }
        normalized.setLength(end);
    }

    private static boolean isHorizontalWhitespace(char character) {
        return character == ' ' || character == '\t';
    }

    private String getResourceAsString(String path) throws IOException {
        return IOUtils.toString(getClass().getResource(path), StandardCharsets.UTF_8);
    }
}
