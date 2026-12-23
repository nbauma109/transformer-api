/*
 * © 2017 Sam Sun (@samczsun)
 * © 2022-2026 Nicolas Baumann (@nbauma109)
 * © 2025 sschr15 (@sschr15)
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

package com.heliosdecompiler.transformerapi.decompilers.vineflower;

import org.apache.commons.lang3.time.StopWatch;
import org.vineflower.java.decompiler.main.DecompilerContext;
import org.vineflower.java.decompiler.main.Fernflower;
import org.vineflower.java.decompiler.main.extern.IFernflowerPreferences;
import org.vineflower.java.decompiler.main.extern.TextTokenVisitor;

import com.heliosdecompiler.transformerapi.common.Loader;
import com.heliosdecompiler.transformerapi.decompilers.Decompiler;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import jd.core.DecompilationResult;

/**
 * Provides a gateway to the Fernflower decompiler
 */
public class VineflowerDecompiler extends Decompiler.AbstractDecompiler implements Decompiler<VineflowerSettings> {

    public VineflowerDecompiler(String name) {
        super(name);
    }

    @Override
    public DecompilationResult decompile(Loader loader, String internalName, VineflowerSettings settings) throws IOException {
        StopWatch stopWatch = StopWatch.createStarted();
        DecompilationResult decompilationResult = new DecompilationResult();
        ClassStruct classStruct = readClassAndInnerClasses(loader, internalName);
        if (!classStruct.importantData().isEmpty()) {
            VineflowerResultSaver saver = new VineflowerResultSaver(decompilationResult, classStruct.fullClassName());
            // Bytecode source mapping does not require dumping original line numbers into the source.
            Map<String, Object> mappingSettings = new HashMap<>(settings.getSettings());
            mappingSettings.put(IFernflowerPreferences.BYTECODE_SOURCE_MAPPING, "1");
            Fernflower baseDecompiler = new Fernflower(saver, mappingSettings, new VineflowerLogger());
            if (!"1".equals(settings.getSettings().getOrDefault(IFernflowerPreferences.DUMP_ORIGINAL_LINES, "0"))) {
                TextTokenVisitor.addVisitor(next -> new VineflowerTokenConsumer(decompilationResult, classStruct.fullClassName(), next));
            }
            baseDecompiler.addSource(classStruct);
            baseDecompiler.addLibrary(loader);
            try {
                baseDecompiler.decompileContext();
            } catch (Exception t) {
                DecompilerContext.getLogger().writeMessage("Error while decompiling", t);
            } finally {
                baseDecompiler.clearContext();
            }
            String key = classStruct.fullClassName();
            String decompiledOutput = saver.getResults().get(key);
            decompilationResult.setDecompiledOutput(decompiledOutput);
        }
        time = stopWatch.getTime();
        return decompilationResult;
    }

    @Override
    public long getDecompilationTime() {
        return time;
    }

    @Override
    public String getDecompilerVersion() {
        return getAllManifestAttributes().getValue("vineflower-version");
    }

    @Override
    public VineflowerSettings defaultSettings() {
        return new VineflowerSettings();
    }

    @Override
    public VineflowerSettings lineNumberSettings() {
        return new VineflowerSettings(VineflowerSettings.lineNumbers());
    }

    @Override
    public boolean supportsRealignment() {
        return false;
    }
}
