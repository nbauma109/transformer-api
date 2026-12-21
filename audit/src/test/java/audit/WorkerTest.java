package audit;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class WorkerTest {
    @Test
    public void preservesPairsAndEscapesIsolatedSurrogates() {
        String pair = new String(Character.toChars(0x1f642));
        String isolatedHigh = String.valueOf((char) 0xd800);
        String isolatedLow = String.valueOf((char) 0xdc00);
        assertEquals("a" + pair + "z", Worker.escapeUnpairedSurrogates("a" + pair + "z"));
        assertEquals("\\ud800x\\udc00", Worker.escapeUnpairedSurrogates(isolatedHigh + "x" + isolatedLow));
    }
}
