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

package com.heliosdecompiler.transformerapi.common;

import java.util.HashMap;
import java.util.Map;
import java.util.jar.Manifest;

import jd.core.DecompilationResult;

public abstract class AbstractResultSaver {

    private static final String UNEXPECTED = "Unexpected";

    private final DecompilationResult result;
    private final String targetClass;
    private boolean lineNumbers;

    private final Map<String, String> results = new HashMap<>();

    protected AbstractResultSaver(DecompilationResult result) {
        this(result, null);
    }

    protected AbstractResultSaver(DecompilationResult result, String targetClass) {
        this.result = result;
        this.targetClass = targetClass;
    }

    public Map<String, String> getResults() {
        return this.results;
    }

    public boolean hasLineRemapping() {
        return lineNumbers;
    }

    public void saveClassEntry(String path, String archiveName, String qualifiedName, String entryName, String content) {
        throw new IllegalArgumentException(UNEXPECTED);
    }

    public void saveFolder(String path) {
    }

    public void copyFile(String source, String path, String entryName) {
    }

    public void saveClassFile(String qualifiedName, String content, int[] mapping) {
        if (mapping != null && (targetClass == null || targetClass.equals(qualifiedName))) {
            int maxLineNumber = 0;
            for (int i = 0; i < mapping.length; i += 2) {
                int line = mapping[i + 1];
                int actualLine = mapping[i];
                if (line <= 0 || actualLine <= 0) {
                    continue;
                }
                lineNumbers = true;
                result.putLineNumber(line, actualLine);
                if (actualLine > maxLineNumber) {
                    maxLineNumber = actualLine;
                }
            }
            if (maxLineNumber > 0) {
                result.setMaxLineNumber(maxLineNumber);
            }
        }
        results.put(qualifiedName, content);
    }

    public void createArchive(String path, String archiveName, Manifest manifest) {
        // nothing to do
    }

    public void saveDirEntry(String path, String archiveName, String entryName) {
        throw new IllegalArgumentException(UNEXPECTED);
    }

    public void copyEntry(String source, String path, String archiveName, String entry) {
        throw new IllegalArgumentException(UNEXPECTED);
    }

    public void closeArchive(String path, String archiveName) {
        // nothing to do
    }

}
