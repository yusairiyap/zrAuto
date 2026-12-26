package me.aap.fermata.ui;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.Playlists;
import me.aap.fermata.media.service.FermataMediaService;
import me.aap.fermata.ui.home.HomePins;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.pref.PreferenceStore;

/** The order of the list of playlists, pinned ones included, is what the user made it, also once it is read again. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PlaylistOrderTest {
	private Playlists pls;
	private PreferenceStore prefs;

	@Before
	public void setUp() {
		pls = Robolectric.setupService(FermataMediaService.class).getLib().getPlaylists();
		prefs = FermataApplication.get().getPreferenceStore();
		for (String n : new String[]{"a", "b", "c", "d"}) get(pls.addItem(n));
	}

	private void pin(String... names) {
		for (String n : names) {
			for (Item i : get(pls.getChildren())) if (n.equals(i.getName())) HomePins.toggle(prefs, i.getId());
		}
		pls.pinsChanged();
		idle();
	}

	private String order() {
		List<String> l = new ArrayList<>();
		for (Item i : get(pls.getChildren())) l.add(i.getName());
		return String.join("", l);
	}

	private String orderReadAgain() {
		get(pls.refresh());
		return order();
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS);
	}

	private static <T> T get(FutureSupplier<T> f) {
		for (int i = 0; (i < 500) && !f.isDone(); i++) {
			idle();
			try {
				Thread.sleep(2);
			} catch (InterruptedException ex) {
				throw new AssertionError(ex);
			}
		}
		return f.getOrThrow();
	}

	@Test
	public void withoutPins() {
		get(pls.moveItem(3, 1));
		assertEquals("adbc", order());
		assertEquals("adbc", orderReadAgain());
	}

	@Test
	public void amongPinned() {
		pin("c", "b", "a");
		assertEquals("abcd", order());
		get(pls.moveItem(2, 0));
		assertEquals("cabd", order());
		assertEquals("cabd", orderReadAgain());
	}

	@Test
	public void belowPinned() {
		pin("a");
		get(pls.moveItem(3, 1));
		assertEquals("adbc", orderReadAgain());
	}

	@Test
	public void unpinnedGoesBackBelow() {
		pin("c", "b", "a");
		get(pls.moveItem(2, 0));
		pin("c");
		assertEquals("abcd", orderReadAgain());
	}
}
