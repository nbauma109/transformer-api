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
package com.heliosdecompiler.transformerapi.cli;

import org.apache.commons.lang3.function.FailableFunction;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;

import com.heliosdecompiler.transformerapi.common.Loader;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Classes to decompile.
 *
 * @param loader what loads them and the classes which they use
 * @param types  the internal names of the classes to decompile; nested classes come with their outer one
 */
record Input(Loader loader, List<String> types) {

    private static final String SUFFIX = ".class";

    static Input of(Path path) throws IOException {
        if (Files.isDirectory(path)) {
            return ofDirectory(path);
        }
        if (!Files.isRegularFile(path)) {
            throw new IOException("No such file or folder");
        }
        return path.toString().endsWith(SUFFIX) ? ofClassFile(path) : ofArchive(path);
    }

    private static Input ofDirectory(Path root) throws IOException {
        List<String> names;
        try (Stream<Path> files = Files.walk(root)) {
            names = files.filter(Files::isRegularFile)
                    .map(file -> root.relativize(file).toString().replace(root.getFileSystem().getSeparator(), "/"))
                    .toList();
        }
        // the files of the classes, by the names of these, which an exploded WAR or Spring Boot JAR prefixes
        Map<String, Path> classes = new HashMap<>();
        for (String name : names) {
            if (name.endsWith(SUFFIX)) {
                add(classes, name, root.resolve(name));
            }
        }
        Loader loader = loader(root.toUri(), name -> classes.getOrDefault(name, root.resolve(name + SUFFIX)));
        return new Input(loader, topLevelTypes(classes.keySet(), name -> Files.readAllBytes(classes.get(name))));
    }

    private static Input ofClassFile(Path file) throws IOException {
        String type = new ClassReader(Files.readAllBytes(file)).getClassName();
        String packagePrefix = type.substring(0, type.lastIndexOf('/') + 1);
        Path directory = file.toAbsolutePath().getParent();
        // the other classes of its package are next to the file, wherever it is
        Loader loader = loader(file.toAbsolutePath().toUri(), name -> {
            // the file may have been renamed
            if (name.equals(type)) {
                return file;
            }
            boolean samePackage = name.startsWith(packagePrefix) && name.indexOf('/', packagePrefix.length()) < 0;
            return samePackage ? directory.resolve(name.substring(packagePrefix.length()) + SUFFIX) : null;
        });
        return new Input(loader, List.of(type));
    }

    private static Input ofArchive(Path archive) throws IOException {
        // read it all now: the loader is used long after this method returns
        Map<String, byte[]> classes = new HashMap<>();
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            for (ZipEntry entry : zip.stream().filter(e -> e.getName().endsWith(SUFFIX)).toList()) {
                String name = entry.getName();
                try (var in = zip.getInputStream(entry)) {
                    add(classes, name, in.readAllBytes());
                }
            }
        }
        Loader loader = new Loader(classes::containsKey, classes::get, archive.toAbsolutePath().toUri());
        return new Input(loader, topLevelTypes(classes.keySet(), classes::get));
    }

    /**
     * Adds a class under its internal name, without the folder which holds the classes of a WAR or Spring Boot JAR: the
     * decompilers find the nested classes by the name of their outer one. A second class of the same name keeps the
     * folder, so that it is not dropped silently.
     */
    private static <T> void add(Map<String, T> classes, String fileName, T value) {
        String path = fileName.substring(0, fileName.length() - SUFFIX.length());
        if (classes.putIfAbsent(path.replaceFirst("^(WEB|BOOT)-INF/classes/", ""), value) != null) {
            classes.put(path, value);
        }
    }

    private interface Locator {
        /** The file of a class, or {@code null} if it cannot be among the input ones. */
        Path locate(String internalName);
    }

    private static Loader loader(URI uri, Locator locator) {
        return new Loader(name -> {
            Path file = locator.locate(name);
            return file != null && Files.isRegularFile(file);
        }, name -> {
            Path file = locator.locate(name);
            return file != null && Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
        }, uri);
    }

    /** The classes which have no outer class among the others, as that one's source holds them. */
    private static List<String> topLevelTypes(Set<String> names, FailableFunction<String, byte[], IOException> read)
            throws IOException {
        Set<String> types = new HashSet<>();
        for (String name : names) {
            if (!name.endsWith("module-info") && !name.startsWith("META-INF/")) {
                types.add(name);
            }
        }
        List<String> topLevel = new ArrayList<>();
        for (String type : types) {
            // a dollar sign is also allowed in the name of a top-level class, so only the class file can tell
            String outer = type.indexOf('$', type.lastIndexOf('/') + 1) < 0 ? null : outerClass(read.apply(type));
            if (outer == null || !types.contains(outer)) {
                topLevel.add(type);
            }
        }
        topLevel.sort(null);
        return topLevel;
    }

    /** The class which a nested, local or anonymous class belongs to, or {@code null} for any other class. */
    private static String outerClass(byte[] classFile) {
        OuterClassFinder finder = new OuterClassFinder();
        try {
            new ClassReader(classFile).accept(finder, ClassReader.SKIP_CODE);
        } catch (IllegalArgumentException | IndexOutOfBoundsException _) {
            // decompiling it will report what is wrong with it
            return null;
        }
        return finder.outer;
    }

    private static final class OuterClassFinder extends ClassVisitor {

        private String name;
        private String outer;

        OuterClassFinder() {
            super(Opcodes.ASM9);
        }

        @Override
        public void visit(int version, int access, String className, String signature, String superName, String[] interfaces) {
            name = className;
        }

        @Override
        public void visitOuterClass(String owner, String methodName, String descriptor) {
            outer = owner;
        }

        @Override
        public void visitInnerClass(String innerName, String outerName, String simpleName, int access) {
            if (outerName != null && innerName.equals(name)) {
                outer = outerName;
            }
        }
    }
}
