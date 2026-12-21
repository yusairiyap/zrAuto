package me.aap.fermata.ytbrowse;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

import me.aap.fermata.ytbrowse.YtItem.Type;

/**
 * Picks what the native YouTube screens show out of YouTube's (large, often changing) answers. The cards are found by what they
 * are, anywhere in the answer, rather than by following a fixed path, so moving them about doesn't break it; both kinds of card
 * YouTube uses are read (the older "...Renderer" and the newer "...ViewModel"). Plain JSON in, plain objects out: no Android,
 * no network, so it can be tried on recorded answers with a plain JVM.
 */
final class YtParser {
	private static final int MAX_DEPTH = 60;
	private static final String DOT = " • ";

	private YtParser() {
	}

	/**
	 * The cards and the next page's token below {@code node}.
	 *
	 * @param of the channel whose page it is: its cards don't name it
	 */
	static void collect(@Nullable Object node, YtPage page, boolean shorts, @Nullable YtPage.Channel of) {
		Set<String> seen = new HashSet<>();
		for (YtItem i : page.items) seen.add(i.key());
		collect(node, page, seen, shorts, of, 0);
	}

	private static void collect(@Nullable Object node, YtPage page, Set<String> seen, boolean shorts,
															@Nullable YtPage.Channel of, int depth) {
		if (depth > MAX_DEPTH) return;
		if (node instanceof JSONArray a) {
			for (int i = 0, n = a.length(); i < n; i++) collect(a.opt(i), page, seen, shorts, of, depth + 1);
			return;
		}
		if (!(node instanceof JSONObject o)) return;

		for (Iterator<String> it = o.keys(); it.hasNext(); ) {
			String k = it.next();
			Object v = o.opt(k);
			if (!(v instanceof JSONObject) && !(v instanceof JSONArray)) continue;
			JSONObject c = (v instanceof JSONObject vo) ? vo : null;
			YtItem item;
			switch (k) {
				case "videoRenderer", "gridVideoRenderer", "compactVideoRenderer", "playlistVideoRenderer",
						 "videoWithContextRenderer" -> item = video(c, of);
				case "lockupViewModel" -> item = lockup(c, of);
				case "reelItemRenderer" -> item = shorts ? reel(c, of) : null;
				case "shortsLockupViewModel" -> item = shorts ? shortsLockup(c, of) : null;
				case "channelRenderer", "gridChannelRenderer" -> item = channel(c);
				case "playlistRenderer", "gridPlaylistRenderer" -> item = playlist(c, of);
				case "continuationItemRenderer", "continuationItemViewModel" -> {
					String t = continuation(c);
					if (t != null) page.next = t;
					continue;
				}
				// Adverts, and what is never a card of the list itself.
				case "adSlotRenderer", "promotedVideoRenderer", "header", "frameworkUpdates", "responseContext",
						 "feedFilterChipBarRenderer", "chipBarViewModel", "menu", "topbar" -> {
					continue;
				}
				default -> {
					collect(v, page, seen, shorts, of, depth + 1);
					continue;
				}
			}
			if ((item != null) && seen.add(item.key())) page.items.add(item);
		}
	}

	// ---------------------------------------------------------------------------------------------
	// The cards

