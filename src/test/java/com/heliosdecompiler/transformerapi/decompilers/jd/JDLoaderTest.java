package com.heliosdecompiler.transformerapi.decompilers.jd;

import com.heliosdecompiler.transformerapi.common.Loader;
import org.jd.core.v1.service.deserializer.classfile.ClassFileDeserializer;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class JDLoaderTest {

    private static class Fixture {
    }

    @Test
    void bothDeserializersShareTheUnderlyingSourceEvenWithSeparateAdapters() throws Exception {
        String name = Fixture.class.getName().replace('.', '/');
        byte[] bytes;
        try (InputStream input = Fixture.class.getResourceAsStream("/" + name + ".class")) {
            assertNotNull(input);
            bytes = input.readAllBytes();
        }

        AtomicInteger reads = new AtomicInteger();
        Loader source = new Loader(
                entry -> entry.equals(name) || entry.equals(name + ".class"),
                entry -> {
                    reads.incrementAndGet();
                    return bytes;
                });

        jd.core.model.classfile.ClassFile v0 = jd.core.process.deserializer.ClassFileDeserializer
                .deserialize(new JDLoader(source), name + ".class");
        assertNotNull(v0);
        assertEquals(name, v0.getThisClassName());

        org.jd.core.v1.model.classfile.ClassFile v1 = new ClassFileDeserializer()
                .loadClassFile(new JDLoader(source), name);
        assertEquals(name, v1.getInternalTypeName());
        assertEquals(1, reads.get());
    }
}
