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

package com.heliosdecompiler.transformerapi.decompilers;

import org.apache.commons.lang3.StringUtils;
import org.jd.core.v1.parser.ParseException;
import org.jd.core.v1.service.converter.classfiletojavasyntax.util.ExceptionUtil;
import org.jd.core.v1.util.ParserRealigner;
import org.jd.core.v1.util.ZipLoader;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.vineflower.java.decompiler.main.extern.IContextSource;
import org.vineflower.java.decompiler.main.extern.IResultSaver;

import com.heliosdecompiler.transformerapi.common.FileLoader;
import com.heliosdecompiler.transformerapi.common.Loader;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

import jd.core.DecompilationResult;

/**
 * Represents a particular Decompiler. Note that decompiler implementations
 * should be stateless, and thus can be reused (and are thread safe)
 */
public interface Decompiler<S> {

    /**
     * Decompile the given class with a loader
     *
     * @param loader       The loader implementation used to load the class
     * @param internalName The internal name of the class to decompile
     * @param settings     The settings to use with this decompiler
     * @return The decompilation result. Positive entries in its line-number map
     *         associate one-based decompiled lines with original source lines.
     *         Missing source information is not replaced with editor line numbers.
     * @throws IOException
     */
    DecompilationResult decompile(Loader loader, String internalName, S settings) throws IOException;

    default ClassStruct readClassAndInnerClasses(Loader loader, String internalName) throws IOException {
        return readClassAndInnerClasses(new HashMap<>(), loader, internalName);
    }

