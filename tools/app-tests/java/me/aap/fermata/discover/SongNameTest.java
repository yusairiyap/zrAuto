package me.aap.fermata.discover;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** A song's own name and artist, out of what a video is called. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = android.app.Application.class)
public class SongNameTest {
	private static void is(String artist, String song, String videoTitle, String channel) {
		SongName s = SongName.of(videoTitle, channel, 200_000);
		assertEquals(videoTitle, artist + " / " + song, s.artist() + " / " + s.title());
	}

	@Test
	public void theNameIsReadOutOfAVideosTitle() {
		is("Nora Vale", "Paper Boats", "Nora Vale - Paper Boats (Official Music Video)", "NoraValeVEVO");
		is("Nora Vale", "Paper Boats", "Nora Vale – Paper Boats [Official Audio]", "Nora Vale");
		is("Nora Vale", "Paper Boats", "Nora Vale - Paper Boats Official Video HD", "Some Label");
		is("Nora Vale", "Paper Boats", "Paper Boats", "Nora Vale - Topic");
		is("Nora Vale", "Paper Boats", "Paper Boats (Lyric Video)", "NoraValeVEVO");
		is("Nora Vale", "Paper Boats", "Paper Boats - Nora Vale", "Nora Vale");
		is("Nora Vale", "Paper Boats (Live at the Pier)", "Nora Vale - Paper Boats (Live at the Pier)", "Nora Vale");
		is("Nora Vale", "Paper Boats (Official Remix)", "Nora Vale - Paper Boats (Official Remix)", "Nora Vale");
		is("Nora Vale", "Paper Boats", "Nora Vale - Paper Boats (Official Video) | Tidal Records", "Tidal Records");
		is("LUMI", "PAPER BOATS", "LUMI 'PAPER BOATS' MV", "LumiLabels");
		is("ルミ", "紙の舟", "ルミ「紙の舟」Music Video", "ルミ Official");
		is("A-Side", "No-Show", "A-Side - No-Show", "A-Side");
	}

	@Test
	public void sameNamesAreToldHoweverTheyAreWritten() {
		assertTrue(SongName.same("Paper Boats (feat. Ilo)", "paper boats"));
		assertTrue(SongName.same("Café del Mar", "Cafe Del Mar"));
		assertFalse(SongName.same("Paper Boats", "Paper Planes"));
		assertFalse(SongName.same("", ""));
		assertTrue(SongName.within("Nora Vale, Ilo", "Nora Vale"));
		assertEquals("Paper Boats", SongName.of("Nora Vale - Paper Boats ft. Ilo", "Nora Vale", 0).searchTitle());
	}

	@Test
	public void onlyVideosOfSongsAreSongs() {
		assertTrue(SongName.looksLikeSong("Nora Vale - Paper Boats (Official Video)", "Tidal Records", 200_000));
		assertTrue(SongName.looksLikeSong("Paper Boats", "Nora Vale - Topic", 200_000));
		assertFalse(SongName.looksLikeSong("How to fold a paper boat", "Crafts at home", 200_000));
		assertFalse(SongName.looksLikeSong("Nora Vale - Paper Boats (Official Video)", "Tidal Records", 50 * 60_000));
	}

	@Test
	public void nothingIsRememberedWhileListeningIsPrivate() {
		for (String u : new String[]{"https://m.youtube.com/api/stats/playback?docid=x", "https://s.youtube.com/api/stats/watchtime?docid=x",
				"https://www.youtube.com/api/stats/delayplay?x=1", "https://m.youtube.com/youtubei/v1/log_event?alt=json"}) {
			assertTrue(u, PrivateListening.isWatchReport(android.net.Uri.parse(u)));
		}
		for (String u : new String[]{"https://m.youtube.com/youtubei/v1/player", "https://m.youtube.com/api/stats/qoe?x=1", "https://m.youtube.com/watch?v=x",
				"https://rr1---sn.googlevideo.com/videoplayback", "https://notyoutube.com/api/stats/playback", "about:blank"}) {
			assertFalse(u, PrivateListening.isWatchReport(android.net.Uri.parse(u)));
		}
	}
}
