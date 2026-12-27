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

import org.objectweb.asm.ClassReader;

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
        Loader loader = loader(root.toUri(), name -> root.resolve(name + SUFFIX));
        return new Input(loader, topLevelTypes(names));
    }

    private static Input ofClassFile(Path file) throws IOException {
        String type = new ClassReader(Files.readAllBytes(file)).getClassName();
        String packagePrefix = type.substring(0, type.lastIndexOf('/') + 1);
        Path directory = file.toAbsolutePath().getParent();
        // the classes of the same package are next to the file, wherever it is
        Loader loader = loader(file.toAbsolutePath().toUri(), name -> {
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
                    classes.put(name.substring(0, name.length() - SUFFIX.length()), in.readAllBytes());
                }
            }
        }
        Loader loader = new Loader(classes::containsKey, classes::get, archive.toAbsolutePath().toUri());
        return new Input(loader, topLevelTypes(classes.keySet().stream().map(name -> name + SUFFIX).toList()));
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

    private static List<String> topLevelTypes(List<String> fileNames) {
        Set<String> types = new HashSet<>();
        for (String name : fileNames) {
            if (name.endsWith(SUFFIX) && !name.endsWith("module-info.class") && !name.startsWith("META-INF/")) {
                types.add(name.substring(0, name.length() - SUFFIX.length()));
            }
        }
        List<String> topLevel = new ArrayList<>();
        for (String type : types) {
            int dollar = type.indexOf('$', type.lastIndexOf('/') + 1);
            if (dollar < 0 || !types.contains(type.substring(0, dollar))) {
                topLevel.add(type);
            }
        }
        topLevel.sort(null);
        return topLevel;
    }
}
