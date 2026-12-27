package me.aap.fermata.addon.music;

import static me.aap.utils.async.Completed.completed;
import static me.aap.utils.async.Completed.completedNull;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.support.v4.media.MediaMetadataCompat;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import me.aap.fermata.R;
import me.aap.fermata.discover.RadioPlayer;
import me.aap.fermata.discover.VideoItem;
import me.aap.fermata.media.lib.ExtRoot;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.pref.BrowsableItemPrefs;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.log.Log;

/**
 * The Music tab's play queue: an ordered, user-editable list of {@link MusicTrackItem}s, persisted
 * across restarts. It's a regular browsable container as far as the rest of the app is concerned,
 * so the media session's next/prev, Android Auto's queue view and the shared Repeat/Shuffle
 * preferences (stored on this item's own prefs) all work on it the same as on a folder --
 * with the order always being the queue's own, never sorted.
 */
public class MusicQueue extends ExtRoot {
	public static final String ID = "music";
	static final String SCHEME = "music";
	private static final String PREFS_NAME = "music_queue";
	private static final String KEY_TRACKS = "tracks";
	private static final String KEY_SERIAL = "serial";
	private static final String KEY_CURRENT = "current";
	private static final String KEY_POSITION = "position";
	private static final String KEY_SHUFFLE = "shuffle";
	private final SharedPreferences store;
	private final List<MusicTrackItem> tracks = new ArrayList<>();
	private final List<Listener> listeners = new ArrayList<>(2);
	private final Random random = new Random();
	@Nullable
	private List<MusicTrackItem> shuffleOrder;
	// Where the playing track was when it got removed from the queue: "next" carries on from there.
	private int removedCurrentIdx = -1;
	// See addAfter(): the track "Play next" last queued behind, and the last track it queued there.
	@Nullable
	private MusicTrackItem insertAfterCurrent;
	@Nullable
	private MusicTrackItem insertAfterLast;
	private long serial;

	// Shuffle turned on or off, from anywhere (the Music tab, Home's card, the session, Android Auto): the play order
	// changes, so the listeners are told, as for any other change. Only the setting changed before, and the Queue card,
	// which only follows the listeners, kept the old order. Kept in a field: the prefs hold their listeners weakly.
	private final PreferenceStore.Listener shuffleListener = (s, prefs) -> {
		if ((s == this) && prefs.contains(BrowsableItemPrefs.SHUFFLE)) changed();
	};

	MusicQueue(MediaLib lib) {
		super(ID, lib);
		store = lib.getContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
		load();
		addBroadcastListener(shuffleListener);
	}

	public interface Listener {
		void onQueueChanged(MusicQueue queue);
	}

	public void addListener(Listener l) {
		if (!listeners.contains(l)) listeners.add(l);
	}

	public void removeListener(Listener l) {
		listeners.remove(l);
	}

	@NonNull
	@Override
	public String getName() {
		return getLib().getContext().getString(R.string.music_queue);
	}

	@Override
	public int getIcon() {
		return R.drawable.music;
	}

	// A root: the base implementations would look for a parent.
	@Override
	protected FutureSupplier<String> buildTitle() {
		return completed(getName());
	}

	@Override
	protected FutureSupplier<String> buildSubtitle() {
		int n = size();
		return completed(getLib().getContext().getResources()
				.getQuantityString(R.plurals.music_queue_size, n, n));
	}

	public synchronized List<MusicTrackItem> getTracks() {
		return new ArrayList<>(tracks);
	}

	public synchronized int size() {
		return tracks.size();
	}

	public synchronized boolean isEmpty() {
		return tracks.isEmpty();
	}

	public synchronized int indexOf(Item track) {
		return tracks.indexOf(track);
	}

	@Nullable
	public synchronized MusicTrackItem getTrack(int idx) {
		return ((idx >= 0) && (idx < tracks.size())) ? tracks.get(idx) : null;
	}

	@Nullable
	synchronized MusicTrackItem findTrack(String id) {
		for (MusicTrackItem t : tracks) {
			if (t.getId().equals(id)) return t;
		}
		return null;
	}

	/** The source id a library item is queued by -- see {@link MusicTrackItem#getSourceId()}. */
	static String sourceIdOf(PlayableItem i) {
		if (i instanceof MusicTrackItem t) return t.getSourceId();
		String orig = i.getOrigId();
		if ((orig != null) && orig.startsWith(MusicTrackItem.YT_PREFIX)) return orig;
		return i.getId();
	}

