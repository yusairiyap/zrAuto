package me.aap.fermata.media.service;

import static androidx.media.utils.MediaConstants.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.support.v4.media.MediaBrowserCompat.MediaItem;

import androidx.media.MediaBrowserServiceCompat.BrowserRoot;
import androidx.media.ResultAccess;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.addon.music.MusicAddon;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.discover.CarButton;
import me.aap.fermata.discover.CarRow;
import me.aap.fermata.discover.DiscoverPrefs;
import me.aap.fermata.media.lib.DefaultMediaLib;
import me.aap.fermata.media.lib.MediaLib.BrowsableItem;
import me.aap.fermata.media.lib.MediaLib.Folders;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.lib.MediaLib.Playlist;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.provider.CoverArt;
import me.aap.fermata.provider.FermataContentProvider;
import me.aap.fermata.playback.Speaker;
import me.aap.fermata.ui.fragment.NavBarMediator;
import me.aap.utils.async.FutureSupplier;

/** Android Auto's own media screen, asked as it asks: the lists it gets, and what plays when something in them is tapped. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, shadows = Speaker.class)
public class CarBrowserTest {
	private static final String AUTO = "com.google.android.projection.gearhead";
	private FermataMediaService s;
	private DefaultMediaLib lib;
	private MediaSessionCallback cb;

	@Before
	public void setUp() {
		s = Robolectric.setupService(FermataMediaService.class);
		lib = (DefaultMediaLib) s.getLib();
		cb = s.callback;
		lib.getPrefs().setAudioEnginePref(MediaPrefs.MEDIA_ENG_EXO);
		// Kept in memory from the test before.
		DiscoverPrefs.store().applyBooleanPref(DiscoverPrefs.CAR_CLASSIC, false);
		DiscoverPrefs.store().applyBooleanPref(DiscoverPrefs.CAR_LAST, true);
		DiscoverPrefs.store().applyBooleanPref(DiscoverPrefs.CAR_TAB_BROWSE, true);
		DiscoverPrefs.store().applyStringArrayPref(DiscoverPrefs.CAR_ROWS_HIDDEN, new String[0]);
		NavBarMediator.setTabHidden(DiscoverPrefs.store(), "folders", false);
	}

	private static void run(long ms) {
		for (long i = 0; i < ms; i += 10) {
			shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS);
			try {
				Thread.sleep(1);
			} catch (InterruptedException ex) {
				throw new AssertionError(ex);
			}
		}
	}

	private static <T> T get(FutureSupplier<T> f) {
		// Folders are read by a thread that works in real time.
		long end = System.nanoTime() + 20_000_000_000L;
		while (!f.isDone() && (System.nanoTime() < end)) run(10);
		return f.getOrThrow();
	}

	private BrowserRoot root(String client, int actions) {
		Bundle hints = new Bundle();
		hints.putInt(BROWSER_ROOT_HINTS_KEY_ROOT_CHILDREN_LIMIT, 4);
		hints.putInt(BROWSER_ROOT_HINTS_KEY_CUSTOM_BROWSER_ACTION_LIMIT, actions);
		return s.onGetRoot(client, 0, hints);
	}

	private List<MediaItem> load(String id) {
		ResultAccess<List<MediaItem>> r = new ResultAccess<>();
		s.onLoadChildren(id, r);
		for (int i = 0; (i < 1000) && !r.done; i++) run(10);
		assertTrue(id, r.done);
		for (MediaItem i : r.sent.get()) assertNotNull(i.getMediaId());
		return r.sent.get();
	}

	private static MediaItem find(List<MediaItem> l, String title) {
		for (MediaItem i : l) if (title.contentEquals(i.getDescription().getTitle())) return i;
		return null;
	}

	private static List<String> titles(List<MediaItem> l) {
		List<String> t = new ArrayList<>();
		for (MediaItem i : l) t.add(i.getDescription().getTitle().toString());
		return t;
	}

	private Playlist playlist(int songs) throws Exception {
		File dir = new File(FermataApplication.get().getFilesDir(), "album");
		dir.mkdirs();
		int n = 8000 * 2 * 60;
		for (int i = 1; i <= songs; i++) {
			ByteBuffer b = ByteBuffer.allocate(44 + n).order(ByteOrder.LITTLE_ENDIAN);
			b.put("RIFF".getBytes()).putInt(36 + n).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1)
					.putInt(8000).putInt(16000).putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(n);
			Files.write(new File(dir, "song" + i + ".wav").toPath(), b.array());
		}
		BrowsableItem f = (BrowsableItem) get(((Folders) lib.getFolders()).addItem(Uri.fromFile(dir)));
		Playlist pl = get(((me.aap.fermata.media.lib.MediaLib.Playlists) lib.getPlaylists()).addItem("Road trip"));
		get(pl.addItems(get(f.getPlayableChildren(false))));
		return pl;
	}

	private static double part(MediaItem i) {
		Bundle b = i.getDescription().getExtras();
		return b.getDouble(androidx.media.utils.MediaConstants.DESCRIPTION_EXTRAS_KEY_COMPLETION_PERCENTAGE, -1);
	}

	/** A sound file 20 minutes long, in a folder with a short one. */
	private MediaItem longOne() throws Exception {
		File dir = new File(FermataApplication.get().getFilesDir(), "talks");
		dir.mkdirs();
		for (int min : new int[]{1, 20}) {
			int n = 8000 * 2 * 60 * min;
			ByteBuffer b = ByteBuffer.allocate(44 + n).order(ByteOrder.LITTLE_ENDIAN);
			b.put("RIFF".getBytes()).putInt(36 + n).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1)
					.putInt(8000).putInt(16000).putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(n);
			Files.write(new File(dir, "talk" + min + ".wav").toPath(), b.array());
		}
		BrowsableItem f = (BrowsableItem) get(((Folders) lib.getFolders()).addItem(Uri.fromFile(dir)));
		Playlist pl = get(((me.aap.fermata.media.lib.MediaLib.Playlists) lib.getPlaylists()).addItem("Talks"));
		get(pl.addItems(get(f.getPlayableChildren(false))));
		return find(load("car:home"), "Talks");
	}

	private static MediaItem named(List<MediaItem> l, String part) {
		for (MediaItem i : l) if (i.getDescription().getTitle().toString().contains(part)) return i;
		throw new AssertionError(titles(l).toString());
	}

	/** A long one skipped in the middle is marked, everywhere, and goes on from there when it is tapped; a song is not. */
	@Test
	public void aLongOneGoesOnWhereItWasLeft() throws Exception {
		me.aap.fermata.discover.PlayHistory.get().clear();
		root(AUTO, 0);
		String list = longOne().getMediaId();
		assertEquals(-1, part(named(load(list), "talk20")), 0);
		cb.onPlayFromMediaId(named(load(list), "talk20").getMediaId(), null);
		awaitPlaying();
		run(25_000);
		cb.onSeekTo(600_000);
		run(5000);
		// Skipped, not paused: how far it got has to be worked out.
		cb.onPlayFromMediaId(named(load(list), "talk1.").getMediaId(), null);
		run(3000);
		awaitPlaying();
		assertEquals(0.504, part(named(load(list), "talk20")), 0.006);
		assertEquals(-1, part(named(load(list), "talk1.")), 0);
		assertEquals(0.504, part(named(load("car:recent"), "talk20")), 0.006);
		cb.onPlayFromMediaId(named(load(list), "talk20").getMediaId(), null);
		run(3000);
		awaitPlaying();
		long pos = get(cb.getEngine().getPosition());
		assertTrue("" + pos, (pos > 600_000) && (pos < 620_000));
		// Heard to its end, there is nothing to go back to.
		cb.onSeekTo(1_190_000);
		run(2000);
		cb.onPause();
		run(500);
		assertEquals(-1, part(named(load(list), "talk20")), 0);
		// Forgotten with Recently played, and not kept while that is off.
		cb.onSeekTo(300_000);
		run(500);
		cb.onPlay();
		run(2000);
		cb.onPause();
		run(500);
		assertEquals(0.25, part(named(load(list), "talk20")), 0.01);
		me.aap.fermata.discover.PlayHistory.get().clearRecent();
		assertEquals(-1, part(named(load(list), "talk20")), 0);
		DiscoverPrefs.store().applyBooleanPref(DiscoverPrefs.HISTORY, false);
		try {
			cb.onPlay();
			run(2000);
			cb.onPause();
			run(500);
			assertEquals(-1, part(named(load(list), "talk20")), 0);
		} finally {
			DiscoverPrefs.store().applyBooleanPref(DiscoverPrefs.HISTORY, true);
		}
	}

	/** Stopped, Play goes on with the queue's song, not with a file of the library played before it. */
	@Test
	public void playAfterAStopGoesOnWithTheQueue() throws Exception {
		root(AUTO, 0);
		Playlist pl = playlist(3);
		lib.getPrefs().setLastPlayedItemPref(get(pl.getPlayableChildren(false)).get(2).getId());
		List<MediaItem> songs = load(find(load("car:home"), "Road trip").getMediaId());
		cb.onPlayFromMediaId(songs.get(1).getMediaId(), null);
		awaitPlaying();
		run(5000);
		String name = MusicPlayer.getCurrentTrack(cb).getName();
		cb.onStop();
		run(3000);
		assertFalse(cb.isPlaying());
		cb.goOn();
		run(3000);
		awaitPlaying();
		assertNotNull(MusicPlayer.getCurrentTrack(cb));
		assertEquals(name, MusicPlayer.getCurrentTrack(cb).getName());
		assertTrue(get(cb.getEngine().getPosition()) > 4000);
	}

	/** What is on the phone says so. */
	@Test
	public void aDownloadedSongIsMarked() throws Exception {
		root(AUTO, 0);
		String key = android.support.v4.media.MediaDescriptionCompat.EXTRA_DOWNLOAD_STATUS;
		File f = new File(FermataApplication.get().getFilesDir(), "carmarked01");
		Files.write(f.toPath(), new byte[1000]);
		assertTrue(me.aap.fermata.ytdl.YtDownloads.get().importFile("carmarked01", "Saved", "Channel", 60_000, 0, f));
		MediaItem m = named(load("car:downloads"), "Saved");
		assertEquals(android.support.v4.media.MediaDescriptionCompat.STATUS_DOWNLOADED, m.getDescription().getExtras().getLong(key));
		playlist(1);
		String pl = find(load("car:home"), "Road trip").getMediaId();
		for (MediaItem i : load(pl)) assertFalse(i.getDescription().getExtras().containsKey(key));
	}

	private void awaitPlaying() {
		for (int i = 0; (i < 100) && !cb.isPlaying(); i++) run(100);
		assertTrue("Nothing plays", cb.isPlaying());
	}

	@Test
	public void tabsHaveIconsAndroidAutoCanColour() {
		String root = root(AUTO, 0).getRootId();
		List<MediaItem> tabs = load(root);
		assertEquals(List.of("Home", "Recents", "Browse", "Library"), titles(tabs));
		for (MediaItem t : tabs) {
			assertTrue(t.isBrowsable());
			Bitmap b = t.getDescription().getIconBitmap();
			assertNotNull(b);
			// A shape on nothing: an opaque picture is what became a black square.
			int solid = 0;
			for (int y = 0; y < b.getHeight(); y++) {
				for (int x = 0; x < b.getWidth(); x++) {
					int p = b.getPixel(x, y);
					if (Color.alpha(p) == 0) continue;
					if (Color.alpha(p) == 255) assertEquals(Color.WHITE, p);
					solid++;
				}
			}
			float part = (float) solid / (b.getWidth() * b.getHeight());
			assertTrue(t.getDescription().getTitle() + " " + part, (part > 0.03f) && (part < 0.8f));
		}
		DiscoverPrefs.store().applyBooleanPref(DiscoverPrefs.CAR_TAB_BROWSE, false);
		assertEquals(List.of("Home", "Recents", "Library"), titles(load(root)));
	}

	@Test
	public void othersAndTheClassicScreenGetTheLibrary() {
		assertEquals(lib.getRootId(), root("com.example.browser", 0).getRootId());
		assertNotEquals(lib.getRootId(), root(AUTO, 0).getRootId());
		DiscoverPrefs.store().applyBooleanPref(DiscoverPrefs.CAR_CLASSIC, true);
		assertEquals(lib.getRootId(), root(AUTO, 0).getRootId());
	}

	@Test
	public void aTabSwitchedOffIsNotInTheLibrary() {
		root(AUTO, 0);
		assertNotNull(find(load("car:library"), "Folders"));
		NavBarMediator.setTabHidden(DiscoverPrefs.store(), "folders", true);
		List<MediaItem> l = load("car:library");
		assertNull(find(l, "Folders"));
		assertNotNull(find(l, "Favorites"));
		assertNull(find(l, "YouTube"));
	}

	@Test
	public void homeHasItsRowsTogether() throws Exception {
		root(AUTO, 0);
		playlist(3);
		List<MediaItem> l = load("car:home");
		assertNotNull(titles(l).toString(), find(l, "Road trip"));
		assertNotNull(find(l, "Chill"));
		// Android Auto makes a new heading each time the title changes.
		List<String> groups = new ArrayList<>();
		for (MediaItem i : l) {
			String g = i.getDescription().getExtras().getString(DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE);
			assertNotNull(g);
			if (groups.isEmpty() || !groups.get(groups.size() - 1).equals(g)) {
				assertFalse(g, groups.contains(g));
				groups.add(g);
			}
		}
		assertEquals("Jump back in", groups.get(0));
		assertNotNull(find(l, "Pop"));
		assertNotNull(find(load("car:browse"), "Chill"));
		assertNotNull(find(load("car:browse"), "Pop"));
		CarRow.setShown(CarRow.MOODS, false);
		assertNull(find(load("car:home"), "Chill"));
		assertNull(find(load("car:browse"), "Chill"));
		assertNotNull(find(load("car:browse"), "Pop"));
		CarRow.setShown(CarRow.GENRES, false);
		assertNull(find(load("car:home"), "Pop"));
		assertNull(find(load("car:browse"), "Pop"));
		CarRow.setShown(CarRow.MOODS, true);
		CarRow.setShown(CarRow.GENRES, true);
	}

	@Test
	public void aTileIsAPicture() throws Exception {
		root(AUTO, 0);
		Uri u = find(load("car:library"), "Favorites").getDescription().getIconUri();
		assertNotNull(u);
		FermataContentProvider p = Robolectric.setupContentProvider(FermataContentProvider.class);
		try (ParcelFileDescriptor fd = p.openFile(u, "r")) {
			Bitmap b = BitmapFactory.decodeFileDescriptor(fd.getFileDescriptor());
			assertEquals(320, b.getWidth());
			assertEquals(255, Color.alpha(b.getPixel(2, 2)));
			assertNotEquals(b.getPixel(2, 2), b.getPixel(160, 160));
		}
	}

	@Test
	public void aSongPlaysWithItsListBehindIt() throws Exception {
		root(AUTO, 0);
		playlist(4);
		MediaItem pl = find(load("car:home"), "Road trip");
		List<MediaItem> songs = load(pl.getMediaId());
		assertEquals("Shuffle", songs.get(0).getDescription().getTitle().toString());
		assertEquals(5, songs.size());
		cb.onPlayFromMediaId(songs.get(2).getMediaId(), null);
		awaitPlaying();
		MusicTrackItem t = MusicPlayer.getCurrentTrack(cb);
		assertNotNull(t);
		assertEquals(songs.get(2).getDescription().getTitle().toString(), t.getName());
		List<MusicTrackItem> q = MusicAddon.get().getQueue(lib).getTracks();
		assertEquals(4, q.size());
		run(25_000);
		// It is in Recents once it was listened to, and plays from there too.
		List<MediaItem> recent = load("car:recent");
		assertEquals(1, recent.size());
		assertEquals("Today", recent.get(0).getDescription().getExtras().getString(DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE));
		// The queue, from the song playing on.
		List<MediaItem> queue = load("car:queue");
		assertEquals(3, queue.size());
		cb.onPlayFromMediaId(queue.get(1).getMediaId(), null);
		run(3000);
		awaitPlaying();
		assertEquals(queue.get(1).getDescription().getTitle().toString(), MusicPlayer.getCurrentTrack(cb).getName());
		cb.onPlayFromMediaId(recent.get(0).getMediaId(), null);
		run(3000);
		awaitPlaying();
		assertEquals(songs.get(2).getDescription().getTitle().toString(), MusicPlayer.getCurrentTrack(cb).getName());
	}

	@Test
	public void aWidePictureIsCutToASquare() throws Exception {
		Bitmap wide = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888);
		wide.eraseColor(Color.RED);
		// The cover YouTube puts in the middle of the picture of a song it made.
		new android.graphics.Canvas(wide).drawRect(105, 0, 375, 270, paint(Color.BLUE));
		File png = new File(FermataApplication.get().getCacheDir(), "wide.png");
		try (var out = new java.io.FileOutputStream(png)) {
			wide.compress(Bitmap.CompressFormat.PNG, 100, out);
		}
		FermataContentProvider p = Robolectric.setupContentProvider(FermataContentProvider.class);
		Uri u = CoverArt.uri(FermataContentProvider.toImgUri(Uri.fromFile(png)));
		assertEquals(u, CoverArt.uri(u));
		try (ParcelFileDescriptor fd = p.openFile(u, "r")) {
			Bitmap b = BitmapFactory.decodeFileDescriptor(fd.getFileDescriptor());
			assertEquals(270, b.getWidth());
			assertEquals(270, b.getHeight());
			assertTrue(Color.blue(b.getPixel(4, 135)) > 200);
			assertTrue(Color.blue(b.getPixel(265, 135)) > 200);
		}
		assertEquals(270, CoverArt.square(wide).getWidth());
		Bitmap square = Bitmap.createBitmap(300, 302, Bitmap.Config.ARGB_8888);
		assertTrue(square == CoverArt.square(square));
	}

	private static android.graphics.Paint paint(int color) {
		android.graphics.Paint p = new android.graphics.Paint();
		p.setColor(color);
		return p;
	}

	@Test
	public void theQueueButtonShowsTheWholeQueueAsItGrows() throws Exception {
		root(AUTO, 0);
		Playlist pl = playlist(4);
		List<PlayableItem> songs = get(pl.getPlayableChildren(false));
		// As a radio does: one song at once, the others when they are known.
		assertTrue(MusicPlayer.playList(cb, songs.subList(0, 1), 0));
		awaitPlaying();
		run(1000);
		assertEquals(1, cb.sessionQueue.size());
		var q = MusicAddon.get().getQueue(lib);
		q.add(songs.subList(1, 4));
		run(1500);
		assertEquals(4, cb.sessionQueue.size());
		assertEquals(0, cb.getPlaybackState().getActiveQueueItemId());
		cb.onSkipToQueueItem(2);
		run(3000);
		awaitPlaying();
		assertEquals(q.getPlayOrder().get(2), MusicPlayer.getCurrentTrack(cb));
		assertEquals(2, cb.getPlaybackState().getActiveQueueItemId());
	}

	@Test
	public void continueGoesOnWhereTheQueueWasLeft() throws Exception {
		root(AUTO, 0);
		List<PlayableItem> songs = get(playlist(4).getPlayableChildren(false));
		assertTrue(MusicPlayer.playList(cb, songs, 1));
		awaitPlaying();
		run(12_000);
		MusicTrackItem at = MusicPlayer.getCurrentTrack(cb);
		// The tile made now, and tapped once another song was reached.
		String id = find(load("car:home"), "Continue listening").getMediaId();
		cb.onSkipToNext();
		run(8000);
		MusicTrackItem later = MusicPlayer.getCurrentTrack(cb);
		assertNotEquals(at, later);
		cb.onPause();
		run(500);
		cb.onStop();
		run(500);
		assertNull(cb.getEngine());
		long left = MusicAddon.get().getQueue(lib).getSavedPosition();
		assertTrue("" + left, left > 3000);
		cb.onPlayFromMediaId(id, null);
		awaitPlaying();
		run(500);
		assertEquals(later, MusicPlayer.getCurrentTrack(cb));
		long pos = get(cb.getEngine().getPosition());
		assertTrue(pos + " from " + left, pos >= left - 500);
	}

	private boolean picture;

	private void offered(MediaSessionCallback c, String title) {
		for (int i = 0; (i < 100) && ((c.getSentMetadata() == null) || (c.getSentMetadata().getBitmap("android.media.metadata.ALBUM_ART") == null)); i++) run(50);
		var st = c.getSession().getController().getPlaybackState();
		assertEquals(android.support.v4.media.session.PlaybackStateCompat.STATE_PAUSED, st.getState());
		assertTrue((st.getActions() & android.support.v4.media.session.PlaybackStateCompat.ACTION_PLAY) != 0);
		var md = c.getSentMetadata();
		assertNotNull("nothing on the card", md);
		assertEquals(title, md.getDescription().getTitle().toString());
		// The same as while it played (these files have no cover, and the app's icon is not drawn here).
		assertEquals(picture, md.getDescription().getIconBitmap() != null);
	}

	/** The card of Android Auto's dashboard: the last song, ready to play, after a stop and after the app was started anew. */
	@Test
	public void theLastSongIsOffered() throws Exception {
		List<PlayableItem> songs = get(playlist(3).getPlayableChildren(false));
		assertTrue(MusicPlayer.playList(cb, songs, 1));
		awaitPlaying();
		run(5000);
		MusicTrackItem at = MusicPlayer.getCurrentTrack(cb);
		String title = cb.getPublishedMetadata().getDescription().getTitle().toString();
		picture = cb.getPublishedMetadata().getDescription().getIconBitmap() != null;
		cb.onStop();
		run(500);
		assertNull(cb.getEngine());
		root(AUTO, 0);
		run(500);
		offered(cb, title);
		s.onDestroy();

		s = Robolectric.setupService(FermataMediaService.class);
		lib = (DefaultMediaLib) s.getLib();
		cb = s.callback;
		run(1000);
		root(AUTO, 0);
		offered(cb, title);
		cb.onPlay();
		awaitPlaying();
		assertEquals(at.getId(), MusicPlayer.getCurrentTrack(cb).getId());
		assertNotNull(cb.getSentMetadata());

		// The user would rather have it empty: until something plays.
		DiscoverPrefs.store().applyBooleanPref(DiscoverPrefs.CAR_LAST, false);
		run(100);
		assertNotNull("taken from under a song that plays", cb.getSentMetadata());
		cb.onStop();
		run(500);
		root(AUTO, 0);
		run(1000);
		assertNull(cb.getSentMetadata());
		assertTrue(MusicPlayer.playList(cb, songs, 1));
		awaitPlaying();
		assertNotNull(cb.getSentMetadata());
		cb.onStop();
		run(500);
		assertNull(cb.getSentMetadata());
		// Switched on again: there at once.
		DiscoverPrefs.store().applyBooleanPref(DiscoverPrefs.CAR_LAST, true);
		run(500);
		offered(cb, title);
	}

	/** "Your stations" are the ones of Home's Radio card: songs only played often were among them. */
	@Test
	public void theStationsAreTheUsersOwn() {
		org.robolectric.util.ReflectionHelpers.setStaticField(MusicPlayer.class, "youtube", java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
				new Class<?>[]{MusicPlayer.YoutubeHooks.class}, (o, m, args) ->
						(m.getReturnType() == boolean.class) ? (Object) false : (m.getReturnType() == int.class) ? (Object) 0 : null));
		var from = org.robolectric.util.ReflectionHelpers.ClassParameter.from(List.class, List.of(
				me.aap.fermata.discover.Song.of(new me.aap.fermata.spotify.SpotifyImportModel.Video("station0001", "Kept", "One", null, 100_000), 5)));
		org.robolectric.util.ReflectionHelpers.callInstanceMethod(me.aap.fermata.discover.RadioPlayer.get(), "save", from);
		var often = me.aap.fermata.discover.Song.of(new me.aap.fermata.spotify.SpotifyImportModel.Video("often000001", "Played often", "Two", null, 100_000), 5);
		org.robolectric.util.ReflectionHelpers.callInstanceMethod(me.aap.fermata.discover.PlayHistory.get(), "save",
				org.robolectric.util.ReflectionHelpers.ClassParameter.from(List.class, List.of(often)));
		try {
			assertTrue(me.aap.fermata.discover.RadioPlayer.isAvailable());
			root(AUTO, 0);
			for (String tab : new String[]{"car:home", "car:browse"}) {
				List<String> l = new ArrayList<>();
				for (MediaItem i : load(tab)) {
					Bundle b = i.getDescription().getExtras();
					if ((b != null) && s.getString(me.aap.fermata.R.string.radio_recent).equals(b.getString("android.media.browse.CONTENT_STYLE_GROUP_TITLE_HINT"))) {
						l.add(i.getDescription().getTitle().toString());
					}
				}
				assertEquals(tab + l, 1, l.size());
				assertTrue(tab + l, l.get(0).contains("Kept"));
			}
		} finally {
			MusicPlayer.setYoutubeHooks(null);
			var none = org.robolectric.util.ReflectionHelpers.ClassParameter.from(List.class, List.of());
			org.robolectric.util.ReflectionHelpers.callInstanceMethod(me.aap.fermata.discover.RadioPlayer.get(), "save", none);
			org.robolectric.util.ReflectionHelpers.callInstanceMethod(me.aap.fermata.discover.PlayHistory.get(), "save", none);
		}
	}

	@Test
	public void brokenIdsDoNothing() {
		root(AUTO, 0);
		assertTrue(load("car:list/nothing").isEmpty());
		assertTrue(load("car:what").isEmpty());
		cb.onPlayFromMediaId("car:play/x", null);
		cb.onPlayFromMediaId("car:play/car%3Alist%2Fnone/none", null);
		cb.onPlayFromMediaId("car:radio/", null);
		run(500);
		assertFalse(cb.isPlaying());
	}

	/** Android Auto searches as one types: what is tapped may be from a search before the last. */
	@Test
	public void aResultOfAnEarlierSearchIsFound() {
		root(AUTO, 0);
		java.util.Map<String, me.aap.fermata.discover.Song> found = org.robolectric.util.ReflectionHelpers.getField(s.carBrowser, "found");
		for (int i = 0; i < 400; i++) found.put("youtube:s" + i, new me.aap.fermata.discover.Song("youtube:s" + i, "Song " + i, null, 0, 0));
		assertEquals(150, found.size());
		assertEquals("Song 300", found.get("youtube:s300").title);
		assertEquals("Song 399", found.get("youtube:s399").title);
	}

	private List<String> buttons() {
		List<String> l = new ArrayList<>();
		for (var b : cb.getPlaybackState().getCustomActions()) l.add(b.getName().toString());
		return l;
	}

	private void press(String name) {
		for (var b : cb.getPlaybackState().getCustomActions()) {
			if (!b.getName().toString().equals(name)) continue;
			cb.onCustomAction(b.getAction(), null);
			run(300);
			return;
		}
		throw new AssertionError(name + " is not in " + buttons());
	}

	/** The buttons are the ones picked in the settings, in their order, on a screen already showing them too. */
	@Test
	public void theButtonsAreTheUsersOwn() throws Exception {
		DiscoverPrefs.store().removePref(DiscoverPrefs.CAR_BUTTONS);
		root(AUTO, 0);
		playlist(2);
		cb.onPlayFromMediaId(load(find(load("car:home"), "Road trip").getMediaId()).get(1).getMediaId(), null);
		awaitPlaying();
		// (A song of the phone has no radio.)
		assertEquals(List.of("Rewind", "Fast forward", "Add to favorites", "Add to playlist", "Shuffle", "Repeat"), buttons());
		long pos = get(cb.getEngine().getPosition());
		CarButton.setOrder(List.of("PLAYLIST", "TIMER", "REPEAT"));
		CarButton.setShown(CarButton.TIMER, true);
		CarButton.setShown(CarButton.SPEED, true);
		CarButton.setShown(CarButton.REWIND, false);
		run(300);
		assertEquals(List.of("Add to playlist", "Sleep timer", "Repeat", "Fast forward", "Add to favorites", "Shuffle", "Playback speed"), buttons());
		assertTrue(cb.isPlaying());
		press("Sleep timer");
		assertEquals(15 * 60, cb.getPlaybackTimer(), 2);
		press("Sleep timer");
		assertEquals(30 * 60, cb.getPlaybackTimer(), 2);
		assertEquals("Stops in 30 min", cb.getPlaybackState().getErrorMessage().toString());
		run(5000);
		assertNull(cb.getPlaybackState().getErrorMessage());
		press("Sleep timer");
		press("Sleep timer");
		press("Sleep timer");
		assertFalse(cb.hasPlaybackTimer());
		press("Playback speed");
		assertEquals(1.25f, cb.getPlaybackState().getPlaybackSpeed(), 0.001f);
		press("Repeat");
		assertTrue(buttons().toString(), buttons().contains("Disable repeat") || !buttons().contains("Repeat"));
		assertTrue(get(cb.getEngine().getPosition()) > pos);
		DiscoverPrefs.store().removePref(DiscoverPrefs.CAR_BUTTONS);
	}

	/** One tap adds the song to the playlist picked, once; the Library's list adds it to any of them. */
	@Test
	public void theSongPlayingGoesToAPlaylist() throws Exception {
		DiscoverPrefs.store().removePref(DiscoverPrefs.CAR_BUTTONS);
		root(AUTO, 0);
		playlist(3);
		Playlist evening = get(((me.aap.fermata.media.lib.MediaLib) lib).getPlaylists().addItem("Evening"));
		Playlist third = get(((me.aap.fermata.media.lib.MediaLib) lib).getPlaylists().addItem("Third"));
		DiscoverPrefs.store().applyStringPref(DiscoverPrefs.CAR_PLAYLIST, evening.getId());
		cb.onPlayFromMediaId(load(find(load("car:home"), "Road trip").getMediaId()).get(2).getMediaId(), null);
		awaitPlaying();
		press("Add to playlist");
		assertEquals("Added to \"Evening\"", cb.getPlaybackState().getErrorMessage().toString());
		assertEquals(1, get(evening.getUnsortedChildren()).size());
		press("Add to playlist");
		assertEquals("Already in \"Evening\"", cb.getPlaybackState().getErrorMessage().toString());
		assertEquals(1, get(evening.getUnsortedChildren()).size());
		assertTrue(cb.isPlaying());
		MediaItem add = find(load("car:library"), "Add this song to a playlist");
		cb.onPlayFromMediaId(find(load(add.getMediaId()), "Third").getMediaId(), null);
		run(500);
		assertEquals(1, get(third.getUnsortedChildren()).size());
		assertTrue(cb.isPlaying());
		DiscoverPrefs.store().removePref(DiscoverPrefs.CAR_PLAYLIST);
	}

	/** A song that starts without its length gets it once the player knows it: with none the car has nothing to seek in. */
	@Test
	public void aLengthKnownLateIsTold() throws Exception {
		root(AUTO, 0);
		Playlist pl = playlist(2);
		for (PlayableItem i : get(pl.getPlayableChildren(false))) get(i.setDuration(0));
		cb.onPlayFromMediaId(load(find(load("car:home"), "Road trip").getMediaId()).get(1).getMediaId(), null);
		awaitPlaying();
		run(1500);
		assertEquals(60_000, cb.getPublishedMetadata().getLong(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_DURATION), 200);
		assertEquals(60_000, get(cb.getEngine().getSource().getDuration()), 200);
		assertTrue(cb.isPlaying());
	}

	private static int look(List<MediaItem> l, String title) {
		return find(l, title).getDescription().getExtras().getInt(DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM);
	}

	/** Covers or a list is chosen row by row. */
	@Test
	public void eachRowHasItsOwnLook() throws Exception {
		int covers = DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM, list = DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM;
		root(AUTO, 0);
		playlist(3);
		try {
			List<MediaItem> l = load("car:home");
			for (MediaItem i : l) assertEquals(covers, i.getDescription().getExtras().getInt(DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM));
			CarRow.MOODS.setList(true);
			l = load("car:home");
			assertEquals(list, look(l, "Chill"));
			assertEquals(covers, look(l, "Road trip"));
			assertEquals(covers, look(l, "Rock"));
			l = load("car:browse");
			assertEquals(list, look(l, "Chill"));
			assertEquals(covers, look(l, "Rock"));
			CarRow.MOODS.setList(false);
			// Large covers had been switched off for all of them, before each had its own.
			DiscoverPrefs.store().applyBooleanPref(DiscoverPrefs.CAR_COVERS, false);
			for (CarRow r : CarRow.values()) assertTrue(r.isList());
			CarRow.GENRES.setList(false);
			for (CarRow r : CarRow.values()) assertEquals(r != CarRow.GENRES, r.isList());
		} finally {
			DiscoverPrefs.store().removePref(DiscoverPrefs.CAR_COVERS);
			DiscoverPrefs.store().removePref(DiscoverPrefs.CAR_ROWS_LIST);
		}
	}
}
