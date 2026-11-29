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
import org.junit.jupiter.api.Test;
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
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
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

    @Test
    public void testValueOf() {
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
    public void testGetDefault() {
        assertEquals(VINEFLOWER, Decompilers.getDefault());
    }

    @ParameterizedTest(name = "{argumentSetName}")
    @MethodSource("testDecompileCases")
    void testDecompileCases(String path, String engineName, Map<String, String> preferences, String internalName, String jarPath) throws Exception {
        testDecompile(path, engineName, preferences, internalName, jarPath);
    }

    static Stream<Arguments> testDecompileCases() {
        return Stream.of(
            Arguments.argumentSet("testDecompileCFR", "/TestCompactCFR.txt", ENGINE_CFR, CFRSettings.defaults(), "test/TestCompact", "/test-compact-expand-inline.jar"),
            Arguments.argumentSet("testDecompileCFRBootInf", "/TestCompactCFRFromRootLocation.txt", ENGINE_CFR, CFRSettings.lineNumbers(), "BOOT-INF/classes/com/heliosdecompiler/transformerapi/TestCompact", "/test-boot-inf-classes.jar"),
            Arguments.argumentSet("testDecompileCFRWebInf", "/TestCompactCFRFromRootLocation.txt", ENGINE_CFR, CFRSettings.lineNumbers(), "WEB-INF/classes/com/heliosdecompiler/transformerapi/TestCompact", "/test-web-inf-classes.jar"),
            Arguments.argumentSet("testDecompileCFRWithLineNumbers", "/TestCompactCFRWithLineNumbers.txt", ENGINE_CFR, CFRSettings.lineNumbers(), "test/TestCompact", "/test-compact-expand-inline.jar"),
            Arguments.argumentSet("testDecompileProcyon", "/TestCompactProcyon.txt", ENGINE_PROCYON, MapDecompilerSettings.defaults(), "test/TestCompact", "/test-compact-expand-inline.jar"),
            Arguments.argumentSet("testDecompileProcyonBootInf", "/TestCompactProcyonFromRootLocation.txt", ENGINE_PROCYON, MapDecompilerSettings.lineNumbers(), "BOOT-INF/classes/com/heliosdecompiler/transformerapi/TestCompact", "/test-boot-inf-classes.jar"),
            Arguments.argumentSet("testDecompileProcyonWebInf", "/TestCompactProcyonFromRootLocation.txt", ENGINE_PROCYON, MapDecompilerSettings.lineNumbers(), "WEB-INF/classes/com/heliosdecompiler/transformerapi/TestCompact", "/test-web-inf-classes.jar"),
            Arguments.argumentSet("testDecompileProcyonWithLineNumbers", "/TestCompactProcyonWithLineNumbers.txt", ENGINE_PROCYON, MapDecompilerSettings.lineNumbers(), "test/TestCompact", "/test-compact-expand-inline.jar"),
            Arguments.argumentSet("testDecompileProcyonByteCode", "/TestCompactProcyonByteCode.txt", ENGINE_PROCYON, MapDecompilerSettings.byteCodeSettings(), "test/TestCompact", "/test-compact-expand-inline.jar"),
            Arguments.argumentSet("testDecompileJADX", "/TestCompactJADX.txt", ENGINE_JADX, MapJadxArgs.defaults(), "test/TestCompact", "/test-compact-expand-inline.jar"),
            Arguments.argumentSet("testDecompileJADXBootInf", "/TestCompactJADXFromRootLocation.txt", ENGINE_JADX, MapJadxArgs.lineNumbers(), "BOOT-INF/classes/com/heliosdecompiler/transformerapi/TestCompact", "/test-boot-inf-classes.jar"),
            Arguments.argumentSet("testDecompileJADXWebInf", "/TestCompactJADXFromRootLocation.txt", ENGINE_JADX, MapJadxArgs.lineNumbers(), "WEB-INF/classes/com/heliosdecompiler/transformerapi/TestCompact", "/test-web-inf-classes.jar"),
            Arguments.argumentSet("testDecompileJADXWithLineNumbers", "/TestCompactJADXWithLineNumbers.txt", ENGINE_JADX, MapJadxArgs.lineNumbers(), "test/TestCompact", "/test-compact-expand-inline.jar"),
            Arguments.argumentSet("testDecompileFernflower", "/TestCompactFernflower.txt", ENGINE_FERNFLOWER, Collections.emptyMap(), "test/TestCompact", "/test-compact-expand-inline.jar"),
            Arguments.argumentSet("testDecompileFernflowerBootInf", "/TestCompactFernflowerFromRootLocation.txt", ENGINE_FERNFLOWER, FernflowerSettings.lineNumbers(), "BOOT-INF/classes/com/heliosdecompiler/transformerapi/TestCompact", "/test-boot-inf-classes.jar"),
            Arguments.argumentSet("testDecompileFernflowerWebInf", "/TestCompactFernflowerFromRootLocation.txt", ENGINE_FERNFLOWER, FernflowerSettings.lineNumbers(), "WEB-INF/classes/com/heliosdecompiler/transformerapi/TestCompact", "/test-web-inf-classes.jar"),
            Arguments.argumentSet("testDecompileFernflowerWithLineNumbers", "/TestCompactFernflowerWithLineNumbers.txt", ENGINE_FERNFLOWER, FernflowerSettings.lineNumbers(), "test/TestCompact", "/test-compact-expand-inline.jar"),
            Arguments.argumentSet("testDecompileVineflower", "/TestCompactVineflower.txt", ENGINE_VINEFLOWER, Collections.emptyMap(), "test/TestCompact", "/test-compact-expand-inline.jar"),
            Arguments.argumentSet("testDecompileVineflowerBootInf", "/TestCompactVineflowerFromRootLocation.txt", ENGINE_VINEFLOWER, VineflowerSettings.lineNumbers(), "BOOT-INF/classes/com/heliosdecompiler/transformerapi/TestCompact", "/test-boot-inf-classes.jar"),
            Arguments.argumentSet("testDecompileVineflowerWebInf", "/TestCompactVineflowerFromRootLocation.txt", ENGINE_VINEFLOWER, VineflowerSettings.lineNumbers(), "WEB-INF/classes/com/heliosdecompiler/transformerapi/TestCompact", "/test-web-inf-classes.jar"),
            Arguments.argumentSet("testDecompileVineflowerWithLineNumbers", "/TestCompactVineflowerWithLineNumbers.txt", ENGINE_VINEFLOWER, VineflowerSettings.lineNumbers(), "test/TestCompact", "/test-compact-expand-inline.jar"),
            Arguments.argumentSet("testDecompileJDCoreV0", "/TestCompactJDCoreV0.txt", ENGINE_JD_CORE_V0, JDSettings.defaults(), "test/TestCompact", "/test-compact-expand-inline.jar"),
            Arguments.argumentSet("testDecompileJDCoreV0BootInf", "/TestCompactJDCoreV0FromRootLocation.txt", ENGINE_JD_CORE_V0, JDSettings.lineNumbers(), "BOOT-INF/classes/com/heliosdecompiler/transformerapi/TestCompact", "/test-boot-inf-classes.jar"),
            Arguments.argumentSet("testDecompileJDCoreV0WebInf", "/TestCompactJDCoreV0FromRootLocation.txt", ENGINE_JD_CORE_V0, JDSettings.lineNumbers(), "WEB-INF/classes/com/heliosdecompiler/transformerapi/TestCompact", "/test-web-inf-classes.jar"),
            Arguments.argumentSet("testDecompileJDCoreV0WithLineNumbers", "/TestCompactJDCoreV0WithLineNumbers.txt", ENGINE_JD_CORE_V0, JDSettings.lineNumbers(), "test/TestCompact", "/test-compact-expand-inline.jar"),
            Arguments.argumentSet("testDecompileJDCoreV1", "/TestCompactJDCoreV1.txt", ENGINE_JD_CORE_V1, JDSettings.defaults(), "test/TestCompact", "/test-compact-expand-inline.jar"),
            Arguments.argumentSet("testDecompileJDCoreV1BootInf", "/TestCompactJDCoreV1FromRootLocation.txt", ENGINE_JD_CORE_V1, JDSettings.lineNumbers(), "BOOT-INF/classes/com/heliosdecompiler/transformerapi/TestCompact", "/test-boot-inf-classes.jar"),
            Arguments.argumentSet("testDecompileJDCoreV1WebInf", "/TestCompactJDCoreV1FromRootLocation.txt", ENGINE_JD_CORE_V1, JDSettings.lineNumbers(), "WEB-INF/classes/com/heliosdecompiler/transformerapi/TestCompact", "/test-web-inf-classes.jar"),
            Arguments.argumentSet("testDecompileJDCoreV1WithLineNumbers", "/TestCompactJDCoreV1WithLineNumbers.txt", ENGINE_JD_CORE_V1, JDSettings.lineNumbers(), "test/TestCompact", "/test-compact-expand-inline.jar")
        );
    }

    @ParameterizedTest(name = "{argumentSetName}")
    @MethodSource("testArchiveCases")
    void testArchiveCases(String path, Decompiler<?> decompiler) throws Exception {
        testDecompileFromArchive(path, decompiler);
    }

    static Stream<Arguments> testArchiveCases() {
        return Stream.of(
            Arguments.argumentSet("testDecompileCFRFromArchive", "/TestCompactCFRWithLineNumbers.txt", CFR),
            Arguments.argumentSet("testDecompileProcyonFromArchive", "/TestCompactProcyonWithLineNumbers.txt", PROCYON),
            Arguments.argumentSet("testDecompileJADXFromArchive", "/TestCompactJADXWithLineNumbers.txt", JADX),
            Arguments.argumentSet("testDecompileFernflowerFromArchive", "/TestCompactFernflowerWithLineNumbers.txt", FERNFLOWER),
            Arguments.argumentSet("testDecompileVineflowerFromArchive", "/TestCompactVineflowerWithLineNumbers.txt", VINEFLOWER),
            Arguments.argumentSet("testDecompileJDCoreV0FromArchive", "/TestCompactJDCoreV0WithLineNumbers.txt", JD_CORE_V0),
            Arguments.argumentSet("testDecompileJDCoreV1FromArchive", "/TestCompactJDCoreV1WithLineNumbers.txt", JD_CORE_V1)
        );
    }

    @ParameterizedTest(name = "{argumentSetName}")
    @MethodSource("testRootLocationCases")
    void testRootLocationCases(String path, Decompiler<?> decompiler) throws Exception {
        testDecompileFromRootLocation(path, decompiler);
    }

    static Stream<Arguments> testRootLocationCases() {
        return Stream.of(
            Arguments.argumentSet("testDecompileCFRFromRootLocation", "/TestCompactCFRFromRootLocation.txt", CFR),
            Arguments.argumentSet("testDecompileProcyonFromRootLocation", "/TestCompactProcyonFromRootLocation.txt", PROCYON),
            Arguments.argumentSet("testDecompileJADXFromRootLocation", "/TestCompactJADXFromRootLocation.txt", JADX),
            Arguments.argumentSet("testDecompileFernflowerFromRootLocation", "/TestCompactFernflowerFromRootLocation.txt", FERNFLOWER),
            Arguments.argumentSet("testDecompileVineflowerFromRootLocation", "/TestCompactVineflowerFromRootLocation.txt", VINEFLOWER),
            Arguments.argumentSet("testDecompileJDCoreV0FromRootLocation", "/TestCompactJDCoreV0FromRootLocation.txt", JD_CORE_V0),
            Arguments.argumentSet("testDecompileJDCoreV1FromRootLocation", "/TestCompactJDCoreV1FromRootLocation.txt", JD_CORE_V1)
        );
    }

    @ParameterizedTest(name = "{argumentSetName}")
    @MethodSource("testClassPathCases")
    void testClassPathCases(String path, String engineName, Map<String, String> preferences) throws Exception {
        testDecompileFromClassPath(path, engineName, preferences);
    }

    static Stream<Arguments> testClassPathCases() {
        return Stream.of(
            Arguments.argumentSet("testDecompileCFRFromClassPath", "/TestThrowableCFR.txt", ENGINE_CFR, CFRSettings.defaults()),
            Arguments.argumentSet("testDecompileProcyonFromClassPath", "/TestThrowableProcyon.txt", ENGINE_PROCYON, MapDecompilerSettings.defaults()),
            Arguments.argumentSet("testDecompileJADXFromClassPath", "/TestThrowableJADX.txt", ENGINE_JADX, Collections.emptyMap()),
            Arguments.argumentSet("testDecompileFernflowerFromClassPath", "/TestThrowableFernflower.txt", ENGINE_FERNFLOWER, Collections.emptyMap()),
            Arguments.argumentSet("testDecompileVineflowerFromClassPath", "/TestThrowableVineflower.txt", ENGINE_VINEFLOWER, Collections.emptyMap()),
            Arguments.argumentSet("testDecompileJDCoreV0FromClassPath", "/TestThrowableJDCoreV0.txt", ENGINE_JD_CORE_V0, JDSettings.defaults()),
            Arguments.argumentSet("testDecompileJDCoreV1FromClassPath", "/TestThrowableJDCoreV1.txt", ENGINE_JD_CORE_V1, JDSettings.defaults())
        );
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
        String rootLocation = "target/test-classes";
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
        assertEquals(expected.replaceAll("\s*\r?\n", "\n"), actual.replaceAll("\s*\r?\n", "\n"));
    }

    private String getResourceAsString(String path) throws IOException {
        return IOUtils.toString(getClass().getResource(path), StandardCharsets.UTF_8);
    }
}
