package me.aap.fermata.addon.music;

import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ARTIST;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_DURATION;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_TITLE;
import static me.aap.utils.async.Completed.completed;
import static me.aap.utils.async.Completed.completedVoid;

import android.net.Uri;
import android.support.v4.media.MediaMetadataCompat;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import me.aap.fermata.media.engine.MediaEngine;
import me.aap.fermata.media.lib.ExtPlayable;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.pref.BrowsableItemPrefs;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.fermata.ytdl.YtDirect;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.fermata.ytdl.YtOffline;
import me.aap.utils.app.App;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.log.Log;
import me.aap.utils.text.SharedTextBuilder;
import me.aap.utils.vfs.VirtualResource;
import me.aap.utils.vfs.generic.GenericFileSystem;

/**
 * One entry of the Music tab's queue, wrapping either:
 * <ul>
 *   <li>a YouTube video ({@code youtube:<videoId>} source id) -- played by the YouTube tab's own
 *   player, with the video held at its lowest quality while it's playing as music (see
 *   {@link MusicPlayer#setYoutubeAudioMode}), so next/prev, the crossfade between songs and the
 *   switch to and from video all behave exactly like YouTube video playback does;</li>
 *   <li>any other library item (a local/network audio or video file, a Favorites/Playlist entry),
 *   resolved by its id and played audio-only by the usual engines, with any video track skipped
 *   (see {@link #isAudioOnlyPlayback()}).</li>
 * </ul>
 * Reports itself as external, so playing it never touches the library's own "last played"
 * bookkeeping; the queue keeps its own (see {@link MusicQueue}).
 */
public class MusicTrackItem extends ExtPlayable {
	static final String YT_PREFIX = "youtube:";
	private final String sourceId;
	@Nullable
	private final String videoId;
	@Nullable
	private volatile PlayableItem source;
	@Nullable
	private FutureSupplier<Void> resolving;
	@Nullable
	private String title;
	@Nullable
	private String artist;
	private long durationMs;
	private long startPos;
	/** The song's sound for the app's own player, when YouTube's page has no window to play in: see {@link #prepareSource}. */
	@Nullable
	private volatile YtDirect direct;
	/** The address its server refused, and how many in a row. */
	@Nullable
	private YtDirect refused;
	private int directTries;
	private long directTriedAt;
	private static final int DIRECT_TRIES = 6;
	private static final long REFUSED_MS = 10 * 60_000L;

	MusicTrackItem(String id, MusicQueue queue, String sourceId, @Nullable PlayableItem source,
								 @Nullable String title, @Nullable String artist, long durationMs) {
		super(id, queue, placeholder(sourceId, source));
		this.sourceId = sourceId;
		this.videoId = sourceId.startsWith(YT_PREFIX) ? sourceId.substring(YT_PREFIX.length()) : null;
		this.source = (videoId == null) ? source : null;
		this.title = title;
		this.artist = artist;
		this.durationMs = durationMs;
	}

	private static VirtualResource placeholder(String sourceId, @Nullable PlayableItem source) {
		if (sourceId.startsWith(YT_PREFIX)) {
			return GenericFileSystem.getInstance()
					.create("https://www.youtube.com/watch?v=" + sourceId.substring(YT_PREFIX.length()));
		}
		if (source != null) return source.getResource();
		return GenericFileSystem.getInstance().create("http://localhost/" + Uri.encode(sourceId));
	}

	static String thumbnailUrl(String videoId) {
		// BitmapCache falls back to hqdefault.jpg by itself for the rare video without this size.
		return "https://img.youtube.com/vi/" + videoId + "/maxresdefault.jpg";
	}

	/** The id this track was created from: {@code youtube:<videoId>}, or a library item id. */
	public String getSourceId() {
		return sourceId;
	}

	/** The YouTube video id this track plays, or null for a library item. */
	@Nullable
	public String getVideoId() {
		return videoId;
	}

	/** The library item this track plays, once resolved; always null for YouTube. */
	@Nullable
	public PlayableItem getSource() {
		return source;
	}

	/**
	 * YouTube tracks report their video's id ({@code youtube:<videoId>}), so the YouTube player
	 * recognizes them as its own queue items -- see {@link MusicPlayer#setYoutubeAudioMode}.
	 */
	@Override
	public String getOrigId() {
		return (videoId != null) ? sourceId : getId();
	}

