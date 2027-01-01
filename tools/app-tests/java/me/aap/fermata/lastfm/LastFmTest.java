package me.aap.fermata.lastfm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import me.aap.fermata.lastfm.ScrobbleQueue.Scrobble;

/** When a song counts as listened to, what is told of it, and that nothing is lost without a connection. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class LastFmTest {
	private static final long SONG = 200_000;

	@Before
	public void setUp() {
		ScrobbleQueue.clear();
	}

	@Test
	public void halfOfASongCounts() {
		Play p = new Play("a", 1_700_000_000_123L);
		assertEquals(1_700_000_000L, p.began);
		p.update(true, 0, 1, 1000);
		assertEquals(100_000, p.left(SONG, 1000));
		assertEquals(40_000, p.left(SONG, 61_000));
		// Paused for an hour: that is not listening.
		p.update(false, 60_000, 1, 61_000);
		p.update(true, 60_000, 1, 3_661_000);
		assertEquals(40_000, p.left(SONG, 3_661_000));
		// Jumping to the end is not listening either.
		p.update(true, 190_000, 1, 3_671_000);
		assertEquals(30_000, p.left(SONG, 3_671_000));
		assertEquals(0, p.left(SONG, 3_701_000));
	}

	@Test
	public void fourMinutesOfALongOneAreEnough() {
		Play p = new Play("a", 0);
		p.update(true, 0, 1, 0);
		assertEquals(240_000, p.left(15 * 60_000, 0));
		assertEquals(240_000, p.left(0, 0));
		// Not a song: too short, or a whole mix.
		assertEquals(-1, p.left(30_000, 0));
		assertEquals(-1, p.left(60 * 60_000, 0));
		// Played faster, it is over sooner.
		p.update(true, 0, 2, 0);
		assertEquals(50_000, p.left(SONG, 0));
	}

	@Test
	public void aSongOnRepeatCountsEveryTime() {
		Play p = new Play("a", 0);
		p.update(true, 0, 1, 0);
		assertFalse(p.isAgain(0, 60_000));
		p.setDone();
		assertEquals(-1, p.left(SONG, 150_000));
		assertFalse(p.isAgain(150_000, 150_000));
		assertTrue(p.isAgain(300, 200_500));
	}

	@Test
	public void aSongPlayedInPrivateIsNotTold() {
		Play p = new Play("a", 0);
		p.update(true, 0, 1, 0);
		p.setSecret();
		assertEquals(-1, p.left(SONG, 150_000));
		// The next time round it is a play of its own.
		assertTrue(p.isAgain(0, 200_000));
	}

	@Test
	public void whatWasHeardWaitsUntilItIsSent() {
		for (int i = 0; i < 60; i++) ScrobbleQueue.add(new Scrobble("Nora Vale", "Song " + i, (i == 0) ? "Tides" : null, 200, 1_700_000_000L + i));
		List<Scrobble> l = ScrobbleQueue.next(1_700_000_100L, ScrobbleQueue.BATCH);
		assertEquals(50, l.size());
		assertEquals("Song 0", l.get(0).title());
		assertEquals("Tides", l.get(0).album());
		ScrobbleQueue.remove(l);
		l = ScrobbleQueue.next(1_700_000_100L, ScrobbleQueue.BATCH);
		assertEquals(10, l.size());
		assertEquals("Song 50", l.get(0).title());
		// Last.fm does not take what is older than two weeks.
		assertEquals(4, ScrobbleQueue.next(1_700_000_056L + ScrobbleQueue.OLDEST_S, ScrobbleQueue.BATCH).size());
		assertEquals(1, ScrobbleQueue.next(1_700_000_056L + ScrobbleQueue.OLDEST_S, 1).size());
		assertEquals(4, ScrobbleQueue.list().size());
	}

	@Test
	public void aBatchIsNumbered() {
		Map<String, String> m = new TreeMap<>(ScrobbleQueue.params(List.of(new Scrobble("A", "S", null, 0, 5), new Scrobble("B", "T", "L", 200, 6))));
		assertEquals("{album[1]=L, artist[0]=A, artist[1]=B, duration[1]=200, timestamp[0]=5, timestamp[1]=6, track[0]=S, track[1]=T}", m.toString());
	}

	@Test
	public void callsAreSigned() {
		// The MD5 of "api_keyKEYmethodauth.getSessiontokenTOKENSECRET".
		TreeMap<String, String> p = new TreeMap<>(Map.of("token", "TOKEN", "method", "auth.getSession", "api_key", "KEY"));
		assertEquals("5479efdba54a79385144dca24a423b8a", LastFmApi.sign(p, "SECRET"));
	}

	@Test
	public void itsErrorsAreUnderstood() throws IOException {
		assertEquals("x", LastFmApi.read(200, "{\"token\":\"x\"}").optString("token"));
		List<Integer> again = new ArrayList<>();
		for (int e : new int[]{4, 9, 10, 11, 16, 29}) {
			try {
				LastFmApi.read(403, "{\"error\":" + e + ",\"message\":\"no\"}");
				fail();
			} catch (LastFmApi.Refused ex) {
				assertEquals(e, ex.error);
				if (ex.isTemporary()) again.add(e);
			}
		}
		assertEquals(List.of(11, 16, 29), again);
		try {
			LastFmApi.read(502, "<html>");
			fail();
		} catch (LastFmApi.Refused ex) {
			fail();
		} catch (IOException expected) {
		}
	}
}