	private MusicTrackItem newTrack(PlayableItem src) {
		String sourceId = sourceIdOf(src);
		String id = SCHEME + ':' + (++serial);

		if (src instanceof MusicTrackItem t) {
			return new MusicTrackItem(id, this, sourceId, t.getSource(), t.getCachedTitle(),
					t.getArtistName(), t.getCachedDuration());
		}

		String name = src.getName();
		// What the item already knows (a Favorites or playlist entry has its channel and length stored with it), so the
		// row shows them from the start, not only once the song has played.
		String artist = null;
		long duration = 0;
		MediaMetadataCompat md = src.getMediaData().peek();
		if (md != null) {
			artist = emptyToNull(md.getString(MediaMetadataCompat.METADATA_KEY_ARTIST));
			duration = Math.max(0, md.getLong(MediaMetadataCompat.METADATA_KEY_DURATION));
		}
		if ((artist == null) && sourceId.startsWith(MusicTrackItem.YT_PREFIX)) {
			me.aap.fermata.addon.VideoTitleCache.VideoInfo vi = cachedVideoInfo(sourceId.substring(MusicTrackItem.YT_PREFIX.length()));
			if (vi != null) {
				artist = emptyToNull(vi.artist);
				if ((duration <= 0) && (vi.durationMs > 0)) duration = vi.durationMs;
			}
		}
		MusicTrackItem t = new MusicTrackItem(id, this, sourceId, src,
				((name == null) || name.isEmpty()) ? null : name, artist, duration);
		if ((artist == null) && (t.getVideoId() != null)) {
			// Metadata that is not loaded yet is read from the item itself, and the row follows.
			src.getMediaData().main().onSuccess(m -> {
				String a = (m == null) ? null : emptyToNull(m.getString(MediaMetadataCompat.METADATA_KEY_ARTIST));
				if (a != null) t.setInfo(null, a);
			});
		}
		return t;
	}

	@Nullable
	private static me.aap.fermata.addon.VideoTitleCache.VideoInfo cachedVideoInfo(String videoId) {
		for (me.aap.fermata.addon.FermataAddon a : me.aap.fermata.addon.AddonManager.get().getAddons()) {
			if (a instanceof me.aap.fermata.addon.VideoTitleCache c) return c.getCachedVideoInfo(videoId);
		}
		return null;
	}

	/**
	 * Replaces the whole queue with {@code items} (in order) and returns the new tracks, in the same
	 * order. With Shuffle on, the new shuffled order starts with the track at {@code first}, the one
	 * about to play.
	 */
	public List<MusicTrackItem> replace(List<? extends PlayableItem> items, int first) {
		List<MusicTrackItem> added;
		origin = listNameOf(items);

		synchronized (this) {
			tracks.clear();
			insertAfterCurrent = null;
			insertAfterLast = null;
			added = new ArrayList<>(items.size());
			for (PlayableItem i : items) added.add(newTrack(i));
			tracks.addAll(added);
			shuffleOrder = null;
			if ((first >= 0) && (first < added.size())) playOrder(added.get(first));
		}

		RadioPlayer.get().queueReplaced(isRadio(items));
		changed();
		return added;
	}

	/** The name of the playlist (or Favorites) the queue was last filled from, or null (a folder, a search, nothing known). */
	@androidx.annotation.Nullable
	private volatile String origin;

	@androidx.annotation.Nullable
	public String getOrigin() {
		return origin;
	}

	@androidx.annotation.Nullable
	private static String listNameOf(List<? extends PlayableItem> items) {
		if (items.isEmpty()) return null;
		MediaLib.BrowsableItem p = items.get(0).getParent();
		if ((p instanceof MediaLib.Playlist) || (p instanceof MediaLib.Favorites) || (p instanceof VideoItem.Source)) {
			String n = p.getName();
			return ((n == null) || n.isEmpty()) ? null : n;
		}
		return null;
	}

	private static boolean isRadio(List<? extends PlayableItem> items) {
		return !items.isEmpty() && (items.get(0).getParent() instanceof VideoItem.Source s) && s.radio;
	}

