package me.aap.fermata.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.addon.music.MusicQueue;
import me.aap.fermata.addon.music.MusicTrackItem;
import me.aap.fermata.discover.VideoItem;
import me.aap.fermata.media.lib.MediaLib.BrowsableItem;
import me.aap.fermata.media.lib.MediaLib.Folders;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.PlayableItem;
import me.aap.fermata.media.lib.MediaLib.Playlist;
import me.aap.fermata.spotify.SpotifyImportModel.Video;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.fragment.MediaLibFragment;
import me.aap.fermata.ui.home.widget.QueueWidget;
import me.aap.fermata.ui.view.MediaItemMenuHandler;
import me.aap.utils.ui.menu.OverlayMenu;
import me.aap.utils.ui.menu.OverlayMenuItem;

/** The menus stay short, nothing in them is lost to a child menu, and a child menu leads back. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w411dp-h891dp-xhdpi")
public class MenusTest extends ScreenTest {
	/** What a phone shows without scrolling, held in the middle of the screen. */
	private static final int MOST = 10;
	private Playlist pl;
	private PlayableItem song;

	@Before
	public void setUp() throws Exception {
		open();
		pl = get(a.getLib().getPlaylists().addItem("Mine"));
		File dir = new File(FermataApplication.get().getFilesDir(), "songs");
		dir.mkdirs();
		try (FileOutputStream o = new FileOutputStream(new File(dir, "one.wav"))) {
			o.write(new byte[64]);
		}
		BrowsableItem folder = (BrowsableItem) get(((Folders) a.getLib().getFolders()).addItem(android.net.Uri.fromFile(dir)));
		get(pl.addItems(get(folder.getPlayableChildren(false))));
		song = (PlayableItem) get(pl.getChildren()).get(0);
		a.showFragment(R.id.playlists_fragment);
		run(1500);
	}

	private OverlayMenu menu(Item i) {
		OverlayMenu m = a.getContextMenu();
		new MediaItemMenuHandler(m, i, true).show();
		run(400);
		return m;
	}

	private static List<String> titles(OverlayMenu m) {
		List<String> l = new ArrayList<>();
		for (OverlayMenuItem i : m.getItems()) l.add(i.getTitle().toString());
		return l;
	}

	private void tap(OverlayMenu m, String title) {
		for (OverlayMenuItem i : m.getItems()) {
			if (!title.contentEquals(i.getTitle())) continue;
			((View) i).performClick();
			run(400);
			return;
		}
		throw new AssertionError(title + " is not in " + titles(m));
	}

	private void back(OverlayMenu m) {
		((View) m).findViewById(me.aap.utils.R.id.overlay_menu_title).performClick();
		run(400);
	}

	/** Every entry of the menu and its child menus of the first level, each only once. */
	private Set<String> all(String name, OverlayMenu m, String... groups) {
		List<String> top = titles(m);
		System.out.println("MENU " + name + ": " + top);
		assertTrue(top.toString(), top.size() <= MOST);
		Set<String> s = new HashSet<>(top);
		for (String g : groups) {
			tap(m, g);
			List<String> sub = titles(m);
			System.out.println("MENU " + name + " > " + g + ": " + sub);
			assertTrue(sub.toString(), sub.size() > 1);
			for (String t : sub) assertTrue(t, s.add(t));
			back(m);
			assertEquals(top, titles(m));
		}
		return s;
	}

	private static void has(Set<String> s, String... titles) {
		for (String t : titles) assertTrue(t + " is not in " + s, s.contains(t));
	}

	@Test
	public void ofAPlaylist() {
		Set<String> s = all("playlist", menu(pl), "Edit", "Options", "Sync");
		has(s, "Play as music", "Add to queue", "Pin to top", "Add to favorites", "Share", "Select", "Rename", "Remove",
				"Refresh thumbnail", "Subtitles", "Playback", "Sync with Spotify", "Import from Spotify", "Auto Sync");
	}

	/** Select in a playlist's menu: selecting starts, with that playlist ticked and no other. */
	@Test
	public void selectAPlaylist() {
		get(a.getLib().getPlaylists().addItem("Other"));
		MediaLibFragment f = a.getMediaLibFragment(R.id.playlists_fragment);
		f.reload();
		run(500);
		assertEquals(2, f.getAdapter().getList().size());
		tap(menu(pl), "Select");
		assertTrue(f.getListView().isSelectionActive());
		List<Item> ticked = new ArrayList<>();
		for (var w : f.getAdapter().getList()) if (w.isSelected()) ticked.add(w.getItem());
		assertEquals(List.of(pl), ticked);
		// Selecting already: not offered again.
		assertFalse(titles(menu(pl)).contains("Select"));
	}

	@Test
	public void ofASong() {
		Set<String> s = all("song", menu(song), "Playlist", "Options");
		has(s, "Play", "Add to queue", "Add to favorites", "Add to playlist", "Move to playlist", "Remove from playlist", "Share",
				"Create bookmark");
	}

	/** A song in the queue: what it has in a playlist too, saved as the library's own item, and its place in the queue. */
	@Test
	public void ofAQueueSong() {
		PlayableItem yt = VideoItem.libraryItem(a.getLib(), new Video("dQw4w9WgXcQ", "A Song", "An Artist", null, 200_000));
		MusicPlayer.addToQueue(a, yt);
		MusicPlayer.addToQueue(a, song);
		run(1000);
		MusicQueue q = MusicPlayer.getQueue(a);
		assertEquals(2, q.size());
		OverlayMenu m = a.getContextMenu();
		for (MusicTrackItem t : new ArrayList<>(q.getPlayOrder())) {
			boolean local = t.getVideoId() == null;
			QueueWidget.showMenu(a, t);
			run(400);
			Set<String> s = local ? all("queue file", m) : all("queue song", m, "YouTube");
			has(s, "Play next", "Play as video", "Add to favorites", "Add to playlist", "Share", "Remove from queue");
			if (!local) has(s, "Start radio", "Go to channel", "Refresh thumbnail");
			else assertFalse(s.contains("Start radio"));

			int had = get(a.getLib().getFavorites().getUnsortedChildren()).size();
			tap(m, "Add to favorites");
			List<Item> favs = get(a.getLib().getFavorites().getUnsortedChildren());
			assertEquals(had + 1, favs.size());
			Item fav = favs.stream().filter(i -> ((PlayableItem) i).getOrigId().equals(local ? song.getOrigId() : t.getSourceId())).findFirst().orElseThrow();
			assertEquals(local ? song.getName() : "A Song", fav.getName());
			QueueWidget.showMenu(a, t);
			run(400);
			tap(m, "Remove from favorites");
			assertEquals(had, get(a.getLib().getFavorites().getUnsortedChildren()).size());

			QueueWidget.showMenu(a, t);
			run(400);
			tap(m, "Remove from queue");
			assertFalse(q.getPlayOrder().contains(t));
		}
		assertTrue(q.isEmpty());
	}

	@Test
	public void ofAFolderSong() {
		all("folder song", menu(get(get(((Folders) a.getLib().getFolders()).getChildren()).stream().map(f -> ((BrowsableItem) f)
				.getPlayableChildren(false)).findFirst().get()).get(0)), "Options");
	}

	@Test
	public void theMainOne() {
		MediaLibFragment f = a.getMediaLibFragment(R.id.playlists_fragment);
		f.openFolder(pl);
		run(500);
		a.getNavBarMediator().showMenu(a);
		run(400);
		OverlayMenu m = a.findViewById(R.id.nav_menu_view);
		has(all("main", m, "Sync", "More"), "Select", "Share", "Import from Spotify", "Auto Sync", "Share app", "About", "Settings", "Exit");
	}

	@Test
	public void actionsOfAChildMenuWork() {
		OverlayMenu m = menu(pl);
		tap(m, "Edit");
		tap(m, "Remove");
		assertTrue(((View) m).isShown());
		m.hide();
		run(400);

		int[] closed = {0};
		new MediaItemMenuHandler(m, song, true).onClosed(() -> closed[0]++).show();
		run(400);
		tap(m, "Playlist");
		assertEquals(0, closed[0]);
		back(m);
		assertEquals(0, closed[0]);
		tap(m, "Playlist");
		tap(m, "Remove from playlist");
		assertEquals("closed from a child menu", 1, closed[0]);
		assertEquals(Collections.emptyList(), get(pl.getUnsortedChildren()));
	}

	@Test
	public void ofASelection() {
		MediaLibFragment f = a.getMediaLibFragment(R.id.playlists_fragment);
		f.openFolder(pl);
		run(500);
		f.getListView().select(true);
		f.getAdapter().getList().get(0).setSelected(true, true);
		f.getAdapter().getList().get(0).getView().showItemMenu();
		run(400);
		OverlayMenu m = a.getContextMenu();
		tap(m, "1 selected");
		// The same entries as for the one song, for all that is selected.
		has(new HashSet<>(titles(m)), "Add to favorites", "Add to playlist", "Move to playlist", "Remove from playlist", "Share");
	}
}
