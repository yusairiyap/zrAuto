package me.aap.fermata.spotify;

import static org.junit.Assert.assertEquals;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import me.aap.fermata.spotify.SpotifyImportModel.Track;
import me.aap.fermata.spotify.SpotifyOriginals.Song;
import me.aap.fermata.spotify.SpotifyPlaylistSync.Found;

/** What a sync finds missing in a playlist: new songs, those removed from it, those left out; and nothing that is there. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SpotifyMissingTest {
	private static final Track STAY = new Track("Stay", "Fern", 200_000);
	private static final Track HOME = new Track("Home", "The Overpass", 180_000);
	private static final Track LANTERNS = new Track("Paper Lanterns", "Mira Vale", 210_000);
	private final Set<String> known = new HashSet<>();
	private final Set<String> skip = new HashSet<>();
	private final List<Song> songs = new ArrayList<>();
	private final List<String> files = new ArrayList<>();
	private int limit = 100;

	@Before
	public void setUp() {
		SpotifyOriginals.forget();
	}

	/** A song a sync added earlier. */
	private void synced(String id, Track t) {
		SpotifyOriginals.add(Map.of(id, t));
		known.add(SpotifyPlaylistSync.key(t));
		songs.add(new Song(id, t.title, null, null));
	}

	private String find(Track... tracks) {
		SpotifyOriginals.learn(List.of(tracks), known, songs);
		StringBuilder b = new StringBuilder();
		for (Found f : SpotifyPlaylistSync.find(List.of(tracks), known, skip, songs, files, limit)) {
			b.append((b.length() == 0) ? "" : ", ").append(f.track.title).append(' ')
					.append((f.kind == Found.NEW) ? "new" : (f.kind == Found.REMOVED) ? "removed" : "left out").append(f.sure ? "" : "?");
		}
		return b.toString();
	}

	@Test
	public void nothingMissing() {
		synced("a", STAY);
		synced("b", HOME);
		assertEquals("", find(STAY, HOME));
	}

	/** What zr asked for: a song removed from the playlist comes back from Spotify. */
	@Test
	public void aRemovedSongComesBack() {
		synced("a", STAY);
		synced("b", HOME);
		songs.remove(0);
		assertEquals("Paper Lanterns new, Stay removed", find(LANTERNS, STAY, HOME));
		assertEquals("with the video it had", "a", SpotifyOriginals.videoOf(SpotifyPlaylistSync.key(STAY)));
	}

	@Test
	public void leftOutStaysOut() {
		synced("a", STAY);
		songs.clear();
		skip.add(SpotifyPlaylistSync.key(STAY));
		skip.add(SpotifyPlaylistSync.key(HOME));
		assertEquals("Stay left out, Home left out", find(STAY, HOME));
		// Added by the user in some other way since.
		SpotifyOriginals.add(Map.of("c", HOME));
		songs.add(new Song("c", "Home", null, null));
		assertEquals("Stay left out", find(STAY, HOME));
	}

	/** The user chose another video for it: still that song. */
	@Test
	public void anotherVideoIsNotMissing() {
		synced("a", STAY);
		SpotifyOriginals.set("z", STAY);
		songs.set(0, new Song("z", "Something else altogether", null, null));
		assertEquals("", find(STAY));
		songs.clear();
		assertEquals("Stay removed", find(STAY));
		assertEquals("the chosen one is the one that comes back", "z", SpotifyOriginals.videoOf(SpotifyPlaylistSync.key(STAY)));
	}

	/** Synced before it was kept what each video is: told apart where possible, never doubled. */
	@Test
	public void anOldPlaylist() {
		known.addAll(List.of("stay|fern", "home|the overpass", "paper lanterns|mira vale"));
		songs.add(new Song("a", "Fern - Stay (Official Video)", "Fern", null));
		songs.add(new Song("b", "Lantern song", "Someone", null));
		songs.add(new Song("c", "HOME lyrics", "Lyrics channel", null));
		assertEquals("Paper Lanterns removed?", find(STAY, HOME, LANTERNS));
	}

	@Test
	public void twoTracksWithOneVideo() {
		Track again = new Track("Stay - Remastered 2011", "Fern", 200_000);
		synced("a", STAY);
		known.add(SpotifyPlaylistSync.key(again));
		// The search for the second found the video of the first.
		SpotifyOriginals.addTwin("a", SpotifyPlaylistSync.key(again));
		assertEquals("", find(STAY, again));
		songs.clear();
		assertEquals("Stay removed, Stay - Remastered 2011 removed", find(STAY, again));
	}

	@Test
	public void aFileOfThatNameIsTheSong() {
		known.add("paper lanterns|mira vale");
		files.add("mira vale - paper lanterns.mp3");
		assertEquals("", find(LANTERNS));
	}

	/** Of the Liked Songs only the newest are new; one that was given to the playlist comes back however old it is. */
	@Test
	public void olderLikes() {
		synced("a", STAY);
		songs.clear();
		limit = 1;
		assertEquals("Home new, Stay removed", find(HOME, LANTERNS, STAY));
	}

	@Test
	public void theSameTrackTwiceOnSpotify() {
		assertEquals("Home new", find(HOME, new Track("Home", "The Overpass", 180_000)));
	}
}
