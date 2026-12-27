package com.heliosdecompiler.transformerapi.cli;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import javax.tools.ToolProvider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MainTest {

    private static final String SOURCE = """
            package demo;

            public class Sample {
                static class Nested {
                    int zero() {
                        return 0;
                    }
                }

                public String describe(Object value) {
                    return switch (value) {
                        case null -> "null";
                        case Integer i when i > 5 -> "big " + i;
                        case Integer i -> "int " + i;
                        case String s -> s;
                        default -> "other";
                    };
                }
            }
            """;

    @TempDir
    static Path work;

    private static Path classes;
    private static Path jar;

    private String output;
    private String errors;

    @BeforeAll
    static void compile() throws IOException {
        Path source = Files.writeString(work.resolve("Sample.java"), SOURCE);
        classes = work.resolve("classes");
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", classes.toString(), source.toString()));
        jar = jar("sample.jar", "demo/Sample.class", "demo/Sample$Nested.class");
    }

    /** A JAR with the classes of the sample under the given names. */
    private static Path jar(String name, String... entries) throws IOException {
        Path file = work.resolve(name);
        try (OutputStream out = Files.newOutputStream(file); JarOutputStream zip = new JarOutputStream(out)) {
            for (String entry : entries) {
                zip.putNextEntry(new JarEntry(entry));
                Files.copy(classes.resolve(entry.endsWith("Nested.class") ? "demo/Sample$Nested.class" : "demo/Sample.class"), zip);
            }
        }
        return file;
    }

    private int run(String... args) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int status = Main.run(args, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        output = out.toString(StandardCharsets.UTF_8);
        errors = err.toString(StandardCharsets.UTF_8);
        return status;
    }

    private static List<String> files(Path folder) throws IOException {
        try (Stream<Path> files = Files.walk(folder)) {
            return files.filter(Files::isRegularFile).map(file -> folder.relativize(file).toString().replace('\\', '/'))
                    .sorted().toList();
        }
    }

    @Test
    void printsTheSourceOfAClassFileAJarOrAFolder() {
        for (Path input : List.of(classes.resolve("demo/Sample.class"), jar, classes)) {
            assertEquals(Main.SUCCESS, run(input.toString()), errors);
            assertTrue(output.contains("class Sample"), output);
            assertTrue(output.contains("class Nested"), output);
        }
    }

    @Test
    void writesOneFolderForEachEngine() throws IOException {
        Path out = work.resolve("all");

        assertEquals(Main.SUCCESS, run("-e", "all", "-o", out.toString(), jar.toString()), errors);

        assertEquals(Options.ENGINE_NAMES.keySet().stream().map(engine -> engine + "/demo/Sample.java").sorted().toList(), files(out));
    }

    @Test
    void writesStraightToTheOutputFolderWithOneEngine() throws IOException {
        Path out = work.resolve("web");

        assertEquals(Main.SUCCESS, run("--engine", "CFR", "--output", out.toString(),
                jar("web.war", "WEB-INF/classes/demo/Sample.class").toString()), errors);

        assertEquals(List.of("demo/Sample.java"), files(out));
    }

    @Test
    void writesAndRealignsOnTheOriginalLineNumbers() {
        for (String engine : Options.ENGINE_NAMES.keySet()) {
            assertEquals(Main.SUCCESS, run("-e", engine, "-l", jar.toString()), errors);
            assertEquals(Main.SUCCESS, run("-e", engine, "-r", jar.toString()), errors);
            assertTrue(output.contains("class Sample"), output);
        }
    }

    @Test
    void patchesWhatJDCoreFailsOn() {
        assertEquals(Main.SUCCESS, run("-e", "jd-v1", jar.toString()), errors);
        assertFalse(output.contains("Patched from"), output);

        assertEquals(Main.SUCCESS, run("-e", "jd-v1", "--patch", jar.toString()), errors);
        assertTrue(output.contains("/* Patched from JD-Core V0 */"), output);
    }

    @Test
    void neverWritesOutsideOfTheOutputFolder() throws IOException {
        Path out = work.resolve("safe/out");

        assertEquals(Main.FAILURE, run("-o", out.toString(), jar("evil.jar", "../Evil.class").toString()));

        assertTrue(errors.contains("outside of the output folder"), errors);
        assertFalse(Files.exists(work.resolve("safe/Evil.java")));
    }

    @Test
    void reportsWhatFailsAndCarriesOn() throws IOException {
        Path out = work.resolve("partial");
        Path text = Files.writeString(work.resolve("text.jar"), "not a JAR");
        Path empty = Files.createDirectories(work.resolve("empty"));

        assertEquals(Main.FAILURE, run("-o", out.toString(), work.resolve("missing.jar").toString(), text.toString(),
                empty.toString(), jar.toString(), classes.toString()));

        assertTrue(errors.contains("No such file or folder"), errors);
        assertTrue(errors.contains("text.jar"), errors);
        assertTrue(errors.contains("No class to decompile"), errors);
        assertTrue(errors.contains("same name"), errors);
        assertEquals(List.of("demo/Sample.java"), files(out));
    }

    @Test
    void explainsHowToBeUsed() {
        assertEquals(Main.SUCCESS, run("--help"));
        assertEquals(Options.USAGE, output);

        for (String[] wrong : new String[][] { {}, { "-x", "a.jar" }, { "-e" }, { "-e", "jad", "a.jar" },
                { "-e", "cfr,jadx", "a.jar" } }) {
            assertEquals(Main.USAGE_ERROR, run(wrong));
            assertTrue(errors.endsWith(Options.USAGE), errors);
        }
    }
}
