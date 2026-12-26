package me.aap.fermata.discover;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Objects;

import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.FermataAddon;
import me.aap.fermata.addon.VideoTitleCache;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.spotify.SpotifyImportModel.Video;
import me.aap.fermata.ytdl.YtDownloads;

/** A song as it is remembered: the library item it is ({@code youtube:<videoId>} for a video), what it is called and when it was played. */
public final class Song {
	public final String id;
	public final String title;
	@Nullable
	public final String artist;
	/** When it was last played (or came out, for a new release). */
	public final long time;
	public final int plays;

	public Song(String id, String title, @Nullable String artist, long time, int plays) {
		this.id = id;
		this.title = title;
		this.artist = artist;
		this.time = time;
		this.plays = plays;
	}

	public static Song of(Video v, long time) {
		return new Song(YtDownloads.ID_PREFIX + v.videoId, v.title, v.channel, time, 0);
	}

	/** Null for what can't be played again from its id (a page of the browser, say). */
	@Nullable
	public static Song of(@Nullable PlayableItem i) {
		if ((i == null) || (i instanceof MediaLib.ArchiveItem)) return null;
		String vid = YtDownloads.videoIdOf(i);
		String artist = null;
		String id;
		if (i instanceof MusicTrackItem t) {
			id = t.getSourceId();
			artist = t.getArtistName();
		} else {
			if ((vid == null) && i.isExternal()) return null;
			id = i.getOrigId();
			if (id == null) id = i.getId();
			var md = i.getMediaData().peek();
			if (md != null) artist = MusicTrackItem.cleanArtist(md.getString(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ARTIST));
		}
		if (vid != null) {
			id = YtDownloads.ID_PREFIX + vid;
			if ((artist == null) || artist.isEmpty()) artist = channelOf(vid);
		}
		String title = i.getName();
		// A video whose title is not known yet goes by its id.
		if ((title == null) || title.isEmpty() || title.equals(vid)) return null;
		return new Song(id, title, ((artist == null) || artist.isEmpty()) ? null : artist, 0, 0);
	}

	/** What the YouTube addon knows of a video's channel. */
	@Nullable
	private static String channelOf(String videoId) {
		for (FermataAddon a : AddonManager.get().getAddons()) {
			if (!(a instanceof VideoTitleCache c)) continue;
			VideoTitleCache.VideoInfo vi = c.getCachedVideoInfo(videoId);
			return (vi == null) ? null : vi.artist;
		}
		return null;
	}

	@Nullable
	public String videoId() {
		return id.startsWith(YtDownloads.ID_PREFIX) ? id.substring(YtDownloads.ID_PREFIX.length()) : null;
	}

	/** As a video, null when it is not one. */
	@Nullable
	public Video video() {
		String v = videoId();
		return (v == null) ? null : new Video(v, title, artist, null, -1);
	}

	/** The title without the artist's name in front of it. */
	public String shownTitle() {
		return MusicTrackItem.titleWithoutArtist(title, artist);
	}

	@Nullable
	public String shownArtist() {
		return MusicTrackItem.cleanArtist(artist);
	}

	JSONObject toJson() throws JSONException {
		JSONObject o = new JSONObject().put("i", id).put("t", title).put("w", time);
		if (artist != null) o.put("a", artist);
		if (plays != 1) o.put("n", plays);
		return o;
	}

	@Nullable
	static Song fromJson(@Nullable JSONObject o) {
		if (o == null) return null;
		String id = o.optString("i");
		String t = o.optString("t");
		if (id.isEmpty() || t.isEmpty()) return null;
		String a = o.optString("a");
		return new Song(id, t, a.isEmpty() ? null : a, o.optLong("w"), Math.max(0, o.optInt("n", 1)));
	}

	@Override
	public boolean equals(Object o) {
		return (o instanceof Song s) && id.equals(s.id) && title.equals(s.title) && Objects.equals(artist, s.artist);
	}

	@Override
	public int hashCode() {
		return id.hashCode();
	}

	@NonNull
	@Override
	public String toString() {
		return title;
	}
}
