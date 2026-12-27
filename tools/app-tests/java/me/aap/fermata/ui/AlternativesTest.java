package me.aap.fermata.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.util.LruCache;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.VideoTitleCache;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.lib.MediaLib.Playlist;
import me.aap.fermata.spotify.SpotifyImportModel.Track;
import me.aap.fermata.spotify.SpotifyImportModel.Video;
import me.aap.fermata.spotify.SpotifyOriginals;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.view.PlaylistPicker;
import me.aap.fermata.ui.view.YoutubeAlternativesPicker;

/** "Find alternatives": the song's title on Spotify, searching with one's own words, and what is kept when the video is replaced. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AlternativesTest extends Pictures {
	private static final String WRONG = "wrongvideo1";
	private static final Object[][] FOUND = {
			{"goodvideo01", "Neon Umbrella (Official Audio)", "Rain District", "3:36"},
			{"goodvideo02", "Rain District - Neon Umbrella (Lyrics)", "Late Night Lyrics", "3:38"},
			{"goodvideo03", "Neon Umbrella (Official Video)", "Rain District", "4:02"},
			{"goodvideo04", "Neon Umbrella, acoustic at the station", "Station Sessions", "3:51"},
			{"goodvideo05", "Neon Umbrella", "Rain District - Topic", "3:36"},
			{"goodvideo06", "Rain District: a whole evening of songs", "Harbour Hall", "58:10"},
	};
	private Playlist pl;
	private YoutubeAlternativesPicker picker;

	/** The pictures are only an extra here (with SHOTS set). */
	@Override
	@Before
	public void setUp() {
		if (System.getenv("SHOTS") != null) System.setProperty("robolectric.pixelCopyRenderMode", "hardware");
		MainActivityPrefs.get().applyBooleanPref(me.aap.fermata.ui.welcome.WelcomeWizard.DONE, true);
		ReflectionHelpers.callStaticMethod(SpotifyOriginals.class, "forget");
	}

	private void show(Class<? extends MainActivity> type, boolean fromSpotify) {
		open(type);
		VideoTitleCache c = (VideoTitleCache) get(AddonManager.get().getOrInstallAddon(VideoTitleCache.YOUTUBE_ADDON_CLASS));
		c.cacheVideoInfo(java.util.Map.of(WRONG, new VideoTitleCache.VideoInfo("Umbrella repair in ten minutes", "Fix It Fast", null, 611_000),
				"othersong01", new VideoTitleCache.VideoInfo("Greenhouse", "Fern Theory", null, 200_000)));
		if (fromSpotify) {
			Track t = new Track("Neon Umbrella", "Rain District, June & the Kettle", 216_000);
			t.album = "Weather Reports";
			SpotifyOriginals.set(WRONG, t);
		}
		pl = get(a.getLib().getPlaylists().addItem("Rainy evening"));
		get(pl.addItems(List.of((PlayableItem) get(a.getLib().getItem("youtube:othersong01")), (PlayableItem) get(a.getLib().getItem("youtube:" + WRONG)))));
		YoutubeAlternativesPicker.show(a, song(WRONG), true);
		picker = ReflectionHelpers.getStaticField(YoutubeAlternativesPicker.class, "open");
		// Nothing is asked of YouTube from here on, nor heard of what was.
		((ExecutorService) ReflectionHelpers.getField(picker, "executor")).shutdownNow();
		ReflectionHelpers.setField(picker, "executor", Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{ExecutorService.class}, (p, m, args) -> null));
		found();
		if (fromSpotify) {
			// The cover, as it comes.
			ReflectionHelpers.callInstanceMethod(picker, "placeSource", ClassParameter.from(boolean.class, true));
			ReflectionHelpers.callInstanceMethod(picker, "setArt", ClassParameter.from(Bitmap.class, art()));
		}
		run(800);
	}

	private static Bitmap art() {
		Bitmap b = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888);
		Canvas c = new Canvas(b);
		Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
		p.setShader(new LinearGradient(0, 0, 0, 300, 0xFF2A1A5E, 0xFFE0559A, Shader.TileMode.CLAMP));
		c.drawPaint(p);
		p.setShader(null);
		p.setColor(0xFFFFD166);
		c.drawArc(70, 80, 230, 240, 180, 180, true, p);
		p.setStrokeWidth(8);
		c.drawLine(150, 160, 150, 250, p);
		return b;
	}

	private PlayableItem song(String id) {
		for (Item i : get(pl.getUnsortedChildren())) if ((i instanceof PlayableItem p) && p.getOrigId().equals("youtube:" + id)) return p;
		throw new AssertionError(id);
	}

	private String ids() {
		List<String> l = new ArrayList<>();
		for (Item i : get(pl.getUnsortedChildren())) l.add(((PlayableItem) i).getOrigId().substring("youtube:".length()));
		return String.join(" ", l);
	}

	/** What YouTube would answer. */
	private void found() {
		int gen = ReflectionHelpers.getField(picker, "generation");
		ReflectionHelpers.setField(picker, "generation", gen + 1);
		ReflectionHelpers.setField(picker, "searching", false);
		ReflectionHelpers.setField(picker, "failed", false);
		List<Video> l = new ArrayList<>();
		LruCache<String, Bitmap> images = ReflectionHelpers.getField(picker, "images");
		int n = 0;
		for (Object[] f : FOUND) {
			l.add(new Video((String) f[0], (String) f[1], (String) f[2], (String) f[3], -1));
			images.put(l.get(n).thumbnailUrl(), cover(n++));
		}
		images.put(new Video(WRONG, "", null, null, -1).thumbnailUrl(), cover(n));
		((List<?>) ReflectionHelpers.getField(picker, "rows")).clear();
		ReflectionHelpers.callInstanceMethod(picker, "onFound", ClassParameter.from(List.class, l), ClassParameter.from(String.class, WRONG));
		ReflectionHelpers.callInstanceMethod(picker, "refresh");
	}

	private static Bitmap cover(int n) {
		int[][] c = {{0xFF16324F, 0xFF18A999}, {0xFF3D1E6D, 0xFFE0559A}, {0xFF0F4C5C, 0xFFFB8B24}, {0xFF5F0F40, 0xFFE36414}, {0xFF1B4332, 0xFF95D5B2},
				{0xFF22223B, 0xFFC9ADA7}, {0xFF6C757D, 0xFFCED4DA}};
		Bitmap b = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888);
		Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
		p.setShader(new LinearGradient(0, 0, 320, 180, c[n][0], c[n][1], Shader.TileMode.CLAMP));
		new Canvas(b).drawPaint(p);
		return b;
	}

	private <T extends View> T field(String name) {
		return ReflectionHelpers.getField(picker, name);
	}

	private String shown(String name) {
		TextView t = field(name);
		return t.isShown() ? t.getText().toString() : null;
	}

	private String chips() {
		ViewGroup g = field("chips");
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < g.getChildCount(); i++) b.append((i == 0) ? "" : ", ").append(((TextView) g.getChildAt(i)).getText()).append(g.getChildAt(i).isSelected() ? "*" : "");
		return b.toString();
	}

	private void type(String s) {
		((EditText) field("input")).setText(s);
		((EditText) field("input")).onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
	}

	private String query() {
		return ReflectionHelpers.getField(picker, "query");
	}

	@Test
	@Config(qualifiers = "w384dp-h832dp-night-xhdpi")
	public void searchedForByItsSpotifyTitle() {
		show(MainActivity.class, true);
		assertEquals("Neon Umbrella", shown("sourceTitle"));
		assertEquals("3:36 • Rain District, June & the Kettle • Weather Reports", shown("sourceDetail"));
		assertEquals("Rain District - Neon Umbrella", shown("input"));
		assertEquals("Rain District - Neon Umbrella", query());
		assertEquals("Spotify title*, Video title", chips());
		((ViewGroup) field("chips")).getChildAt(1).performClick();
		assertEquals("Umbrella repair in ten minutes", query());
		assertEquals("Spotify title, Video title*", chips());
	}

	@Test
	@Config(qualifiers = "w384dp-h832dp-night-xhdpi")
	public void ownWords() {
		show(MainActivity.class, true);
		type("  neon umbrella live 2024 ");
		assertEquals("neon umbrella live 2024", query());
		assertEquals("Spotify title, Video title", chips());
		type("");
		assertEquals("nothing to search for: as it was", "neon umbrella live 2024", query());
	}

	@Test
	@Config(qualifiers = "w384dp-h832dp-night-xhdpi")
	public void notFromSpotify() {
		show(MainActivity.class, false);
		assertEquals("Umbrella repair in ten minutes", shown("input"));
		assertFalse(field("source").isShown());
		assertEquals("Umbrella repair in ten minutes", query());
		assertEquals("Video title*", chips());
	}

	/** YouTube's predictions take the place of the song's titles while something else is typed, and go once it is searched for. */
	@Test
	@Config(qualifiers = "w384dp-h832dp-night-xhdpi")
	public void predictions() throws Exception {
		show(MainActivity.class, true);
		((EditText) field("input")).setText("neon umb");
		ReflectionHelpers.setField(picker, "suggestions", List.of("neon umbrella", "neon umbrella live"));
		ReflectionHelpers.callInstanceMethod(picker, "renderChips");
		run(300);
		if (System.getenv("SHOTS") != null) draw("alternatives-typing");
		assertEquals("neon umbrella, neon umbrella live", chips());
		((ViewGroup) field("chips")).getChildAt(1).performClick();
		assertEquals("neon umbrella live", query());
		assertEquals("neon umbrella live", shown("input"));
		assertEquals("Spotify title, Video title", chips());
	}

	/** The new video is still that song of Spotify's, in the same place of the playlist. */
	@Test
	@Config(qualifiers = "w384dp-h832dp-night-xhdpi")
	public void theOriginalGoesWithTheSong() {
		show(MainActivity.class, true);
		String before = ids();
		ReflectionHelpers.callInstanceMethod(picker, "replaceWith", ClassParameter.from(Video.class, new Video("goodvideo01", "Neon Umbrella", "Rain District", "3:36", 216_000)));
		run(1500);
		assertEquals(before.replace(WRONG, "goodvideo01"), ids());
		assertEquals("Neon Umbrella", SpotifyOriginals.get("goodvideo01").title);
		assertFalse("closed", YoutubeAlternativesPicker.dismissOpen());
	}

	/** Another version goes into a playlist, from a picker over this one; Back from it comes back here. */
	@Test
	@Config(qualifiers = "w384dp-h832dp-night-xhdpi")
	public void addsToAPlaylist() throws Exception {
		show(MainActivity.class, true);
		String before = ids();
		Playlist other = get(a.getLib().getPlaylists().addItem("Acoustic"));
		// The picker's covers, as if they had been downloaded before.
		File art = File.createTempFile("cover", ".png");
		try (OutputStream o = new FileOutputStream(art)) {
			art().compress(Bitmap.CompressFormat.PNG, 100, o);
		}
		for (String id : new String[]{WRONG, "othersong01", "goodvideo01"}) {
			listCover(get(((PlayableItem) get(a.getLib().getItem("youtube:" + id))).getIconUri()).toString(), art);
		}
		androidx.recyclerview.widget.RecyclerView list = field("list");
		View row = list.findViewHolderForAdapterPosition(1).itemView;
		View add = find(row, a.getContext().getString(me.aap.fermata.R.string.playlist_add));
		press(add);
		if (System.getenv("SHOTS") != null) draw("alternatives-add");
		assertTrue("the playlist picker is up", PlaylistPicker.dismissOpen());
		run(500);
		assertTrue("and gone, with this one still there", field("list").isShown());
		press(add);
		a.onBackPressed();
		run(500);
		assertFalse(PlaylistPicker.dismissOpen());
		assertTrue(field("list").isShown());
		assertEquals("nothing changed", before, ids());
		press(add);
		TextView name = (TextView) find(a.findViewById(me.aap.fermata.R.id.main_activity), "Acoustic");
		((View) name.getParent().getParent()).performClick();
		run(1000);
		assertEquals("youtube:goodvideo01", ((PlayableItem) get(other.getUnsortedChildren()).get(0)).getOrigId());
		assertEquals("Not the Spotify track there", null, SpotifyOriginals.get("goodvideo01"));
		assertTrue(field("list").isShown());
	}

	/** What it opens reads the library on another thread, in real time. */
	private void press(View add) {
		add.performClick();
		for (int i = 0; (i < 50) && (ReflectionHelpers.getStaticField(PlaylistPicker.class, "open") == null); i++) run(100);
		run(400);
	}

	/** The view with this text or description. */
	private static View find(View v, String s) {
		if (v.isShown() && (s.contentEquals((v.getContentDescription() == null) ? "" : v.getContentDescription()) ||
				((v instanceof TextView t) && s.contentEquals(t.getText())))) return v;
		if (v instanceof ViewGroup g) {
			for (int i = g.getChildCount() - 1; i >= 0; i--) {
				View f = find(g.getChildAt(i), s);
				if (f != null) return f;
			}
		}
		return null;
	}

	private void fits(Class<? extends MainActivity> type, String name, boolean fromSpotify, int rows) throws Exception {
		show(type, fromSpotify);
		if (System.getenv("SHOTS") != null) draw(name);
		float dp = a.getContext().getResources().getDisplayMetrics().density;
		View input = field("input");
		assertTrue("room to type: " + input.getWidth() / dp, input.getWidth() >= 110 * dp);
		View list = field("list");
		assertTrue("room for the videos: " + list.getHeight() / dp, list.getHeight() >= rows * 78 * dp);
		View title = ReflectionHelpers.getField(((androidx.recyclerview.widget.RecyclerView) list).findViewHolderForAdapterPosition(1), "title");
		assertTrue("room for a title: " + title.getWidth() / dp, title.getWidth() >= 90 * dp);
		assertEquals("the box is not cut", input.getHeight(), Math.round(46 * dp), 1);
	}

	@Test
	@Config(qualifiers = "w384dp-h832dp-night-xhdpi")
	public void fitsAPhone() throws Exception {
		fits(MainActivity.class, "alternatives-phone", true, 4);
	}

	@Test
	@Config(qualifiers = "w384dp-h832dp-xhdpi")
	public void fitsAPhoneNotFromSpotify() throws Exception {
		fits(MainActivity.class, "alternatives-phone-plain", false, 4);
	}

	@Test
	@Config(qualifiers = "w320dp-h533dp-night-hdpi")
	public void fitsASmallPhone() throws Exception {
		fits(MainActivity.class, "alternatives-small", true, 1);
	}

	@Test
	@Config(qualifiers = "w832dp-h384dp-land-night-xhdpi")
	public void fitsAPhoneOnItsSide() throws Exception {
		fits(MainActivity.class, "alternatives-phone-land", true, 2);
	}

	@Test
	@Config(qualifiers = "w1067dp-h667dp-land-night-xhdpi")
	public void fitsATablet() throws Exception {
		fits(MainActivity.class, "alternatives-tablet", true, 3);
	}

	@Test
	@Config(qualifiers = "w764dp-h480dp-land-night-hdpi")
	public void fitsTheCar() throws Exception {
		CarPicturesTest.addActivity();
		fits(CarPicturesTest.Car.class, "alternatives-car", true, 2);
	}
}
