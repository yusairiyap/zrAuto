package me.aap.fermata.discover;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import me.aap.fermata.spotify.SpotifyImportModel.Video;
import me.aap.fermata.spotify.YoutubeChannel;

/** What the play history, the radio and the new releases make of what they are given. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = android.app.Application.class)
public class DiscoverTest {
	private static final long DAY = 24 * 3600_000L;

	private static Video v(String id, String title, String artist) {
		return new Video(id, title, artist, null, -1);
	}

	private static String ids(List<Video> l) {
		StringBuilder b = new StringBuilder();
		for (Video v : l) b.append(v.videoId).append(' ');
		return b.toString().trim();
	}

	@Test
	public void recentlyPlayedAndTheCountAreSwitchedApart() {
		List<Song> l = PlayHistory.withPlayed(List.of(), new Song("a", "A", null, 0, 0), 10, true, true);
		// Recently played off: still counted, and what was there stays as it was.
		l = PlayHistory.withPlayed(l, new Song("b", "B", null, 0, 0), 20, false, true);
		l = PlayHistory.withPlayed(l, new Song("b", "B", null, 0, 0), 21, false, true);
		l = PlayHistory.withPlayed(l, new Song("a", "A", null, 0, 0), 22, false, true);
		Song a = l.get(0), b = l.get(1);
		assertEquals("a 10 2, b -21 2", a.id + ' ' + a.time + ' ' + a.plays + ", " + b.id + ' ' + b.time + ' ' + b.plays);
		// Counting off: only the time.
		l = PlayHistory.withPlayed(l, new Song("b", "B", null, 0, 0), 30, true, false);
		assertEquals("b 30 2", l.get(0).id + ' ' + l.get(0).time + ' ' + l.get(0).plays);
	}

	@Test
	public void aSongPlayedAgainMovesUpAndCounts() {
		List<Song> l = new ArrayList<>();
		l = PlayHistory.withPlayed(l, new Song("a", "A", "Artist", 0, 0), 1);
		l = PlayHistory.withPlayed(l, new Song("b", "B", null, 0, 0), 2);
		l = PlayHistory.withPlayed(l, new Song("a", "A", null, 0, 0), 3);
		assertEquals(2, l.size());
		assertEquals("a", l.get(0).id);
		assertEquals(2, l.get(0).plays);
		assertEquals(3, l.get(0).time);
		assertEquals("Artist", l.get(0).artist);
	}

	@Test
	public void theHistoryDoesNotGrowForEver() {
		List<Song> l = new ArrayList<>();
		for (int i = 0; i < 350; i++) l = PlayHistory.withPlayed(l, new Song("s" + i, "S" + i, null, 0, 0), i);
		assertEquals(300, l.size());
		assertEquals("s349", l.get(0).id);
	}

	@Test
	public void theStationStartsWithItsSong() {
		Video seed = v("s", "Seed", null);
		assertEquals("s a b", ids(RadioPlayer.fromSeed(seed, List.of(v("a", "A", "x"), v("s", "Seed", "Known"), v("b", "B", "y")))));
		assertEquals("Known", RadioPlayer.fromSeed(seed, List.of(v("s", "Seed", "Known"))).get(0).channel);
		assertEquals("b", ids(RadioPlayer.fresh(List.of(v("a", "A", "x"), v("b", "B", "y")), Set.of("a", "s"))));
	}

	@Test
	public void aStationIsKeptOnceAndInItsPlace() {
		List<Song> l = new ArrayList<>();
		l.add(RadioPlayer.stationOf(Mood.CHILL));
		l = RadioPlayer.withStation(l, new Song("a", "A", null, 0, 0), 1);
		// The moods are always there: one kept by an earlier version goes.
		assertEquals("[A]", l.toString());
		l = RadioPlayer.withStation(l, new Song("b", "B", null, 0, 0), 2);
		assertEquals("[B, A]", l.toString());
		l = RadioPlayer.withStation(l, new Song("a", "A", null, 0, 0), 3);
		assertEquals("[B, A]", l.toString());
		assertEquals(3, l.get(1).time);
		for (int i = 0; i < 30; i++) l = RadioPlayer.withStation(l, new Song("s" + i, "S" + i, null, 0, 0), i);
		assertEquals(20, l.size());
		assertEquals("s29", l.get(0).id);
	}

	@Test
	public void aMoodHasTheUsersArtistsAmongTheOthers() {
		List<String> mine = List.of("Dato' Sudirman", "Dakku");
		assertTrue(RadioPlayer.isBy(v("1", "Pelangi Petang", "Dato' Sudirman - Topic"), mine));
		assertTrue(RadioPlayer.isBy(v("2", "Dakku - Something", "Some Label"), mine));
		assertTrue(RadioPlayer.isBy(v("3", "Song", "DakkuVEVO"), mine));
		assertEquals(false, RadioPlayer.isBy(v("4", "Best of Dakkuma", "Dakkuma"), mine));
		assertEquals(false, RadioPlayer.isBy(v("5", "Song", null), mine));

		List<Video> own = List.of(v("a", "A", "x"), v("b", "B", "x"));
		List<Video> like = List.of(v("a", "A", "x"), v("1", "1", "y"), v("2", "2", "y"), v("1", "1", "y"), v("3", "3", "y"), v("4", "4", "y"), v("5", "5", "y"));
		assertEquals("a 1 2 b 3 4 5", ids(RadioPlayer.mixed(own, like)));
		assertEquals("a b", ids(RadioPlayer.mixed(own, List.of())));
	}

	@Test
	public void moodStationsTakeTurnsAndKeepToSongs() {
		assertEquals("a c b d", ids(RadioPlayer.inTurns(List.of(List.of(v("a", "A", "x"), v("b", "B", "x")), List.of(v("c", "C", "x"), v("a", "A", "x"), v("d", "D", "x"))))));
		assertEquals(0, RadioPlayer.inTurns(List.of()).size());
		assertTrue(RadioPlayer.isSong(v("1", "Sephia", "Sheila On 7")));
		assertEquals(false, RadioPlayer.isSong(v("2", "Kangen (Reverse Version)", "x")));
		assertEquals(false, RadioPlayer.isSong(v("3", "XG & AIKI Dance perform practice ver.", "x")));
		assertEquals(false, RadioPlayer.isSong(new Video("4", "Best of 2000s", "x", null, 3600_000)));
	}

	@Test
	public void whatIsPlayedOftenOutlastsWhatWasPlayedOnce() {
		List<Song> l = new ArrayList<>();
		for (int k = 0; k < 3; k++) l = PlayHistory.withPlayed(l, new Song("mine", "Mine", null, 0, 0), k);
		for (int i = 0; i < 350; i++) l = PlayHistory.withPlayed(l, new Song("s" + i, "S" + i, null, 0, 0), i);
		assertEquals(300, l.size());
		assertEquals("mine", l.get(299).id);
		assertEquals(3, l.get(299).plays);
	}

	@Test
	public void newReleasesAreRecentSongsOnce() {
		long now = 100 * DAY;
		List<YoutubeChannel.Release> feed = new ArrayList<>();
		feed.add(new YoutubeChannel.Release(v("1", "Band - Song (Official Video)", "Band"), now - DAY));
		feed.add(new YoutubeChannel.Release(v("2", "Band - Song (Lyric Video)", "Band"), now - 2 * DAY));
		feed.add(new YoutubeChannel.Release(v("3", "Tour teaser", "Band"), now - 2 * DAY));
		feed.add(new YoutubeChannel.Release(v("4", "Other", "Band"), now - 3 * DAY));
		feed.add(new YoutubeChannel.Release(v("5", "Third", "Band"), now - 4 * DAY));
		feed.add(new YoutubeChannel.Release(v("6", "Old", "Band"), now - 60 * DAY));
		StringBuilder b = new StringBuilder();
		for (YoutubeChannel.Release r : NewReleases.pick(feed, now)) b.append(r.video.videoId);
		assertEquals("14", b.toString());
		assertTrue(NewReleases.pick(feed.subList(5, 6), now).isEmpty());
	}

	@Test
	public void theArtistsPlayedMostComeFirst() {
		Map<String, NewReleases.Artist> m = new HashMap<>();
		NewReleases.add(m, "1", "One", 1);
		NewReleases.add(m, "2", "Two", 2);
		NewReleases.add(m, "3", "one", 5);
		NewReleases.add(m, "4", null, 5);
		List<NewReleases.Artist> l = NewReleases.best(m);
		assertEquals(2, l.size());
		assertEquals("One", l.get(0).name);
		assertEquals(6, l.get(0).score);
	}

	@Test
	public void carRowsKeepTheirOrderAndTakeInNewOnes() {
		assertEquals(List.of(CarRow.values()), CarRow.ordered(new String[0]));
		List<CarRow> l = CarRow.ordered(new String[]{"MOODS", "GONE", "RECENT", "MOODS"});
		assertEquals(CarRow.values().length, l.size());
		assertTrue(l.indexOf(CarRow.MOODS) < l.indexOf(CarRow.RECENT));
		assertEquals(CarRow.SHORTCUTS, l.get(0));
	}
}
