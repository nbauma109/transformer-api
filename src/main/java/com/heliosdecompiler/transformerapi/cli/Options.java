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

import com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The command line, once parsed.
 *
 * @param engines     the short names of the decompilers to run
 * @param output      the directory to write to, or {@code null} for the standard output
 * @param patch       whether to patch the methods which JD-Core fails to decompile
 * @param lineNumbers whether to write the original line numbers
 * @param realign     whether to move the code to its original lines
 * @param help        whether only the usage is wanted
 * @param version     whether only the version is wanted
 * @param inputs      what to decompile
 */
record Options(List<String> engines, Path output, boolean patch, boolean lineNumbers, boolean realign, boolean help,
        boolean version, List<Path> inputs) {

    /** The engine names of the library, by their names on the command line. */
    static final Map<String, String> ENGINE_NAMES = engines0();

    static final String USAGE = """
            Usage: java -cp <class path> com.heliosdecompiler.transformerapi.cli.Main [options] <class, JAR or folder>...

              -e, --engine <names>   decompilers to run, separated by commas, or 'all'
                                     (%s; default: vineflower)
              -o, --output <folder>  write .java files there instead of printing them;
                                     with several engines, each one gets its own sub-folder
              -p, --patch            fill in the methods which one JD-Core fails on from the other one
              -l, --line-numbers     write the original line numbers
              -r, --realign          move the code to its original line numbers
              -h, --help             show this help
              -v, --version          show the versions of the library and of the decompilers
            """.formatted(String.join(", ", ENGINE_NAMES.keySet()));

    private static Map<String, String> engines0() {
        Map<String, String> engines = new LinkedHashMap<>();
        engines.put("cfr", Decompilers.ENGINE_CFR);
        engines.put("procyon", Decompilers.ENGINE_PROCYON);
        engines.put("fernflower", Decompilers.ENGINE_FERNFLOWER);
        engines.put("vineflower", Decompilers.ENGINE_VINEFLOWER);
        engines.put("jadx", Decompilers.ENGINE_JADX);
        engines.put("jd-v0", Decompilers.ENGINE_JD_CORE_V0);
        engines.put("jd-v1", Decompilers.ENGINE_JD_CORE_V1);
        return engines;
    }

    /**
     * @throws IllegalArgumentException if the command line makes no sense, with what to tell the user
     */
    static Options parse(String... args) {
        Set<String> engines = new LinkedHashSet<>();
        Path output = null;
        boolean patch = false;
        boolean lineNumbers = false;
        boolean realign = false;
        boolean help = args.length == 0;
        boolean version = false;
        List<Path> inputs = new ArrayList<>();
        Iterator<String> remaining = List.of(args).iterator();
        while (remaining.hasNext()) {
            String arg = remaining.next();
            switch (arg) {
                case "-e", "--engine" -> addEngines(engines, value(arg, remaining));
                case "-o", "--output" -> output = Path.of(value(arg, remaining));
                case "-p", "--patch" -> patch = true;
                case "-l", "--line-numbers" -> lineNumbers = true;
                case "-r", "--realign" -> realign = true;
                case "-h", "--help" -> help = true;
                case "-v", "--version" -> version = true;
                default -> {
                    if (arg.startsWith("-")) {
                        throw new IllegalArgumentException("Unknown option: " + arg);
                    }
                    inputs.add(Path.of(arg));
                }
            }
        }
        if (engines.isEmpty()) {
            engines.add("vineflower");
        }
        boolean decompiles = !help && !version;
        if (decompiles && inputs.isEmpty()) {
            throw new IllegalArgumentException("Nothing to decompile");
        }
        if (decompiles && output == null && engines.size() > 1) {
            throw new IllegalArgumentException("Several engines need an output folder");
        }
        return new Options(List.copyOf(engines), output, patch, lineNumbers, realign, help, version,
                List.copyOf(inputs));
    }

    private static String value(String option, Iterator<String> remaining) {
        if (!remaining.hasNext()) {
            throw new IllegalArgumentException("Missing value for " + option);
        }
        return remaining.next();
    }

    private static void addEngines(Set<String> engines, String names) {
        for (String name : names.toLowerCase(Locale.ROOT).split(",")) {
            if ("all".equals(name)) {
                engines.addAll(ENGINE_NAMES.keySet());
            } else if (ENGINE_NAMES.containsKey(name)) {
                engines.add(name);
            } else {
                throw new IllegalArgumentException("Unknown engine: " + name);
            }
        }
    }
}
