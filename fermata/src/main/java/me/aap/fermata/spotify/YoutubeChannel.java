package me.aap.fermata.spotify;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URLEncoder;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import me.aap.fermata.spotify.SpotifyImportModel.Video;

/**
 * The channel a YouTube video belongs to, and that channel's videos: from the same key-less endpoints as
 * {@link YoutubeSearch}. All methods block, call them on a background thread.
 */
public final class YoutubeChannel {
	/** The channel's Videos tab, newest first. */
	private static final String VIDEOS_TAB = "EgZ2aWRlb3PyBgQKAjoA";
	private static final int CACHE_MAX = 200;
	/** By video id: a video never changes its channel. */
	private static final Map<String, YoutubeChannel> cache = new ConcurrentHashMap<>();

	/** {@code UC...}, null when only the page's address is known. */
	@Nullable
	public final String id;
	public final String name;
	/** The channel's page, on YouTube's mobile site (the one the YouTube tab shows). */
	public final String url;

	YoutubeChannel(@Nullable String id, String name, String url) {
		this.id = id;
		this.name = name;
		this.url = url;
	}

	/** The channel of {@code videoId}, or null when it can't be had (no connection, a private or removed video). */
	@Nullable
	public static YoutubeChannel ofVideo(String videoId) {
		YoutubeChannel c = cache.get(videoId);
		if (c != null) return c;
		try {
			JSONObject body = new JSONObject();
			body.put("videoId", videoId);
			c = ownerOf(YoutubeSearch.innerTube("next", body));
		} catch (IOException | JSONException ex) {
			c = null;
		}
		if (c == null) c = fromOembed(videoId);
		if (c == null) return null;
		if (cache.size() >= CACHE_MAX) cache.clear();
		cache.put(videoId, c);
		return c;
	}

	/** Its latest videos, empty if YouTube lists none (or in a shape this doesn't know). */
	public List<Video> videos(int max) throws IOException {
		if (id == null) return new ArrayList<>();
		try {
			JSONObject body = new JSONObject();
			body.put("browseId", id);
			body.put("params", VIDEOS_TAB);
			return videosIn(YoutubeSearch.innerTube("browse", body), name, max);
		} catch (JSONException ex) {
			throw new IOException("Unexpected YouTube response", ex);
		}
	}

	/** A video and when it came out. */
	public static final class Release {
		public final Video video;
		public final long published;

		public Release(Video video, long published) {
			this.video = video;
			this.published = published;
		}
	}

	/**
	 * The latest videos of channel {@code channelId} (about 15, no Shorts) with the time each came out, from the channel's
	 * public feed: a few KB, where its page is ten times that and only says "2 weeks ago".
	 */
	public static List<Release> latest(String channelId) throws IOException {
		if (!channelId.startsWith("UC")) return new ArrayList<>();
		Http.Response r = Http.get("https://www.youtube.com/feeds/videos.xml?playlist_id=UULF" + channelId.substring(2), null);
		// A channel with nothing but Shorts or live streams has no such list.
		if (r.code == 404) return new ArrayList<>();
		if (!r.isOk()) throw new IOException("YouTube returned HTTP " + r.code);
		return releasesIn(r.body);
	}