	@Nullable
	private static YtItem video(@Nullable JSONObject o, @Nullable YtPage.Channel of) {
		if (o == null) return null;
		String id = o.optString("videoId");
		String title = text(o.optJSONObject("title"));
		if (title.isEmpty()) title = text(o.optJSONObject("headline"));
		// A playlist's private and deleted videos can't be played.
		if (id.isEmpty() || title.isEmpty() || (o.has("isPlayable") && !o.optBoolean("isPlayable"))) return null;

		String channel = null;
		JSONObject by = null;
		for (String k : new String[]{"ownerText", "shortBylineText", "longBylineText"}) {
			by = o.optJSONObject(k);
			channel = text(by);
			if (!channel.isEmpty()) break;
		}
		String channelId = channelId(by, 0);
		if (((channel == null) || channel.isEmpty()) && (of != null)) channel = of.name;
		if ((channelId == null) && (of != null) && of.name.equals(channel)) channelId = of.id;

		String views = text(o.optJSONObject("shortViewCountText"));
		if (views.isEmpty()) views = text(o.optJSONObject("viewCountText"));
		String meta = join(views, text(o.optJSONObject("publishedTimeText")));
		// A playlist's rows say both in one.
		if (meta.isEmpty()) meta = text(o.optJSONObject("videoInfo"));

		String style = findString(o.opt("thumbnailOverlays"), "style", 0);
		boolean live = "LIVE".equals(style) || (findString(o.opt("badges"), "style", 0) + "").contains("LIVE_NOW");
		String badge = text(o.optJSONObject("lengthText"));
		if (badge.isEmpty()) {
			JSONObject ts = findObject(o.opt("thumbnailOverlays"), "thumbnailOverlayTimeStatusRenderer");
			if (ts != null) badge = text(ts.optJSONObject("text"));
		}
		String avatar = imageUrl(o.opt("channelThumbnailSupportedRenderers"));
		if (avatar == null) avatar = imageUrl(o.opt("channelThumbnail"));
		return new YtItem(Type.VIDEO, id, title, nullIfEmpty(channel), channelId, meta, badge, live, avatar, null);
	}

	@Nullable
	private static YtItem lockup(@Nullable JSONObject o, @Nullable YtPage.Channel of) {
		if (o == null) return null;
		String id = o.optString("contentId");
		String kind = o.optString("contentType");
		JSONObject md = object(o, "metadata", "lockupMetadataViewModel");
		String title = (md == null) ? "" : text(md.optJSONObject("title"));
		if (id.isEmpty() || title.isEmpty()) return null;
		boolean video = kind.endsWith("_VIDEO");
		// Mixes (RD...) are made up as they play and have no page of their own.
		boolean list = !video && (kind.endsWith("_PLAYLIST") || kind.endsWith("_PODCAST") || kind.endsWith("_ALBUM")) &&
				!id.startsWith("RD");
		if (!video && !list) return null;

		// Rows of parts: the channel, then the views and the date; on a channel's own page only the last.
		JSONObject cm = object(md, "metadata", "contentMetadataViewModel");
		JSONArray rows = (cm == null) ? null : cm.optJSONArray("metadataRows");
		String channel = (of == null) ? null : of.name;
		String channelId = (of == null) ? null : of.id;
		String meta = "";
		int n = (rows == null) ? 0 : rows.length();
		if (of == null) {
			JSONArray first = (n == 0) ? null : parts(rows, 0);
			if ((first != null) && (first.length() > 0)) channel = text(object(first.optJSONObject(0), "text"));
			channelId = channelId(md, 0);
			if (video && (n == 1)) {
				// A list whose videos are all one channel's doesn't name it.
				channel = null;
				meta = rowText(rows, 0, 0);
			} else if (video) {
				meta = rowText(rows, 1, 0);
			} else {
				meta = rowText(rows, 0, 1);
			}
		} else if (n > 0) {
			// A playlist's rows only repeat what it is.
			meta = video ? rowText(rows, n - 1, 0) : "";
		}

		JSONObject image = o.optJSONObject("contentImage");
		String badge = "";
		boolean live = false;
		for (int i = 0; ; i++) {
			JSONObject b = nth(image, "thumbnailBadgeViewModel", new int[]{i});
			if (b == null) break;
			String t = b.optString("text");
			boolean isLive = b.optString("badgeStyle").endsWith("_LIVE");
			live |= isLive;
			// The length (or LIVE, or "12 videos"), rather than "4K" or "CC" beside it.
			if (badge.isEmpty() || isLive || t.matches(".*\\d:\\d\\d.*")) badge = t;
		}
		String avatar = imageUrl(md.opt("image"));
		return new YtItem(video ? Type.VIDEO : Type.PLAYLIST, id, title, nullIfEmpty(channel), channelId, meta, badge,
				live, avatar, video ? null : imageUrl(image));
	}

	@Nullable
	private static YtItem reel(@Nullable JSONObject o, @Nullable YtPage.Channel of) {
		if (o == null) return null;
		String id = o.optString("videoId");
		String title = text(o.optJSONObject("headline"));
		if (id.isEmpty() || title.isEmpty()) return null;
		return new YtItem(Type.SHORT, id, title, (of == null) ? null : of.name, (of == null) ? null : of.id,
				text(o.optJSONObject("viewCountText")), "", false, null, imageUrl(o.opt("thumbnail")));
	}