	/**
	 * Appends {@code items}, and lets go of what was played long before {@code playing} (all but the last {@code keep} of
	 * it): a radio goes on for hours, and its queue is saved and drawn as a whole.
	 */
	public List<MusicTrackItem> addTrimmed(List<? extends PlayableItem> items, MusicTrackItem playing, int keep) {
		synchronized (this) {
			List<MusicTrackItem> order = playOrder(null);
			int drop = order.indexOf(playing) - keep;
			if (drop > 0) {
				List<MusicTrackItem> old = new ArrayList<>(order.subList(0, drop));
				tracks.removeAll(old);
				if (shuffleOrder != null) shuffleOrder.removeAll(old);
			}
		}
		return add(items);
	}

	/** Appends {@code items} to the queue, and to the end of its shuffled order too, if any. */
	public List<MusicTrackItem> add(List<? extends PlayableItem> items) {
		List<MusicTrackItem> added;

		synchronized (this) {
			added = new ArrayList<>(items.size());
			for (PlayableItem i : items) added.add(newTrack(i));
			tracks.addAll(added);
			if (shuffleOrder != null) shuffleOrder.addAll(added);
		}

		changed();
		return added;
	}

	/**
	 * Inserts {@code items} to play right after {@code after} (or appends them when it's null or no
	 * longer queued), in the queue's own order and its shuffled order alike. Successive inserts
	 * after the same track line up behind each other -- the second "Play next" plays after the
	 * first, like any music player's queue -- rather than each one jumping ahead of the last.
	 */
	public List<MusicTrackItem> addAfter(@Nullable MusicTrackItem after,
																			 List<? extends PlayableItem> items) {
		List<MusicTrackItem> added;

		synchronized (this) {
			added = new ArrayList<>(items.size());
			for (PlayableItem i : items) added.add(newTrack(i));
			if (added.isEmpty()) return added;

			MusicTrackItem anchor = after;
			List<MusicTrackItem> order = playOrder(null);
			int ci = (after == null) ? -1 : order.indexOf(after);
			if ((ci != -1) && (after == insertAfterCurrent) && (insertAfterLast != null)) {
				int li = order.indexOf(insertAfterLast);
				// Still lined up right behind the current track: keep appending to that run.
				if (li > ci) anchor = insertAfterLast;
			}

			insertAt(tracks, anchor, added);
			if (shuffleOrder != null) insertAt(shuffleOrder, anchor, added);
			if (ci != -1) {
				insertAfterCurrent = after;
				insertAfterLast = added.get(added.size() - 1);
			}
		}

		changed();
		return added;
	}

	private static void insertAt(List<MusicTrackItem> list, @Nullable MusicTrackItem after,
															 List<MusicTrackItem> items) {
		int i = (after == null) ? -1 : list.indexOf(after);
		if (i == -1) list.addAll(items);
		else list.addAll(i + 1, items);
	}

	/**
	 * Moves the track {@code t} to play right after {@code current} (see {@link #addAfter}): "Play
	 * next" for a track that's already queued. False if either isn't queued.
	 */
	public boolean moveAfter(MusicTrackItem current, MusicTrackItem t) {
		synchronized (this) {
			if (current.equals(t)) return false;
			List<MusicTrackItem> order = playOrder(null);
			if (!order.contains(current) || !order.remove(t)) return false;
			int ci = order.indexOf(current);
			int to = ci + 1;
			if ((current == insertAfterCurrent) && (insertAfterLast != null) &&
					!insertAfterLast.equals(t)) {
				int li = order.indexOf(insertAfterLast);
				if (li > ci) to = li + 1;
			}
			order.add(to, t);
			insertAfterCurrent = current;
			insertAfterLast = t;
		}
		changed();
		return true;
	}

	/** Removes the track at {@code idx} of the play order (as the queue is shown). */
	public void remove(int idx) {
		synchronized (this) {
			List<MusicTrackItem> order = playOrder(null);
			if ((idx < 0) || (idx >= order.size())) return;
			MusicTrackItem t = order.get(idx);
			tracks.remove(t);
			if (shuffleOrder != null) shuffleOrder.remove(t);
			if (t.getId().equals(store.getString(KEY_CURRENT, null))) removedCurrentIdx = idx;
		}
		changed();
	}

	/** Moves a track within the play order (as the queue is shown). */
	public void move(int from, int to) {
		synchronized (this) {
			List<MusicTrackItem> order = playOrder(null);
			int size = order.size();
			if ((from < 0) || (from >= size) || (to < 0) || (to >= size) || (from == to)) return;
			order.add(to, order.remove(from));
		}
		changed();
	}

