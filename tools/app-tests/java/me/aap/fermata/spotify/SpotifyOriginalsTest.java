package me.aap.fermata.spotify;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import me.aap.fermata.spotify.SpotifyImportModel.Track;
import me.aap.fermata.spotify.SpotifyOriginals.Song;

/** Which Spotify track a video of a playlist stands for: told only where it is clear, and kept. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SpotifyOriginalsTest {
	@Before
	public void setUp() {
		SpotifyOriginals.forget();
	}

	private static Track track(String title, String artists, String album) {
		Track t = new Track(title, artists, 200_000);
		t.album = album;
		return t;
	}

	/** videoId=title, in the order of the ids. */
	private static String match(List<Track> tracks, List<Track> gone, Song... songs) {
		Map<String, String> m = new TreeMap<>();
		SpotifyOriginals.match(tracks, gone, List.of(songs)).forEach((id, t) -> m.put(id, t.title));
		return m.toString();
	}

	@Test
	public void byTitleAndArtist() {
		assertEquals("{a=Déjà Vu (feat. Someone), b=Paper Lanterns - Remastered 2011}", match(
				List.of(track("Déjà Vu (feat. Someone)", "Mira Vale, Someone", null), track("Paper Lanterns - Remastered 2011", "The Overpass", null)),
				List.of(), new Song("a", "Deja vu [Official Video]", "MiraValeVEVO", null), new Song("b", "The Overpass: Paper Lanterns", "Some label", null)));
	}

	@Test
	public void aRemixIsNotTheSong() {
		List<Track> l = List.of(track("Stay", "Fern", null), track("Stay - Night Remix", "Fern", null));
		assertEquals("{a=Stay, b=Stay - Night Remix}", match(l, List.of(), new Song("a", "Stay", "Fern", null), new Song("b", "Stay (Night Remix)", "Fern", null)));
	}

	@Test
	public void theSameTitleTwice() {
		List<Track> l = List.of(track("Home", "Fern", null), track("Home", "Turbo Cassette", null));
		assertEquals("{a=Home}", match(l, List.of(), new Song("a", "Home", "Turbo Cassette", null)));
		assertEquals("Turbo Cassette", SpotifyOriginals.match(l, List.of(), List.of(new Song("a", "Home", "Turbo Cassette", null))).get("a").artists);
		// By neither of them: which one it was found for can't be told.
		assertEquals("{}", match(l, List.of(), new Song("a", "Home", "Lyrics channel", null)));
	}

	/** The case the search for alternatives is for: the video is another song, only the album kept with it tells. */
	@Test
	public void aWrongVideoByItsAlbum() {
		Song wrong = new Song("a", "Something else", "Someone else", "Night Drive");
		assertEquals("{a=Midnight Exit}", match(List.of(track("Midnight Exit", "The Overpass", "Night Drive"), track("Greenhouse", "Fern", "Plants")), List.of(), wrong));
		assertEquals("two tracks of that album", "{}", match(List.of(track("Midnight Exit", "The Overpass", "Night Drive"), track("Off Ramp", "The Overpass", "Night Drive")), List.of(), wrong));
		assertEquals("a track that is gone may be of it", "{}", match(List.of(track("Midnight Exit", "The Overpass", "Night Drive")), List.of(track("off ramp", "the overpass", null)), wrong));
		assertEquals("the one that is gone has its own video", "{a=Midnight Exit}", match(List.of(track("Midnight Exit", "The Overpass", "Night Drive")),
				List.of(track("off ramp", "the overpass", null)), wrong, new Song("b", "Off Ramp", "The Overpass", "Night Drive")));
	}

	@Test
	public void withoutSpaces() {
		assertEquals("{a=晴天}", match(List.of(track("晴天", "周杰倫", null)), List.of(), new Song("a", "周杰倫晴天MV", "Label", null)));
	}

	@Test
	public void keptAndNotOverwritten() {
		List<Song> songs = new ArrayList<>(List.of(new Song("a", "Greenhouse", "Fern", null)));
		// Not one of the tracks this playlist was given.
		SpotifyOriginals.learn(List.of(track("Greenhouse", "Fern", "Plants")), Set.of("other|fern"), songs);
		assertNull(SpotifyOriginals.get("a"));
		SpotifyOriginals.learn(List.of(track("Greenhouse", "Fern", "Plants")), Set.of("greenhouse|fern"), songs);
		SpotifyOriginals.add(Map.of("a", track("Another", "One", null), "b", track("B", "", null)));
		SpotifyOriginals.forget();
		Track t = SpotifyOriginals.get("a");
		assertEquals("Greenhouse / Fern / Plants / 200000", t.title + " / " + t.artists + " / " + t.album + " / " + t.durationMs);
		assertNull(SpotifyOriginals.get("b").album);
		assertEquals("B", SpotifyOriginals.get("b").searchQuery());
		SpotifyOriginals.set("a", track("Chosen", "By the user", null));
		assertEquals("Chosen", SpotifyOriginals.get("a").title);
		assertTrue(SpotifyPrefs.store().getStringArrayPref(me.aap.utils.pref.PreferenceStore.Pref.sa("SPOTIFY_SYNC_ORIGINALS")).length == 10);
	}
}
