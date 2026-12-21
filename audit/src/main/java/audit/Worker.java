package audit;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import org.jd.core.v1.api.loader.Loader;

/** Runs one engine sequentially against one archive, without loading its classes. */
public final class Worker {
    private Worker() {}

    public static void main(String[] args) throws Exception {
        Engine engine = (Engine) Class.forName("audit." + args[0]).getConstructor().newInstance();
        List<String> names = Files.readAllLines(Path.of(args[2]));
        Path output = Path.of(args[3]);
        Files.createDirectories(output);
        try (JarFile jar = new JarFile(args[1], false)) {
            Loader loader = new Loader() {
                private ZipEntry entry(String name) {
                    return jar.getEntry(name.endsWith(".class") ? name : name + ".class");
                }
                @Override public boolean canLoad(String name) {
                    return entry(name) != null || ClassLoader.getPlatformClassLoader()
                            .getResource(name + (name.endsWith(".class") ? "" : ".class")) != null;
                }
                @Override public byte[] load(String name) throws IOException {
                    ZipEntry entry = entry(name);
                    try (InputStream input = entry != null ? jar.getInputStream(entry) :
                            ClassLoader.getPlatformClassLoader().getResourceAsStream(
                                    name + (name.endsWith(".class") ? "" : ".class"))) {
                        return input == null ? null : input.readAllBytes();
                    }
                }
            };
            for (int i = 0; i < names.size(); i++) {
                Path source = output.resolve(i + ".java");
                Path error = output.resolve(i + ".error");
                if (Files.exists(source) || Files.exists(error)) continue;
                try {
                    String text = engine.decompile(loader, names.get(i));
                    if (text == null || text.isBlank()) throw new IOException("Empty decompiler output");
                    Files.writeString(source.resolveSibling(i + ".tmp"), text);
                    Files.move(source.resolveSibling(i + ".tmp"), source);
                } catch (Exception | LinkageError | StackOverflowError | AssertionError ex) {
                    StringWriter trace = new StringWriter();
                    ex.printStackTrace(new PrintWriter(trace));
                    Files.writeString(error, trace.toString());
                }
            }
        }
    }
}
