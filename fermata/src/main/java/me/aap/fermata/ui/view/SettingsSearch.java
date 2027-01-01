package me.aap.fermata.ui.view;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * How the settings search finds things, on plain text: the words can come in any order, the start of a word is enough, everyday
 * words lead to the setting's own ("dark" to Theme, "steering wheel" to Key bindings), and when nothing matches a small typing
 * mistake is forgiven. The best match comes first: a title beats the page it is on, which beats a description.
 */
public final class SettingsSearch {
	private SettingsSearch() {
	}

	/** One thing to find. {@code also} is other text it answers to (its English title in another language). */
	public static final class Entry<T> {
		public final T item;
		final String title;
		final String also;
		final String path;
		final String sub;
		final String[] titleWords;
		final String[] alsoWords;
		final String[] pathWords;
		final String[] subWords;

		public Entry(T item, @NonNull CharSequence title, @Nullable CharSequence also, @Nullable CharSequence path,
								 @Nullable CharSequence sub) {
			this.item = item;
			this.title = normal(title);
			this.also = normal(also);
			this.path = normal(path);
			this.sub = normal(sub);
			titleWords = words(this.title);
			alsoWords = words(this.also);
			pathWords = words(this.path);
			subWords = words(this.sub);
		}
	}

	/** Words left out of what was typed, unless there is nothing else. */
	private static final Set<String> SKIP = new HashSet<>(List.of("the", "a", "an", "to", "of", "my", "how", "do", "i", "is", "in",
			"for", "and", "change", "set", "setting", "settings", "make", "turn"));

	/** What people type, then the words (or phrases) of the settings meant. */
	private static final String[][][] WORDS = {
			{{"dark", "light", "night", "black", "white", "skin", "dark mode", "light mode", "night mode"}, {"theme"}},
			{{"color", "colorful", "tint", "hue"}, {"theme", "album art", "color", "dim color"}},
			{{"font", "letter", "big", "small", "bigger", "smaller", "larger", "zoom", "scale", "dpi"}, {"size", "text size", "icon size", "font"}},
			{{"steering", "wheel", "button", "buttons", "remote", "hardware", "shortcut", "knob", "headset", "map", "assign", "steering wheel"},
					{"key bindings", "key simulator", "car mode", "floating"}},
			{{"battery", "power", "charge", "charging", "energy", "drain"}, {"power", "battery"}},
			{{"aa", "auto", "vehicle", "head unit", "headunit", "dashboard", "coolwalk"}, {"android auto", "car"}},
			{{"wallpaper", "photo", "picture", "background"}, {"background", "picture"}},
			{{"cc", "caption", "subtitle", "karaoke", "words", "lrc", "lrclib", "provider"}, {"captions", "subtitles", "lyrics"}},
			{{"transparent", "transparency", "translucent", "frosted", "blurry", "ios", "alpha"}, {"ui style", "blur", "opacity", "transparency"}},
			{{"brightness", "bright", "dimmer", "glare"}, {"brightness", "dim", "darken"}},
			{{"incognito", "secret", "tracker", "ads", "adblock", "cookie"}, {"private mode", "private listening", "privacy", "trackers", "cookies", "advertising"}},
			{{"ad", "advert", "sponsor", "skip"}, {"advertising", "sponsorblock"}},
			{{"cache", "space", "memory", "disk", "clean", "cleanup", "free"}, {"storage", "cache", "clear"}},
			{{"export", "import", "save", "restore", "transfer", "sync", "migrate"}, {"backup and restore", "backup", "restore", "import"}},
			{{"offline", "internet", "slow", "connection", "mobile", "cellular", "lte", "5g"}, {"offline", "network", "data usage", "connection"}},
			{{"loud", "volume", "loudness", "level", "normalize", "replaygain"}, {"same volume", "volume"}},
			{{"gap", "silence", "mix", "blend", "dj"}, {"gapless", "crossfade"}},
			{{"autoplay", "continue", "next song"}, {"auto play next", "up next"}},
			{{"fast forward", "rewind", "seek", "jump", "seconds", "10s"}, {"rw/ff", "seek"}},
			{{"splash", "intro", "song change"}, {"transition screen"}},
			{{"start", "startup", "launch", "open", "boot"}, {"start on home", "start", "after the app start"}},
			{{"menu", "tabs", "tab", "bottom bar", "sidebar", "navbar"}, {"navigation tabs", "navigation bar"}},
			{{"fab", "bubble", "bubbles"}, {"floating", "bubbles"}},
			{{"microphone", "mic", "speech", "assistant", "talk"}, {"voice control", "speech"}},
			{{"language", "english", "malay", "locale", "translate"}, {"language", "translate"}},
			{{"update", "version", "upgrade", "apk"}, {"updates", "share app"}},
			{{"log", "bug", "debug", "error", "crash", "report"}, {"diagnostics", "log"}},
			{{"quality", "resolution", "hd", "1080p", "720p", "bitrate"}, {"quality"}},
			{{"codec", "decoder", "player", "gpu"}, {"engine", "acceleration", "exoplayer", "vlc"}},
			{{"rotate", "rotation", "landscape", "orientation"}, {"landscape", "turn"}},
			{{"stretch", "crop", "aspect", "fit", "ratio"}, {"video scaling"}},
			{{"recent", "played", "recently"}, {"play history", "search history", "remember"}},
			{{"radio", "station", "discover", "recommend", "suggestions"}, {"music discovery", "new releases"}},
			{{"widget", "widgets", "home screen", "launcher"}, {"home", "widget"}},
			{{"greeting", "hello", "welcome"}, {"greeting", "welcome"}},
			{{"alarm", "bedtime", "snooze", "wake"}, {"sleep", "bedtime"}},
			{{"rain", "noise", "sounds"}, {"ambience"}},
			{{"spotify", "playlists"}, {"import from spotify", "playlist"}},
			{{"scrobble", "scrobbling", "scrobbler", "lastfm", "last fm"}, {"last.fm"}},
			{{"track", "tracking", "taste", "recommendation", "recommendations", "private session", "spy"}, {"private listening", "trackers"}},
			{{"nearby", "airdrop", "send", "bluetooth"}, {"share", "nearby"}},
			{{"time", "clock", "speedometer", "status"}, {"info overlay", "clock"}},
	};

