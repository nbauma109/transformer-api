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
import java.util.TreeMap;

import jd.core.DecompilationResult;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DecompilerLineNumbersTest {

    private static final String ROOT_LOCATION = "target/test-classes";
    private static final String PACKAGE_NAME = "com/heliosdecompiler/transformerapi";
    private static final String CLASS_NAME = "TestCompact.class";
    private static final String INTERNAL_NAME = "test/TestCompact";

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

        assertProvidesLineNumbers(StandardTransformers.decompile(loader, INTERNAL_NAME, CFRSettings.defaults(), Decompilers.ENGINE_CFR));
        assertProvidesLineNumbers(StandardTransformers.decompile(loader, INTERNAL_NAME, FernflowerSettings.defaults(), Decompilers.ENGINE_FERNFLOWER));
        assertProvidesLineNumbers(StandardTransformers.decompile(loader, INTERNAL_NAME, VineflowerSettings.defaults(), Decompilers.ENGINE_VINEFLOWER));
        assertProvidesLineNumbers(StandardTransformers.decompile(loader, INTERNAL_NAME, JDSettings.defaults(), Decompilers.ENGINE_JD_CORE_V0));
        assertProvidesLineNumbers(StandardTransformers.decompile(loader, INTERNAL_NAME, JDSettings.defaults(), Decompilers.ENGINE_JD_CORE_V1));
        assertProvidesLineNumbers(StandardTransformers.decompile(loader, INTERNAL_NAME, MapDecompilerSettings.defaults(), Decompilers.ENGINE_PROCYON));
        assertProvidesLineNumbers(StandardTransformers.decompile(loader, INTERNAL_NAME, MapJadxArgs.defaults(), Decompilers.ENGINE_JADX));
    }

    @Test
    void testPutLineNumbersIgnoresNullSourceLines() {
        DecompilationResult result = new DecompilationResult();
        TreeMap<Integer, Integer> lineNumbers = new TreeMap<>();
        lineNumbers.put(1, 10);
        lineNumbers.put(2, null);
        lineNumbers.put(3, 30);

        TestDecompiler.putLineNumbers(result, lineNumbers);

        assertEquals(Integer.valueOf(10), result.getLineNumbers().get(1));
        assertFalse(result.getLineNumbers().containsKey(2));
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
