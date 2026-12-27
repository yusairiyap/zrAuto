package me.aap.fermata.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.shadows.ShadowPendingIntent;

import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.FermataAddon;
import me.aap.fermata.addon.VideoTitleCache;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.Playlist;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.welcome.WelcomeWizard;
import me.aap.utils.app.App;

/**
 * The start with Home first and long lists (5,000 known videos): the main thread makes no list, the cards show theirs, and a closed
 * screen is let go of. One test only, and run alone
 * ({@code --tests "*StartTest.longLists"}): the start is once per process, and other tests leave their settings (the wizard over it all).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w384dp-h832dp-xhdpi")
public class StartTest extends ScreenTest {
	private static final int LISTS = 20, SONGS = 250;

	private static String id(int list, int song) {
		return String.format("v%04d%06d", list, song);
	}

	/** As {@code SharedPreferenceStore} keeps a list of strings. */
	private static Set<String> set(List<String> l) {
		Set<String> s = new HashSet<>();
		for (int i = 0; i < l.size(); i++) s.add(i + " " + l.get(i));
		return s;
	}

	private static void seed() throws Exception {
		Context c = FermataApplication.get();
		var main = FermataApplication.get().getDefaultSharedPreferences().edit();
		List<String> titles = new ArrayList<>(), info = new ArrayList<>();
		StringBuilder ids = new StringBuilder();
		for (int p = 0; p < LISTS; p++) {
			List<String> items = new ArrayList<>();
			for (int s = 0; s < SONGS; s++) {
				String id = id(p, s);
				items.add("youtube:" + id);
				titles.add(id);
				titles.add("Song number " + s + " of the list " + p + " (Official Video)");
				info.add(id);
				info.add("Channel " + (s % 40));
				info.add("");
				info.add("" + (180000 + s * 100));
			}
			c.getSharedPreferences("playlist_" + (p + 1), 0).edit().putString("NAME", "List " + p).putStringSet("ITEMS", set(items)).commit();
			ids.append(p == 0 ? "" : " ").append(p + 1);
		}
		c.getSharedPreferences("web", 0).edit().putStringSet("YT_VIDEO_TITLES", set(titles)).putStringSet("YT_VIDEO_INFO", set(info)).commit();
		main.putString("HOME_LAYOUT", "{\"next\":99,\"cells\":[{\"id\":1,\"w\":4,\"h\":2,\"items\":[{\"id\":\"w0\",\"type\":\"media\",\"o\":{}}]},"
				+ "{\"id\":2,\"w\":4,\"h\":3,\"items\":[{\"id\":\"w2\",\"type\":\"playlists\",\"o\":{}},{\"id\":\"w1\",\"type\":\"queue\",\"o\":{}},{\"id\":\"w3\",\"type\":\"favorites\",\"o\":{}}]}]}");
		main.putBoolean("CHECK_UPDATES", false);
		main.putBoolean(WelcomeWizard.DONE.getName(), true).commit();
		List<String> fav = new ArrayList<>();
		for (int s = 0; s < 200; s++) fav.add("youtube:" + id(s % LISTS, s));
		c.getSharedPreferences("medialib", 0).edit().putString("PLAYLIST_IDS", ids.toString()).commit();
		c.getSharedPreferences("favorites", 0).edit().putStringSet("FAVORITES", set(fav)).commit();
		JSONArray q = new JSONArray();
		for (int s = 0; s < 90; s++) {
			String id = id(3, s);
			q.put(new JSONObject().put("i", "music:" + (s + 1)).put("s", "youtube:" + id).put("t", "Queued " + s));
		}
		c.getSharedPreferences("music_queue", 0).edit().putString("tracks", q.toString()).putLong("serial", 90).putString("current", "music:7").commit();
	}

	private boolean shows(String... all) {
		Set<String> t = new HashSet<>();
		texts(a.findViewById(R.id.main_activity), t);
		return t.containsAll(java.util.List.of(all));
	}

	/** The app as it starts for someone with long lists: how long the main thread is taken at a time, and what then shows. */
	@Test
	public void longLists() throws Exception {
		ShadowChoreographer.setPaused(true);
		ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
		seed();
		FermataApplication app = FermataApplication.get();
		shadowOf((Application) app).grantPermissions(app.getPackageManager()
				.getPackageInfo(app.getPackageName(), PackageManager.GET_PERMISSIONS).requestedPermissions);

		Sampler opening = new Sampler();
		open();
		opening.end("opening");

		Sampler filling = new Sampler();
		long worst = 0;
		for (int i = 0; i < 300; i++) {
			long t = System.nanoTime();
			shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10));
			worst = Math.max(worst, (System.nanoTime() - t) / 1000000);
			Thread.sleep(1);
		}
		// The lists are read by threads that work in real time: more of it on a busy computer.
		long until = System.nanoTime() + 20_000_000_000L;
		while (!shows("Queued 6", "Song number 6 of the list 3 (Official Video)", "Song number 0 of the list 0 (Official Video)") &&
				(System.nanoTime() < until)) {
			shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10));
			Thread.sleep(5);
		}
		filling.end("filling");
		System.out.println("START longest step " + worst + "ms");

		// Never a list made, or the database opened, on the main thread.
		for (String slow : new String[]{"ItemContainer.makeChildren", "MetadataRetriever.db"}) {
			assertEquals(slow, 0, opening.samples(slow) + filling.samples(slow));
		}
		// A title is one look-up, not a search through all of them: next to nothing (it was 9,000 looks).
		int titles = filling.samples("YoutubeAddon.getVideoTitle") + filling.samples("YoutubeAddon.getVideoInfo");
		assertTrue("titles: " + titles, titles < 100);
		// It was 22 s in one go; what is left is the rows being made. Far above that, for a busy computer.
		assertTrue("longest step " + worst + "ms", worst < 3000);

		Set<String> texts = new HashSet<>();
		texts(a.findViewById(R.id.main_activity), texts);
		// The queue, the playlist the playing song is in (opened by itself) and Favorites.
		for (String t : new String[]{"Queued 6", "List 3", "Song number 6 of the list 3 (Official Video)", "Song number 0 of the list 0 (Official Video)"}) {
			assertTrue(t + " is not in " + texts, texts.contains(t));
		}

		// The playlist that opened by itself is really seen, not only there: its rows came while the card was still changing,
		// which hid them. The same by hand: back to the playlists, and into one that was never read.
		sees("Song number 6 of the list 3 (Official Video)");
		tap("List 3");
		sees("List 1");
		assertEquals("one fade", 1, fades("List 1", 200));
		tap("List 1");
		// In memory now.
		assertEquals("one fade", 1, fades("List 1", 0));
		sees("Song number 0 of the list 1 (Official Video)");

		Playlist pl = (Playlist) get(a.getLib().getPlaylists().getUnsortedChildren()).get(5);
		assertEquals(SONGS, (int) get(pl.countItems()));
		assertTrue(pl.containsAny(Set.of("youtube:" + id(5, 7))));
		assertFalse(pl.containsAny(Set.of("youtube:" + id(6, 7))));
		List<Item> songs = get(pl.getUnsortedChildren());
		assertEquals(SONGS, songs.size());
		assertEquals("Song number 7 of the list 5 (Official Video)", songs.get(7).getName());
		assertEquals(SONGS, (int) get(pl.countItems()));

		// The titles are held in memory: a new one is stored with the others.
		VideoTitleCache cache = null;
		for (FermataAddon ad : AddonManager.get().getAddons()) if (ad instanceof VideoTitleCache c) cache = c;
		SharedPreferences web = app.getSharedPreferences("web", 0);
		int known = web.getStringSet("YT_VIDEO_TITLES", Set.of()).size();
		cache.cacheVideoTitles(Map.of("new1", "New"));
		assertEquals(known + 2, web.getStringSet("YT_VIDEO_TITLES", Set.of()).size());
		cache.cacheVideoInfo(Map.of("new1", new VideoTitleCache.VideoInfo(null, "Someone", null, 1000)));
		cache.cacheVideoInfo(Map.of("new1", new VideoTitleCache.VideoInfo(null, null, "Album", -1)));
		assertEquals("Someone", cache.getCachedVideoInfo("new1").artist);
		assertEquals("Album", cache.getCachedVideoInfo("new1").album);
		assertEquals(1000, cache.getCachedVideoInfo("new1").durationMs);

		pl = null;
		songs = null;
		WeakReference<MainActivity> closed = destroy();
		run(1000);
		// The test framework keeps every PendingIntent, with the screen it was made by.
		ShadowPendingIntent.reset();
		for (int i = 0; (i < 20) && (closed.get() != null); i++) {
			System.gc();
			run(50);
		}
		assertNull("the closed screen is still held", closed.get());
	}

	private static void texts(View v, Set<String> to) {
		if (v instanceof TextView t) to.add(t.getText().toString());
		if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) texts(g.getChildAt(i), to);
	}

	private void sees(String text) {
		Set<String> seen = new HashSet<>();
		seen(a.findViewById(R.id.main_activity), seen);
		assertTrue(text + " is not seen, only " + seen, seen.contains(text));
	}

	private void tap(String text) {
		View card = click(text);
		while (!card.getClass().getSimpleName().equals("PlaylistsWidget")) card = (View) card.getParent();
		androidx.recyclerview.widget.RecyclerView l = (androidx.recyclerview.widget.RecyclerView) list(card);
		String was = "";
		for (int i = 0; i < 100; i++) {
			run(10);
			StringBuilder b = new StringBuilder("rows=").append(l.getAdapter().getItemCount()).append(" h=").append(l.getHeight()).append(" cardH=").append(card.getHeight()).append(" a=").append(Math.round(l.getAlpha() * 10))
					.append(" focus=").append((Object) org.robolectric.util.ReflectionHelpers.getField(card, "focusRow")).append(" st=").append(l.getScrollState());
			for (int j = 0; j < l.getChildCount(); j++) {
				View c = l.getChildAt(j);
				b.append(" ").append(l.getChildAdapterPosition(c)).append("@").append(c.getTop()).append("-").append(c.getBottom());
			}
			if (!b.toString().equals(was)) System.out.println("PICKER " + text + " " + i * 10 + "ms " + b);
			was = b.toString();
		}
	}

	private View click(String text) {
		View v = find(a.findViewById(R.id.main_activity), text);
		while (!v.isClickable()) v = (View) v.getParent();
		v.performClick();
		return v;
	}

	/**
	 * Taps {@code text} in the Playlists card, with its songs {@code ms} away: how many times something came into view there after
	 * the tap. What comes at the same time (the back chip and the list) counts once.
	 */
	private int fades(String text, int ms) throws InterruptedException {
		if (ms > 0) for (int i = 0; i < 5; i++) App.get().getExecutor().submitTask(() -> Thread.sleep(ms));
		View card = click(text);
		while (!card.getClass().getSimpleName().equals("PlaylistsWidget")) card = (View) card.getParent();
		ViewGroup column = (ViewGroup) list(card).getParent();
		// The first one is the card's title, which stays.
		boolean[] on = new boolean[column.getChildCount()];
		int n = 0, last = -1000;
		// In step with real time, which the songs take.
		for (int t = 0; t < 1200; t += 10) {
			for (int i = 1; i < on.length; i++) {
				View v = column.getChildAt(i);
				boolean now = (v.getVisibility() == View.VISIBLE) && (v.getAlpha() * v.getTransitionAlpha() > 0.1f);
				if (now != on[i]) System.out.println("START " + t + "ms " + v.getClass().getSimpleName() + (now ? " comes" : " goes"));
				if (now && !on[i]) {
					if (t - last > 40) n++;
					last = t;
				}
				on[i] = now;
			}
			shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10));
			Thread.sleep(10);
		}
		return n;
	}

	private static View list(View v) {
		if (v instanceof androidx.recyclerview.widget.RecyclerView) return v;
		if (v instanceof ViewGroup g) {
			for (int i = 0; i < g.getChildCount(); i++) {
				View f = list(g.getChildAt(i));
				if (f != null) return f;
			}
		}
		return null;
	}

	private static View find(View v, String text) {
		if (!v.isShown()) return null;
		if ((v instanceof TextView t) && text.contentEquals(t.getText())) return v;
		if (v instanceof ViewGroup g) {
			for (int i = 0; i < g.getChildCount(); i++) {
				View f = find(g.getChildAt(i), text);
				if (f != null) return f;
			}
		}
		return null;
	}

	/** The texts that show; a song that cannot be played offline is dimmed, not hidden. */
	private static void seen(View v, Set<String> to) {
		if ((v.getVisibility() != View.VISIBLE) || (v.getAlpha() < 0.3f) || (v.getTransitionAlpha() < 0.9f)) return;
		if ((v instanceof TextView t) && (t.getWidth() > 0)) to.add(t.getText().toString());
		if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) seen(g.getChildAt(i), to);
	}

	/** What the main thread is doing, looked at every 2 ms. With {@code START_PROFILE} set, where most of the time went is printed. */
	private static final class Sampler {
		private final List<StackTraceElement[]> stacks = Collections.synchronizedList(new ArrayList<>());
		private final Thread thread;
		private final long from = System.nanoTime();
		private volatile boolean stop;

		Sampler() {
			Thread main = Thread.currentThread();
			thread = new Thread(() -> {
				while (!stop) {
					stacks.add(main.getStackTrace());
					try {
						Thread.sleep(2);
					} catch (InterruptedException ex) {
						return;
					}
				}
			});
			thread.start();
		}

		void end(String name) throws InterruptedException {
			stop = true;
			thread.join();
			System.out.println("START " + name + " " + (System.nanoTime() - from) / 1000000 + "ms");
			if (System.getenv("START_PROFILE") == null) return;
			Map<String, Integer> times = new HashMap<>();
			for (StackTraceElement[] st : stacks) {
				Set<String> seen = new HashSet<>();
				for (StackTraceElement e : st) {
					String m = name(e) + ":" + e.getLineNumber();
					if (e.getClassName().startsWith("me.aap") && !m.startsWith("StartTest") && seen.add(m)) times.merge(m, 1, Integer::sum);
				}
			}
			times.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(50)
					.forEach(e -> System.out.println("START   " + e.getValue() + " " + e.getKey()));
		}

		int samples(String method) {
			int n = 0;
			for (StackTraceElement[] st : stacks) {
				for (StackTraceElement e : st) {
					if (!name(e).equals(method)) continue;
					n++;
					break;
				}
			}
			return n;
		}

		private static String name(StackTraceElement e) {
			String c = e.getClassName();
			return c.substring(c.lastIndexOf('.') + 1) + '.' + e.getMethodName();
		}
	}
}
