package me.aap.fermata.discover;

import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ARTIST;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_DURATION;
import static android.support.v4.media.MediaMetadataCompat.METADATA_KEY_TITLE;
import static me.aap.utils.async.Completed.completed;

import android.support.v4.media.MediaMetadataCompat;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.FermataAddon;
import me.aap.fermata.addon.VideoTitleCache;
import me.aap.fermata.media.lib.ExtPlayable;
import me.aap.fermata.media.lib.ExtRoot;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.spotify.SpotifyImportModel.Video;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.vfs.generic.GenericFileSystem;

/**
 * A found YouTube video on its way into the Music queue: it only says what the queue asks for (title, artist, length), so a
 * radio's hundreds of songs are not written into the YouTube addon's store of known videos.
 */
public final class VideoItem extends ExtPlayable {
	private final Video video;

	VideoItem(Video v, Source parent) {
		super(YtDownloads.ID_PREFIX + v.videoId, parent, GenericFileSystem.getInstance().create(v.watchUrl()));
		video = v;
	}

	/** Where the songs of a queue come from, for the queue's own name ("Song radio", "New releases"). */
	public static final class Source extends ExtRoot {
		private final String name;
		/** Whether it is a radio, which goes on with more songs. */
		public final boolean radio;

		Source(MediaLib lib, String name, boolean radio) {
			super("discover", lib);
			this.name = name;
			this.radio = radio;
		}

		@NonNull
		@Override
		public String getName() {
			return name;
		}

		@Override
		public boolean isCacheable() {
			return false;
		}
	}

	static List<PlayableItem> list(MediaLib lib, List<Video> videos, String name, boolean radio) {
		Source src = new Source(lib, name, radio);
		List<PlayableItem> l = new ArrayList<>(videos.size());
		for (Video v : videos) l.add(new VideoItem(v, src));
		return l;
	}

	/** {@code v} as the YouTube addon's own item, which menus and Favorites work with; null without the addon. */
	@Nullable
	public static PlayableItem libraryItem(MediaLib lib, Video v) {
		remember(v);
		return (lib.getItem(YtDownloads.ID_PREFIX + v.videoId).peek() instanceof PlayableItem p) ? p : null;
	}

	/** Has the YouTube addon keep the video's title and channel, so its library item shows them. */
	private static void remember(Video v) {
		for (FermataAddon a : AddonManager.get().getAddons()) {
			if (!(a instanceof VideoTitleCache c)) continue;
			c.cacheVideoInfo(Collections.singletonMap(v.videoId, new VideoTitleCache.VideoInfo(v.title, v.channel, null, v.durationMs)));
			return;
		}
	}

	@NonNull
	@Override
	public String getName() {
		return video.title;
	}

	@Override
	public boolean isCacheable() {
		return false;
	}

	@NonNull
	@Override
	protected FutureSupplier<MediaMetadataCompat> loadMeta() {
		MediaMetadataCompat.Builder b = new MediaMetadataCompat.Builder();
		b.putString(METADATA_KEY_TITLE, video.title);
		if (video.channel != null) b.putString(METADATA_KEY_ARTIST, video.channel);
		if (video.durationMs > 0) b.putLong(METADATA_KEY_DURATION, video.durationMs);
		b.putString(METADATA_KEY_ALBUM_ART_URI, video.thumbnailUrl());
		return completed(b.build());
	}
}
