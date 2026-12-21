package me.aap.fermata.ytbrowse;

import androidx.annotation.Nullable;

/** A card of the native YouTube screens: a video, a short, a channel or a playlist. */
public final class YtItem {
	public enum Type {VIDEO, SHORT, CHANNEL, PLAYLIST}

	public final Type type;
	/** The video's, channel's (UC...) or playlist's id. */
	public final String id;
	public final String title;
	/** The channel's name (a channel's own is its {@link #title}). */
	@Nullable
	public final String channel;
	/** UC..., null when YouTube doesn't say (it is looked up when asked for, see {@link YtBrowse#channelOf}). */
	@Nullable
	public final String channelId;
	/** "1.2M views • 2 days ago", as YouTube words it; may be empty. */
	public final String meta;
	/** Over the thumbnail: the length, "LIVE", or how many videos a playlist has; may be empty. */
	public final String badge;
	public final boolean live;
	@Nullable
	public final String avatarUrl;
	@Nullable
	private final String thumbUrl;

	YtItem(Type type, String id, String title, @Nullable String channel, @Nullable String channelId, String meta,
				 String badge, boolean live, @Nullable String avatarUrl, @Nullable String thumbUrl) {
		this.type = type;
		this.id = id;
		this.title = title;
		this.channel = channel;
		this.channelId = channelId;
		this.meta = meta;
		this.badge = badge;
		this.live = live;
		this.avatarUrl = avatarUrl;
		this.thumbUrl = thumbUrl;
	}

	public boolean isVideo() {
		return (type == Type.VIDEO) || (type == Type.SHORT);
	}

	/** Its picture, always without black bars; {@code large} for a card as wide as the screen. */
	@Nullable
	public String thumbnailUrl(boolean large) {
		if (type == Type.SHORT) return (thumbUrl != null) ? thumbUrl : videoThumbnail(id, false);
		return (type == Type.VIDEO) ? videoThumbnail(id, large) : thumbUrl;
	}

	/** {@code large} is missing for some old videos (a 404): the small one is there for every video. */
	public static String videoThumbnail(String videoId, boolean large) {
		return "https://i.ytimg.com/vi/" + videoId + (large ? "/hq720.jpg" : "/mqdefault.jpg");
	}

	/** The list key: the same video may show again on another page, never twice in one list. */
	public String key() {
		return type.name().charAt(0) + id;
	}
}
