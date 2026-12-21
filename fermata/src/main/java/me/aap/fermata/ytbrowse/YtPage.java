package me.aap.fermata.ytbrowse;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/** A batch of a feed, a search, a channel's tab or a playlist, and what comes with the first one. */
public final class YtPage {
	public final List<YtItem> items = new ArrayList<>();
	/** Loads the next batch, null at the end. */
	@Nullable
	public String next;
	/** The playlist's name, null otherwise. */
	@Nullable
	public String title;
	/** The channel the page is of, null otherwise. */
	@Nullable
	public Channel channel;
	/** The other orders the list can be shown in (a channel's Latest / Popular / Oldest); may be empty. */
	public final List<Sort> sorts = new ArrayList<>();

	public static final class Sort {
		public final String name;
		public final String token;
		public final boolean selected;

		Sort(String name, String token, boolean selected) {
			this.name = name;
			this.token = token;
			this.selected = selected;
		}
	}

	public static final class Channel {
		public String id = "";
		public String name = "";
		/** "@handle • 1.2M subscribers • 340 videos", as YouTube words it. */
		public String meta = "";
		public String description = "";
		@Nullable
		public String avatarUrl;
		@Nullable
		public String bannerUrl;
		/** The tabs it really has, by the last part of their address ("videos", "shorts", "streams", "playlists"). */
		public final List<String> tabs = new ArrayList<>();
	}

	/** What the watch page says about a video, and its suggestions. */
	public static final class Watch {
		public String id = "";
		public String title = "";
		@Nullable
		public String channel;
		@Nullable
		public String channelId;
		@Nullable
		public String avatarUrl;
		public String subscribers = "";
		public String views = "";
		public String date = "";
		public String description = "";
		public final YtPage related = new YtPage();
	}
}
