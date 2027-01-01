package me.aap.fermata.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.PixelCopy;
import android.view.Window;

import org.junit.Assume;
import org.junit.Before;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SimpleTimeZone;
import java.util.TimeZone;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.addon.AddonManager;
import me.aap.fermata.addon.VideoTitleCache;
import me.aap.fermata.addon.data.DataUsageStore;
import me.aap.fermata.addon.data.DataUsageTracker;
import me.aap.fermata.addon.fuel.FuelLogEntry;
import me.aap.fermata.addon.fuel.FuelLogStore;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.web.yt.YoutubeVideoItem;
import me.aap.fermata.media.engine.BitmapCache;
import me.aap.fermata.media.lib.DefaultMediaLib;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.lib.MediaLib.Playlist;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.playback.Speaker;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.welcome.WelcomeWizard;
import me.aap.fermata.ytcaptions.CaptionsHub;
import me.aap.fermata.ytcaptions.DemoLyrics;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.utils.pref.PreferenceStore;

/**
 * Not a test: takes the pictures in the README's banner (tools/pictures/banner.sh) of the app's real screens, with made-up songs.
 * Only with SHOTS set to the folder they go to, which also holds the covers.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, shadows = Speaker.class)
abstract class Pictures extends ScreenTest {
	private static final String OUT = System.getenv("SHOTS");
	/** Title, artist, cover, length in seconds. */
	private static final String[][] SONGS = {
			{"Midnight Exit", "The Overpass", "midnight-exit", "228"},
			{"Paper Lanterns", "Mira Vale", "paper-lanterns", "254"},
			{"Saturn Radio", "Low Orbit Club", "saturn-radio", "201"},
			{"Slow Morning", "June & the Kettle", "slow-morning", "187"},
			{"Neon Umbrella", "Rain District", "neon-umbrella", "216"},
			{"Salt and Static", "Harbour Lights", "salt-and-static", "243"},
			{"Greenhouse", "Fern Theory", "greenhouse", "232"},
			{"Left Lane Disco", "Turbo Cassette", "left-lane-disco", "195"},
			{"Far North FM", "Aurora Desk", "far-north-fm", "271"},
			{"Sugar Cloud", "Pom Pom Parade", "sugar-cloud", "178"},
	};
	/** Ours too. */
	private static final String[] LYRICS = {"Streetlights count the miles for me", "Radio low, the windows down", "Every sign says somewhere else",
			"I take the exit after town", "Midnight exit, keep the engine warm", "We were never lost, we were only late",
			"Midnight exit, sail around the storm", "Tell the morning it can wait", "Coffee steam and dashboard glow", "One more song and then we're home"};
	/** Of the song on the car's screen. */
	private static final String[] SEA_LYRICS = {"Low tide on the radio", "Salt on the window, static in the air", "I keep the harbour lights in view",
			"Turn the dial until it's you", "Salt and static, wave on wave", "Every mile a little more blue",
			"Salt and static, all the way", "Carry me home on the morning news", "Gulls above the motorway", "One more song before the shore"};
	List<PlayableItem> songs;

	@Before
	public void setUp() throws Exception {
		Assume.assumeNotNull(OUT);
		System.setProperty("robolectric.pixelCopyRenderMode", "hardware");
		// It is always early evening in the pictures.
		long day = 24 * 3600_000L;
		TimeZone.setDefault(new SimpleTimeZone((int) (((18 * 60 + 42) * 60_000L - System.currentTimeMillis() % day + day + day / 2) % day - day / 2), "here"));
		MainActivityPrefs p = MainActivityPrefs.get();
		p.applyBooleanPref(WelcomeWizard.DONE, true);
	}

	/** The made-up songs, as downloaded YouTube ones, in the queue, the favorites and the playlists. */
	void library() throws Exception {
		songs = new ArrayList<>();
		LruCache<String, Object> captions = ReflectionHelpers.getField(CaptionsHub.get(), "cache");
		Map<String, VideoTitleCache.VideoInfo> info = new HashMap<>();
		for (String[] s : SONGS) {
			int sec = Integer.parseInt(s[3]);
			File f = new File(FermataApplication.get().getFilesDir(), s[2]);
			silence(f, sec);
			YtDownloads d = YtDownloads.get();
			if (!d.importFile(s[2], s[0], s[1], sec * 1000L, 0, f)) throw new AssertionError(s[2]);
			File art = ReflectionHelpers.callInstanceMethod(d, "thumbFile", ReflectionHelpers.ClassParameter.from(String.class, s[2]));
			Files.copy(new File(OUT, "covers/" + s[2] + ".jpg").toPath(), art.toPath());
			info.put(s[2], new VideoTitleCache.VideoInfo(s[0], s[1], null, sec * 1000L));
			PlayableItem i = new YoutubeVideoItem(s[2], MusicPlayer.getQueue(a));
			songs.add(i);
			listCover(get(i.getIconUri()).toString(), art);
		}
		((VideoTitleCache) AddonManager.get().getAddon(VideoTitleCache.YOUTUBE_ADDON_CLASS)).cacheVideoInfo(info);
		LruCache<String, Object> lyrics = ReflectionHelpers.getField(CaptionsHub.lyrics(), "cache");
		for (LruCache<String, Object> c : List.of(captions, lyrics)) {
			c.put(SONGS[0][2], DemoLyrics.of(4000, LYRICS));
			c.put(SONGS[5][2], DemoLyrics.of(4000, SEA_LYRICS));
		}
		String[] names = {"Road trip", "Rainy evening", "Sunday slow", "Gym", "Long way home"};
		for (int i = 0; i < names.length; i++) {
			Playlist pl = get(a.getLib().getPlaylists().addItem(names[i]));
			// The songs playing are in the first one only, or all of them would be lit.
			List<PlayableItem> l = new ArrayList<>(songs.subList((i == 0) ? 0 : 2, songs.size()));
			Collections.rotate(l, -i * 2);
			get(pl.addItems(l.subList(0, (i == 0) ? 10 : 8 - i)));
		}
		get(a.getLib().getFavorites().addItems(List.of(songs.get(2), songs.get(6), songs.get(0), songs.get(9), songs.get(4))));
	}

	/** Trips, data and power as after a day of use. */
	private void numbers() {
		PreferenceStore p = a.getPrefs();
		long now = System.currentTimeMillis(), hour = 3600_000L;
		FuelLogStore.addTripDistanceMeters(p, 128_400);
		FuelLogStore.addEntry(p, new FuelLogEntry(1, 412.6f, "Harbour Road", Double.NaN, Double.NaN, now - 50 * hour));
		Object data = DataUsageTracker.get().getStore();
		for (int i = 0; i < 24; i++) {
			long t = now - i * hour;
			for (int[] c : new int[][]{{DataUsageStore.CAT_VIDEO, 61}, {DataUsageStore.CAT_MUSIC, 23}, {DataUsageStore.CAT_DOWNLOAD, 34}, {DataUsageStore.CAT_OTHER, 6}}) {
				ReflectionHelpers.callInstanceMethod(data, "add", ReflectionHelpers.ClassParameter.from(long.class, t),
						ReflectionHelpers.ClassParameter.from(int.class, c[0]), ReflectionHelpers.ClassParameter.from(int.class, DataUsageStore.NET_MOBILE),
						ReflectionHelpers.ClassParameter.from(long.class, (long) c[1] * (3 + i % 5) * 300_000));
			}
		}
		Intent b = new Intent(Intent.ACTION_BATTERY_CHANGED);
		b.putExtra(BatteryManager.EXTRA_LEVEL, 78).putExtra(BatteryManager.EXTRA_SCALE, 100).putExtra(BatteryManager.EXTRA_VOLTAGE, 3980)
				.putExtra(BatteryManager.EXTRA_TEMPERATURE, 312).putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING);
		RuntimeEnvironment.getApplication().sendStickyBroadcast(b);
		shadowOf((BatteryManager) RuntimeEnvironment.getApplication().getSystemService(Context.BATTERY_SERVICE))
				.setIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW, -386_000);
	}

	/** Opens the app with everything in it, the first song playing. {@code cells} is Home: widget, width, height and its options. */
	void start(Class<? extends MainActivity> type, String... cells) throws Exception {
		boolean car = type != MainActivity.class;
		MainActivityPrefs p = MainActivityPrefs.get();
		StringBuilder l = new StringBuilder("{\"next\":99,\"cells\":[");
		for (int i = 0; i < cells.length; i++) {
			String[] c = cells[i].split(" ");
			l.append((i == 0) ? "" : ",").append("{\"id\":").append(i + 1).append(",\"w\":").append(c[1]).append(",\"h\":").append(c[2])
					.append(",\"items\":[{\"id\":\"w").append(i).append("\",\"type\":\"").append(c[0]).append("\",\"o\":{").append((c.length > 3) ? c[3] : "").append("}}]}");
		}
		p.applyStringPref(car ? MainActivityPrefs.HOME_LAYOUT_AA : MainActivityPrefs.HOME_LAYOUT, l.append("]}").toString());
		p.applyIntPref(car ? MainActivityPrefs.HOME_BG_SOURCE_AA : MainActivityPrefs.HOME_BG_SOURCE, 1);
		p.applyIntPref(car ? MainActivityPrefs.HOME_BG_BLUR_AA : MainActivityPrefs.HOME_BG_BLUR, 80);
		open(type);
		((DefaultMediaLib) a.getLib()).getPrefs().setAudioEnginePref(MediaPrefs.MEDIA_ENG_EXO);
		library();
		numbers();
		MusicPlayer.play(a, songs, 0);
		for (int i = 0; (i < 100) && !a.getMediaSessionCallback().isPlaying(); i++) run(100);
		assertTrue(a.getMediaSessionCallback().isPlaying());
		run(3000);
	}

	/** The small copy of a cover that the lists show, as if it had been downloaded before. */
	void listCover(String uri, File cover) throws Exception {
		BitmapCache c = FermataApplication.get().getBitmapCache();
		int size = ReflectionHelpers.callStaticMethod(BitmapCache.class, "getIconSize", ReflectionHelpers.ClassParameter.from(Context.class, a.getContext()));
		String icon = ReflectionHelpers.callInstanceMethod(c, "toIconUri", ReflectionHelpers.ClassParameter.from(String.class, uri),
				ReflectionHelpers.ClassParameter.from(int.class, size));
		String root = ReflectionHelpers.getField(c, "iconsCacheUri");
		File f = new File(ReflectionHelpers.<File>getField(c, "iconsCache"), icon.substring(root.length()));
		f.getParentFile().mkdirs();
		Files.copy(cover.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
	}

	private static void silence(File f, int sec) throws Exception {
		int rate = 8000, n = rate * 2 * sec;
		ByteBuffer b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
		b.put("RIFF".getBytes()).putInt(36 + n).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1)
				.putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(n);
		try (OutputStream o = new FileOutputStream(f)) {
			o.write(b.array());
			o.write(new byte[n]);
		}
	}

	/** The UI style, and Home's cards: solid, glass or in colour. */
	static void looks(int glass, int cards) {
		me.aap.fermata.ui.view.Glass.applyStyle(MainActivityPrefs.get(), glass);
		me.aap.fermata.ui.home.HomeScreen.setAllStyles(MainActivityPrefs.get(), cards);
	}

	void picture(String name) throws Exception {
		run(6000);
		a.getMediaSessionCallback().onSeekTo(83_000);
		run(3000);
		draw(name);
	}

	/** The screen as it is now. */
	void draw(String name) throws Exception {
		Window w = a.getAppActivity().getWindow();
		Bitmap bm = Bitmap.createBitmap(w.getDecorView().getWidth(), w.getDecorView().getHeight(), Bitmap.Config.ARGB_8888);
		// More than one: some of what glides moves on with every frame that is drawn.
		for (int i = 0; i < 12; i++) {
			PixelCopy.request(w, bm, c -> assertEquals(PixelCopy.SUCCESS, c), new Handler(Looper.getMainLooper()));
			run(60);
		}
		try (OutputStream o = new FileOutputStream(new File(OUT, name + ".png"))) {
			bm.compress(Bitmap.CompressFormat.PNG, 100, o);
		}
	}
}
