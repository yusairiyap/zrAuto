package me.aap.fermata.spotify;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import me.aap.fermata.spotify.SpotifyImportModel.Video;

/**
 * What YouTube Music's own web page knows, from the same key-less endpoints as {@link YoutubeSearch}: the radio station of a
 * song (songs that go with it, as many as wanted), what is trending and the new music videos. All methods block, call them on
 * a background thread.
 */
public final class YoutubeMusic {
	private static final String CLIENT = "WEB_REMIX";
	private static final String CLIENT_VERSION = "1.20250101.01.00";
	private static final String CLIENT_ID = "67";
	private static final String ORIGIN = "https://music.youtube.com";
	private static final String EXPLORE = "FEmusic_explore";

	private YoutubeMusic() {
	}

	/** A part of a radio station: its songs, and what {@link #more} takes for the ones after them (null: there are none). */
	public static final class Station {
		public final List<Video> videos;
		@Nullable
		public final String more;
		/** The moods and kinds of music the song's radio can be tuned to, in English: they tell what kind the song is. */
		public final List<String> tags;

		public Station(List<Video> videos, @Nullable String more) {
			this(videos, more, List.of());
		}

		public Station(List<Video> videos, @Nullable String more, List<String> tags) {
			this.videos = videos;
			this.more = more;
			this.tags = tags;
		}
	}

	/**
	 * The radio of {@code videoId}: usually 50 songs, that song first. YouTube Music's station when it has one, else the mix
	 * YouTube itself makes of the video.
	 */
	public static Station radio(String videoId) throws IOException {
		IOException failed = null;
		try {
			JSONObject body = new JSONObject();
			body.put("videoId", videoId);
			body.put("playlistId", "RDAMVM" + videoId);
			body.put("params", "wAEB");
			Station s = stationIn(music("next", body));
			// Only the song itself: it has no station there.
			if (s.videos.size() > 1) return s;
		} catch (IOException ex) {
			failed = ex;
		} catch (JSONException ignore) {
			// Not the answer expected: the other way is tried.
		}

		try {
			JSONObject body = new JSONObject();
			body.put("videoId", videoId);
			body.put("playlistId", "RD" + videoId);
			Station s = stationIn(YoutubeSearch.innerTube("next", body));
			if (!s.videos.isEmpty() || (failed == null)) return s;
			throw failed;
		} catch (JSONException ex) {
			throw new IOException("Unexpected YouTube response", ex);
		}
	}

	/**
	 * The radio of {@code videoId} tuned to a mood or a genre, as the buttons over YouTube Music's queue do: songs that go with
	 * that song and are of the mood. {@code code} is the short name in the ids of those buttons' lists ("mX": chill, "gFX": rock).
	 * Without the song itself; empty when YouTube Music knows none.
	 */
	public static Station tuned(String videoId, String code) throws IOException {
		try {
			JSONObject body = new JSONObject();
			body.put("playlistId", "RDAT" + code + 'v' + videoId);
			body.put("params", "wAEB");
			return stationIn(music("next", body));
		} catch (JSONException ex) {
			throw new IOException("Unexpected YouTube response", ex);
		}
	}

	/** The songs of YouTube Music's playlist {@code id}, shuffled: the first ones, the others as a station's ({@link Station#more}). */
	public static Station playlist(String id) throws IOException {
		try {
			JSONObject body = new JSONObject();
			body.put("playlistId", id);
			body.put("params", "wAEB8gECGAE%3D");
			return stationIn(music("next", body));
		} catch (JSONException ex) {
			throw new IOException("Unexpected YouTube response", ex);
		}
	}

	/** The songs after a part of a station ({@link Station#more}); some may have been in it already. */
	public static Station more(String token) throws IOException {
		try {
			JSONObject body = new JSONObject();
			body.put("continuation", token);
			return stationIn(music("next", body));
		} catch (JSONException ex) {
			throw new IOException("Unexpected YouTube response", ex);
		}
	}

	/** What is trending in music where the user is. */
	public static List<Video> trending() throws IOException {
		return explore("Trending");
	}

	/** The new music videos YouTube Music features, not picked for anyone in particular. */
	public static List<Video> newVideos() throws IOException {
		return explore("New music videos");
	}

	private static List<Video> explore(String shelf) throws IOException {
		try {
			JSONObject body = new JSONObject();
			body.put("browseId", EXPLORE);
			return shelfIn(music("browse", body), shelf);
		} catch (JSONException ex) {
			throw new IOException("Unexpected YouTube response", ex);
		}
	}

	private static JSONObject music(String endpoint, JSONObject body) throws IOException, JSONException {
		return YoutubeSearch.innerTube(endpoint, body, CLIENT, CLIENT_VERSION, CLIENT_ID, ORIGIN);
	}

