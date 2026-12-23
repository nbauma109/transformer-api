package audit;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.jd.core.v1.api.loader.Loader;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class AlignmentTest {
    @Test
    public void preservesOriginalStatementLineNumbersWithoutPrintingLineNumberComments() throws Exception {
        // Exactly one worker implementation is compiled in each Maven profile.
        Engine engine;
        try {
            engine = (Engine) Class.forName("audit.V0").getConstructor().newInstance();
        } catch (ClassNotFoundException ex) {
            engine = (Engine) Class.forName("audit.V1").getConstructor().newInstance();
        }
        Loader loader = new Loader() {
            private String resource(String name) {
                return "/" + (name.endsWith(".class") ? name : name + ".class");
            }
            @Override
            public boolean canLoad(String name) {
                return AlignmentTest.class.getResource(resource(name)) != null;
            }
            @Override
            public byte[] load(String name) throws IOException {
                try (InputStream input = AlignmentTest.class.getResourceAsStream(resource(name))) {
                    return input == null ? null : input.readAllBytes();
                }
            }
        };
        List<String> lines = engine.decompile(loader, "audit/AlignmentFixture").lines()
                .map(String::trim).toList();
        // These are the physical source lines of the two returns in AlignmentFixture.java.
        assertEquals(5, lines.indexOf("return 731;") + 1);
        assertEquals(16, lines.indexOf("return 843;") + 1);
    }
}