	/**
	 * The order the queue plays in, which is also how it's shown: while Shuffle is on, a fixed random
	 * order (starting from the track that was playing when it was turned on, kept as tracks are
	 * added, moved or removed, and saved with the queue), else the queue's own order.
	 */
	public List<MusicTrackItem> getPlayOrder() {
		List<MusicTrackItem> order;
		synchronized (this) {
			order = new ArrayList<>(playOrder(null));
		}
		// Also for a queue restored at start, which nothing has changed yet.
		lookUpMissingChannels();
		return order;
	}

	/** {@code t}'s position in {@link #getPlayOrder()}, or -1. */
	public synchronized int indexInPlayOrder(Item t) {
		return playOrder(null).indexOf(t);
	}

	/**
	 * The live play order (see {@link #getPlayOrder()}); called holding the lock. A new shuffled
	 * order starts with {@code first}, or else the track the queue was last playing.
	 */
	private List<MusicTrackItem> playOrder(@Nullable MusicTrackItem first) {
		if (!getPrefs().getShufflePref()) {
			if (shuffleOrder != null) {
				// Shuffle was turned off: back to the queue's own order; turning it on again reshuffles.
				shuffleOrder = null;
				save();
			}
			return tracks;
		}

		List<MusicTrackItem> order = shuffleOrder;
		if ((order != null) && (order.size() == tracks.size()) &&
				((first == null) || order.contains(first))) {
			return order;
		}

		order = new ArrayList<>(tracks);
		Collections.shuffle(order, random);
		MusicTrackItem head = (first != null) ? first : getSavedCurrent();
		if ((head != null) && order.remove(head)) order.add(0, head);
		shuffleOrder = order;
		save();
		return order;
	}

	public void clear() {
		synchronized (this) {
			tracks.clear();
			insertAfterCurrent = null;
			insertAfterLast = null;
			shuffleOrder = null;
		}
		RadioPlayer.get().queueReplaced(false);
		changed();
	}

	/** A track's own info (title, artist) changed: saved, and shown by the listeners. */
	void trackChanged(MusicTrackItem t) {
		if (indexOf(t) == -1) return;
		save();
		for (Listener l : new ArrayList<>(listeners)) l.onQueueChanged(this);
	}

	/** Channels that were looked up: saved and shown once for all of them, not once for each. */
	private void channelsFound(Map<MusicTrackItem, String> found) {
		boolean changed = false;
		for (Map.Entry<MusicTrackItem, String> e : found.entrySet()) {
			if (e.getKey().updateInfo(null, e.getValue()) && (indexOf(e.getKey()) != -1)) changed = true;
		}
		if (!changed) return;
		save();
		for (Listener l : new ArrayList<>(listeners)) l.onQueueChanged(this);
	}

	private void changed() {
		save();
		reset();
		for (Listener l : new ArrayList<>(listeners)) l.onQueueChanged(this);
		lookUpMissingChannels();
	}

	/** When a video's channel was last asked for, so a failed look-up is not repeated more than every few minutes. */
	private static final Map<String, Long> CHANNEL_TRIED = new ConcurrentHashMap<>();
	private long channelScan;
	private volatile boolean lookingUp;