	@Nullable
	private static YtItem shortsLockup(@Nullable JSONObject o, @Nullable YtPage.Channel of) {
		if (o == null) return null;
		String id = findString(o.opt("onTap"), "videoId", 0);
		if (id == null) id = findString(o.opt("inlinePlayerData"), "videoId", 0);
		JSONObject md = o.optJSONObject("overlayMetadata");
		String title = (md == null) ? "" : text(md.optJSONObject("primaryText"));
		if ((id == null) || title.isEmpty()) return null;
		String views = text(md.optJSONObject("secondaryText"));
		if (views.isEmpty()) {
			JSONObject t = findObject(md.opt("secondRow"), "text");
			views = text(t);
		}
		String thumb = imageUrl(o.opt("thumbnail"));
		if (thumb == null) thumb = imageUrl(o.opt("thumbnailViewModel"));
		return new YtItem(Type.SHORT, id, title, (of == null) ? null : of.name, (of == null) ? null : of.id, views, "",
				false, null, thumb);
	}

	@Nullable
	private static YtItem channel(@Nullable JSONObject o) {
		if (o == null) return null;
		String id = o.optString("channelId");
		String name = text(o.optJSONObject("title"));
		if (id.isEmpty() || name.isEmpty()) return null;
		// The handle sits in the subscribers' place, and those in the videos' place, on the newer cards.
		String meta = join(text(o.optJSONObject("subscriberCountText")), text(o.optJSONObject("videoCountText")));
		String av = imageUrl(o.opt("thumbnail"));
		return new YtItem(Type.CHANNEL, id, name, name, id, meta, "", false, av, av);
	}

	@Nullable
	private static YtItem playlist(@Nullable JSONObject o, @Nullable YtPage.Channel of) {
		if (o == null) return null;
		String id = o.optString("playlistId");
		String title = text(o.optJSONObject("title"));
		if (id.isEmpty() || title.isEmpty() || id.startsWith("RD")) return null;
		JSONObject by = o.optJSONObject("shortBylineText");
		String channel = text(by);
		if (channel.isEmpty() && (of != null)) channel = of.name;
		String count = o.optString("videoCount");
		if (count.isEmpty()) count = text(o.optJSONObject("videoCountShortText"));
		String thumb = imageUrl(o.opt("thumbnail"));
		if (thumb == null) thumb = imageUrl(o.opt("thumbnails"));
		return new YtItem(Type.PLAYLIST, id, title, nullIfEmpty(channel), channelId(by, 0), "", count, false, null, thumb);
	}

	// ---------------------------------------------------------------------------------------------
	// Whole pages

	/** A channel's page: its header, the tabs it has, and the cards of {@code tab}. */
	static YtPage channelPage(JSONObject root, String channelId, String tab) {
		YtPage page = new YtPage();
		YtPage.Channel c = channelHeader(root);
		if (c.id.isEmpty()) c.id = channelId;
		page.channel = c;

		JSONObject two = object(root, "contents", "twoColumnBrowseResultsRenderer");
		JSONArray tabs = (two == null) ? null : two.optJSONArray("tabs");
		JSONObject selected = null;
		String selectedName = "";
		for (int i = 0; (tabs != null) && (i < tabs.length()); i++) {
			JSONObject t = object(tabs.optJSONObject(i), "tabRenderer");
			if (t == null) continue;
			JSONObject wc = object(t, "endpoint", "commandMetadata", "webCommandMetadata");
			String url = (wc == null) ? "" : wc.optString("url");
			String name = url.substring(url.lastIndexOf('/') + 1);
			c.tabs.add(name);
			if (t.optBoolean("selected") && (t.optJSONObject("content") != null)) {
				selected = t.optJSONObject("content");
				selectedName = name;
			}
		}
		if (selected == null) return page;
		// A tab the channel doesn't have is answered with its first page. That is the only one a music artist's "Topic" channel
		// has, so it stands in for the videos; for anything else there is nothing to show.
		if (!tab.equals(selectedName) && !tab.equals("videos")) return page;
		collect(selected, page, tab.equals("shorts"), c);
		if (tab.equals(selectedName)) sorts(selected, page, 0);
		return page;
	}

