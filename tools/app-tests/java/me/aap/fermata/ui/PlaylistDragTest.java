package me.aap.fermata.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import androidx.recyclerview.widget.GridLayoutManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.ParameterizedRobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.Playlists;
import me.aap.fermata.media.service.FermataMediaService;
import me.aap.fermata.ui.activity.MainActivity;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.fragment.MediaLibFragment;
import me.aap.fermata.ui.home.HomePins;
import me.aap.fermata.ui.view.MediaItemListView;
import me.aap.fermata.ui.view.MediaItemWrapper;
import me.aap.utils.async.FutureSupplier;

/** A finger on the real list of playlists: hold, drag, let go. */
@RunWith(ParameterizedRobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w411dp-h891dp-xhdpi")
public class PlaylistDragTest {
	@ParameterizedRobolectricTestRunner.Parameters(name = "grid={0}")
	public static List<Object[]> layouts() {
		return Arrays.asList(new Object[]{false}, new Object[]{true});
	}

	private final boolean grid;
	private MainActivity act;
	private MainActivityDelegate a;
	private MediaLibFragment f;
	private MediaItemListView list;
	private long down;

	public PlaylistDragTest(boolean grid) {
		this.grid = grid;
	}

	@Before
	public void setUp() {
		FermataMediaService s = Robolectric.setupService(FermataMediaService.class);
		shadowOf((Application) FermataApplication.get()).setComponentNameAndServiceForBindService(
				new ComponentName(s, FermataMediaService.class),
				s.onBind(new Intent(FermataMediaService.ACTION_MEDIA_SERVICE).putExtra(FermataMediaService.INTENT_ATTR_NOTIF_COLOR, 0)));
		act = Robolectric.buildActivity(MainActivity.class).setup().get();
		a = (MainActivityDelegate) get(act.getActivityDelegate());
		// Kept in memory from the test before.
		a.getPrefs().applyStringPref(MainActivityPrefs.PINNED_PLAYLISTS, "");
		a.getPrefs().applyBooleanPref(MainActivityPrefs.getGridViewPrefKey(a), grid);
		Playlists pls = a.getLib().getPlaylists();
		for (String n : new String[]{"a", "b", "c", "d"}) get(pls.addItem(n));
		a.showFragment(R.id.playlists_fragment);
		run(2000);
		f = a.getMediaLibFragment(R.id.playlists_fragment);
		list = f.getListView();
		assertEquals(grid, list.getLayoutManager() instanceof GridLayoutManager);
		assertEquals("abcd", order());
	}

	/** The activity keeps its service in a static. */
	@After
	public void tearDown() {
		if (act != null) act.finish();
	}

	private void pin(String... names) {
		for (String n : names) {
			for (MediaItemWrapper w : f.getAdapter().getList()) {
				Item i = w.getItem();
				if (n.equals(i.getName())) HomePins.toggle(a.getPrefs(), i.getId());
			}
		}
		a.getLib().getPlaylists().pinsChanged();
		f.getAdapter().reload();
		run(500);
	}

	private String order() {
		StringBuilder b = new StringBuilder();
		for (MediaItemWrapper w : f.getAdapter().getList()) b.append(w.getItem().getName());
		return b.toString();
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
		for (int i = 0; (i < 1000) && !f.isDone(); i++) run(10);
		return f.getOrThrow();
	}

	private void touch(int action, float x, float y) {
		MotionEvent e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
		list.dispatchTouchEvent(e);
		e.recycle();
		// Nothing is drawn by itself here, and the drag follows the finger as it is drawn.
		list.draw(new Canvas(Bitmap.createBitmap(list.getWidth(), list.getHeight(), Bitmap.Config.ARGB_8888)));
	}

	private float[] at(int pos) {
		View v = f.getAdapter().getList().get(pos).getView();
		return new float[]{v.getLeft() + v.getWidth() / 2f, v.getTop() + v.getHeight() / 2f};
	}

	private void hold(int pos) {
		float[] p = at(pos);
		down = SystemClock.uptimeMillis();
		touch(MotionEvent.ACTION_DOWN, p[0], p[1]);
		run(700);
	}

	private void drag(int from, int to) {
		float[] p = at(from), q = at(to);
		hold(from);
		for (int i = 1; i <= 20; i++) {
			touch(MotionEvent.ACTION_MOVE, p[0] + (q[0] - p[0]) * i / 20, p[1] + (q[1] - p[1]) * i / 20);
			run(20);
		}
		touch(MotionEvent.ACTION_UP, q[0], q[1]);
		run(600);
	}

	private boolean menuShown() {
		return a.getContextMenu().getItems().size() > 0;
	}

	@Test
	public void holdingOpensNoMenuUntilLetGo() {
		list.select(true);
		run(300);
		hold(0);
		assertFalse("the menu came up over the drag", menuShown());
		touch(MotionEvent.ACTION_UP, at(0)[0], at(0)[1]);
		run(600);
		assertTrue("let go without moving", menuShown());
	}

	@Test
	public void dragged() {
		list.select(true);
		run(300);
		drag(0, 1);
		assertEquals("bacd", order());
		assertFalse(menuShown());
	}

	@Test
	public void pinnedStayWhereDropped() {
		pin("d", "c", "b", "a");
		list.select(true);
		run(300);
		drag(0, 1);
		assertEquals("bacd", order());
		get(a.getLib().getPlaylists().refresh());
		f.getAdapter().reload();
		run(500);
		assertEquals("bacd", order());
	}

	@Test
	public void unpinnedStaysBelowThePinned() {
		pin("a");
		list.select(true);
		run(300);
		drag(1, 0);
		assertEquals("abcd", order());
		assertFalse(menuShown());
		drag(2, 1);
		assertEquals("acbd", order());
	}

	@Test
	public void selectedOnesGoTogether() {
		list.select(true);
		f.getAdapter().getList().get(0).setSelected(true, true);
		f.getAdapter().getList().get(3).setSelected(true, true);
		run(300);
		drag(0, 2);
		assertEquals("bcad", order());
	}

	/** To another row, near the bottom bars: the list must not run away under the finger. */
	@Test
	public void draggedToAnotherRow() {
		list.select(true);
		run(300);
		drag(0, 2);
		assertEquals("bcad", order());
		drag(3, 0);
		assertEquals("dbca", order());
		assertEquals("d", get(a.getLib().getPlaylists().getChildren()).get(0).getName());
	}
}