	/** Lower case, no accents, one spelling (color), single spaces: how both sides are compared. */
	@NonNull
	static String normal(@Nullable CharSequence s) {
		if (s == null) return "";
		String n = Normalizer.normalize(s, Normalizer.Form.NFD).toLowerCase(Locale.ROOT);
		StringBuilder b = new StringBuilder(n.length());
		boolean gap = false;
		for (int i = 0; i < n.length(); i++) {
			char c = n.charAt(i);
			if (Character.getType(c) == Character.NON_SPACING_MARK) continue;
			if (Character.isLetterOrDigit(c) || (Character.getType(c) == Character.COMBINING_SPACING_MARK)) {
				if (gap && (b.length() > 0)) b.append(' ');
				gap = false;
				b.append(c);
			} else if (c != '\'') {
				gap = true;
			}
		}
		return b.toString().replace("colour", "color").replace("grey", "gray").replace("centre", "center");
	}

	private static String[] words(String s) {
		return s.isEmpty() ? new String[0] : s.split(" ");
	}

	/** The words of what was typed that count. */
	@NonNull
	public static List<String> tokens(@Nullable CharSequence query) {
		List<String> all = new ArrayList<>(List.of(words(normal(query))));
		List<String> kept = new ArrayList<>(all);
		kept.removeAll(SKIP);
		return kept.isEmpty() ? all : kept;
	}

	/** The best {@code max} matches, best first. */
	@NonNull
	public static <T> List<T> find(@NonNull List<Entry<T>> index, @Nullable CharSequence query, int max) {
		List<String> tokens = tokens(query);
		if (tokens.isEmpty()) return Collections.emptyList();
		String whole = normal(query);
		List<Scored<T>> found = pass(index, tokens, whole, 0, false);
		// Nothing: a typing mistake, else all words but one.
		if (found.isEmpty()) found = pass(index, tokens, whole, 0, true);
		if (found.isEmpty() && (tokens.size() > 1)) found = pass(index, tokens, whole, 1, true);
		found.sort((a, b) -> Integer.compare(b.score, a.score));
		List<T> out = new ArrayList<>(Math.min(max, found.size()));
		int close = 0;
		for (Scored<T> s : found) close = Math.max(close, s.match);
		for (Scored<T> s : found) {
			if (out.size() >= max) break;
			// Past a screenful, only what matches about as well as the best.
			if ((out.size() < 6) || (s.match * 2 >= close)) out.add(s.item);
		}
		return out;
	}

	/** {@code match}: how well the words fit, before what only orders them. */
	private record Scored<T>(T item, int score, int match) {
	}

	private static <T> List<Scored<T>> pass(List<Entry<T>> index, List<String> tokens, String whole, int mayMiss, boolean typos) {
		List<List<String>> meant = new ArrayList<>(tokens.size());
		for (String t : tokens) meant.add(meanings(t));
		// "head unit", "next song": two words that mean something together.
		List<String> together = (tokens.size() > 1) ? meanings(String.join(" ", tokens)) : Collections.emptyList();
		List<Scored<T>> out = new ArrayList<>();
		for (Entry<T> e : index) {
			int sum = 0;
			int missed = 0;
			for (int i = 0; i < tokens.size(); i++) {
				int s = score(e, tokens.get(i), meant.get(i), typos);
				if (s == 0) missed++;
				sum += s;
			}
			if (missed > mayMiss) {
				int s = meantIn(e, together);
				if (s == 0) continue;
				sum = s * tokens.size();
			}
			if (sum == 0) continue;
			sum = sum * 10 / tokens.size();
			int match = sum;
			if (e.title.equals(whole)) sum += 1000;
			// "dark" means Theme more than it does Darken.
			else if (saidFor(e, whole) || ((tokens.size() == 1) && saidFor(e, tokens.get(0)))) sum += 800;
			else if (e.title.startsWith(whole)) sum += 500;
			else if (e.title.contains(whole)) sum += 250;
			// The shorter title is more about the word.
			out.add(new Scored<>(e.item, sum - Math.min(60, e.title.length()), match));
		}
		return out;
	}