	private static YtPage.Channel channelHeader(JSONObject root) {
		YtPage.Channel c = new YtPage.Channel();
		JSONObject md = object(root, "metadata", "channelMetadataRenderer");
		if (md != null) {
			c.id = md.optString("externalId");
			c.name = md.optString("title");
			c.description = md.optString("description");
			c.avatarUrl = imageUrl(md.opt("avatar"));
		}
		JSONObject h = root.optJSONObject("header");
		JSONObject vm = object(h, "pageHeaderRenderer", "content", "pageHeaderViewModel");
		if (vm != null) {
			if (c.name.isEmpty()) c.name = object(h, "pageHeaderRenderer").optString("pageTitle");
			JSONObject cm = object(vm, "metadata", "contentMetadataViewModel");
			JSONArray rows = (cm == null) ? null : cm.optJSONArray("metadataRows");
			for (int i = 0; (rows != null) && (i < rows.length()); i++) c.meta = join(c.meta, rowText(rows, i, 0));
			c.bannerUrl = imageUrl(vm.opt("banner"));
			if (c.avatarUrl == null) c.avatarUrl = imageUrl(vm.opt("image"));
			return c;
		}
		JSONObject c4 = object(h, "c4TabbedHeaderRenderer");
		if (c4 != null) {
			if (c.name.isEmpty()) c.name = c4.optString("title");
			c.meta = join(text(c4.optJSONObject("subscriberCountText")), text(c4.optJSONObject("videosCountText")));
			c.bannerUrl = imageUrl(c4.opt("banner"));
			if (c.avatarUrl == null) c.avatarUrl = imageUrl(c4.opt("avatar"));
		}
		return c;
	}

	/** The chips over a channel's videos: Latest, Popular, Oldest. */
	private static void sorts(@Nullable Object node, YtPage page, int depth) {
		if (depth > 12) return;
		if (node instanceof JSONArray a) {
			for (int i = 0; i < a.length(); i++) sorts(a.opt(i), page, depth + 1);
		} else if (node instanceof JSONObject o) {
			for (Iterator<String> it = o.keys(); it.hasNext(); ) {
				String k = it.next();
				if (k.equals("contents") && (depth > 2)) continue; // the cards themselves
				JSONObject v = o.optJSONObject(k);
				if ((v != null) && (k.equals("chipCloudChipRenderer") || k.equals("chipViewModel"))) {
					String name = k.equals("chipViewModel") ? v.optString("text") : text(v.optJSONObject("text"));
					String token = findString(v, "token", 0);
					boolean sel = v.optBoolean("isSelected") || v.optBoolean("selected");
					if (!name.isEmpty() && (token != null)) page.sorts.add(new YtPage.Sort(name, token, sel));
				} else {
					sorts(o.opt(k), page, depth + 1);
				}
			}
		}
	}

	/** The {@code next} answer: what the watch page shows round the player. */
	static YtPage.Watch watch(JSONObject root, String videoId) {
		YtPage.Watch w = new YtPage.Watch();
		w.id = videoId;
		JSONObject two = object(root, "contents", "twoColumnWatchNextResults");
		if (two == null) return w;
		Object results = two.opt("results");
		JSONObject p = findObject(results, "videoPrimaryInfoRenderer");
		if (p != null) {
			w.title = text(p.optJSONObject("title"));
			JSONObject vc = object(p, "viewCount", "videoViewCountRenderer");
			if (vc != null) {
				w.views = text(vc.optJSONObject("shortViewCount"));
				if (w.views.isEmpty()) w.views = text(vc.optJSONObject("viewCount"));
			}
			w.date = text(p.optJSONObject("relativeDateText"));
			if (w.date.isEmpty()) w.date = text(p.optJSONObject("dateText"));
		}
		JSONObject s = findObject(results, "videoSecondaryInfoRenderer");
		if (s != null) {
			JSONObject owner = object(s, "owner", "videoOwnerRenderer");
			if (owner != null) {
				w.channel = nullIfEmpty(text(owner.optJSONObject("title")));
				// A video made together with others names them all, and links to a list of them.
				if (w.channel == null) w.channel = nullIfEmpty(text(owner.optJSONObject("attributedTitle")));
				w.channelId = channelId(owner, 0);
				w.avatarUrl = imageUrl(owner.opt("thumbnail"));
				if (w.avatarUrl == null) w.avatarUrl = imageUrl(owner.opt("avatarStack"));
				w.subscribers = text(owner.optJSONObject("subscriberCountText"));
			}
			w.description = text(s.optJSONObject("attributedDescription"));
			if (w.description.isEmpty()) w.description = text(s.optJSONObject("description"));
		}
		collect(two.opt("secondaryResults"), w.related, false, null);
		return w;
	}

