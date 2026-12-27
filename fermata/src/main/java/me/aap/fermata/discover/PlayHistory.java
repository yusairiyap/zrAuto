package me.aap.fermata.discover;

import java.util.ArrayList;
import java.util.List;

import me.aap.fermata.ui.activity.MainActivityPrefs;

/**
 * What was played, latest first, each song once with how often: Recently played, Most played, and what New releases looks at. The two
 * are cleared apart: a song without a time is no longer among the ones played recently, one without plays starts to be counted again.
 * They are switched off apart too: played with Recently played off, a song has the time as a negative number, which only says that it
 * was listened to lately (see {@link Taste}).
 */
public final class PlayHistory extends SongStore {
	private static final int MAX = 300;
	private static final PlayHistory instance = new PlayHistory();

	private PlayHistory() {
		super("play_history");
	}

	public static PlayHistory get() {
		return instance;
	}

	/** Whether songs go into Recently played now: switched on, and not in Private Mode. */
	public static boolean isRecording() {
		return DiscoverPrefs.is(DiscoverPrefs.HISTORY) && !MainActivityPrefs.get().isPrivateModeEnabled();
	}

	/** Whether plays are counted now (Most played, genres and moods): switched on, and not in Private Mode. */
	public static boolean isCounting() {
		return DiscoverPrefs.is(DiscoverPrefs.COUNT_PLAYS) && !MainActivityPrefs.get().isPrivateModeEnabled();
	}

	void played(Song s) {
		boolean recent = isRecording();
		boolean count = isCounting();
		if (recent || count) save(withPlayed(list(), s, System.currentTimeMillis(), recent, count));
	}

	static List<Song> withPlayed(List<Song> old, Song s, long now) {
		return withPlayed(old, s, now, true, true);
	}

	/** {@code recent}: it goes into Recently played; {@code count}: it is counted. */
	static List<Song> withPlayed(List<Song> old, Song s, long now, boolean recent, boolean count) {
		List<Song> l = new ArrayList<>(Math.min(MAX, old.size() + 1));
		int plays = count ? 1 : 0;
		String artist = s.artist;
		if (!recent) now = -now;
		for (Song o : old) {
			if (!o.id.equals(s.id)) continue;
			plays += o.plays;
			if (artist == null) artist = o.artist;
			// It was there already, and stays where it was.
			if (!recent && (o.time > 0)) now = o.time;
		}
		l.add(new Song(s.id, s.title, artist, now, plays));
		for (Song o : old) if (!o.id.equals(s.id)) l.add(o);
		// The oldest goes, one played only once before any the user came back to: those are the most played.
		while (l.size() > MAX) {
			int i = l.size() - 1;
			while ((i > MAX / 2) && (l.get(i).plays > 1)) i--;
			l.remove((i > MAX / 2) ? i : (l.size() - 1));
		}
		return l;
	}

	/** Recently played: latest first. */
	public List<Song> recent() {
		List<Song> l = list();
		l.removeIf(s -> s.time <= 0);
		l.sort((a, b) -> Long.compare(b.time, a.time));
		return l;
	}

	/** The songs played more than once, most first. */
	public List<Song> most() {
		List<Song> l = list();
		l.removeIf(s -> s.plays < 2);
		l.sort((a, b) -> Integer.compare(b.plays, a.plays));
		return l;
	}

	public void remove(String id) {
		List<Song> l = list();
		LongPlays.get().remove(id);
		if (l.removeIf(s -> s.id.equals(id))) save(l);
	}

	/** Empties Recently played. What is counted for Most played stays, everything else is forgotten. */
	public void clearRecent() {
		LongPlays.get().clear();
		RadioPlayer.get().forgetTaste();
		List<Song> l = new ArrayList<>();
		for (Song s : list()) if ((s.plays > 1) || (s.time < 0)) l.add(new Song(s.id, s.title, s.artist, Math.min(0, s.time), s.plays));
		save(l);
	}

	/** Empties Most played: every song is counted from nothing again. Recently played stays as it is. */
	public void clearMost() {
		RadioPlayer.get().forgetTaste();
		List<Song> l = new ArrayList<>();
		for (Song s : list()) if (s.time > 0) l.add(new Song(s.id, s.title, s.artist, s.time, 0));
		save(l);
	}

	public void clear() {
		LongPlays.get().clear();
		RadioPlayer.get().forgetTaste();
		save(new ArrayList<>());
	}
}
