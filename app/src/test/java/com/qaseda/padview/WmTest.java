package com.qaseda.padview;

import static org.junit.Assert.*;

import org.junit.Test;

public class WmTest {
    private static final String PLAIN = "Physical size: 1440x3200\n";
    private static final String FHD = "Physical size: 1440x3200\nOverride size: 1080x2400\n";

    @Test
    public void readsSizes() {
        assertEquals("1440x3200", Wm.current(PLAIN));
        assertEquals("reset", Wm.override(PLAIN));
        assertEquals("1080x2400", Wm.current(FHD));
        assertEquals("1080x2400", Wm.override(FHD));
        assertEquals("440", Wm.override("Physical density: 560\nOverride density: 440\n"));
        assertNull(Wm.current("SecurityException"));
    }

    @Test
    public void tabletIsFourByThree() {
        assertArrayEquals(new int[] {1440, 1920, 384}, Wm.tablet("1440x3200"));
        assertArrayEquals(new int[] {1080, 1440, 288}, Wm.tablet("1080x2400"));
    }

    @Test
    public void findsForegroundApp() {
        String dump = "  topResumedActivity=ActivityRecord{1a2b u0 com.game.x/.Main t12}\n"
                + "  * Hist #0: ActivityRecord{3c u0 com.other/.A t9}\n";
        assertTrue(Wm.isForeground(dump, "com.game.x"));
        assertFalse(Wm.isForeground(dump, "com.game"));
        assertFalse(Wm.isForeground(dump, "com.other"));
    }
}