	/** YouTube Charts' list of videos. */
	static YtPage charts(JSONObject root) {
		YtPage page = new YtPage();
		Set<String> seen = new HashSet<>();
		JSONObject c = findObject(root.opt("contents"), "musicAnalyticsSectionRenderer");
		JSONArray lists = (c == null) ? null : array(object(c, "content"), "videos");
		JSONObject l = (lists == null) ? null : lists.optJSONObject(0);
		JSONArray videos = array(l, "videoViews");
		for (int i = 0; (videos != null) && (i < videos.length()); i++) {
			JSONObject v = videos.optJSONObject(i);
			if (v == null) continue;
			String id = v.optString("id");
			String title = v.optString("title");
			if (id.isEmpty() || title.isEmpty() || !seen.add(id)) continue;
			int len = v.optInt("videoDuration", 0);
			page.items.add(new YtItem(Type.VIDEO, id, title, nullIfEmpty(v.optString("channelName")),
					nullIfEmpty(v.optString("externalChannelId")), "", (len > 0) ? duration(len) : "", false, null, null));
		}
		return page;
	}

	@Nullable
	static String playlistTitle(JSONObject root) {
		JSONObject md = object(root, "metadata", "playlistMetadataRenderer");
		String t = (md == null) ? "" : md.optString("title");
		if (t.isEmpty()) {
			JSONObject mf = object(root, "microformat", "microformatDataRenderer");
			if (mf != null) t = mf.optString("title");
		}
		return nullIfEmpty(t);
	}

	// ---------------------------------------------------------------------------------------------
	// Bits

