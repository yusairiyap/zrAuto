package me.aap.fermata.discover;

import java.util.ArrayList;
import java.util.List;

import me.aap.fermata.ui.activity.MainActivityPrefs;

/** What was played, latest first, each song once with how often: Recently played, and what New releases looks at. */
public final class PlayHistory extends SongStore {
	private static final int MAX = 300;
	private static final PlayHistory instance = new PlayHistory();

	private PlayHistory() {
		super("play_history");
	}

	public static PlayHistory get() {
		return instance;
	}

	/** Whether plays are being remembered now: switched on, and not in Private Mode. */
	public static boolean isRecording() {
		return DiscoverPrefs.is(DiscoverPrefs.HISTORY) && !MainActivityPrefs.get().isPrivateModeEnabled();
	}

	void played(Song s) {
		if (!isRecording()) return;
		save(withPlayed(list(), s, System.currentTimeMillis()));
	}

	static List<Song> withPlayed(List<Song> old, Song s, long now) {
		List<Song> l = new ArrayList<>(Math.min(MAX, old.size() + 1));
		int plays = 1;
		String artist = s.artist;
		for (Song o : old) {
			if (!o.id.equals(s.id)) continue;
			plays += o.plays;
			if (artist == null) artist = o.artist;
		}
		l.add(new Song(s.id, s.title, artist, now, plays));
		for (Song o : old) {
			if (l.size() >= MAX) break;
			if (!o.id.equals(s.id)) l.add(o);
		}
		return l;
	}

	public void remove(String id) {
		List<Song> l = list();
		if (l.removeIf(s -> s.id.equals(id))) save(l);
	}

	public void clear() {
		save(new ArrayList<>());
	}
}
