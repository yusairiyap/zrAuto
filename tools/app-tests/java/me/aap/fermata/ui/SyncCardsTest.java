package me.aap.fermata.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.util.LruCache;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.VideoTitleCache;
import me.aap.fermata.media.lib.MediaLib;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.lib.MediaLib.Playlist;
import me.aap.fermata.spotify.SpotifyImportModel.Track;
import me.aap.fermata.spotify.SpotifyOriginals;
import me.aap.fermata.spotify.SpotifyPlaylistSync;
import me.aap.fermata.spotify.SpotifyPlaylistSync.Found;
import me.aap.fermata.sync.AutoSync;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.view.AutoSyncCard;
import me.aap.fermata.ui.view.Glass;
import me.aap.fermata.ui.view.SyncPickCard;

/** Syncing with Spotify: the card that picks the songs, what comes of it, and the Auto Sync card. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SyncCardsTest extends Pictures {
	private static final String[][] TRACKS = {{"Midnight Exit", "The Overpass"}, {"Paper Lanterns", "Mira Vale"}, {"Saturn Radio", "Low Orbit Club"},
			{"Slow Morning", "June & the Kettle"}, {"Neon Umbrella", "Rain District"}, {"Salt and Static", "Harbour Lights"}, {"Greenhouse", "Fern Theory"}};
	private static final int[][] COLORS = {{0xFF16324F, 0xFF18A999}, {0xFF3D1E6D, 0xFFE0559A}, {0xFF0F4C5C, 0xFFFB8B24}, {0xFF5F0F40, 0xFFE36414},
			{0xFF1B4332, 0xFF95D5B2}, {0xFF22223B, 0xFFC9ADA7}, {0xFF6C757D, 0xFFCED4DA}};

	/** The pictures are only an extra here (with SHOTS set). */
	@Override
	@Before
	public void setUp() {
		if (System.getenv("SHOTS") != null) System.setProperty("robolectric.pixelCopyRenderMode", "hardware");
		MainActivityPrefs.get().applyBooleanPref(me.aap.fermata.ui.welcome.WelcomeWizard.DONE, true);
		ReflectionHelpers.callStaticMethod(SpotifyOriginals.class, "forget");
	}

	private static Bitmap cover(int n) {
		Bitmap b = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888);
		Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
		int[] c = COLORS[n % COLORS.length];
		p.setShader(new LinearGradient(0, 0, 300, 300, c[0], c[1], Shader.TileMode.CLAMP));
		Canvas cv = new Canvas(b);
		cv.drawPaint(p);
		p.setShader(null);
		p.setColor(0x40FFFFFF);
		cv.drawCircle(80 + 30 * n, 210 - 20 * n, 70, p);
		return b;
	}

	private static Track track(int i) {
		return new Track(TRACKS[i][0], TRACKS[i][1], 200_000);
	}

	private <T extends View> List<T> all(View v, Class<T> type) {
		List<T> l = new ArrayList<>();
		if (type.isInstance(v)) l.add(type.cast(v));
		if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) l.addAll(all(g.getChildAt(i), type));
		return l;
	}

	private static <T> T field(Object card, String name) {
		return ReflectionHelpers.getField(card, name);
	}

	private void shot(String name) throws Exception {
		if (System.getenv("SHOTS") != null) draw(name);
	}

	// ---- Picking the songs

	private final List<String> picked = new ArrayList<>();
	private Object pick;

	private void pick(Class<? extends MainActivity> type) {
		open(type);
		List<SyncPickCard.Song> fresh = new ArrayList<>();
		List<SyncPickCard.Song> gone = new ArrayList<>();
		for (int i = 0; i < TRACKS.length; i++) ((i < 5) ? fresh : gone).add(new SyncPickCard.Song(track(i), i, "cover" + i, true));
		assertTrue(SyncPickCard.show(a, "Pick songs to add", "Rainy evening",
				List.of(new SyncPickCard.Section(me.aap.fermata.R.drawable.playlist_import, "New on Spotify", fresh),
						new SyncPickCard.Section(me.aap.fermata.R.drawable.history, "Removed here", gone)),
				(on, of) -> on.equals(of) ? ("Add all " + of) : ("Add " + on), l -> {
					for (SyncPickCard.Section s : l) for (SyncPickCard.Song g : s.songs()) if (g.on) picked.add(g.track.title);
				}, () -> picked.add("closed")));
		pick = ReflectionHelpers.getStaticField(SyncPickCard.class, "open");
		LruCache<String, Bitmap> images = field(pick, "images");
		for (int i = 0; i < TRACKS.length; i++) images.put("cover" + i, cover(i));
		run(800);
	}

	private View row(int i) {
		RecyclerView rv = all(field(pick, "card"), RecyclerView.class).get(0);
		return rv.findViewHolderForAdapterPosition(i).itemView;
	}

	private String button() {
		return ((TextView) field(pick, "done")).getText().toString();
	}

	@Test
	@Config(qualifiers = "w384dp-h832dp-night-xhdpi")
	public void picksSongs() throws Exception {
		pick(MainActivity.class);
		shot("sync-pick-phone");
		assertEquals("Add all 7", button());
		row(2).performClick();
		run(100);
		assertEquals("Add 6", button());
		assertFalse("the section's tick goes with it", row(0).isSelected());
		// The section's own tick: all of it, then none.
		row(0).performClick();
		run(100);
		assertEquals("Add all 7", button());
		row(0).performClick();
		run(100);
		assertEquals("Add 2", button());
		shot("sync-pick-phone-some");
		((View) field(pick, "done")).performClick();
		run(500);
		assertEquals("[Salt and Static, Greenhouse]", picked.toString());
		assertFalse(SyncPickCard.dismissOpen());
	}

	@Test
	@Config(qualifiers = "w384dp-h832dp-xhdpi")
	public void backAddsNothing() throws Exception {
		pick(MainActivity.class);
		shot("sync-pick-light");
		a.onBackPressed();
		run(500);
		assertEquals("[closed]", picked.toString());
		assertNull(((View) field(pick, "overlay")).getParent());
	}

	@Test
	@Config(qualifiers = "w764dp-h480dp-land-night-hdpi")
	public void picksInTheCar() throws Exception {
		CarPicturesTest.addActivity();
		pick(CarPicturesTest.Car.class);
		shot("sync-pick-car");
		View rv = all(field(pick, "card"), RecyclerView.class).get(0);
		assertTrue("room for three songs", rv.getHeight() >= 190 * density());
	}

	// ---- What a sync does with what is picked

	private Playlist pl;

	private void playlist() {
		open(MainActivity.class);
		VideoTitleCache c = (VideoTitleCache) get(AddonManager.get().getOrInstallAddon(VideoTitleCache.YOUTUBE_ADDON_CLASS));
		c.cacheVideoInfo(Map.of("firstvideo1", new VideoTitleCache.VideoInfo("Midnight Exit (Official)", "The Overpass", null, 200_000),
				"secondvide2", new VideoTitleCache.VideoInfo("Paper Lanterns (Official)", "Mira Vale", null, 200_000)));
		SpotifyOriginals.set("firstvideo1", track(0));
		SpotifyOriginals.set("secondvide2", track(1));
		pl = get(a.getLib().getPlaylists().addItem("Rainy evening"));
		get(pl.addItems(List.of((PlayableItem) get(a.getLib().getItem("youtube:firstvideo1")), (PlayableItem) get(a.getLib().getItem("youtube:secondvide2")))));
		ReflectionHelpers.callStaticMethod(SpotifyPlaylistSync.class, "saveRef", ClassParameter.from(String.class, "Rainy evening"),
				ClassParameter.from(String.class, "playlist/test"));
	}

	private String ids() {
		List<String> l = new ArrayList<>();
		for (Item i : get(pl.getUnsortedChildren())) l.add(((PlayableItem) i).getOrigId().substring("youtube:".length()));
		return String.join(" ", l);
	}

	/** Left out it is gone and remembered; brought back it has the video it had, and is no longer left out. */
	@Test
	@Config(qualifiers = "w384dp-h832dp-night-xhdpi")
	public void outAndBackAgain() throws Exception {
		playlist();
		assertEquals("firstvideo1 secondvide2", ids());
		get(SpotifyPlaylistSync.leaveOut(pl, List.of(new SpotifyPlaylistSync.Added("firstvideo1", track(0)))));
		assertEquals("secondvide2", ids());
		assertEquals("[midnight exit|the overpass]", skipped());

		SpotifyPlaylistSync.Result[] result = {null};
		SpotifyPlaylistSync s = ReflectionHelpers.callConstructor(SpotifyPlaylistSync.class, ClassParameter.from(SpotifyPlaylistSync.Callback.class,
				new SpotifyPlaylistSync.Callback() {
					@Override
					public void onProgress(String text, int done, int total) {
					}

					@Override
					public void onFinished(SpotifyPlaylistSync.Result r) {
						result[0] = r;
					}
				}));
		ReflectionHelpers.callInstanceMethod(s, "resolve", ClassParameter.from(android.content.Context.class, a.getContext()),
				ClassParameter.from(MediaLib.class, a.getLib()), ClassParameter.from(Playlist.class, pl), ClassParameter.from(String.class, "Rainy evening"),
				ClassParameter.from(String.class, "playlist/test"), ClassParameter.from(Set.class, new HashSet<>()),
				ClassParameter.from(List.class, List.of(new Found(track(0), Found.LEFT_OUT, true))),
				ClassParameter.from(List.class, ReflectionHelpers.callStaticMethod(SpotifyOriginals.class, "songsOf",
						ClassParameter.from(java.util.Collection.class, get(pl.getUnsortedChildren())))));
		run(1500);
		assertNotNull(result[0]);
		assertEquals(SpotifyPlaylistSync.Result.DONE, result[0].status);
		assertEquals("firstvideo1", result[0].list.get(0).videoId());
		assertEquals("firstvideo1 secondvide2", ids());
		assertEquals("[]", skipped());
	}

	private static String skipped() {
		return ReflectionHelpers.callStaticMethod(SpotifyPlaylistSync.class, "skipped", ClassParameter.from(String.class, "playlist/test")).toString();
	}

	// ---- The Auto Sync card

	private Object card;

	private void autoSync(Class<? extends MainActivity> type, String name, int playlists) throws Exception {
		open(type);
		String[] names = {"Rainy evening", "Road trip", "Liked from Spotify", "Sunday slow", "Gym", "Long way home", "Study"};
		for (int i = 0; i < playlists; i++) get(a.getLib().getPlaylists().addItem(names[i]));
		if (playlists > 2) {
			AutoSync.setSelection(List.of(names[0], names[2]), true, true, AutoSync.PERIOD_AUTO, true);
			AutoSync.find(names[0]).spotifyAt = System.currentTimeMillis() - 5 * 60_000L;
			AutoSync.find(names[2]).spotifyAt = System.currentTimeMillis() - 26 * 3600_000L;
		}
		AutoSyncCard.show(a);
		run(800);
		card = ReflectionHelpers.getStaticField(AutoSyncCard.class, "open");
		assertNotNull(card);
		View root = field(card, "card");
		int n = 0;
		for (ImageView iv : all(root, ImageView.class)) {
			if (iv.getClipToOutline() && (iv != field(card, "centre"))) {
				ReflectionHelpers.callInstanceMethod(card, "setPicture", ClassParameter.from(ImageView.class, iv), ClassParameter.from(Bitmap.class, cover(n++)));
			}
		}
		assertEquals(playlists, n);
		if (n > 0) {
			ReflectionHelpers.callInstanceMethod(card, "setPicture", ClassParameter.from(ImageView.class, field(card, "centre")), ClassParameter.from(Bitmap.class, cover(0)));
		}
		run(300);
		shot(name);
		TextView save = field(card, "save");
		assertTrue("the button is on the card", save.isShown() && (save.getHeight() >= 48 * density()));
		for (TextView t : all(root, TextView.class)) {
			if (t.isShown() && (t.getLayout() != null) && (t.getLineCount() == 1) && !List.of(names).contains(t.getText().toString())) {
				assertEquals("cut: " + t.getText(), 0, t.getLayout().getEllipsisCount(0));
			}
		}
	}

	private float density() {
		return a.getContext().getResources().getDisplayMetrics().density;
	}

	@Test
	@Config(qualifiers = "w384dp-h832dp-night-xhdpi")
	public void autoSyncOnAPhone() throws Exception {
		autoSync(MainActivity.class, "auto-sync-phone", 7);
		View root = field(card, "card");
		// Off, one source less, another time, one playlist less.
		all(root, androidx.appcompat.widget.SwitchCompat.class).get(0).performClick();
		((View) field(card, "spotifySource")).performClick();
		((View[]) field(card, "periodTiles"))[2].performClick();
		run(400);
		shot("auto-sync-phone-off");
		((View) field(card, "save")).performClick();
		run(500);
		AutoSync.Entry e = AutoSync.find("Rainy evening");
		assertEquals("false false true " + AutoSync.PERIOD_DAY, e.enabled + " " + e.spotify + " " + e.devices + " " + e.period);
		assertFalse("closed", AutoSyncCard.dismissOpen());
	}

	@Test
	@Config(qualifiers = "w384dp-h832dp-night-xhdpi")
	public void noSourceIsNotSaved() throws Exception {
		autoSync(MainActivity.class, "auto-sync-phone-few", 2);
		((View) field(card, "spotifySource")).performClick();
		((View) field(card, "phonesSource")).performClick();
		TextView save = field(card, "save");
		assertEquals("Choose a source", save.getText().toString());
		assertFalse(save.isEnabled());
		ScrollView sv = all(field(card, "card"), ScrollView.class).get(0);
		assertTrue("nothing left over below", sv.getHeight() <= sv.getChildAt(0).getHeight() + 1);
		a.onBackPressed();
		run(400);
		assertFalse(AutoSyncCard.dismissOpen());
	}

	@Test
	@Config(qualifiers = "w384dp-h832dp-xhdpi")
	public void autoSyncInALightTheme() throws Exception {
		autoSync(MainActivity.class, "auto-sync-light", 5);
	}

	@Test
	@Config(qualifiers = "w320dp-h533dp-night-hdpi")
	public void autoSyncOnASmallPhone() throws Exception {
		autoSync(MainActivity.class, "auto-sync-small", 4);
	}

	@Test
	@Config(qualifiers = "w1067dp-h667dp-land-night-xhdpi")
	public void autoSyncOnATablet() throws Exception {
		autoSync(MainActivity.class, "auto-sync-tablet", 7);
	}

	@Test
	@Config(qualifiers = "w764dp-h480dp-land-night-hdpi")
	public void autoSyncInTheCar() throws Exception {
		CarPicturesTest.addActivity();
		autoSync(CarPicturesTest.Car.class, "auto-sync-car", 7);
	}

	// ---- Home's power

	private static final class Surface extends View {
		int asked;

		Surface(android.content.Context ctx) {
			super(ctx);
		}

		@Override
		public void invalidate() {
			super.invalidate();
			asked++;
		}
	}

	/** Which song is being added, while a playlist syncs, and the toast at the end. */
	@Test
	@Config(qualifiers = "w384dp-h832dp-night-xhdpi")
	public void tellsWhichSong() throws Exception {
		looks(Glass.FROSTED, 1);
		open(MainActivity.class);
		me.aap.fermata.ui.view.ModalProgressPopup p = me.aap.fermata.ui.view.ModalProgressPopup.show(a, me.aap.fermata.R.drawable.playlist_import,
				a.getContext().getString(me.aap.fermata.R.string.spotify_sync_title, "Rainy evening"), () -> {}, me.aap.fermata.R.string.spotify_sync_until_now, () -> {});
		p.setProgress("Reading", 0, 0);
		p.setTrack(track(0), 1, 7);
		p.setTrack(track(3), 4, 7);
		p.setProgress("Finding 4 of 7", 3, 7);
		run(600);
		View root = a.getAppActivity().getWindow().getDecorView();
		String seen = shownWords(root);
		assertTrue(seen, seen.contains(TRACKS[3][0]) && seen.contains(TRACKS[3][1]) && seen.contains("4 of 7"));
		assertFalse(seen, seen.contains("Finding") || seen.contains(TRACKS[0][0]));
		ImageView cover = field(field(p, "track"), "cover");
		cover.setImageTintList(null);
		cover.setPadding(0, 0, 0, 0);
		cover.setImageBitmap(cover(3));
		shot("sync-loading");
		p.dismiss();
		run(500);
		me.aap.fermata.ui.view.TopToast.showWhenSeen(me.aap.fermata.R.drawable.playlist_import,
				a.getContext().getResources().getQuantityString(me.aap.fermata.R.plurals.sync_added_to, 7, 7, "Rainy evening"),
				a.getContext().getString(me.aap.fermata.R.string.sync_added_more, TRACKS[0][0] + ", " + TRACKS[1][0] + ", " + TRACKS[2][0], 4));
		run(800);
		seen = shownWords(root);
		assertTrue(seen, seen.contains("Added 7 songs to Rainy evening") && seen.contains("and 4 more"));
		shot("sync-done");
	}

	/** Said when the app is in front again, if it isn't at the end. */
	@Test
	@Config(qualifiers = "w384dp-h832dp-night-xhdpi")
	public void doneIsSaidOnReturn() {
		open(MainActivity.class);
		me.aap.fermata.share.ShareManager m = me.aap.fermata.share.ShareManager.get();
		View root = a.getAppActivity().getWindow().getDecorView();
		a.onActivityPause();
		while (m.isUiVisible()) m.onUiVisible(false);
		me.aap.fermata.ui.view.TopToast.showWhenSeen(me.aap.fermata.R.drawable.playlist_import, "Added 2 songs", null);
		run(800);
		assertFalse(shownWords(root).contains("Added 2 songs"));
		a.onActivityResume();
		run(1600);
		assertTrue(shownWords(root), shownWords(root).contains("Added 2 songs"));
	}

	private String shownWords(View root) {
		StringBuilder b = new StringBuilder();
		for (TextView t : all(root, TextView.class)) if (t.isShown() && (t.length() > 0)) b.append(t.getText().toString().replace('\n', ' ')).append('|');
		System.out.println("PICKER " + root.getClass().getSimpleName() + " " + (me.aap.fermata.ui.activity.MainActivityDelegate.getUiDelegate() == a) + " " + me.aap.fermata.share.ShareManager.get().isUiVisible() + " " + b);
		return b.toString();
	}

	/** A small thing that moves has only the glass over it drawn anew; anything else has all of it. */
	@Test
	@Config(qualifiers = "w384dp-h832dp-night-xhdpi")
	public void aWaveLeavesTheBarsAlone() {
		open(MainActivity.class);
		ViewGroup root = a.findViewById(me.aap.fermata.R.id.main_activity);
		Surface bar = new Surface(a.getContext());
		// As big as the screen, like the view the floating bars are drawn on; its bar isn't.
		root.addView(bar, new ViewGroup.LayoutParams(-1, -1));
		View wave = new View(a.getContext());
		root.addView(wave, new ViewGroup.LayoutParams(100, 20));
		run(300);
		bar.setX(0);
		bar.setY(0);
		wave.setX(150);
		wave.setY(1200);
		Glass.register(bar, "bar", new android.graphics.RectF(0, 0, 200, 200));
		bar.asked = 0;
		Glass.contentChanged(wave);
		assertEquals("anything", 1, bar.asked);
		Glass.drawsInside(wave);
		Glass.contentChanged(wave);
		assertEquals("far from the bar", 1, bar.asked);
		wave.setY(150);
		Glass.contentChanged(wave);
		assertEquals("under it", 2, bar.asked);
		Glass.notDrawn("bar");
		Glass.contentChanged(wave);
		assertEquals("under it", 2, bar.asked);
		Glass.unregister(bar);
	}
}
