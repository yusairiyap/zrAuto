package me.aap.fermata.ytcaptions;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

import me.aap.fermata.discover.SongName;

/** LRCLIB's answers: which one is the song, and its lines. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = android.app.Application.class)
public class LrcLibTest {
	private static final SongName SONG = new SongName("Paper Boats", "Nora Vale", null, 200_000);
	private static final String LRC = "[ar:Nora Vale]\n[00:12.50]Fold the morning\n[00:15.00][01:15.00]Set it down\n[00:18.123] <00:18.20>Watch <00:18.90>it go\n[00:22.00]\n[02:00.00]The last one";

	private static JSONObject entry(int id, String title, String artist, double seconds, String synced, String plain) throws Exception {
		return new JSONObject().put("id", id).put("trackName", title).put("artistName", artist).put("duration", seconds)
				.put("instrumental", false).put("syncedLyrics", (synced == null) ? JSONObject.NULL : synced).put("plainLyrics", (plain == null) ? JSONObject.NULL : plain);
	}

	private static int chosen(JSONObject... l) {
		JSONArray a = new JSONArray();
		for (JSONObject o : l) a.put(o);
		JSONObject o = LrcLib.choose(a, SONG);
		return (o == null) ? 0 : o.optInt("id");
	}

	@Test
	public void theLinesAreInTheOrderTheyAreSung() {
		List<YtCaptions.Cue> l = LrcLib.parseLrc(LRC);
		StringBuilder b = new StringBuilder();
		for (YtCaptions.Cue c : l) b.append(c.start).append('-').append(c.end).append(' ').append(c.text).append('\n');
		assertEquals("12500-15000 Fold the morning\n15000-18123 Set it down\n18123-22000 Watch it go\n75000-87000 Set it down\n120000-132000 The last one\n", b.toString());
	}

	@Test
	public void theTimesAreMovedByTheOffset() {
		assertEquals(9500, LrcLib.parseLrc("[offset:+500]\n[00:10.00]x").get(0).start);
		assertEquals(10_500, LrcLib.parseLrc("[offset:-500]\n[00:10.00]x").get(0).start);
	}

	@Test
	public void theSongItselfIsChosen() throws Exception {
		assertEquals(2, chosen(entry(1, "Paper Boats", "Nora Vale", 260, LRC, "x"), entry(2, "Paper Boats", "Nora Vale", 201, LRC, "x")));
		// With times before without.
		assertEquals(2, chosen(entry(1, "Paper Boats", "Nora Vale", 200, null, "x"), entry(2, "paper boats (Live)", "Nora Vale", 203, LRC, null)));
		// Somebody else's song of the same name, unless it is just as long.
		assertEquals(0, chosen(entry(1, "Paper Boats", "Other Band", 180, LRC, "x")));
		assertEquals(1, chosen(entry(1, "Paper Boats", "ノラ・ヴェイル", 200, LRC, "x")));
		assertEquals(0, chosen(entry(1, "Paper Planes", "Nora Vale", 200, LRC, "x")));
		assertEquals(0, chosen(entry(1, "Paper Boats", "Nora Vale", 200, null, null)));
		assertEquals(0, chosen());
	}

	@Test
	public void linesOfAnotherRecordingDoNotFollowTheSong() throws Exception {
		assertTrue(LrcLib.read(entry(1, "Paper Boats", "Nora Vale", 202, LRC, "x"), 200_000).timed);
		YtCaptions.Result r = LrcLib.read(entry(1, "Paper Boats", "Nora Vale", 230, LRC, "x"), 200_000);
		assertFalse(r.timed);
		assertEquals(5, r.cues.size());
		r = LrcLib.read(entry(1, "Paper Boats", "Nora Vale", 200, null, "One\n\nTwo\r\nThree"), 200_000);
		assertFalse(r.timed);
		assertEquals(3, r.cues.size());
		assertTrue(r.track.isLrcLib());
		assertTrue(LrcLib.read(entry(1, "Paper Boats", "Nora Vale", 200, null, null), 200_000).isEmpty());
	}

	@Test
	public void nothingIsAGuess() throws Exception {
		assertNull(LrcLib.choose(new JSONArray("[null, {}, {\"trackName\":\"Paper Boats\"}]"), SONG));
	}
}
