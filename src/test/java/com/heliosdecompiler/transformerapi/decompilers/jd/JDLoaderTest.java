package com.heliosdecompiler.transformerapi.decompilers.jd;

import com.heliosdecompiler.transformerapi.common.Loader;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JDLoaderTest {

    @Test
    void bothDecompilersShareTheUnderlyingSourceEvenWithSeparateAdapters() throws Exception {
        String name = SharedCacheFixture.class.getName().replace('.', '/');
        byte[] bytes;
        try (InputStream input = SharedCacheFixture.class.getResourceAsStream("/" + name + ".class")) {
            assertNotNull(input);
            bytes = input.readAllBytes();
        }

        AtomicInteger reads = new AtomicInteger();
        Loader source = new Loader(
                entry -> entry.equals(name) || entry.equals(name + ".class"),
                entry -> {
                    if (entry.equals(name) || entry.equals(name + ".class")) {
                        reads.incrementAndGet();
                        return bytes;
                    }
                    return null;
                });

        JDCoreV0Decompiler v0 = new JDCoreV0Decompiler("JD-Core v0");
        JDCoreV1Decompiler v1 = new JDCoreV1Decompiler("JD-Core v1");
        assertTrue(v0.decompile(source, name, v0.defaultSettings()).getDecompiledOutput()
                .contains("class SharedCacheFixture"));
        assertTrue(v1.decompile(source, name, v1.defaultSettings()).getDecompiledOutput()
                .contains("class SharedCacheFixture"));
        assertEquals(1, reads.get());
    }
}

class SharedCacheFixture {
}
