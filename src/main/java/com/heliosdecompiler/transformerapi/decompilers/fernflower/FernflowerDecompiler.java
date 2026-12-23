/*
 * © 2017 Sam Sun (@samczsun)
 * © 2022-2026 Nicolas Baumann (@nbauma109)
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

package com.heliosdecompiler.transformerapi.decompilers.fernflower;

import org.apache.commons.lang3.time.StopWatch;
import org.jetbrains.java.decompiler.main.DecompilerContext;
import org.jetbrains.java.decompiler.main.Fernflower;
import org.jetbrains.java.decompiler.main.extern.IBytecodeProvider;
import org.jetbrains.java.decompiler.main.extern.IFernflowerPreferences;
import org.jetbrains.java.decompiler.struct.StructContext;

import com.heliosdecompiler.transformerapi.common.BytecodeSourceLinker;
import com.heliosdecompiler.transformerapi.common.Loader;
import com.heliosdecompiler.transformerapi.decompilers.Decompiler;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import jd.core.DecompilationResult;

/**
 * Provides a gateway to the Fernflower decompiler.
 */
public class FernflowerDecompiler extends Decompiler.AbstractDecompiler implements Decompiler<FernflowerSettings> {

    public FernflowerDecompiler(String name) {
        super(name);
    }

    @Override
    public DecompilationResult decompile(Loader loader, String internalName, FernflowerSettings settings) throws IOException {
        StopWatch stopWatch = StopWatch.createStarted();
        DecompilationResult decompilationResult = new DecompilationResult();
        ClassStruct classStruct = readClassAndInnerClasses(loader, internalName);
        if (!classStruct.importantData().isEmpty()) {
            IBytecodeProvider provider = new FernflowerBytecodeProvider(classStruct.importantData());
            FernflowerResultSaver saver = new FernflowerResultSaver(decompilationResult, classStruct.fullClassName());
            // Bytecode source mapping does not require dumping original line numbers into the source.
            Map<String, Object> mappingSettings = new HashMap<>(settings.getSettings());
            mappingSettings.put(IFernflowerPreferences.BYTECODE_SOURCE_MAPPING, "1");
            Fernflower baseDecompiler = new Fernflower(provider, saver, mappingSettings, new FernflowerLogger());
            StructContext context;
            try {
                context = DecompilerContext.getStructContext();
                for (Map.Entry<String, byte[]> ent : classStruct.importantData().entrySet()) {
                    context.addSpace(new File(ent.getKey() + ".class"), true);
                }
                baseDecompiler.decompileContext();
            } catch (Exception t) {
                DecompilerContext.getLogger().writeMessage("Error while decompiling", t);
            } finally {
                baseDecompiler.clearContext();
            }
            String key = classStruct.fullClassName();
            String source = saver.getResults().get(key);
            decompilationResult.setDecompiledOutput(source);
            // Fernflower does not expose token callbacks, so links are synthesized from source and bytecode.
            BytecodeSourceLinker.link(decompilationResult, source, key, classStruct.importantData());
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
        return getAllManifestAttributes().getValue("fernflower-version");
    }

    @Override
    public FernflowerSettings defaultSettings() {
        return new FernflowerSettings(FernflowerSettings.defaults());
    }

    @Override
    public FernflowerSettings lineNumberSettings() {
        return new FernflowerSettings(FernflowerSettings.lineNumbers());
    }

    @Override
    public boolean supportsRealignment() {
        return false;
    }
}