	private static <T> int score(Entry<T> e, String t, List<String> meant, boolean typos) {
		int best = Math.max(in(e.title, e.titleWords, t, 100, 80, 45), in(e.also, e.alsoWords, t, 90, 70, 0));
		if (best >= 80) return best;
		best = Math.max(best, meantIn(e, meant));
		best = Math.max(best, in(e.path, e.pathWords, t, 32, 28, 0));
		best = Math.max(best, in(e.sub, e.subWords, t, 26, 22, 0));
		if ((best == 0) && typos && (t.length() >= 4) && (near(e.titleWords, t) || near(e.alsoWords, t))) best = 40;
		return best;
	}

	private static int in(String text, String[] words, String t, int equal, int starts, int inside) {
		if (text.isEmpty()) return 0;
		int best = 0;
		for (String w : words) {
			if (w.equals(t)) return equal;
			if (w.startsWith(t)) best = starts;
		}
		if (best != 0) return best;
		// Inside a word only for something long enough to mean it, or a script written without spaces.
		return ((inside != 0) && ((t.length() >= 3) || (t.charAt(0) > 0x2E80)) && text.contains(t)) ? inside : 0;
	}

	/** Whether a phrase the typed word stands for is in the title (or the page, or the text). */
	private static <T> int meantIn(Entry<T> e, List<String> phrases) {
		int best = 0;
		for (int i = 0; i < phrases.size(); i++) {
			String p = phrases.get(i);
			// The first ones listed are the likeliest.
			int less = Math.min(12, i * 3);
			if (phrase(e.title, p) || phrase(e.also, p)) best = Math.max(best, (e.title.equals(p) || e.also.equals(p) ? 66 : 56) - less);
			else if (phrase(e.path, p)) best = Math.max(best, 20 - less);
		}
		return best;
	}

	/** Whether {@code said} is one of the words listed for exactly this title. */
	private static <T> boolean saidFor(Entry<T> e, String said) {
		for (String[][] w : WORDS) {
			boolean title = false;
			for (String m : w[1]) {
				String n = normal(m);
				title |= e.title.equals(n) || e.also.equals(n);
			}
			if (!title) continue;
			for (String s : w[0]) if (s.equals(said)) return true;
		}
		return false;
	}

	private static boolean phrase(String text, String p) {
		int i = text.indexOf(p);
		return (i == 0) || ((i > 0) && (text.charAt(i - 1) == ' '));
	}

	private static List<String> meanings(String t) {
		if (t.length() < 2) return Collections.emptyList();
		List<String> out = new ArrayList<>();
		for (String[][] w : WORDS) {
			for (String said : w[0]) {
				// Half typed counts too, from three letters on.
				if (said.equals(t) || ((t.length() >= 3) && said.startsWith(t))) {
					for (String m : w[1]) {
						String n = normal(m);
						if (!out.contains(n)) out.add(n);
					}
					break;
				}
			}
		}
		return out;
	}

	private static boolean near(String[] words, String t) {
		int allowed = (t.length() >= 7) ? 2 : 1;
		for (String w : words) {
			if (w.length() < 3) continue;
			if (distance(w, t) <= allowed) return true;
			// Still typing: the start of a longer word.
			if ((w.length() > t.length()) && (distance(w.substring(0, t.length()), t) <= allowed)) return true;
		}
		return false;
	}

	/** Letters to add, drop, change or swap to get from one word to the other. */
	static int distance(String a, String b) {
		int[] before = new int[b.length() + 1];
		int[] prev = new int[b.length() + 1];
		int[] cur = new int[b.length() + 1];
		for (int j = 0; j <= b.length(); j++) prev[j] = j;
		for (int i = 1; i <= a.length(); i++) {
			cur[0] = i;
			for (int j = 1; j <= b.length(); j++) {
				int same = (a.charAt(i - 1) == b.charAt(j - 1)) ? 0 : 1;
				int d = Math.min(Math.min(cur[j - 1], prev[j]) + 1, prev[j - 1] + same);
				if ((i > 1) && (j > 1) && (a.charAt(i - 1) == b.charAt(j - 2)) && (a.charAt(i - 2) == b.charAt(j - 1))) {
					d = Math.min(d, before[j - 2] + 1);
				}
				cur[j] = d;
			}
			int[] x = before;
			before = prev;
			prev = cur;
			cur = x;
		}
		return prev[b.length()];
	}
}
