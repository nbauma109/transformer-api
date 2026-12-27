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
package com.heliosdecompiler.transformerapi.decompilers.jd;

import org.jd.core.v1.parser.ParseException;
import org.jd.core.v1.service.converter.classfiletojavasyntax.util.ExceptionUtil;
import org.jd.core.v1.util.MethodPatcher;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jd.core.DecompilationResult;

import static jd.core.preferences.Preferences.REALIGN_LINE_NUMBERS;
import static jd.core.preferences.Preferences.WRITE_LINE_NUMBERS;

/** Runs {@link MethodPatcher} on the outputs of the two JD-Core decompilers. */
final class MethodPatching {

    /** The line number which heads a line of a source written with line numbers. */
    private static final Pattern MARGIN = Pattern.compile("^/\\* *+(\\d++) *+\\*/");

    @FunctionalInterface
    interface Decompilation {
        DecompilationResult decompile(Map<String, String> options) throws IOException;
    }

    private MethodPatching() {
    }

    /**
     * @param result   the decompilation to patch
     * @param options  the options which {@code result} was decompiled with
     * @param fallback the decompiler run by {@code other}
     * @param same     the decompiler which produced {@code result}
     * @param other    the decompiler which provides the methods that {@code result} is missing
     * @return the patched decompilation, or {@code result} if no method of it could be patched
     */
    static DecompilationResult patch(DecompilationResult result, Map<String, String> options, MethodPatcher.Fallback fallback,
            Decompilation same, Decompilation other) {
        String output = result.getDecompiledOutput();
        if (!output.contains(MethodPatcher.BYTE_CODE) && !output.contains(MethodPatcher.DECOMPILATION_FAILED_AT_LINE)) {
            return result;
        }
        boolean realign = Boolean.parseBoolean(options.get(REALIGN_LINE_NUMBERS));
        boolean write = Boolean.parseBoolean(options.get(WRITE_LINE_NUMBERS));
        // the patcher lays out its result from the line numbers of both sources
        Map<String, String> numbered = new HashMap<>(options);
        numbered.put(WRITE_LINE_NUMBERS, Boolean.TRUE.toString());
        try {
            String source = write ? output : same.decompile(numbered).getDecompiledOutput();
            String fallbackSource = other.decompile(numbered).getDecompiledOutput();
            String patched = MethodPatcher.patchCode(source, fallbackSource, fallback, realign, true);
            if (!patched.contains(fallback.comment())) {
                return result;
            }
            DecompilationResult patchedResult = new DecompilationResult();
            patchedResult.setDecompiledOutput(write ? patched
                    : MethodPatcher.patchCode(source, fallbackSource, fallback, realign, false));
            putLineNumbers(patchedResult, patched);
            return patchedResult;
        } catch (IOException | ParseException | RuntimeException e) {
            // the lexical errors of the parser are unchecked; in all cases, what was decompiled is still worth showing
            assert ExceptionUtil.printStackTrace(e);
            return result;
        }
    }

    private static void putLineNumbers(DecompilationResult result, String numberedSource) {
        String[] lines = numberedSource.split("\n");
        int maxLineNumber = 0;
        for (int i = 0; i < lines.length; i++) {
            Matcher margin = MARGIN.matcher(lines[i]);
            if (margin.lookingAt()) {
                int lineNumber = Integer.parseInt(margin.group(1));
                if (lineNumber > 0) {
                    result.putLineNumber(i + 1, lineNumber);
                    maxLineNumber = Math.max(maxLineNumber, lineNumber);
                }
            }
        }
        result.setMaxLineNumber(maxLineNumber);
    }
}