	/** Resumed as this queue entry, so a YouTube track comes back playing as music. */
	@Override
	public String getResumeId() {
		return getId();
	}

	/**
	 * The library item "Add to favorites" should act on for this track: the song it plays, never
	 * this queue entry itself (which only exists in the queue). Null if that isn't resolvable yet
	 * (a YouTube video with the YouTube addon disabled).
	 */
	@Nullable
	public PlayableItem getFavoritableItem() {
		if (videoId == null) return source;
		Item i = getLib().getItem(sourceId).peek();
		if (!(i instanceof PlayableItem p)) return null;
		// A song of a radio or a search was never seen by the YouTube addon: its item was called by the video's id, without a channel.
		me.aap.fermata.addon.VideoTitleCache.fill(videoId, videoId.equals(p.getName()) ? title : null, getArtistName(), durationMs);
		return p;
	}

	/** Whether switching this track to video playback means anything (see MusicPlayer). */
	public boolean hasVideo() {
		// A downloaded one has the picture only if it was downloaded as a video.
		if (videoId != null) return !isDownloaded() || hasDownloadedVideo();
		PlayableItem src = source;
		return (src != null) && src.isVideo();
	}

	/**
	 * The title and artist (for YouTube, the channel) as the player reports them while this track
	 * plays; either may be null to keep what's known. Saved with the queue.
	 */
	public void setInfo(@Nullable String title, @Nullable String artist) {
		if (updateInfo(title, artist)) getParent().trackChanged(this);
	}

	/** The same without telling the queue; true if something is new. */
	boolean updateInfo(@Nullable String title, @Nullable String artist) {
		boolean changed = false;
		if ((title != null) && !title.isEmpty() && !title.equals(this.title)) {
			this.title = title;
			changed = true;
		}
		if ((artist != null) && !artist.isEmpty() && !artist.equals(this.artist)) {
			this.artist = artist;
			changed = true;
		}
		if (changed) reset();
		return changed;
	}

	/** The artist, once known. */
	@Nullable
	public String getArtistName() {
		String a = artist;
		if ((a == null) && (videoId != null)) {
			// A track made without its channel: the one the download was made with.
			YtDownloads.Entry e = YtDownloads.get().getEntry(videoId);
			if (e != null) a = e.artist;
		}
		return cleanArtist(a);
	}

	/**
	 * An artist name as it should be shown: YouTube's auto-generated artist channels are called
	 * {@code "<artist> - Topic"}, which is just the artist.
	 */
	@Nullable
	public static String cleanArtist(@Nullable String artist) {
		if ((artist != null) && artist.endsWith(" - Topic")) {
			return artist.substring(0, artist.length() - " - Topic".length());
		}
		return artist;
	}

	/**
	 * A YouTube video's title as it should be shown next to its channel: without the channel's
	 * name in front ({@code "Madeon - Dancing On Your Grave"} by Madeon shows as
	 * {@code "Dancing On Your Grave"}), which would only repeat the artist line right under it.
	 * The name has to be followed by a separator ({@code - – — : | ~ •}) or a space, but not a space and then a word that
	 * joins names ({@code &}, {@code x}, {@code feat.} ...); the title is left as it is if nothing would remain. Case-insensitive, and {@code "<artist> - Topic"}
	 * channels count as just the artist.
	 */
	public static String titleWithoutArtist(@Nullable String title, @Nullable String artist) {
		if ((title == null) || (artist == null)) return title;
		String a = cleanArtist(artist).trim();
		String t = title.trim();
		int n = a.length();
		if ((n == 0) || (t.length() <= n) || !t.regionMatches(true, 0, a, 0, n)) return title;
		char c = t.charAt(n);
		if (!Character.isWhitespace(c) && (SEPARATORS.indexOf(c) < 0)) return title;
		int i = n;
		boolean sep = false;
		while ((i < t.length()) &&
				(Character.isWhitespace(t.charAt(i)) || (SEPARATORS.indexOf(t.charAt(i)) >= 0))) {
			if (!Character.isWhitespace(t.charAt(i))) sep = true;
			i++;
		}
		// The name followed only by a space is the start of a longer name ("Stariah & Valkyr - Xenos" by Stariah, "Zedd x Foxes"),
		// not the artist in front of the title: left as it is.
		if (!sep && (i < t.length()) && joinsNames(t.substring(i))) return title;
		return (i < t.length()) ? t.substring(i) : title;
	}

