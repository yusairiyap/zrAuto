package me.aap.fermata.discover;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import me.aap.fermata.addon.VideoTitleCache;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.spotify.SpotifyImportModel.Track;
import me.aap.fermata.spotify.SpotifyOriginals;

/**
 * What a song is really called, for the services that know songs by name (LRCLIB's lyrics, Last.fm): the Spotify track a video stands
 * for where that is known, else read out of the video's title and its channel, which hold a lot besides ("IVE 'LOVE DIVE' MV",
 * "Band - Song (Official Video) | Label").
 *
 * @param durationMs 0 when it is not known
 */
public record SongName(@NonNull String title, @NonNull String artist, @Nullable String album, long durationMs) {
	private static final String NOISE_WORDS = "official|video|audio|m/?v|lyrics?|lirik|visuali[sz]er|hd|hq|uhd|4k|1080p|720p|explicit|clean|clip|teledysk|videoclip|color coded|" +
			"rom(anized)?|eng( sub)?|han|sub(titles|titulado|bed)?|performance|premiere|full song|letra|remaster(ed)?( \\d{4})?|\\d{4} remaster(ed)?|music";
	/** A bracket that is about the video, not part of the song's name. */
	private static final Pattern NOISE_BRACKET = Pattern.compile("\\s*[(\\[【〔{][^)\\]】〕}]*\\b(" + NOISE_WORDS + ")\\b[^)\\]】〕}]*[)\\]】〕}]", Pattern.CASE_INSENSITIVE);
	/** Brackets that are part of the name although one of the words is in them. */
	private static final Pattern KEEP_BRACKET = Pattern.compile("\\b(remix|acoustic|live|version|ver\\.?|cover|instrumental|edit|ost|soundtrack|from)\\b", Pattern.CASE_INSENSITIVE);
	private static final Pattern NOISE_TAIL = Pattern.compile("[\\s\\-–—|:,]*\\b(((official|original)\\s+)((music|lyrics?|hd|4k)\\s+)?(video|audio|m/?v|clip|visuali[sz]er)|(music|lyrics?)\\s+video|m/?v|lirik)\\b" +
			"([\\s\\-–—|:,]*\\b(hd|hq|4k|teaser|full|ver(\\.|sion)?)\\b)*\\s*$", Pattern.CASE_INSENSITIVE);
	private static final Pattern DASH = Pattern.compile("\\s+[-–—―]\\s+|\\s*[–—―]\\s+|\\s+[–—―]\\s*");
	private static final Pattern CORNERS = Pattern.compile("^(.*?)\\s*[「『](.+?)[」』]");
	private static final Pattern QUOTES = Pattern.compile("^(.+?)\\s+['‘“\"](.+?)['’”\"](?=\\s|$)");
	private static final Pattern FEAT = Pattern.compile("\\s*[(\\[]?\\b(feat|ft|featuring)\\b\\.?.*$", Pattern.CASE_INSENSITIVE);
	private static final Pattern ANY_BRACKET = Pattern.compile("[(\\[【〔{][^)\\]】〕}]*[)\\]】〕}]");
	/** Says that a video is of a song. */
	private static final Pattern OF_A_SONG = Pattern.compile("\\b(official (music |lyrics? |hd )?(video|audio|m/?v)|music video|m/?v|lyrics?|lirik|visuali[sz]er|feat\\.?|ft\\.?|remix|acoustic|ost|cover|soundtrack)\\b",
			Pattern.CASE_INSENSITIVE);

	/** Null when it has no name yet. */
	@Nullable
	public static SongName of(@Nullable PlayableItem i) {
		Song s = Song.of(i);
		if (s == null) return null;
		Long d = i.getDuration().peek();
		long dur = (d == null) ? 0 : Math.max(0, d);
		if ((dur == 0) && (s.videoId() != null)) {
			VideoTitleCache c = VideoTitleCache.get();
			VideoTitleCache.VideoInfo v = (c == null) ? null : c.getCachedVideoInfo(s.videoId());
			if (v != null) dur = Math.max(0, v.durationMs);
		}
		Track t = SpotifyOriginals.get(s.videoId());
		// The video is what plays: its length, not the track's.
		if (t != null) return new SongName(t.title, t.firstArtist(), t.album, (dur > 0) ? dur : Math.max(0, t.durationMs));
		if (s.videoId() != null) return of(s.title, s.artist, dur);
		// A file's own tags are right as they are; without an artist its name may hold both ("Artist - Title.mp3").
		if (s.artist != null) return new SongName(s.title, s.artist, null, dur);
		return of(s.title.replaceFirst("(?i)\\.(mp3|m4a|flac|ogg|opus|wav|aac|wma|mp4|mkv|webm)$", "").replaceFirst("^\\d{1,3}[.\\s_-]+(?=\\D)", ""), null, dur);
	}

	/** The player knows the length of what it plays when nothing else does. */
	@NonNull
	public SongName orLength(@Nullable Long ms) {
		return ((durationMs > 0) || (ms == null) || (ms <= 0)) ? this : new SongName(title, artist, album, ms);
	}

