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
    void keepsNestedClassesWithTheirOuterOneUnderTheClassFolderOfAWebOrBootArchive() throws IOException {
        for (String root : List.of("WEB-INF/classes/", "BOOT-INF/classes/")) {
            String folder = root.substring(0, root.indexOf('-'));
            Path archive = jar(folder + ".jar", root + "demo/Sample.class", root + "demo/Sample$Nested.class");
            Path exploded = work.resolve("exploded-" + folder);
            Path packageFolder = Files.createDirectories(exploded.resolve(root + "demo"));
            for (String name : List.of("Sample.class", "Sample$Nested.class")) {
                Files.copy(classes.resolve("demo/" + name), packageFolder.resolve(name));
            }
            for (Path input : List.of(archive, exploded)) {
                assertEquals(Main.SUCCESS, run(input.toString()), errors);
                // one source, which holds the nested class
                assertEquals(1, output.split("package demo;", -1).length - 1, output);
                assertTrue(output.contains("class Nested"), output);
            }
        }
    }

    @Test
    void reportsTheClassWhichAnotherOneOfTheSameNameHides() throws IOException {
        String inFolder = "BOOT-INF/classes/demo/Sample.class";
        for (List<String> entries : List.of(List.of(inFolder, "demo/Sample.class"), List.of("demo/Sample.class", inFolder))) {
            // a new file each time, as the loader keeps the archives next to its input open
            Path archive = jar("twice-" + entries.indexOf(inFolder) + ".jar", entries.toArray(String[]::new));

            assertEquals(Main.FAILURE, run(archive.toString()));

            // whatever their order, the class which is kept is the one outside of the class folder
            assertTrue(errors.startsWith(inFolder + ": Not decompiled"), errors);
            assertEquals(1, output.split("package demo;", -1).length - 1, output);
        }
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
    void neverWritesThroughALink() throws IOException {
        Path outside = Files.createDirectories(work.resolve("linked/outside"));
        Path existing = Files.writeString(outside.resolve("Sample.java"), "untouched");
        Path folderLink = Files.createDirectories(work.resolve("linked/folder"));
        Files.createSymbolicLink(folderLink.resolve("demo"), outside);
        Path fileLink = Files.createDirectories(work.resolve("linked/file/demo"));
        Files.createSymbolicLink(fileLink.resolve("Sample.java"), existing);

        for (Path out : List.of(folderLink, fileLink.getParent())) {
            assertEquals(Main.FAILURE, run("-o", out.toString(), jar.toString()));
            assertTrue(errors.contains("is a symbolic link"), errors);
        }
        assertEquals("untouched", Files.readString(existing));

        // the output folder itself is the user's choice
        Path chosen = Files.createSymbolicLink(work.resolve("linked/chosen"), Files.createDirectories(work.resolve("linked/real")));
        assertEquals(Main.SUCCESS, run("-o", chosen.toString(), jar.toString()), errors);
    }

    @Test
    void decompilesTheClassFileWhichIsGivenEvenIfItWasRenamed() throws IOException {
        Path renamed = Files.createDirectories(work.resolve("renamed")).resolve("download.class");
        Files.copy(classes.resolve("demo/Sample.class"), renamed);

        assertEquals(Main.SUCCESS, run(renamed.toString()), errors);

        assertTrue(output.contains("class Sample"), output);
    }

    @Test
    void onlyLeavesOutTheClassesWhichAreNested() throws IOException {
        Path sources = Files.createDirectories(work.resolve("dollar/sources"));
        Path compiled = work.resolve("dollar/classes");
        Path outer = Files.writeString(sources.resolve("Foo.java"), """
                public class Foo {
                    void run() {
                        new Object() {}.hashCode();
                        class Local {}
                        new Local();
                    }
                    class Member {}
                }
                """);
        Path dollar = Files.writeString(sources.resolve("Foo$Helper.java"), "public class Foo$Helper {}");
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", compiled.toString(),
                outer.toString(), dollar.toString()));
        Files.writeString(compiled.resolve("Foo$Broken.class"), "not a class");
        Path out = work.resolve("dollar/out");

        // the broken class is reported, and not silently taken for a nested one
        assertEquals(Main.FAILURE, run("-o", out.toString(), compiled.toString()));

        assertTrue(errors.contains("Foo$Broken"), errors);
        assertEquals(List.of("Foo$Helper.java", "Foo.java"), files(out));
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
    void tellsItsVersionAndTheOnesOfTheDecompilers() {
        for (String option : new String[] { "-v", "--version" }) {
            assertEquals(Main.SUCCESS, run(option));
            // the build has put the version of the project in place of the expression
            List<String> lines = output.lines().toList();
            assertTrue(lines.getFirst().matches("transformer-api \\d\\S*"), output);
            assertEquals(Options.ENGINE_NAMES.keySet().stream().toList(),
                    lines.stream().skip(1).map(line -> line.strip().split(" +")[0]).toList(), output);
            assertTrue(lines.stream().skip(1).allMatch(line -> line.matches("  \\S+ +\\S.*")), output);
            assertFalse(output.contains("null"), output);
        }
    }

    @Test
    void explainsHowToBeUsed() {
        for (String[] help : new String[][] { {}, { "-h" }, { "--help" } }) {
            assertEquals(Main.SUCCESS, run(help));
            assertEquals(Options.USAGE, output);
            assertEquals("", errors);
        }

        for (String[] wrong : new String[][] { { "-p" }, { "-x", "a.jar" }, { "-e" }, { "-e", "jad", "a.jar" },
                { "-e", "cfr,jadx", "a.jar" } }) {
            assertEquals(Main.USAGE_ERROR, run(wrong));
            assertTrue(errors.endsWith(Options.USAGE), errors);
        }
    }
}