	/**
	 * A YouTube song queued from a list or a search was never played, so its channel is not known and its row stayed
	 * without one until it played (the Music tab's queue showed "YouTube" there). The channels are looked up in the
	 * background, from what Favorites already know or YouTube's oEmbed, and each row shows its channel when it arrives.
	 */
	private void lookUpMissingChannels() {
		long now = SystemClock.uptimeMillis();
		List<MusicTrackItem> missing = new ArrayList<>();
		synchronized (this) {
			// One at a time: a long list had as many threads as parts, all asking at once.
			if (lookingUp || ((now - channelScan) < 1500)) return;
			channelScan = now;
			for (MusicTrackItem t : tracks) {
				String vid = t.getVideoId();
				if ((vid == null) || (t.getArtistName() != null)) continue;
				Long last = CHANNEL_TRIED.get(vid);
				if ((last != null) && ((now - last) < 300_000)) continue;
				CHANNEL_TRIED.put(vid, now);
				missing.add(t);
				if (missing.size() >= 60) break;
			}
		}
		if (missing.isEmpty()) return;
		lookingUp = true;

		Thread th = new Thread(() -> {
			android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
			Handler main = new Handler(Looper.getMainLooper());
			Map<MusicTrackItem, String> found = new java.util.LinkedHashMap<>();
			long told = SystemClock.uptimeMillis();
			try {
			for (MusicTrackItem t : missing) {
				String vid = t.getVideoId();
				String channel = null;
				for (me.aap.fermata.addon.FermataAddon a : me.aap.fermata.addon.AddonManager.get().getAddons()) {
					if (!(a instanceof me.aap.fermata.addon.VideoTitleCache c)) continue;
					me.aap.fermata.addon.VideoTitleCache.VideoInfo vi = c.getCachedVideoInfo(vid);
					if ((vi != null) && (vi.artist != null) && !vi.artist.isEmpty()) channel = vi.artist;
					break;
				}
				if (channel == null) {
					// A network look-up for a row's subtitle: after the song has started cleanly.
					me.aap.fermata.util.PlaybackCalm.awaitSteady(10000);
					me.aap.fermata.spotify.SpotifyImportModel.Video v = me.aap.fermata.spotify.YoutubeSearch.lookUpById(vid);
					if (v != null) channel = v.channel;
				}
				if (channel == null) continue;
				found.put(t, channel);
				if ((SystemClock.uptimeMillis() - told) < 1000) continue;
				told = SystemClock.uptimeMillis();
				Map<MusicTrackItem, String> part = found;
				found = new java.util.LinkedHashMap<>();
				main.post(() -> channelsFound(part));
			}
			} finally {
			Map<MusicTrackItem, String> rest = found;
			if (!rest.isEmpty()) main.post(() -> channelsFound(rest));
			// The next part of the list.
			main.post(() -> {
				lookingUp = false;
				channelScan = 0;
				lookUpMissingChannels();
			});
			}
		}, "queue-channel-lookup");
		th.setDaemon(true);
		th.start();
	}

	/** Takes over a list's Shuffle and Repeat settings, when the queue is made from that list. */
	void copyModes(BrowsableItemPrefs from) {
		BrowsableItemPrefs p = getPrefs();
		p.setShufflePref(from.getShufflePref());
		p.setRepeatPref(from.getRepeatPref());
		p.setRepeatItemPref(null);
	}

	/** Remembers which track was playing, and where, so the queue can pick up from there later. */
	void setCurrent(@Nullable MusicTrackItem t, long position) {
		if ((t != null) && !t.getId().equals(store.getString(KEY_CURRENT, null))) {
			removedCurrentIdx = -1;
		}
		SharedPreferences.Editor e = store.edit();
		if (t == null) e.remove(KEY_CURRENT);
		else e.putString(KEY_CURRENT, t.getId());
		e.putLong(KEY_POSITION, Math.max(0, position));
		e.apply();
	}

	/** The track {@link #setCurrent} last saved, if it's still in the queue. */
	@Nullable
	public MusicTrackItem getSavedCurrent() {
		String id = store.getString(KEY_CURRENT, null);
		return (id == null) ? null : findTrack(id);
	}

	public long getSavedPosition() {
		return store.getLong(KEY_POSITION, 0);
	}

	// In play order: Android Auto's queue view shows what actually comes next.
	@Override
	protected FutureSupplier<List<Item>> listChildren() {
		List<Item> children = new ArrayList<>(getPlayOrder());
		return completed(children);
	}

	// The queue's order is the user's own and every track's metadata is already local -- skip the
	// base class's sorting and bulk metadata loading entirely.
	@NonNull
	@Override
	public FutureSupplier<List<Item>> getChildren() {
		return listChildren();
	}

	@NonNull
	@Override
	public FutureSupplier<List<Item>> getUnsortedChildren() {
		return listChildren();
	}

	@Override
	public boolean sortChildrenEnabled() {
		return false;
	}

	// Only reached through the library's default next/previous, which the queue's tracks override
	// (see getPlayable()): the same play order either way, never a second, different shuffle.
	@NonNull
	@Override
	public FutureSupplier<Iterator<PlayableItem>> getShuffleIterator() {
		List<PlayableItem> l = new ArrayList<>(getPlayOrder());
		return completed(l.iterator());
	}