	static List<Release> releasesIn(String feed) {
		List<Release> out = new ArrayList<>();
		SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.ROOT);
		for (int s = feed.indexOf("<entry>"); s != -1; s = feed.indexOf("<entry>", s + 7)) {
			int e = feed.indexOf("</entry>", s);
			if (e == -1) break;
			String entry = feed.substring(s, e);
			String id = tag(entry, "yt:videoId");
			String title = tag(entry, "title");
			String date = tag(entry, "published");
			if (id.isEmpty() || title.isEmpty() || date.isEmpty()) continue;
			try {
				// "+00:00": a colon SimpleDateFormat's Z does not take.
				Date d = df.parse(date.replaceFirst("([+-]\\d\\d):(\\d\\d)$", "$1$2").replaceFirst("Z$", "+0000"));
				String name = tag(entry, "name");
				if (d != null) out.add(new Release(new Video(id, title, name.isEmpty() ? null : name, null, -1), d.getTime()));
			} catch (ParseException ignore) {
				// Not a date this knows: without one it can't be told to be new.
			}
		}
		return out;
	}

	private static String tag(String xml, String name) {
		int s = xml.indexOf('<' + name + '>');
		int e = (s == -1) ? -1 : xml.indexOf("</" + name + '>', s);
		if (e == -1) return "";
		return xml.substring(s + name.length() + 2, e).trim().replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
				.replace("&#39;", "'").replace("&apos;", "'").replace("&amp;", "&");
	}

	@Nullable
	static YoutubeChannel ownerOf(JSONObject watchNext) {
		JSONObject owner = find(watchNext, "videoOwnerRenderer", 0);
		if (owner == null) return null;
		JSONObject title = owner.optJSONObject("title");
		String name = YoutubeSearch.text(title);
		String id = browseId(owner.optJSONObject("navigationEndpoint"));
		JSONArray runs = (title == null) ? null : title.optJSONArray("runs");
		if ((id == null) && (runs != null) && (runs.optJSONObject(0) != null)) {
			id = browseId(runs.optJSONObject(0).optJSONObject("navigationEndpoint"));
		}
		return ((id == null) || name.isEmpty()) ? null : new YoutubeChannel(id, name, "https://m.youtube.com/channel/" + id);
	}

	@Nullable
	private static String browseId(@Nullable JSONObject endpoint) {
		JSONObject b = (endpoint == null) ? null : endpoint.optJSONObject("browseEndpoint");
		String id = (b == null) ? "" : b.optString("browseId");
		return id.startsWith("UC") ? id : null;
	}

	@Nullable
	private static YoutubeChannel fromOembed(String videoId) {
		try {
			Http.Response r = Http.get("https://www.youtube.com/oembed?format=json&url=" +
					URLEncoder.encode("https://www.youtube.com/watch?v=" + videoId, "UTF-8"), null);
			return r.isOk() ? fromOembed(new JSONObject(r.body)) : null;
		} catch (IOException | JSONException ex) {
			return null;
		}
	}

	@Nullable
	static YoutubeChannel fromOembed(JSONObject j) {
		String name = j.optString("author_name");
		String url = j.optString("author_url");
		String www = "https://www.youtube.com/";
		if (name.isEmpty() || !url.startsWith(www)) return null;
		String path = url.substring(www.length());
		return new YoutubeChannel(path.startsWith("channel/UC") ? path.substring(8) : null, name, "https://m.youtube.com/" + path);
	}

	/** The videos of a channel page, in its order: YouTube's older list entries and its newer "lockup" ones. */
	static List<Video> videosIn(JSONObject page, String channel, int max) {
		List<Video> out = new ArrayList<>();
		collect(page, channel, out, new HashSet<>(), max, 0);
		return out;
	}

	private static void collect(Object o, String channel, List<Video> out, Set<String> seen, int max, int depth) {
		if ((out.size() >= max) || (depth > 40)) return;
		if (o instanceof JSONObject j) {
			for (Iterator<String> it = j.keys(); it.hasNext(); ) {
				String k = it.next();
				Object v = j.opt(k);
				Video found = null;
				boolean entry = true;
				if ("videoRenderer".equals(k) || "gridVideoRenderer".equals(k)) found = YoutubeSearch.parseVideoRenderer((JSONObject) v);
				else if ("lockupViewModel".equals(k)) found = parseLockup((JSONObject) v);
				else entry = false;
				if (!entry) {
					collect(v, channel, out, seen, max, depth + 1);
				} else if ((found != null) && (out.size() < max) && seen.add(found.videoId)) {
					// Its own page doesn't name the channel on each video.
					out.add(new Video(found.videoId, found.title, channel, found.durationText, found.durationMs));
				}
			}
		} else if (o instanceof JSONArray a) {
			for (int i = 0; i < a.length(); i++) collect(a.opt(i), channel, out, seen, max, depth + 1);
		}
	}

	@Nullable
	private static Video parseLockup(JSONObject l) {
		if (!"LOCKUP_CONTENT_TYPE_VIDEO".equals(l.optString("contentType"))) return null;
		String id = l.optString("contentId");
		JSONObject md = find(l.opt("metadata"), "lockupMetadataViewModel", 0);
		JSONObject title = (md == null) ? null : md.optJSONObject("title");
		String t = (title == null) ? "" : title.optString("content");
		if (id.isEmpty() || t.isEmpty()) return null;
		// The badge on the thumbnail: the length, unless it says LIVE or the like.
		JSONObject badge = find(l.opt("contentImage"), "thumbnailBadgeViewModel", 0);
		String len = (badge == null) ? "" : badge.optString("text");
		if (!len.matches("[0-9:]+")) len = "";
		return new Video(id, t, null, len.isEmpty() ? null : len, YoutubeSearch.parseDuration(len));
	}

	/** The first object called {@code key} anywhere in {@code o}. */
	@Nullable
	static JSONObject find(Object o, String key, int depth) {
		if (depth > 40) return null;
		if (o instanceof JSONObject j) {
			JSONObject f = j.optJSONObject(key);
			if (f != null) return f;
			for (Iterator<String> it = j.keys(); it.hasNext(); ) {
				f = find(j.opt(it.next()), key, depth + 1);
				if (f != null) return f;
			}
		} else if (o instanceof JSONArray a) {
			for (int i = 0; i < a.length(); i++) {
				JSONObject f = find(a.opt(i), key, depth + 1);
				if (f != null) return f;
			}
		}
		return null;
	}
}
