package me.aap.fermata.ytbrowse;

import android.os.SystemClock;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;

/**
 * The pages of the native YouTube screens: feeds, trending, search, channels, playlists and what goes with a video. Each is one
 * request of a few dozen KB, against the several MB of scripts the site needs before it shows its first card, and is kept for a
 * few minutes so going back shows it at once.
 * <p>
 * All methods block: call them on a background thread.
 */
public final class YtBrowse {
	/** What a list shows. {@link #arg} is the query, or the channel's or playlist's id; {@link #tab} its tab or filter. */
	public record Source(Kind kind, String arg, String tab) {
		public static Source of(Kind kind) {
			return new Source(kind, "", "");
		}
	}

	public enum Kind {
		/** The signed-in user's recommendations. YouTube gives an anonymous visitor none. */
		HOME, SUBSCRIPTIONS, HISTORY,
		TRENDING_MUSIC, TRENDING_GAMING, TRENDING_MOVIES, TRENDING_LIVE, TRENDING_PODCASTS,
		SEARCH, CHANNEL, PLAYLIST
	}

	/** A channel's tabs in the order they're offered, by the last part of their address, and what asks for each. */
	private static final Map<String, String> CHANNEL_TABS = new LinkedHashMap<>();
	/** The kinds of search result, and what asks for each. */
	private static final Map<String, String> SEARCH_FILTERS = new LinkedHashMap<>();

	static {
		CHANNEL_TABS.put("videos", "EgZ2aWRlb3PyBgQKAjoA");
		CHANNEL_TABS.put("shorts", "EgZzaG9ydHPyBgUKA5oBAA%3D%3D");
		CHANNEL_TABS.put("streams", "EgdzdHJlYW1z8gYECgJ6AA%3D%3D");
		CHANNEL_TABS.put("releases", "EghyZWxlYXNlc_IGBQoDsgEA");
		CHANNEL_TABS.put("podcasts", "Eghwb2RjYXN0c_IGBQoDugEA");
		CHANNEL_TABS.put("playlists", "EglwbGF5bGlzdHPyBgQKAkIA");
		SEARCH_FILTERS.put("", "");
		SEARCH_FILTERS.put("videos", "EgIQAfABAQ%3D%3D");
		SEARCH_FILTERS.put("channels", "EgIQAvABAQ%3D%3D");
		SEARCH_FILTERS.put("playlists", "EgIQA_ABAQ%3D%3D");
	}

	/** The countries YouTube Charts has: any other is refused. */
	private static final Set<String> CHART_COUNTRIES = new HashSet<>(Arrays.asList(
			("AE AR AT AU BE BO BR CA CH CL CO CR CZ DE DK DO EC EE EG ES FI FR GB GT HN HU ID IE IL IN IS IT JP KE KR LU MX NG " +
					"NI NL NO NZ PA PE PL PT PY RO RS RU SA SE SV TR TZ UA UG US UY ZA ZW").split(" ")));

	private static final int MAX_CACHED = 24;
	private static final long CACHE_MS = 10 * 60_000;

	private record Cached(Object value, long time) {
	}