	static String duration(int sec) {
		int h = sec / 3600, m = (sec / 60) % 60, s = sec % 60;
		return (h > 0) ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, s) :
				String.format(java.util.Locale.ROOT, "%d:%02d", m, s);
	}

	@Nullable
	private static String continuation(@Nullable JSONObject c) {
		if (c == null) return null;
		// Wrapped in one more command of the same name on the newer pages.
		for (int i = 0; ; i++) {
			JSONObject cmd = nth(c, "continuationCommand", new int[]{i});
			if (cmd == null) return null;
			String t = cmd.optString("token");
			if (!t.isEmpty()) return t;
		}
	}

	@Nullable
	private static JSONArray parts(@Nullable JSONArray rows, int row) {
		return (rows == null) ? null : array(rows.optJSONObject(row), "metadataParts");
	}

	private static String rowText(@Nullable JSONArray rows, int row, int from) {
		JSONArray p = parts(rows, row);
		String s = "";
		for (int i = from; (p != null) && (i < p.length()); i++) s = join(s, text(object(p.optJSONObject(i), "text")));
		return s;
	}

	private static String join(String a, String b) {
		return a.isEmpty() ? b : b.isEmpty() ? a : (a + DOT + b);
	}

	@Nullable
	private static String nullIfEmpty(@Nullable String s) {
		return ((s == null) || s.isEmpty()) ? null : s;
	}

	/** {@code {"simpleText"}}, {@code {"runs": [{"text"}]}} or {@code {"content"}} as one string. */
	static String text(@Nullable JSONObject o) {
		if (o == null) return "";
		String s = o.optString("simpleText");
		if (s.isEmpty() && (o.opt("content") instanceof String c)) s = c;
		if (!s.isEmpty()) return s;
		JSONArray runs = o.optJSONArray("runs");
		if (runs == null) return "";
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < runs.length(); i++) {
			JSONObject r = runs.optJSONObject(i);
			if (r != null) sb.append(r.optString("text"));
		}
		return sb.toString();
	}

	@Nullable
	static JSONObject object(@Nullable JSONObject o, String... path) {
		for (String p : path) {
			if (o == null) return null;
			o = o.optJSONObject(p);
		}
		return o;
	}

	@Nullable
	private static JSONArray array(@Nullable JSONObject o, String key) {
		return (o == null) ? null : o.optJSONArray(key);
	}

	/** The largest picture listed first below {@code node}, with a full address. */
	@Nullable
	private static String imageUrl(@Nullable Object node) {
		JSONArray a = images(node, 0);
		String best = null;
		int width = -1;
		for (int i = 0; (a != null) && (i < a.length()); i++) {
			JSONObject t = a.optJSONObject(i);
			String u = (t == null) ? "" : t.optString("url");
			if (u.isEmpty()) continue;
			int w = t.optInt("width");
			if (w <= width) continue;
			width = w;
			best = u;
		}
		return (best == null) ? null : best.startsWith("//") ? ("https:" + best) : best;
	}

	@Nullable
	private static JSONArray images(@Nullable Object node, int depth) {
		if (depth > 14) return null;
		if (node instanceof JSONObject o) {
			for (String k : new String[]{"thumbnails", "sources"}) {
				JSONArray a = o.optJSONArray(k);
				if ((a != null) && (a.optJSONObject(0) != null) && a.optJSONObject(0).has("url")) return a;
			}
			for (Iterator<String> it = o.keys(); it.hasNext(); ) {
				JSONArray r = images(o.opt(it.next()), depth + 1);
				if (r != null) return r;
			}
		} else if (node instanceof JSONArray a) {
			for (int i = 0; i < a.length(); i++) {
				JSONArray r = images(a.opt(i), depth + 1);
				if (r != null) return r;
			}
		}
		return null;
	}

	/** The first channel (UC...) linked to below {@code node}. */
	@Nullable
	static String channelId(@Nullable Object node, int depth) {
		if (depth > MAX_DEPTH) return null;
		if (node instanceof JSONObject o) {
			String b = o.optString("browseId");
			if (b.startsWith("UC")) return b;
			for (Iterator<String> it = o.keys(); it.hasNext(); ) {
				String r = channelId(o.opt(it.next()), depth + 1);
				if (r != null) return r;
			}
		} else if (node instanceof JSONArray a) {
			for (int i = 0; i < a.length(); i++) {
				String r = channelId(a.opt(i), depth + 1);
				if (r != null) return r;
			}
		}
		return null;
	}

	@Nullable
	static String findString(@Nullable Object node, String key, int depth) {
		if (depth > MAX_DEPTH) return null;
		if (node instanceof JSONObject o) {
			if ((o.opt(key) instanceof String s) && !s.isEmpty()) return s;
			for (Iterator<String> it = o.keys(); it.hasNext(); ) {
				String r = findString(o.opt(it.next()), key, depth + 1);
				if (r != null) return r;
			}
		} else if (node instanceof JSONArray a) {
			for (int i = 0; i < a.length(); i++) {
				String r = findString(a.opt(i), key, depth + 1);
				if (r != null) return r;
			}
		}
		return null;
	}

	/** The first object under {@code key}, anywhere below {@code node}. */
	@Nullable
	static JSONObject findObject(@Nullable Object node, String key) {
		return nth(node, key, new int[]{0});
	}

	/** The {@code left[0]}-th object under {@code key}, anywhere below {@code node}. */
	@Nullable
	private static JSONObject nth(@Nullable Object node, String key, int[] left) {
		if (node instanceof JSONObject o) {
			JSONObject v = o.optJSONObject(key);
			if ((v != null) && (left[0]-- == 0)) return v;
			for (Iterator<String> it = o.keys(); it.hasNext(); ) {
				JSONObject r = nth(o.opt(it.next()), key, left);
				if (r != null) return r;
			}
		} else if (node instanceof JSONArray a) {
			for (int i = 0; i < a.length(); i++) {
				JSONObject r = nth(a.opt(i), key, left);
				if (r != null) return r;
			}
		}
		return null;
	}
}
