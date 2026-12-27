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

import com.heliosdecompiler.transformerapi.StandardTransformers;
import com.heliosdecompiler.transformerapi.StandardTransformers.Decompilers;
import com.heliosdecompiler.transformerapi.decompilers.Decompiler.RealignResult;
import com.heliosdecompiler.transformerapi.decompilers.RealignStatus;
import com.heliosdecompiler.transformerapi.decompilers.cfr.CFRSettings;
import com.heliosdecompiler.transformerapi.decompilers.fernflower.FernflowerSettings;
import com.heliosdecompiler.transformerapi.decompilers.jadx.MapJadxArgs;
import com.heliosdecompiler.transformerapi.decompilers.procyon.MapDecompilerSettings;
import com.heliosdecompiler.transformerapi.decompilers.vineflower.VineflowerSettings;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import jd.core.DecompilationResult;
import jd.core.preferences.Preferences;

/** Decompiles classes, JARs and folders from the command line. */
public final class Main {

    static final int SUCCESS = 0;
    static final int FAILURE = 1;
    static final int USAGE_ERROR = 2;

    private final Options options;
    private final PrintStream out;
    private final PrintStream err;
    private final Set<Path> written = new HashSet<>();
    private int failures;

    private Main(Options options, PrintStream out, PrintStream err) {
        this.options = options;
        this.out = out;
        this.err = err;
    }

    @SuppressWarnings("java:S106") // the standard streams are the interface of a command line program
    public static void main(String[] args) {
        // the decompilers log a lot at the default level
        if (System.getProperty("org.slf4j.simpleLogger.defaultLogLevel") == null) {
            System.setProperty("org.slf4j.simpleLogger.defaultLogLevel", "warn");
        }
        PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        // some decompilers print diagnostics to the standard output, which is for the sources only
        System.setOut(System.err);
        System.exit(run(args, out, System.err));
    }

    static int run(String[] args, PrintStream out, PrintStream err) {
        Options options;
        try {
            options = Options.parse(args);
        } catch (IllegalArgumentException e) {
            err.println(e.getMessage());
            err.print(Options.USAGE);
            return USAGE_ERROR;
        }
        if (options.help()) {
            out.print(Options.USAGE);
            return SUCCESS;
        }
        if (options.version()) {
            printVersions(out);
            return SUCCESS;
        }
        Main main = new Main(options, out, err);
        options.inputs().forEach(main::decompile);
        return main.failures == 0 ? SUCCESS : FAILURE;
    }

    /** The version of the library, then the ones of the decompilers by their names on the command line. */
    private static void printVersions(PrintStream out) {
        out.println("transformer-api " + version());
        Options.ENGINE_NAMES.forEach((name, engine) -> {
            // some are read from the manifest of the JAR, which loose class files come without
            String version = Objects.requireNonNullElse(Decompilers.valueOf(engine).getDecompilerVersion(), "unknown");
            out.println("  %-11s %s".formatted(name, version));
        });
    }

    /** The version which the build wrote next to this class. */
    private static String version() {
        try (InputStream in = Main.class.getResourceAsStream("version.txt")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void decompile(Path path) {
        Input input;
        try {
            input = Input.of(path);
        } catch (IOException | RuntimeException e) {
            fail(path.toString(), e);
            return;
        }
        if (input.types().isEmpty()) {
            fail(path.toString(), new IOException("No class to decompile"));
        }
        for (String entry : input.hidden()) {
            fail(entry, new IOException("Not decompiled, as another class has the same name"));
        }
        for (String engine : options.engines()) {
            for (String type : input.types()) {
                try {
                    write(engine, type, decompile(input, type, Options.ENGINE_NAMES.get(engine)));
                } catch (IOException | ReflectiveOperationException | RuntimeException | StackOverflowError | AssertionError e) {
                    // one class which cannot be decompiled must not stop the others
                    fail(engine + ": " + type, e);
                }
            }
        }
    }

    private void fail(String what, Throwable e) {
        err.println(what + ": " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        failures++;
    }

    private String decompile(Input input, String type, String engine)
            throws IOException, IllegalAccessException, InvocationTargetException {
        Map<String, String> preferences = preferences(engine);
        DecompilationResult result = options.patch()
                ? StandardTransformers.decompileAndPatch(input.loader(), type, preferences, engine)
                : StandardTransformers.decompile(input.loader(), type, preferences, engine);
        String source = result.getDecompiledOutput();
        if (source == null || source.isBlank()) {
            throw new IOException("Nothing was decompiled");
        }
        if (options.realign()) {
            // the JD-Core decompilers have done it already, which leaves their source as it is
            RealignResult realigned = Decompilers.valueOf(engine).realign(source);
            if (realigned.status() == RealignStatus.PARSE_ERROR) {
                err.println(engine + ": " + type + ": could not be parsed, so it was not realigned");
            }
            source = realigned.source();
        }
        return source;
    }

    private Map<String, String> preferences(String engine) {
        // the other decompilers are realigned from the line numbers which they write
        boolean numbered = options.lineNumbers() || options.realign();
        return switch (engine) {
            case Decompilers.ENGINE_CFR -> numbered ? CFRSettings.lineNumbers() : CFRSettings.defaults();
            case Decompilers.ENGINE_PROCYON -> numbered ? MapDecompilerSettings.lineNumbers() : MapDecompilerSettings.defaults();
            case Decompilers.ENGINE_FERNFLOWER -> numbered ? FernflowerSettings.lineNumbers() : Map.of();
            case Decompilers.ENGINE_VINEFLOWER -> numbered ? VineflowerSettings.lineNumbers() : Map.of();
            case Decompilers.ENGINE_JADX -> numbered ? MapJadxArgs.lineNumbers() : MapJadxArgs.defaults();
            default -> Map.of(
                    Preferences.WRITE_LINE_NUMBERS, Boolean.toString(options.lineNumbers()),
                    Preferences.REALIGN_LINE_NUMBERS, Boolean.toString(options.realign()),
                    Preferences.WRITE_METADATA, Boolean.FALSE.toString());
        };
    }

    private void write(String engine, String type, String source) throws IOException {
        if (options.output() == null) {
            out.println(source);
            return;
        }
        Path folder = options.engines().size() > 1 ? options.output().resolve(engine) : options.output();
        folder = folder.toAbsolutePath().normalize();
        Path file = folder.resolve(type + ".java").normalize();
        // the names of the entries of an archive may lead anywhere
        if (!file.startsWith(folder)) {
            throw new IOException("Not written, as it would be outside of the output folder");
        }
        // nor may a link inside of the output folder, which itself may well be one
        Path root = options.output().toAbsolutePath().normalize();
        for (Path path = file; !path.equals(root); path = path.getParent()) {
            if (Files.isSymbolicLink(path)) {
                throw new IOException("Not written, as " + path + " is a symbolic link");
            }
        }
        if (!written.add(file)) {
            throw new IOException("Not written, as another input has a class of the same name");
        }
        Files.createDirectories(file.getParent());
        Files.writeString(file, source);
    }
}
