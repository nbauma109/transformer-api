/*******************************************************************************
 * © 2017 Sam Sun (@samczsun)
 * © 2022-2026 Nicolas Baumann (@nbauma109)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 ******************************************************************************/
package com.heliosdecompiler.transformerapi.decompilers.jd;

import org.apache.commons.lang3.time.StopWatch;
import org.jd.core.v1.ClassFileToJavaSourceDecompiler;
import org.jd.core.v1.printer.ClassFilePrinter;
import org.jd.core.v1.util.MethodPatcher;
import org.jd.core.v1.util.StringConstants;

import com.heliosdecompiler.transformerapi.common.Loader;
import com.heliosdecompiler.transformerapi.decompilers.Decompiler;

import java.io.IOException;
import java.util.Map;

import jd.core.DecompilationResult;
import jd.core.preferences.Preferences;

public class JDCoreV1Decompiler extends Decompiler.AbstractDecompiler implements Decompiler<Map<String, String>> {

    public static final ClassFileToJavaSourceDecompiler DECOMPILER = new ClassFileToJavaSourceDecompiler();

    public JDCoreV1Decompiler(String name) {
        super(name);
    }

    @Override
    public DecompilationResult decompile(Loader loader, String internalName, Map<String, String> preferences) throws IOException {
        StopWatch stopWatch = StopWatch.createStarted();

        ClassFilePrinter printer = new ClassFilePrinter();

        String decompiledOutput = printer.buildDecompiledOutput(preferences, new JDLoader(loader), internalName + StringConstants.CLASS_FILE_SUFFIX, DECOMPILER);
        printer.getResult().setDecompiledOutput(decompiledOutput);

        time = stopWatch.getTime();

        return printer.getResult();
    }

    @Override
    public DecompilationResult decompileAndPatch(Loader loader, String internalName, Map<String, String> preferences) throws IOException {
        StopWatch stopWatch = StopWatch.createStarted();

        DecompilationResult result = MethodPatching.patch(decompile(loader, internalName, preferences), preferences,
                MethodPatcher.Fallback.JD_CORE_V0,
                options -> decompile(loader, internalName, options),
                options -> new JDCoreV0Decompiler(getName()).decompile(loader, internalName, new Preferences(options)));

        time = stopWatch.getTime();

        return result;
    }

    @Override
    public long getDecompilationTime() {
        return time;
    }

    @Override
    public String getDecompilerVersion() {
        return getAllManifestAttributes().getValue("jd-core-v1-version");
    }

    @Override
    public Map<String, String> defaultSettings() {
        return JDSettings.defaults();
    }

    @Override
    public Map<String, String> lineNumberSettings() {
        return JDSettings.lineNumbers();
    }

    @Override
    public boolean supportsRealignment() {
        return true;
    }
}
