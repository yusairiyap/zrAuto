package me.aap.fermata.ytcaptions;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.discover.SongName;
import me.aap.fermata.spotify.Http;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.fermata.ytcaptions.YtCaptions.Cue;
import me.aap.fermata.ytcaptions.YtCaptions.Result;

/**
 * Lyrics from LRCLIB (lrclib.net), an open library of lyrics anyone can add to: no account, no key. It is asked by the song's title and
 * artist, so it has them for files on the phone too, and for videos without captions.
 * <p>
 * Most are timed (LRC). Timed for another recording than the one playing (a music video with a story in front of the song), the lines
 * would run ahead or behind: then they are shown without the times, as are the ones nobody has timed.
 */
final class LrcLib {
	private static final String SEARCH = "https://lrclib.net/api/search?";
	/** As LRCLIB itself does for an exact match, and a little for a player's rounding. */
	static final long SAME_LENGTH_MS = 3000;
	private static final Pattern TIME = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]");
	private static final Pattern OFFSET = Pattern.compile("\\[offset:\\s*([+-]?\\d+)\\s*]", Pattern.CASE_INSENSITIVE);
	private static final Pattern WORD_TIME = Pattern.compile("<\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?>");
	/** A line whose next one is far off: an instrumental part, the line goes after this. */
	private static final long LONGEST_LINE_MS = 12_000;

	private LrcLib() {
	}

	/** The song's lyrics, {@link YtCaptions#NONE} when it has none there. Blocking. */
	@NonNull
	static Result load(@NonNull SongName s) throws IOException {
		JSONObject best = null;
		if (!s.artist().isEmpty()) {
			best = choose(search("track_name=" + enc(s.searchTitle()) + "&artist_name=" + enc(s.artist())), s);
		}
		// The artist may be written in another way there (another script, more than one of them).
		if (best == null) best = choose(search("q=" + enc((s.artist() + ' ' + s.searchTitle()).trim())), s);
		if (best == null) {
			DiagnosticLog.log(LogCat.CAPTIONS, "lrclib: no lyrics", "title=" + s.title(), "artist=" + s.artist());
			return YtCaptions.NONE;
		}
		Result r = read(best, s.durationMs());
		DiagnosticLog.log(LogCat.CAPTIONS, "lrclib: lyrics loaded", "title=" + s.title(), "lrcId=" + best.optLong("id"), "timed=" + r.timed, "lines=" + r.cues.size(),
				"length=" + (s.durationMs() / 1000) + 's', "theirs=" + Math.round(best.optDouble("duration", 0)) + 's');
		return r;
	}

	private static JSONArray search(String query) throws IOException {
		Http.Response r = Http.get(SEARCH + query, Map.of("User-Agent", "zrAuto/" + BuildConfig.VERSION_NAME, "Accept", "application/json"));
		if (r.code == 404) return new JSONArray();
		if (!r.isOk()) throw new IOException("LRCLIB returned HTTP " + r.code);
		try {
			return new JSONArray(r.body);
		} catch (JSONException ex) {
			throw new IOException("Unexpected LRCLIB answer", ex);
		}
	}

	private static String enc(String s) throws IOException {
		return URLEncoder.encode(s, "UTF-8");
	}

	/** The entry that is this song: the same title, by the artist, the nearest in length, timed ones first. Null rather than a guess. */
	@Nullable
	static JSONObject choose(JSONArray found, SongName s) {
		JSONObject best = null;
		long least = Long.MAX_VALUE;
		for (int i = 0; i < found.length(); i++) {
			JSONObject o = found.optJSONObject(i);
			if ((o == null) || o.optBoolean("instrumental") || !SongName.same(text(o, "trackName"), s.title())) continue;
			boolean timed = !text(o, "syncedLyrics").isBlank();
			if (!timed && text(o, "plainLyrics").isBlank()) continue;
			long theirs = Math.round(o.optDouble("duration", 0) * 1000);
			long off = ((theirs <= 0) || (s.durationMs() <= 0)) ? SAME_LENGTH_MS : Math.abs(theirs - s.durationMs());
			if (!SongName.within(text(o, "artistName"), s.artist()) && ((off > 2000) || (s.durationMs() <= 0))) continue;
			long score = off + (timed ? 0 : 20_000);
			if (score >= least) continue;
			least = score;
			best = o;
		}
		return best;
	}

	/** An absent text is null in JSON, which optString calls "null". */
	private static String text(JSONObject o, String key) {
		return o.isNull(key) ? "" : o.optString(key, "");
	}

	static Result read(JSONObject o, long durationMs) {
		long theirs = Math.round(o.optDouble("duration", 0) * 1000);
		String synced = text(o, "syncedLyrics");
		boolean fits = (theirs <= 0) || (durationMs <= 0) || (Math.abs(theirs - durationMs) <= SAME_LENGTH_MS);
		if (!synced.isBlank()) {
			List<Cue> l = parseLrc(synced);
			if (!l.isEmpty()) return new Result(YtCaptions.Track.LRCLIB, l, fits);
		}
		List<Cue> l = new ArrayList<>();
		for (String line : text(o, "plainLyrics").split("\\r?\\n")) if (!line.isBlank()) l.add(new Cue(0, 0, line.trim()));
		return l.isEmpty() ? YtCaptions.NONE : new Result(YtCaptions.Track.LRCLIB, l, false);
	}

	/** The lines of an LRC text, in the order they are sung; a line can have more than one time (a chorus). */
	static List<Cue> parseLrc(String lrc) {
		long offset = 0;
		Matcher o = OFFSET.matcher(lrc);
		if (o.find()) {
			try {
				offset = Long.parseLong(o.group(1).replace("+", ""));
			} catch (NumberFormatException ignore) {
			}
		}
		List<Cue> l = new ArrayList<>();
		for (String line : lrc.split("\\r?\\n")) {
			Matcher m = TIME.matcher(line);
			List<Long> at = new ArrayList<>(1);
			int end = 0;
			while (m.find() && line.substring(end, m.start()).isBlank()) {
				// A positive offset has the lines come sooner.
				at.add(Math.max(0, time(m) - offset));
				end = m.end();
			}
			String text = WORD_TIME.matcher(line.substring(end)).replaceAll("").trim().replaceAll("\\s{2,}", " ");
			for (long t : at) l.add(new Cue(t, t, text));
		}
		Collections.sort(l, (a, b) -> Long.compare(a.start, b.start));
		List<Cue> r = new ArrayList<>(l.size());
		for (int i = 0; i < l.size(); i++) {
			Cue c = l.get(i);
			// An empty line only says that the one before it is over.
			if (c.text.isEmpty()) continue;
			long next = (i + 1 < l.size()) ? l.get(i + 1).start : (c.start + LONGEST_LINE_MS);
			r.add(new Cue(c.start, Math.max(c.start, Math.min(next, c.start + LONGEST_LINE_MS)), c.text));
		}
		return r;
	}

	private static long time(Matcher m) {
		String f = m.group(3);
		long ms = (f == null) ? 0 : Long.parseLong((f + "00").substring(0, 3));
		return Long.parseLong(m.group(1)) * 60_000 + Long.parseLong(m.group(2)) * 1000 + ms;
	}
}
