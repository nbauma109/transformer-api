package audit;

import java.util.Map;
import jd.core.preferences.Preferences;
import org.jd.core.v1.ClassFileToJavaSourceDecompiler;
import org.jd.core.v1.api.loader.Loader;
import org.jd.core.v1.printer.ClassFilePrinter;

public final class V1 implements Engine {
    @Override
    public String decompile(Loader loader, String name) throws Exception {
        return new ClassFilePrinter().buildDecompiledOutput(Map.of(
                Preferences.WRITE_LINE_NUMBERS, "false", Preferences.WRITE_METADATA, "false",
                Preferences.REALIGN_LINE_NUMBERS, "false"), loader, name + ".class",
                new ClassFileToJavaSourceDecompiler());
    }
}