	static Station stationIn(JSONObject root) {
		List<JSONObject> l = new ArrayList<>();
		findAll(root, "playlistPanelVideoRenderer", l, 0);
		List<Video> out = new ArrayList<>(l.size());
		Set<String> seen = new HashSet<>();
		for (JSONObject r : l) {
			String id = r.optString("videoId");
			String title = YoutubeSearch.text(r.optJSONObject("title"));
			if (id.isEmpty() || title.isEmpty() || !seen.add(id)) continue;
			String len = YoutubeSearch.text(r.optJSONObject("lengthText"));
			out.add(new Video(id, title, artist(r.optJSONObject("longBylineText")), len.isEmpty() ? null : len,
					YoutubeSearch.parseDuration(len)));
		}
		JSONObject c = YoutubeChannel.find(root, "nextRadioContinuationData", 0);
		if (c == null) c = YoutubeChannel.find(root, "nextContinuationData", 0);
		String more = (c == null) ? "" : c.optString("continuation");
		l.clear();
		findAll(root, "chipCloudChipRenderer", l, 0);
		List<String> tags = new ArrayList<>(l.size());
		for (JSONObject chip : l) {
			String t = YoutubeSearch.text(chip.optJSONObject("text"));
			if (!t.isEmpty()) tags.add(t);
		}
		return new Station(out, more.isEmpty() ? null : more, tags);
	}

	/** The videos of the shelf called {@code name} of YouTube Music's Explore page. */
	static List<Video> shelfIn(JSONObject page, String name) {
		List<JSONObject> shelves = new ArrayList<>();
		findAll(page, "musicCarouselShelfRenderer", shelves, 0);
		List<Video> out = new ArrayList<>();
		for (JSONObject s : shelves) {
			JSONObject h = YoutubeChannel.find(s.opt("header"), "title", 0);
			JSONArray items = s.optJSONArray("contents");
			if ((items == null) || !name.equalsIgnoreCase(YoutubeSearch.text(h).trim())) continue;
			for (int i = 0; i < items.length(); i++) {
				Video v = parseItem(items.optJSONObject(i));
				if (v != null) out.add(v);
			}
			break;
		}
		return out;
	}

	@Nullable
	private static Video parseItem(@Nullable JSONObject item) {
		if (item == null) return null;
		JSONObject two = item.optJSONObject("musicTwoRowItemRenderer");
		if (two != null) {
			JSONObject nav = YoutubeChannel.find(two.opt("navigationEndpoint"), "watchEndpoint", 0);
			return video((nav == null) ? "" : nav.optString("videoId"), YoutubeSearch.text(two.optJSONObject("title")),
					artist(two.optJSONObject("subtitle")));
		}
		JSONObject row = item.optJSONObject("musicResponsiveListItemRenderer");
		if (row == null) return null;
		JSONObject data = row.optJSONObject("playlistItemData");
		JSONArray cols = row.optJSONArray("flexColumns");
		if ((data == null) || (cols == null)) return null;
		return video(data.optString("videoId"), YoutubeSearch.text(column(cols, 0)), artist(column(cols, 1)));
	}

	@Nullable
	private static JSONObject column(JSONArray cols, int i) {
		JSONObject c = cols.optJSONObject(i);
		c = (c == null) ? null : c.optJSONObject("musicResponsiveListItemFlexColumnRenderer");
		return (c == null) ? null : c.optJSONObject("text");
	}

	@Nullable
	private static Video video(String id, String title, @Nullable String artist) {
		return (id.isEmpty() || title.isEmpty()) ? null : new Video(id, title, artist, null, -1);
	}

	/** The line under a title says "artist • views • likes": only the artist of it. */
	@Nullable
	private static String artist(@Nullable JSONObject line) {
		String s = YoutubeSearch.text(line);
		int i = s.indexOf(" • ");
		if (i != -1) s = s.substring(0, i);
		s = s.trim();
		return s.isEmpty() ? null : s;
	}

	private static void findAll(Object o, String key, List<JSONObject> out, int depth) {
		if (depth > 40) return;
		if (o instanceof JSONObject j) {
			for (Iterator<String> it = j.keys(); it.hasNext(); ) {
				String k = it.next();
				Object v = j.opt(k);
				if (key.equals(k) && (v instanceof JSONObject f)) out.add(f);
				else findAll(v, key, out, depth + 1);
			}
		} else if (o instanceof JSONArray a) {
			for (int i = 0; i < a.length(); i++) findAll(a.opt(i), key, out, depth + 1);
		}
	}
}