	/** Out of a video's title and channel. */
	@NonNull
	public static SongName of(@NonNull String videoTitle, @Nullable String channel, long durationMs) {
		boolean topic = (channel != null) && channel.endsWith(" - Topic");
		String ch = channelName(channel);
		String t = videoTitle.trim();
		// An artist's own "- Topic" channel: the titles are the songs' names.
		if (topic && !ch.isEmpty()) return new SongName(t, ch, null, durationMs);
		t = clean(t);

		Matcher m = CORNERS.matcher(t);
		if (m.find()) return new SongName(m.group(2).trim(), or(untail(m.group(1)), ch), null, durationMs);

		String[] p = DASH.split(t, 2);
		if ((p.length == 2) && !p[0].isBlank() && !p[1].isBlank()) {
			String a = p[0].trim();
			String b = unquoted(p[1].trim());
			// "Song - Artist" is told by the channel.
			if (!ch.isEmpty() && same(b, ch) && !same(a, ch)) return new SongName(unquoted(a), ch, null, durationMs);
			return new SongName(b, a, null, durationMs);
		}
		m = QUOTES.matcher(t);
		if (m.find() && (t.length() < videoTitle.trim().length())) return new SongName(m.group(2).trim(), m.group(1).trim(), null, durationMs);
		return new SongName(unquoted(MusicTrackItem.titleWithoutArtist(t, ch)), ch, null, durationMs);
	}

	/** Whether a video is of a song rather than something else to watch: where nobody said it is music. */
	public static boolean looksLikeSong(@NonNull String videoTitle, @Nullable String channel, long durationMs) {
		if ((durationMs > 0) && ((durationMs < 60_000) || (durationMs > 12 * 60_000))) return false;
		if (NewReleases.NOT_A_SONG.matcher(videoTitle).find()) return false;
		if ((channel != null) && (channel.endsWith(" - Topic") || channel.toUpperCase(Locale.ROOT).endsWith("VEVO"))) return true;
		return OF_A_SONG.matcher(videoTitle).find();
	}

	/** Without what is about the video. Never empty. */
	private static String clean(String title) {
		StringBuilder b = new StringBuilder();
		Matcher m = NOISE_BRACKET.matcher(title);
		int at = 0;
		while (m.find()) {
			if (KEEP_BRACKET.matcher(m.group()).find()) continue;
			b.append(title, at, m.start());
			at = m.end();
		}
		String t = b.append(title.substring(at)).toString().trim();
		// "Artist - Title | Label", "Artist - Title // Lyrics": only what comes after a name that is complete.
		for (String s : new String[]{" | ", " ｜ ", " // "}) {
			int i = t.indexOf(s);
			if ((i > 0) && (DASH.matcher(t.substring(0, i)).find() || NOISE_TAIL.matcher(t.substring(i)).find())) t = t.substring(0, i).trim();
		}
		t = untail(t.replaceAll("\\s#\\S+", ""));
		return t.isEmpty() ? title : t;
	}

	private static String untail(String s) {
		String t = NOISE_TAIL.matcher(s).replaceFirst("").trim();
		return t.isEmpty() ? s.trim() : t;
	}

	private static String unquoted(String s) {
		int n = s.length();
		if ((n > 2) && ("'‘“\"".indexOf(s.charAt(0)) >= 0) && ("'’”\"".indexOf(s.charAt(n - 1)) >= 0)) return s.substring(1, n - 1).trim();
		return s;
	}

	/** The artist a channel stands for: "TaylorSwiftVEVO" is Taylor Swift, "Band Official" is Band. */
	static String channelName(@Nullable String channel) {
		if (channel == null) return "";
		String c = MusicTrackItem.cleanArtist(channel).trim();
		if (c.toUpperCase(Locale.ROOT).endsWith("VEVO") && (c.length() > 4)) {
			c = c.substring(0, c.length() - 4).trim();
			if (c.indexOf(' ') < 0) c = c.replaceAll("(?<=\\p{Ll})(?=\\p{Lu})", " ");
		}
		String s = c.replaceFirst("(?i)\\s+official(\\s+(artist|youtube|music))?(\\s+channel)?$", "").trim();
		return s.isEmpty() ? c : s;
	}

	private static String or(String a, String b) {
		return a.isBlank() ? b : a.trim();
	}

	/** The title as it is searched for: without who is featured. */
	@NonNull
	public String searchTitle() {
		String t = FEAT.matcher(title).replaceFirst("").trim();
		return t.isEmpty() ? title : t;
	}

	/** Same name however it is written: letters and digits only, without brackets and who is featured. */
	public static boolean same(@Nullable String a, @Nullable String b) {
		String x = key(a);
		return !x.isEmpty() && x.equals(key(b));
	}

	/** One of the names is in the other: "Zedd" and "Zedd, Foxes". */
	public static boolean within(@Nullable String a, @Nullable String b) {
		String x = key(a);
		String y = key(b);
		return !x.isEmpty() && !y.isEmpty() && (x.contains(y) || y.contains(x));
	}

	@NonNull
	static String key(@Nullable String s) {
		if (s == null) return "";
		String t = ANY_BRACKET.matcher(s).replaceAll(" ");
		if (t.isBlank()) t = s;
		t = FEAT.matcher(t).replaceFirst("");
		t = Normalizer.normalize(t, Normalizer.Form.NFKD).replaceAll("\\p{Mn}+", "").toLowerCase(Locale.ROOT);
		return Normalizer.normalize(t, Normalizer.Form.NFC).replaceAll("[^\\p{L}\\p{N}]+", "");
	}
}