	private static boolean joinsNames(String rest) {
		char c = rest.charAt(0);
		if ((c == '&') || (c == ',') || (c == '+') || (c == '×') || (c == '/')) return true;
		String w = rest.split("\\s+", 2)[0].toLowerCase(java.util.Locale.ROOT);
		return w.equals("x") || w.equals("and") || w.equals("with") || w.equals("feat") || w.equals("feat.") ||
				w.equals("ft") || w.equals("ft.") || w.equals("vs") || w.equals("vs.") || w.equals("featuring");
	}

	private static final String SEPARATORS = "-–—:|~•·";

	@Nullable
	String getCachedTitle() {
		return title;
	}

	long getCachedDuration() {
		return durationMs;
	}

	/**
	 * Where the next prepare should start from -- consumed by the very first read, which is
	 * {@code MediaSessionCallback#onEnginePrepared()}'s seek (read through the library's
	 * {@code getLastPlayedPosition()}, i.e. {@link #getPositionPref()} below), or the YouTube
	 * player's start time (see {@link MusicPlayer#getYoutubeEngine}).
	 */
	void setStartPosition(long pos) {
		startPos = Math.max(0, pos);
	}

	boolean hasStartPosition() {
		return startPos > 0;
	}

	@Override
	public long getPositionPref() {
		long pos = startPos;
		startPos = 0;
		return pos;
	}

	@Override
	public void setPositionPref(long pos) {
		// Nothing to persist per track -- the queue remembers where it was.
	}

	/**
	 * A downloaded video played from its file shows its picture while the player is being watched
	 * (see {@link MusicPlayer#isWatchingLocal}), like the YouTube player does; everything else
	 * in the Music tab is sound only.
	 */
	@Override
	public boolean isVideo() {
		return (videoId != null) && MusicPlayer.isWatchingLocal(this) && hasDownloadedVideo();
	}

	@Override
	public boolean isAudioOnlyPlayback() {
		return !isVideo();
	}

	@Override
	public boolean isCacheable() {
		return false;
	}

	@Override
	public boolean isSeekable() {
		if (videoId != null) return true;
		PlayableItem src = source;
		return (src == null) || src.isSeekable();
	}

	@NonNull
	@Override
	public VirtualResource getResource() {
		PlayableItem src = source;
		if (src != null) return src.getResource();
		// A downloaded YouTube video plays from its file -- no connection or data needed.
		VirtualResource local = (videoId != null) ? YtOffline.getResource(videoId) : null;
		return (local != null) ? local : super.getResource();
	}

	/** Whether this is a YouTube video that's on the phone, so it plays from the file. */
	public boolean isDownloaded() {
		return YtOffline.useLocal(videoId);
	}

	/**
	 * A YouTube song downloaded as sound only: it plays from its file as music, and its video can still be watched,
	 * streamed from YouTube at the usual quality (see MusicPlayer#switchToVideo).
	 */
	public boolean isAudioOnlyDownload() {
		return (videoId != null) && YtOffline.hasCopy(videoId) && !hasDownloadedVideo();
	}

	/** Whether the file on the phone has the picture too, not just the sound. */
	private boolean hasDownloadedVideo() {
		return YtDownloads.get().isVideoDownloaded(videoId);
	}

	@NonNull
	@Override
	public Uri getLocation() {
		YtDirect d = direct;
		if ((d != null) && !isDownloaded()) return d.uri;
		PlayableItem src = source;
		return (src != null) ? src.getLocation() : super.getLocation();
	}

	@Override
	public boolean isNetResource() {
		PlayableItem src = source;
		return (src != null) && src.isNetResource();
	}

	@Nullable
	@Override
	public String getUserAgent() {
		YtDirect d = direct;
		if ((d != null) && !isDownloaded()) return d.userAgent;
		PlayableItem src = source;
		return (src != null) ? src.getUserAgent() : null;
	}

	@Override
	public long getOffset() {
		PlayableItem src = source;
		return (src != null) ? src.getOffset() : 0;
	}

