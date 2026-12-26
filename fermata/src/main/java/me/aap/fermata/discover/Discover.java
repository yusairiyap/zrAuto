package me.aap.fermata.discover;

import android.os.Handler;
import android.os.Looper;
import android.support.v4.media.session.PlaybackStateCompat;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.spotify.SpotifyImportModel.Video;
import me.aap.utils.async.Async;
import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;

/**
 * Follows what the media service plays, with or without a window of the app: remembers the songs listened to
 * ({@link PlayHistory}), has a radio go on ({@link RadioPlayer}) and new releases looked for once in a while.
 */
public final class Discover implements MediaSessionCallback.Listener {
	/** A song counts as listened to after this long, not when it is only skipped over. */
	private static final long LISTENED_MS = 20_000;
	private static final long FIRST_LOOK_MS = 30_000;
	private final MediaSessionCallback cb;
	private final Handler handler = new Handler(Looper.getMainLooper());
	@Nullable
	private String current;
	private final Runnable listened = this::listened;

	/** Called by the media service, which keeps the result: listeners are only held weakly. */
	public Discover(MediaSessionCallback cb) {
		this.cb = cb;
		cb.addBroadcastListener(this);
		handler.postDelayed(() -> NewReleases.get().refresh(cb.getMediaLib(), false), FIRST_LOOK_MS);
	}

	public void close() {
		cb.removeBroadcastListener(this);
		handler.removeCallbacksAndMessages(null);
	}

	/** A backup was restored: what is held of it in memory is read again. */
	public static void restored() {
		PlayHistory.get().reread();
		NewReleases.get().reread();
		RadioPlayer.get().reread();
	}

	/** Plays the videos {@code l} as music, from {@code idx}, as a queue called {@code name}. */
	public static void play(MediaSessionCallback cb, List<Video> l, int idx, @NonNull String name) {
		MediaLib lib = cb.getMediaLib();
		MusicPlayer.playList(cb, VideoItem.list(lib, l, name, false), idx);
	}

	/** Plays {@code songs} (videos, and songs of the library) as music, from {@code idx}. */
	public static void playSongs(MediaSessionCallback cb, List<Song> songs, int idx, @NonNull String name) {
		String id = songs.get(idx).id;
		items(cb.getMediaLib(), songs, name).main().onSuccess(l -> {
			for (int i = 0; i < l.size(); i++) {
				if (!id.equals(l.get(i).getId()) && !id.equals(l.get(i).getOrigId())) continue;
				if (!MusicPlayer.playList(cb, l, i)) cb.onPlayFromMediaId(id, null);
				return;
			}
			cb.onPlayFromMediaId(id, null);
		});
	}

	/** {@code songs} as items to play: those of the library are looked up there, and left out when they are gone. */
	public static FutureSupplier<List<PlayableItem>> items(MediaLib lib, List<Song> songs, String name) {
		VideoItem.Source src = new VideoItem.Source(lib, name, false);
		List<PlayableItem> l = new ArrayList<>(songs.size());
		return Async.forEach(s -> {
			Video v = s.video();
			if (v != null) {
				l.add(new VideoItem(v, src));
				return Completed.completedVoid();
			}
			return lib.getItem(s.id).map(i -> {
				if (i instanceof PlayableItem p) l.add(p);
				return (Void) null;
			}).ifFail(err -> null);
		}, songs).map(v -> l);
	}

	/** Only the videos among {@code songs}, which need no looking up. */
	public static List<PlayableItem> itemsNow(MediaLib lib, List<Song> songs, String name) {
		List<Video> l = new ArrayList<>(songs.size());
		for (Song s : songs) if (s.video() != null) l.add(s.video());
		return VideoItem.list(lib, l, name, false);
	}

	@Override
	public void onPlaybackStateChanged(MediaSessionCallback cb, PlaybackStateCompat state) {
		int st = state.getState();
		if ((st == PlaybackStateCompat.STATE_PLAYING) || (st == PlaybackStateCompat.STATE_PAUSED)) MusicPlayer.savePosition(cb, state);
		if (st != PlaybackStateCompat.STATE_PLAYING) {
			// Paused before it counted: it is played again from the start of the wait.
			if (st != PlaybackStateCompat.STATE_BUFFERING) {
				handler.removeCallbacks(listened);
				current = null;
			}
			return;
		}
		MusicTrackItem t = MusicPlayer.getCurrentTrack(cb);
		if (t != null) RadioPlayer.get().playing(t);
		Song s = Song.of(playing(cb));
		String id = (s == null) ? null : s.id;
		if ((id == null) || id.equals(current)) return;
		current = id;
		handler.removeCallbacks(listened);
		handler.postDelayed(listened, LISTENED_MS);
	}

	private void listened() {
		Song s = Song.of(playing(cb));
		// The title may only have come while it played.
		if ((s != null) && s.id.equals(current)) PlayHistory.get().played(s);
		NewReleases.get().refresh(cb.getMediaLib(), false);
	}

	/** The song itself, whichever player has it (some only have a placeholder as the session's item). */
	@Nullable
	public static PlayableItem playing(MediaSessionCallback cb) {
		MusicTrackItem t = MusicPlayer.getCurrentTrack(cb);
		if (t != null) return t;
		MediaEngine eng = cb.getEngine();
		return (eng != null) ? eng.getFavoritableItem() : cb.getCurrentItem();
	}
}