	private static final Map<String, Cached> cache = new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Cached> eldest) {
			return size() > MAX_CACHED;
		}
	};

	private YtBrowse() {
	}

	/** The tabs worth showing of those {@code c} has. */
	public static java.util.List<String> channelTabs(YtPage.Channel c) {
		java.util.List<String> l = new java.util.ArrayList<>();
		for (String t : CHANNEL_TABS.keySet()) {
			// "videos" also stands for the only page a "Topic" channel has.
			if (c.tabs.contains(t) || t.equals("videos")) l.add(t);
		}
		return l;
	}

	public static java.util.List<String> searchFilters() {
		return new java.util.ArrayList<>(SEARCH_FILTERS.keySet());
	}

	/** Forgets what was loaded: signed in or out, or Private Mode switched. */
	public static void clearCache() {
		synchronized (cache) {
			cache.clear();
		}
	}

	/** What {@link #load} would answer at once, null if it has to ask YouTube. */
	@Nullable
	public static YtPage cached(Source s) {
		return (YtPage) fromCache(key(s));
	}

	@Nullable
	public static YtPage.Watch cachedWatch(String videoId) {
		return (YtPage.Watch) fromCache(watchKey(videoId));
	}

	/** The first page of {@code s}; {@code fresh} asks again even if it is still at hand (pull to refresh). */
	public static YtPage load(Source s, boolean fresh) throws IOException {
		String key = key(s);
		YtPage p = fresh ? null : (YtPage) fromCache(key);
		if (p != null) return p;
		long t = SystemClock.elapsedRealtime();
		try {
			p = request(s);
		} catch (IOException ex) {
			DiagnosticLog.w(LogCat.YT, "native page failed", "kind=" + s.kind(), "tab=" + s.tab(), ex);
			throw ex;
		}
		DiagnosticLog.d(LogCat.YT, "native page loaded", "kind=" + s.kind(), "tab=" + s.tab(), "items=" + p.items.size(),
				"more=" + (p.next != null), "ms=" + (SystemClock.elapsedRealtime() - t));
		if (!p.items.isEmpty()) toCache(key, p);
		return p;
	}

	/** The page after the one {@code token} came with ({@link YtPage#next}, or a {@link YtPage.Sort}). */
	public static YtPage more(Source s, @Nullable YtPage.Channel channel, String token) throws IOException {
		JSONObject r = call((s.kind() == Kind.SEARCH) ? "search" : "browse", b -> b.put("continuation", token));
		YtPage p = new YtPage();
		YtParser.collect(r, p, isShorts(s), channel);
		return p;
	}

	/** What the watch page says about {@code videoId}, with its suggestions. */
	public static YtPage.Watch watch(String videoId) throws IOException {
		String key = watchKey(videoId);
		YtPage.Watch w = (YtPage.Watch) fromCache(key);
		if (w != null) return w;
		w = YtParser.watch(call("next", b -> b.put("videoId", videoId)), videoId);
		if (!w.title.isEmpty() || !w.related.items.isEmpty()) toCache(key, w);
		return w;
	}

	/** More suggestions. */
	public static YtPage moreRelated(String token) throws IOException {
		YtPage p = new YtPage();
		YtParser.collect(call("next", b -> b.put("continuation", token)), p, false, null);
		return p;
	}

	/** The id (UC...) of the channel {@code videoId} is from, null if YouTube doesn't say. */
	@Nullable
	public static String channelOf(String videoId) throws IOException {
		return watch(videoId).channelId;
	}

	// ---------------------------------------------------------------------------------------------

	private static YtPage request(Source s) throws IOException {
		switch (s.kind()) {
			case HOME:
				return browse("FEwhat_to_watch", null, s);
			case SUBSCRIPTIONS:
				return browse("FEsubscriptions", null, s);
			case HISTORY:
				return browse("FEhistory", null, s);
			case TRENDING_MUSIC:
				return YtParser.charts(YtApi.charts("TRENDING_VIDEOS", chartCountry()));
			case TRENDING_MOVIES:
				return YtParser.charts(YtApi.charts("TRENDING_MOVIES", chartCountry()));
			case TRENDING_GAMING:
				return browse("UCOpNcN46UbXVtpKMrmU4Abg", "Egh0cmVuZGluZw%3D%3D", s);
			case TRENDING_LIVE:
				return browse("UC4R8DWoMoI7CAwX8_LjQHig", "EgdsaXZldGFikgEDCKEK", s);
			case TRENDING_PODCASTS:
				return browse("FEpodcasts_destination", "qgcCCAM%3D", s);
			case SEARCH: {
				String filter = SEARCH_FILTERS.get(s.tab());
				JSONObject r = call("search", b -> {
					b.put("query", s.arg());
					if ((filter != null) && !filter.isEmpty()) b.put("params", filter);
				});
				YtPage p = new YtPage();
				YtParser.collect(r, p, false, null);
				return p;
			}
			case PLAYLIST: {
				JSONObject r = call("browse", b -> b.put("browseId", "VL" + s.arg()));
				YtPage p = new YtPage();
				YtParser.collect(r, p, true, null);
				p.title = YtParser.playlistTitle(r);
				return p;
			}
			default:
				return channel(s);
		}
	}

	private static YtPage browse(String id, @Nullable String params, Source s) throws IOException {
		JSONObject r = call("browse", b -> {
			b.put("browseId", id);
			if (params != null) b.put("params", params);
		});
		YtPage p = new YtPage();
		YtParser.collect(r, p, isShorts(s), null);
		return p;
	}

	private static YtPage channel(Source s) throws IOException {
		String params = CHANNEL_TABS.get(s.tab());
		String id = s.arg();
		for (int i = 0; ; i++) {
			String browseId = id;
			JSONObject r = call("browse", b -> {
				b.put("browseId", browseId);
				if (params != null) b.put("params", params);
			});
			String moved = movedTo(r);
			if ((moved == null) || (i == 2)) return YtParser.channelPage(r, id, s.tab());
			id = moved;
		}
	}

	/** A channel that became another one answers with only where to go. */
	@Nullable
	private static String movedTo(JSONObject r) {
		JSONArray a = r.optJSONArray("onResponseReceivedActions");
		JSONObject ep = (a == null) ? null : YtParser.object(a.optJSONObject(0), "navigateAction", "endpoint");
		return (ep == null) ? null : YtParser.channelId(ep, 0);
	}

	private static boolean isShorts(Source s) {
		return ((s.kind() == Kind.CHANNEL) && s.tab().equals("shorts")) || (s.kind() == Kind.PLAYLIST);
	}

	private static JSONObject call(String endpoint, YtApi.Body body) throws IOException {
		Locale l = Locale.getDefault();
		// toLanguageTag(), as getLanguage() still answers the old code of a few languages (Indonesian, Hebrew).
		String lang = new Locale(l.getLanguage()).toLanguageTag();
		String country = l.getCountry();
		if (lang.equals("zh")) lang = country.equals("TW") ? "zh-TW" : country.equals("HK") ? "zh-HK" : "zh-CN";
		if (lang.isEmpty() || lang.equals("und")) lang = "en";
		return YtApi.call(endpoint, lang, (country.length() == 2) ? country : null, body);
	}

	private static String chartCountry() {
		String c = Locale.getDefault().getCountry();
		return CHART_COUNTRIES.contains(c) ? c : "US";
	}

	/** An account's pages are never shown to the next one, nor in Private Mode. */
	private static String key(Source s) {
		return (YtApi.isLoggedIn() ? "in " : "out ") + s;
	}

	private static String watchKey(String videoId) {
		return (YtApi.isLoggedIn() ? "in " : "out ") + "watch " + videoId;
	}

	@Nullable
	private static Object fromCache(String key) {
		synchronized (cache) {
			Cached c = cache.get(key);
			if (c == null) return null;
			if ((SystemClock.elapsedRealtime() - c.time()) < CACHE_MS) return c.value();
			cache.remove(key);
			return null;
		}
	}

	private static void toCache(String key, Object value) {
		synchronized (cache) {
			cache.put(key, new Cached(value, SystemClock.elapsedRealtime()));
		}
	}
}
