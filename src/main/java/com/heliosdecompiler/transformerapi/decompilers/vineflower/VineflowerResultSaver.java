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

import org.vineflower.java.decompiler.main.extern.IResultSaver;

import com.heliosdecompiler.transformerapi.common.AbstractResultSaver;

import jd.core.DecompilationResult;

public class VineflowerResultSaver extends AbstractResultSaver implements IResultSaver {

    public VineflowerResultSaver(DecompilationResult result) {
        super(result);
    }

    public VineflowerResultSaver(jd.core.DecompilationResult result, String targetClass) {
        super(result, targetClass);
    }

    @Override
    public void saveClassFile(String path, String qualifiedName, String entryName, String content, int[] mapping) {
        saveClassFile(qualifiedName, content, mapping);
    }

}