    default ClassStruct readClassAndInnerClasses(Map<String, byte[]> importantData, Loader loader, String internalName) throws IOException {
        String fullClassName = internalName.replace('/', '.');
        if (!importantData.containsKey(internalName) && loader.canLoad(internalName)) {
            byte[] data = loader.load(internalName);
            importantData.put(internalName, data);
            ClassReader reader = new ClassReader(data);
            ClassNode classNode = new ClassNode();
            reader.accept(classNode, ClassReader.SKIP_FRAMES | ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
            fullClassName = classNode.name;
            if (classNode.innerClasses != null) {
                for (InnerClassNode icn : classNode.innerClasses) {
                    if (icn.name.startsWith(internalName + '$')) {
                        importantData.putAll(readClassAndInnerClasses(importantData, loader, icn.name).importantData);
                    }
                }
            }
            if (classNode.superName != null && !"java/lang/Object".equals(classNode.superName) && loader.canLoad(classNode.superName)) {
                importantData.putAll(readClassAndInnerClasses(importantData, loader, classNode.superName).importantData);
            }
        }
        return new ClassStruct(fullClassName, importantData);
    }

    record ClassStruct(String fullClassName, Map<String, byte[]> importantData) implements IContextSource {

        @Override
        public String getName() {
            return "TransformerAPI ClassStruct";
        }

        @Override
        public Entries getEntries() {
            List<Entry> classes = new ArrayList<>();
            for (String key : importantData.keySet()) {
                classes.add(Entry.parse(key));
            }
            return new Entries(classes, Collections.emptyList(), Collections.emptyList());
        }

        @Override
        public InputStream getInputStream(String resource) throws IOException {
            return new ByteArrayInputStream(importantData.get(resource.replaceFirst("\\.class$", "")));
        }

        @Override
        public IOutputSink createOutputSink(IResultSaver saver) {
            return new IOutputSink() {
                @Override
                public void close() throws IOException {
                    // not used
                }

                @Override
                public void begin() {
                    // not used
                }

                @Override
                public void acceptOther(String path) {
                    // not used
                }

                @Override
                public void acceptDirectory(String directory) {
                    // not used
                }

                @Override
                public void acceptClass(String qualifiedName, String fileName, String content, int[] mapping) {
                    saver.saveClassFile("", qualifiedName, fileName, content, mapping);
                }
            };
        }
    }

    default DecompilationResult decompileFromArchive(String archivePath, String pkg, String className) throws IOException, IllegalAccessException, IllegalArgumentException, InvocationTargetException {
        Path path = Paths.get(archivePath);
        try (InputStream in = Files.newInputStream(path)) {
            ZipLoader zipLoader = new ZipLoader(in);
            Loader loader = new Loader(zipLoader::canLoad, zipLoader::load, path.toUri());
            String internalName = buildInternalName(pkg, className);
            return decompile(loader, internalName, lineNumberSettings());
        }
    }

    default DecompilationResult decompile(String rootLocation, String pkg, String className) throws IOException, IllegalAccessException, IllegalArgumentException, InvocationTargetException {
        FileLoader fileLoader = new FileLoader(rootLocation, pkg, className);
        Loader loader = new Loader(fileLoader::canLoad, fileLoader::load, Paths.get(rootLocation).toUri());
        String internalName = buildInternalName(pkg, className);
        return decompile(loader, internalName, lineNumberSettings());
    }

    /**
     * Decompiles like {@link #decompile(Loader, String, Object)}, then fills in the methods which could not be decompiled
     * with the ones of another decompiler. Only JD-Core V0 and V1 do so, each one patching from the other; with the other
     * decompilers, this is the same as {@code decompile}.
     *
     * <p>When a method is patched, the result holds the patched source, its line numbers and its highest line number, but no
     * links: declarations, type declarations, references, hyperlinks and strings are empty, as their positions would not
     * match the patched source. Otherwise, and also when the sources cannot be parsed or the other decompiler fails, the
     * result is the one of {@code decompile}.</p>
     *
     * @param loader       The loader implementation used to load the class
     * @param internalName The internal name of the class to decompile
     * @param settings     The settings to use with this decompiler
     * @return The decompilation result, patched if need be
     * @throws IOException
     */
    default DecompilationResult decompileAndPatch(Loader loader, String internalName, S settings) throws IOException {
        return decompile(loader, internalName, settings);
    }

    /** {@link #decompileFromArchive(String, String, String)}, patched as in {@link #decompileAndPatch(Loader, String, Object)}. */
    default DecompilationResult decompileFromArchiveAndPatch(String archivePath, String pkg, String className) throws IOException, IllegalAccessException, IllegalArgumentException, InvocationTargetException {
        Path path = Paths.get(archivePath);
        try (InputStream in = Files.newInputStream(path)) {
            ZipLoader zipLoader = new ZipLoader(in);
            Loader loader = new Loader(zipLoader::canLoad, zipLoader::load, path.toUri());
            String internalName = buildInternalName(pkg, className);
            return decompileAndPatch(loader, internalName, lineNumberSettings());
        }
    }

    /** {@link #decompile(String, String, String)}, patched as in {@link #decompileAndPatch(Loader, String, Object)}. */
    default DecompilationResult decompileAndPatch(String rootLocation, String pkg, String className) throws IOException, IllegalAccessException, IllegalArgumentException, InvocationTargetException {
        FileLoader fileLoader = new FileLoader(rootLocation, pkg, className);
        Loader loader = new Loader(fileLoader::canLoad, fileLoader::load, Paths.get(rootLocation).toUri());
        String internalName = buildInternalName(pkg, className);
        return decompileAndPatch(loader, internalName, lineNumberSettings());
    }

    default String buildInternalName(String pkg, String className) {
        StringBuilder sb = new StringBuilder();
        if (StringUtils.isNotEmpty(pkg)) {
            sb.append(pkg);
            sb.append("/");
        }
        sb.append(className.replaceFirst("\\.class$", ""));
        return sb.toString();
    }

    S defaultSettings() throws IllegalAccessException, IllegalArgumentException, InvocationTargetException;

    S lineNumberSettings() throws IllegalAccessException, IllegalArgumentException, InvocationTargetException;

    default Attributes getAllManifestAttributes() {
        Attributes allAttributes = new Attributes();
        try {
            Enumeration<URL> enumeration = getClass().getClassLoader().getResources("META-INF/MANIFEST.MF");

            while (enumeration.hasMoreElements()) {
                try (InputStream is = enumeration.nextElement().openStream()) {
                    Attributes attributes = new Manifest(is).getMainAttributes();
                    if (attributes != null) {
                        allAttributes.putAll(attributes);
                    }
                }
            }
        } catch (IOException e) {
            assert ExceptionUtil.printStackTrace(e);
        }
        return allAttributes;
    }

    long getDecompilationTime();

    String getDecompilerVersion();

    String getName();

    boolean supportsRealignment();

    /**
     * Realigns decompiled source so that line numbers match the original ones. The same call
     * can be used with any decompiler: when the decompiler supports realignment natively the
     * source is returned untouched, otherwise it is parsed and realigned.
     *
     * @param source the decompiled source code
     * @return the realigned source, with the way it was obtained; on parse error the source is
     *         returned unchanged and the exception is available in the result
     */
    default RealignResult realign(String source) {
        if (supportsRealignment()) {
            return new RealignResult(source, RealignStatus.NATIVELY_REALIGNED, null);
        }
        try {
            return new RealignResult(new ParserRealigner().realign(source), RealignStatus.PARSED_AND_REALIGNED, null);
        } catch (ParseException e) {
            return new RealignResult(source, RealignStatus.PARSE_ERROR, e);
        }
    }

    record RealignResult(String source, RealignStatus status, ParseException error) {
    }

    abstract class AbstractDecompiler {
        protected long time;
        private final String name;

        protected AbstractDecompiler(String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }

        protected static void putLineNumbers(DecompilationResult result, Map<Integer, Integer> lineNumbers) {
            Objects.requireNonNull(lineNumbers, "lineNumbers");
            int maxLineNumber = 0;
            for (Map.Entry<Integer, Integer> entry : lineNumbers.entrySet()) {
                Integer lineNumber = entry.getKey();
                Integer sourceLineNumber = entry.getValue();
                if (lineNumber == null || lineNumber <= 0 || sourceLineNumber == null || sourceLineNumber <= 0) {
                    continue;
                }
                result.putLineNumber(lineNumber, sourceLineNumber);
                if (sourceLineNumber > maxLineNumber) {
                    maxLineNumber = sourceLineNumber;
                }
            }
            if (maxLineNumber > 0) {
                result.setMaxLineNumber(maxLineNumber);
            }
        }

    }
}
