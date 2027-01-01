package me.aap.fermata.lastfm;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.support.v4.media.session.PlaybackStateCompat;

import androidx.annotation.Nullable;

import java.util.List;

import me.aap.fermata.addon.VideoTitleCache;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.discover.Discover;
import me.aap.fermata.discover.PrivateListening;
import me.aap.fermata.discover.SongName;
import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.service.MediaSessionCallback;
import me.aap.fermata.spotify.SpotifyOriginals;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.fermata.util.NetworkState;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;

/**
 * Follows what the media service plays, with or without a window of the app, and hands the songs that were listened to for long enough
 * ({@link Play}) to {@link LastFm}. A song during any part of which scrobbling was paused or listening was private is left out as a whole.
 */
public final class Scrobbler implements MediaSessionCallback.Listener, PreferenceStore.Listener, NetworkState.Listener {
	/** Not told as playing when it is only skipped over. */
	private static final long SETTLED_MS = 6000;
	/** How soon to look again when the song's name or length is not known yet. */
	private static final long RETRY_MS = 10_000;
	private final MediaSessionCallback cb;
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final Runnable check = this::check;
	@Nullable
	private Play play;
	private boolean announced;

	/** Called by the media service, which keeps the result: listeners are only held weakly. */
	public Scrobbler(MediaSessionCallback cb) {
		this.cb = cb;
		cb.addBroadcastListener(this);
		MainActivityPrefs.get().addBroadcastListener(this);
		NetworkState.addListener(this);
	}

	public void close() {
		cb.removeBroadcastListener(this);
		MainActivityPrefs.get().removeBroadcastListener(this);
		NetworkState.removeListener(this);
		handler.removeCallbacksAndMessages(null);
	}

	@Override
	public void onNetworkChanged(boolean online) {
		if (online) LastFm.flush();
	}

	@Override
	public void onPreferenceChanged(PreferenceStore store, List<Pref<?>> prefs) {
		if (!prefs.contains(PrivateListening.ON) && !prefs.contains(MainActivityPrefs.PRIVATE_MODE_ENABLED) && !prefs.contains(LastFmPrefs.SCROBBLE) &&
				!prefs.contains(LastFmPrefs.LOGGED_IN)) return;
		if (LastFm.isAllowed()) LastFm.flush();
		else if (play != null) play.setSecret();
	}

	@Override
	public void onPlaybackStateChanged(MediaSessionCallback cb, PlaybackStateCompat state) {
		int st = state.getState();
		boolean playing = st == PlaybackStateCompat.STATE_PLAYING;
		long now = SystemClock.elapsedRealtime();
		if (!playing && (st != PlaybackStateCompat.STATE_PAUSED)) {
			// Loading, or over: what was heard until here stays counted.
			if (play != null) play.update(false, state.getPosition(), state.getPlaybackSpeed(), now);
			handler.removeCallbacks(check);
			return;
		}
		PlayableItem i = Discover.playing(cb);
		String key = keyOf(i);
		if (key == null) {
			play = null;
			handler.removeCallbacks(check);
			return;
		}
		if ((play == null) || !play.key.equals(key) || play.isAgain(state.getPosition(), now)) {
			// Paused on a song that nobody has begun.
			if (!playing) {
				play = null;
				return;
			}
			play = new Play(key, System.currentTimeMillis());
			announced = false;
		}
		if (!LastFm.isAllowed()) play.setSecret();
		play.update(playing, state.getPosition(), state.getPlaybackSpeed(), now);
		handler.removeCallbacks(check);
		// Also for one that is done: the player may have said that it plays before it said that it is another song.
		if (playing) handler.postDelayed(check, announced && !play.isSecret() && !play.isDone() ? 0 : SETTLED_MS);
	}

	@Nullable
	private static String keyOf(@Nullable PlayableItem i) {
		if ((i == null) || i.isStream()) return null;
		String id = YtDownloads.videoIdOf(i);
		return (id != null) ? id : i.getId();
	}

	private void check() {
		Play p = play;
		if ((p == null) || !p.isPlaying()) return;
		PlayableItem i = Discover.playing(cb);
		if (!p.key.equals(keyOf(i))) {
			// Another one has been on since the player last said something.
			DiagnosticLog.d(LogCat.LASTFM, "another song than was told");
			if (cb.isPlaying()) onPlaybackStateChanged(cb, cb.getPlaybackState());
			return;
		}
		if (p.isDone() || p.isSecret()) return;
		SongName s = nameOf(i);
		if (s == null) {
			handler.postDelayed(check, RETRY_MS);
			return;
		}
		if (!isSong(i, s)) return;
		if (!announced && (p.left(s.durationMs(), SystemClock.elapsedRealtime()) >= 0)) {
			announced = true;
			LastFm.nowPlaying(s);
		}
		long left = p.left(s.durationMs(), SystemClock.elapsedRealtime());
		if (left < 0) return;
		if (left > 0) {
			// Its length may only come to be known while it plays.
			handler.postDelayed(check, (s.durationMs() > 0) ? left : Math.min(left, RETRY_MS));
			return;
		}
		p.setDone();
		LastFm.scrobble(s, p.began);
	}

	@Nullable
	private SongName nameOf(PlayableItem i) {
		SongName s = SongName.of(i);
		MediaEngine eng = (s == null) ? null : cb.getEngine();
		return (eng == null) ? s : s.orLength(eng.getDuration().peek());
	}

	/** Whether it is music: what the Music tab plays is; of the videos, those that say so; a file when it has an artist. */
	private boolean isSong(PlayableItem i, SongName s) {
		if (s.artist().isBlank() || s.title().isBlank()) {
			DiagnosticLog.d(LogCat.LASTFM, "left out, no artist");
			return false;
		}
		if (MusicPlayer.getCurrentTrack(cb) != null) return true;
		String id = YtDownloads.videoIdOf(i);
		if ((id == null) && !i.isVideo()) return true;
		if (!LastFmPrefs.store().getBooleanPref(LastFmPrefs.VIDEOS)) return false;
		if ((id != null) && (SpotifyOriginals.get(id) != null)) return true;
		VideoTitleCache c = (id == null) ? null : VideoTitleCache.get();
		VideoTitleCache.VideoInfo v = (c == null) ? null : c.getCachedVideoInfo(id);
		boolean song = SongName.looksLikeSong(i.getName(), (v == null) ? null : v.artist, s.durationMs());
		if (!song) DiagnosticLog.d(LogCat.LASTFM, "left out, not a song");
		return song;
	}
}