	@Nullable
	@Override
	public MediaEngine getMediaEngine(@Nullable MediaEngine current, MediaEngine.Listener listener) {
		if (isDownloaded() && !MusicPlayer.streamIfWatching(this, current)) {
			// The usual engines play the file; the YouTube page's player, whose close() leaves it
			// playing, has to be silenced by hand (and its fullscreen view taken down).
			if ((current != null) && (current.getId() == MediaPrefs.MEDIA_ENG_YT)) current.yieldToLocal();
			MusicPlayer.startingDownloadedTrack(this, current, hasDownloadedVideo());
			// ExoPlayer when it's there: it runs the YouTube equalizer's effects on the file.
			return getLib().getMediaEngineManager().createPreferringExo(current, this, listener);
		}
		if (videoId == null) return null;
		if ((direct != null) && MusicPlayer.needsDirectStream()) {
			MusicPlayer.startingDirect(this);
			return getLib().getMediaEngineManager().createPreferringExo(current, this, listener);
		}
		direct = null;
		return MusicPlayer.getYoutubeEngine(this, current, listener);
	}

	@NonNull
	@Override
	public synchronized FutureSupplier<Void> prepareSource() {
		if ((resolving != null) && !resolving.isDone()) return resolving;
		if (videoId != null) {
			if (isDownloaded() || !MusicPlayer.needsDirectStream()) return completedVoid();
			YtDirect d = direct;
			if ((d != null) && d.isValid()) return completedVoid();
			return resolving = resolveDirect();
		}
		if (source != null) return completedVoid();
		return resolving = resolveLocal();
	}

	/** With no address to be had it is left to YouTube's page, whose engine says that it can't play. */
	private FutureSupplier<Void> resolveDirect() {
		long start = android.os.SystemClock.uptimeMillis();
		// Refused a while ago: YouTube may think otherwise by now.
		if (android.os.SystemClock.elapsedRealtime() - directTriedAt > REFUSED_MS) refused = null;
		YtDirect not = refused;
		return App.get().getExecutor().submitTask(() -> {
			try {
				return YtDirect.of(videoId, not);
			} catch (java.io.IOException ex) {
				// None of YouTube's apps is left to ask.
				if ((not != null) && !not.hasWorked()) throw ex;
				// The phone may just be getting its connection as the car starts.
				Thread.sleep(1500);
				return YtDirect.of(videoId, not);
			}
		}).main().map(d -> {
			direct = d;
			// Played by its id alone: what it is called is known now.
			if ((title == null) || title.equals(videoId)) {
				setInfo(d.title, d.author);
				me.aap.fermata.addon.VideoTitleCache.fill(videoId, d.title, d.author, -1);
			}
			DiagnosticLog.log(LogCat.MUSIC, "no window for YouTube's page: played directly", "id=" + videoId, "client=" + d.client,
					"took=" + (android.os.SystemClock.uptimeMillis() - start) + "ms");
			return (Void) null;
		}).ifFail(err -> {
			direct = null;
			DiagnosticLog.w(LogCat.MUSIC, "no direct stream", "id=" + videoId, "refused=" + (not != null), err);
			return null;
		});
	}

	/** The direct stream could not be played: whether another address is worth a try (it is asked for when it is played again). */
	public boolean retryDirect() {
		YtDirect d = direct;
		if ((d == null) || isDownloaded()) return false;
		long now = android.os.SystemClock.elapsedRealtime();
		// It played on for a while since: this is another trouble (the connection changed).
		if (now - directTriedAt > 90_000) directTries = 0;
		directTriedAt = now;
		if (++directTries >= DIRECT_TRIES) return false;
		refused = d;
		direct = null;
		return true;
	}

	/** YouTube lets no player but its own page play it: it can only be played with a window of the app there. */
	public boolean isRefused() {
		return (refused != null) && (direct == null) && !isDownloaded();
	}

	/** Its direct stream plays. */
	public void directWorks() {
		refused = null;
		YtDirect d = direct;
		if (d != null) d.works();
	}

	/** The same song played on in another queue goes on from the same address. */
	void takeStream(MusicTrackItem from) {
		if ((videoId != null) && videoId.equals(from.videoId)) direct = from.direct;
	}

	private FutureSupplier<Void> resolveLocal() {
		return getLib().getItem(sourceId).main().map(i -> {
			if (i instanceof PlayableItem pi) {
				source = pi;
				reset();
			} else {
				Log.w("Music queue source not found: ", sourceId);
			}
			return (Void) null;
		}).ifFail(err -> {
			Log.w(err, "Failed to resolve music queue source ", sourceId);
			return null;
		});
	}

	@NonNull
	@Override
	public MusicQueue getParent() {
		return (MusicQueue) super.getParent();
	}

