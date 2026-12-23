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

package com.heliosdecompiler.transformerapi.decompilers.cfr;

import org.apache.commons.lang3.time.StopWatch;
import org.benf.cfr.reader.api.CfrDriver;
import org.benf.cfr.reader.util.CfrVersionInfo;
import org.benf.cfr.reader.util.getopt.OptionsImpl;

import com.heliosdecompiler.transformerapi.common.BytecodeSourceLinker;
import com.heliosdecompiler.transformerapi.common.Loader;
import com.heliosdecompiler.transformerapi.decompilers.Decompiler;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Scanner;
import jd.core.DecompilationResult;

/**
 * Provides a gateway to the CFR decompiler.
 */
public class CFRDecompiler extends Decompiler.AbstractDecompiler implements Decompiler<CFRSettings> {

    public CFRDecompiler(String name) {
        super(name);
    }

    @Override
    public DecompilationResult decompile(Loader loader, String internalName, CFRSettings settings) throws IOException {
        StopWatch stopWatch = StopWatch.createStarted();
        ClassStruct classStruct = readClassAndInnerClasses(loader, internalName);
        CFROutputStreamFactory sink = new CFROutputStreamFactory();
        String entryPath = internalName + ".class";
        // Tracking is needed for metadata even if the caller does not want visible comments.
        boolean showLineNumbers = Boolean.parseBoolean(settings.getSettings().get("trackbytecodeloc"));
        Map<String, String> trackingSettings = new HashMap<>(settings.getSettings());
        trackingSettings.put("trackbytecodeloc", "true");
        OptionsImpl options = new OptionsImpl(trackingSettings);
        CfrDriver driver = new CfrDriver.Builder()
            .withBuiltOptions(options)
            .withClassFileSource(new CFRDataSource(loader, loader.load(internalName), entryPath, options))
            .withOutputSink(sink)
            .build();
        driver.analyse(Arrays.asList(entryPath));
        String resultCode = sink.getGeneratedSource();
        Map<Integer, Integer> lineMapping = sink.getLineMapping();
        if (showLineNumbers && lineMapping.values().stream().anyMatch(line -> line != null && line > 0)) {
            resultCode = addLineNumber(resultCode, lineMapping);
        }
        DecompilationResult decompilationResult = new DecompilationResult();
        decompilationResult.setDecompiledOutput(resultCode);
        putLineNumbers(decompilationResult, lineMapping);
        // CFR emits text only, so link metadata is reconstructed from the source after decompilation.
        BytecodeSourceLinker.link(decompilationResult, resultCode, classStruct.fullClassName(), classStruct.importantData());
        time = stopWatch.getTime();
        return decompilationResult;
    }

    private static String addLineNumber(String src, Map<Integer, Integer> lineMapping) {
        int maxLineNumber = 0;
        for (Integer value : lineMapping.values()) {
            if (value != null && value > maxLineNumber) {
                maxLineNumber = value;
            }
        }

        int numberWidth = Math.max(2, String.valueOf(maxLineNumber).length());
        String formatStr = "/* %" + numberWidth + "d */ ";
        String emptyStr = " ".repeat(numberWidth + 7);

        StringBuilder sb = new StringBuilder();

        int index = 0;
        try (Scanner sc = new Scanner(src)) {
            while (sc.hasNextLine()) {
                String line = sc.nextLine();
                Integer srcLineNumber = lineMapping.get(index + 1);
                if (srcLineNumber != null && srcLineNumber > 0) {
                    sb.append(String.format(formatStr, srcLineNumber));
                } else {
                    sb.append(emptyStr);
                }
                sb.append(line).append("\n");
                index++;
            }
        }
        return sb.toString();
    }

    @Override
    public long getDecompilationTime() {
        return time;
    }

    @Override
    public String getDecompilerVersion() {
        return CfrVersionInfo.VERSION_INFO;
    }

    @Override
    public CFRSettings defaultSettings() {
        return new CFRSettings(CFRSettings.defaults());
    }

    @Override
    public CFRSettings lineNumberSettings() {
        return new CFRSettings(CFRSettings.lineNumbers());
    }

    @Override
    public boolean supportsRealignment() {
        return false;
    }
}
