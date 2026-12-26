package me.aap.fermata.discover;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.util.List;

/** What the moods and genres go by: the user's own listening. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class TasteTest {
	@Test
	public void theStationsAreMadeFromWhatIsPlayedMost() {
		PlayHistory.get().clear();
		for (int i = 0; i < 8; i++) PlayHistory.get().played(new Song("youtube:often", "Often", "One", 0, 0));
		PlayHistory.get().played(new Song("youtube:once", "Once", "Two - Topic", 0, 0));
		PlayHistory.get().played(new Song("youtube:same", "Same", "One", 0, 0));
		PlayHistory.get().played(new Song("/a/file.mp3", "File", "Three", 0, 0));
		Taste t = Taste.ofHistory();
		assertEquals("One,Two", String.join(",", t.artists));
		assertEquals("often", t.songs.get(0).videoId);
		assertEquals(3, t.songs.size());
		java.util.Random r = new java.util.Random(1);
		int often = 0;
		for (int i = 0; i < 200; i++) {
			List<Taste.Liked> two = t.seeds(l -> 1, r, 2);
			assertEquals(2, two.size());
			// Of two artists, never twice the same one.
			assertTrue(!two.get(0).artist.equals(two.get(1).artist));
			if (two.get(0).videoId.equals("often")) often++;
		}
		assertTrue("first " + often + " times", often > 110);
		int fits = 0;
		for (int i = 0; i < 200; i++) if (t.seeds(l -> l.videoId.equals("once") ? 12 : 1, r, 1).get(0).videoId.equals("once")) fits++;
		assertTrue("fitting " + fits + " times", fits > 90);
		assertEquals(3, t.seeds(l -> 1, r, 9).size());
		PlayHistory.get().clear();
		assertTrue(Taste.ofHistory().isEmpty());
	}

	@Test
	public void genresPlayedMostComeFirst() {
		PlayHistory.get().clear();
		List<Mood> all = Mood.all(true);
		assertEquals(all, RadioPlayer.get().genres(false));
		assertEquals(0, RadioPlayer.get().genres(true).size());
		String[][] songs = {{"m1", "Metal,Thrashing,Popular,Rock"}, {"k1", "Korea R&B/Soul/Ballads,Party"}, {"m2", "True metal"}};
		for (String[] s : songs) {
			PlayHistory.get().played(new Song("youtube:" + s[0], s[0], s[0], 0, 0));
			ReflectionHelpers.callInstanceMethod(RadioPlayer.get(), "setKinds",
					ClassParameter.from(String.class, s[0]),
					ClassParameter.from(List.class, List.of(s[1].split(","))));
		}
		assertEquals("[METAL, ROCK, RNB, KPOP]", RadioPlayer.get().genres(true).toString());
		assertEquals(Mood.METAL, RadioPlayer.get().genres(false).get(0));
		assertEquals(all.size(), RadioPlayer.get().genres(false).size());
		PlayHistory.get().clear();
	}
}
