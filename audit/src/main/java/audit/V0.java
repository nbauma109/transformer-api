package audit;

import java.util.Map;
import jd.core.preferences.Preferences;
import jd.core.printer.PlainTextPrinter;
import jd.core.process.DecompilerImpl;
import org.jd.core.v1.api.loader.Loader;

public final class V0 implements Engine {
    @Override
    public String decompile(Loader loader, String name) throws Exception {
        return new PlainTextPrinter().buildDecompiledOutput(loader, name,
                new Preferences(Map.of(Preferences.WRITE_LINE_NUMBERS, "false",
                        Preferences.WRITE_METADATA, "false", Preferences.REALIGN_LINE_NUMBERS, "true")),
                new DecompilerImpl());
    }
}