	@NonNull
	@Override
	public String getName() {
		// A YouTube track's title without its channel in front, see titleWithoutArtist().
		if (title != null) return (videoId != null) ? titleWithoutArtist(title, artist) : title;
		PlayableItem src = source;
		if (src != null) return src.getName();
		return (videoId != null) ? videoId : sourceId;
	}

	@NonNull
	@Override
	protected FutureSupplier<MediaMetadataCompat> loadMeta() {
		if (videoId != null) {
			MediaMetadataCompat.Builder b = new MediaMetadataCompat.Builder();
			b.putString(METADATA_KEY_TITLE, getName());
			String an = getArtistName();
			if (an != null) b.putString(METADATA_KEY_ARTIST, an);
			if (durationMs > 0) b.putLong(METADATA_KEY_DURATION, durationMs);
			b.putString(METADATA_KEY_ALBUM_ART_URI, thumbnailUrl(videoId));
			return completed(b.build());
		}

		// Never a network round trip here: the queue's getChildren() loads every track's metadata,
		// and a local item's id resolves straight out of the library.
		return prepareSource().then(v -> {
			PlayableItem src = source;
			if (src == null) return completed(buildCachedMeta());
			return src.getMediaData().map(md -> {
				String t = md.getString(METADATA_KEY_TITLE);
				String a = md.getString(METADATA_KEY_ARTIST);
				if ((t != null) && !t.trim().isEmpty()) title = t;
				else if (title == null) title = src.getName();
				if ((a != null) && !a.isEmpty()) artist = a;
				long d = md.getLong(METADATA_KEY_DURATION);
				if (d > 0) durationMs = d;
				MediaMetadataCompat.Builder b = new MediaMetadataCompat.Builder(md);
				b.putString(METADATA_KEY_TITLE, title);
				return b.build();
			});
		});
	}

	private MediaMetadataCompat buildCachedMeta() {
		MediaMetadataCompat.Builder b = new MediaMetadataCompat.Builder();
		b.putString(METADATA_KEY_TITLE, getName());
		if (artist != null) b.putString(METADATA_KEY_ARTIST, getArtistName());
		if (durationMs > 0) b.putLong(METADATA_KEY_DURATION, durationMs);
		return b.build();
	}

	/** The album art URI to show for this track, or null to use the media's embedded art. */
	@Nullable
	public String getArtUri() {
		return (videoId != null) ? thumbnailUrl(videoId) : null;
	}

	@NonNull
	@Override
	public FutureSupplier<Void> setDuration(long duration) {
		// Only this track's own metadata -- the base implementation would also record it in the
		// library's metadata database under this (queue-only) id.
		if (duration <= 0) return completedVoid();
		durationMs = duration;
		return getMediaData().map(md -> {
			MediaMetadataCompat.Builder b = new MediaMetadataCompat.Builder(md);
			b.putLong(METADATA_KEY_DURATION, duration);
			setMeta(completed(b.build()));
			return (Void) null;
		});
	}

	@Override
	protected FutureSupplier<String> buildTitle() {
		// The queue's own order is what matters -- no "1. ", "2. " sequence numbers.
		return buildTitle(0, getParent().getPrefs());
	}

	@Override
	protected FutureSupplier<String> buildTitle(int seqNum, BrowsableItemPrefs parentPrefs) {
		return getMediaData().map(md -> {
			String t = md.getString(METADATA_KEY_TITLE);
			return ((t == null) || t.isEmpty()) ? getName() : t;
		});
	}

	@Override
	protected String buildSubtitle(MediaMetadataCompat md, SharedTextBuilder tb) {
		String a = md.getString(METADATA_KEY_ARTIST);
		return (a != null) ? a : "";
	}

	@NonNull
	@Override
	public FutureSupplier<PlayableItem> getNextPlayable() {
		return getParent().getPlayable(this, true);
	}

	@NonNull
	@Override
	public FutureSupplier<PlayableItem> getPrevPlayable() {
		return getParent().getPlayable(this, false);
	}

	@Override
	public boolean equals(Object o) {
		return (o instanceof Item) && getId().equals(((Item) o).getId());
	}

	@Override
	public int hashCode() {
		return getId().hashCode();
	}

	/** Shown in playback error messages ("Failed to play ...") -- the song, not the queue id. */
	@NonNull
	@Override
	public String toString() {
		return getName();
	}
}
