package com.chk.agentbrowser;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.Arrays;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public final class GlbFrameVisibilityTest {
    @Test public void rejectsBlankDitheredAndIsolatedPixels() {
        int[] frame = new int[160 * 160];
        assertFalse(GlbRenderer.hasVisibleContent(frame));
        Arrays.fill(frame, 0xff293a47);
        assertFalse(GlbRenderer.hasVisibleContent(frame));
        for (int i = 0; i < frame.length; i++) {
            frame[i] = (i << 24) | (0x293a47 + (i % 5) * 0x010101);
        }
        frame[0] = 0xffffffff;
        frame[frame.length - 1] = 0xff000000;
        assertFalse(GlbRenderer.hasVisibleContent(frame));
    }

    @Test public void detectsSmallOffCenterSilhouetteInAnyChannel() {
        int[] frame = new int[160 * 160];
        for (int channel : new int[]{0x220000, 0x002200, 0x000022}) {
            Arrays.fill(frame, 0xff111111);
            for (int y = 31; y < 38; y++) {
                Arrays.fill(frame, 160 * y + 118, 160 * y + 125, 0xff111111 + channel);
            }
            assertTrue(GlbRenderer.hasVisibleContent(frame));
        }
    }
}
