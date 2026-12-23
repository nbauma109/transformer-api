package audit;

import org.jd.core.v1.api.loader.Loader;

interface Engine {
    String decompile(Loader loader, String name) throws Exception;
}