	/**
	 * Next/previous track after {@code t}, honouring this queue's Repeat One / Repeat preferences, in
	 * its play order (see {@link #getPlayOrder()}): with Shuffle on, a fixed random order, so
	 * "previous" goes back to what actually played before, like any music player.
	 */
	FutureSupplier<PlayableItem> getPlayable(MusicTrackItem t, boolean next) {
		BrowsableItemPrefs p = getPrefs();
		if (t.getId().equals(p.getRepeatItemPref()) && (indexOf(t) != -1)) return completed(t);
		boolean repeat = p.getRepeatPref();
		MusicTrackItem result;

		synchronized (this) {
			int size = tracks.size();
			if (size == 0) return completedNull();
			// t: a new shuffled order starts with the track playing, unless it's no longer queued.
			List<MusicTrackItem> order = playOrder((indexOf(t) == -1) ? null : t);
			int idx = order.indexOf(t);

			if (idx == -1) {
				// Removed from the queue while playing: carry on from wherever it used to be.
				int at = Math.max(removedCurrentIdx, 0);
				if (next) result = (at < size) ? order.get(at) : (repeat ? order.get(0) : null);
				else result = ((at > 0) && (at <= size)) ? order.get(at - 1) : null;
			} else if (next) {
				result = (idx < size - 1) ? order.get(idx + 1) : (repeat ? order.get(0) : null);
			} else {
				result = (idx > 0) ? order.get(idx - 1) : (repeat ? order.get(size - 1) : null);
			}
		}

		if (result == null) return completedNull();
		return completed(result);
	}

	private void save() {
		JSONArray a = new JSONArray();

		try {
			for (MusicTrackItem t : getTracks()) {
				JSONObject o = new JSONObject();
				o.put("i", t.getId());
				o.put("s", t.getSourceId());
				String title = t.getCachedTitle();
				String artist = t.getArtistName();
				if (title != null) o.put("t", title);
				if (artist != null) o.put("a", artist);
				long d = t.getCachedDuration();
				if (d > 0) o.put("d", d);
				a.put(o);
			}
		} catch (JSONException ex) {
			Log.e(ex, "Failed to save the music queue");
			return;
		}

		SharedPreferences.Editor e = store.edit();
		e.putString(KEY_TRACKS, a.toString()).putLong(KEY_SERIAL, serial);
		List<MusicTrackItem> order;
		synchronized (this) {
			order = (shuffleOrder == null) ? null : new ArrayList<>(shuffleOrder);
		}
		if (order == null) {
			e.remove(KEY_SHUFFLE);
		} else {
			JSONArray ids = new JSONArray();
			for (MusicTrackItem t : order) ids.put(t.getId());
			e.putString(KEY_SHUFFLE, ids.toString());
		}
		e.apply();
	}

	private void load() {
		serial = store.getLong(KEY_SERIAL, 0);
		String json = store.getString(KEY_TRACKS, null);
		if (json == null) return;

		try {
			JSONArray a = new JSONArray(json);

			for (int i = 0, n = a.length(); i < n; i++) {
				JSONObject o = a.optJSONObject(i);
				if (o == null) continue;
				String id = o.optString("i");
				String src = o.optString("s");
				if (id.isEmpty() || src.isEmpty()) continue;
				tracks.add(new MusicTrackItem(id, this, src, null, emptyToNull(o.optString("t")),
						emptyToNull(o.optString("a")), o.optLong("d", 0)));
			}
		} catch (JSONException ex) {
			Log.e(ex, "Failed to load the music queue");
		}

		loadShuffleOrder();
	}

	/** The saved shuffled order, if it still matches the queue exactly. */
	private void loadShuffleOrder() {
		String json = store.getString(KEY_SHUFFLE, null);
		if (json == null) return;

		try {
			JSONArray a = new JSONArray(json);
			List<MusicTrackItem> order = new ArrayList<>(a.length());
			// Taken out as they are found: each track once, and none left at the end.
			Map<String, MusicTrackItem> left = new HashMap<>(tracks.size() * 2);
			for (MusicTrackItem t : tracks) left.put(t.getId(), t);
			for (int i = 0, n = a.length(); i < n; i++) {
				MusicTrackItem t = left.remove(a.optString(i));
				if (t != null) order.add(t);
			}
			if ((order.size() == tracks.size()) && left.isEmpty()) shuffleOrder = order;
		} catch (JSONException ex) {
			Log.e(ex, "Failed to load the music queue's shuffled order");
		}
	}

	@Nullable
	private static String emptyToNull(String s) {
		return ((s == null) || s.isEmpty()) ? null : s;
	}
}
