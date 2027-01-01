package me.aap.fermata.discover;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** One switch, and nothing that plays is kept. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PrivateListeningTest {
	@Test
	public void nothingGoesIntoTheHistoryWhileItIsOn() {
		PlayHistory h = PlayHistory.get();
		h.clear();
		h.played(new Song("a", "A", "X", 0, 0));
		assertEquals(1, h.list().size());
		PrivateListening.set(true);
		try {
			assertTrue(PrivateListening.isActive());
			assertFalse(PlayHistory.isRecording());
			assertFalse(PlayHistory.isCounting());
			h.played(new Song("b", "B", "X", 0, 0));
			h.played(new Song("a", "A", "X", 0, 0));
			assertEquals(1, h.list().size());
			assertEquals(1, h.list().get(0).plays);
		} finally {
			PrivateListening.set(false);
		}
		assertTrue(PlayHistory.isRecording());
		h.played(new Song("b", "B", "X", 0, 0));
		assertEquals(2, h.list().size());
		h.clear();
	}
}
