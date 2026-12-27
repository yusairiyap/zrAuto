package me.aap.fermata.discover;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.support.v4.media.session.PlaybackStateCompat;

import androidx.annotation.Nullable;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.utils.app.App;

/**
 * How far the long ones (a podcast, a mix) were played, by the {@link Song#id} of each, however they were played: the music queue
 * itself only knows the place in its current song. Android Auto's media screen shows it, and goes on from there. Part of what
 * Recently played remembers: not kept while that is off, and cleared with it.
 */
public final class LongPlays {
	/** From this length on: nobody goes back to the middle of a song. */
	static final long LONG_MS = 10 * 60_000;
	/** Played for less than this, it was only looked at: what was known stays. */
	private static final long LEAST_MS = 60_000;
	private static final int MAX = 100;
	private static final Pattern LISTS = Pattern.compile("^(playlist:\\d+:|favorite:)");
	private static final LongPlays instance = new LongPlays();
	private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
	/** What played at the last state: it is only known how far it got once something else follows. */
	@Nullable
	private PlayableItem item;
	private String id;
	private long pos;
	private long at;
	private float speed;

	private LongPlays() {
	}

	public static LongPlays get() {
		return instance;
	}

	/** Where {@code pos} is in something {@code duration} long. */
	public record Place(long pos, long duration) {
		public double part() {
			return Math.min(1, (double) pos / duration);
		}
	}

	private static SharedPreferences prefs() {
		return App.get().getSharedPreferences("long_plays", Context.MODE_PRIVATE);
	}

	public void addListener(Runnable l) {
		listeners.add(l);
	}

	public void removeListener(Runnable l) {
		listeners.remove(l);
	}

	/** The song itself: in a playlist and in Favorites it has an id of that list, and its place is the same in all of them. */
	static String key(String id) {
		return LISTS.matcher(id).replaceFirst("");
	}

	/** Null when it is not a long one, was never begun, or was heard to its end. */
	@Nullable
	public Place find(@Nullable String id) {
		return (id == null) ? null : parse(prefs().getString(key(id), null));
	}

	@Nullable
	private static Place parse(@Nullable String s) {
		if (s == null) return null;
		String[] p = s.split(" ");
		try {
			Place l = new Place(Long.parseLong(p[0]), Long.parseLong(p[1]));
			return ((l.pos > 0) && (l.duration > 0)) ? l : null;
		} catch (RuntimeException ex) {
			return null;
		}
	}

	/** {@code i} is what plays or is paused at {@code st}; it is not looked at in any other state. */
	void state(PlaybackStateCompat st, @Nullable PlayableItem i) {
		int s = st.getState();
		boolean playing = s == PlaybackStateCompat.STATE_PLAYING;
		boolean settled = playing || (s == PlaybackStateCompat.STATE_PAUSED);
		Song g = settled ? Song.of(i) : null;
		String now = (g == null) ? null : key(g.id);
		boolean same = (now != null) && now.equals(id);
		// Skipped or stopped: how far it got is not told, only when it last was where.
		if (!same) save();
		if (!settled) {
			// The next state says where it goes on from.
			pos = played();
			speed = 0;
			return;
		}
		item = (g == null) ? null : i;
		id = now;
		pos = st.getPosition();
		at = SystemClock.elapsedRealtime();
		speed = playing ? st.getPlaybackSpeed() : 0;
		save();
	}

	private long played() {
		return pos + (long) ((SystemClock.elapsedRealtime() - at) * speed);
	}

	private void save() {
		if ((item == null) || item.isStream()) return;
		Long d = item.getDuration().peek();
		long p = played();
		if ((d == null) || (d < LONG_MS) || (p < LEAST_MS) || !PlayHistory.isRecording()) return;
		if (p >= d * 0.95) {
			remove(id);
			return;
		}
		SharedPreferences.Editor e = prefs().edit().putString(id, p + " " + d + ' ' + System.currentTimeMillis());
		Map<String, ?> all = prefs().getAll();
		if (all.size() >= MAX) {
			String oldest = null;
			long least = Long.MAX_VALUE;
			for (Map.Entry<String, ?> x : all.entrySet()) {
				long t = time(x.getValue());
				if (t >= least) continue;
				least = t;
				oldest = x.getKey();
			}
			if (!id.equals(oldest)) e.remove(oldest);
		}
		e.apply();
		DiagnosticLog.d(LogCat.MUSIC, "long track place kept", "id=" + id, "pos=" + (p / 1000) + 's', "of=" + (d / 1000) + 's');
		changed();
	}

	private static long time(Object o) {
		try {
			return Long.parseLong(o.toString().split(" ")[2]);
		} catch (RuntimeException ex) {
			return 0;
		}
	}

	void remove(String songId) {
		String id = key(songId);
		if (!prefs().contains(id)) return;
		prefs().edit().remove(id).apply();
		changed();
	}

	void clear() {
		// What is paused now is part of it.
		item = null;
		id = null;
		prefs().edit().clear().apply();
		changed();
	}

	private void changed() {
		for (Runnable l : listeners) l.run();
	}
}
