package me.aap.fermata.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import androidx.recyclerview.widget.GridLayoutManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.ParameterizedRobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import me.aap.fermata.R;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.Playlists;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.fragment.MediaLibFragment;
import me.aap.fermata.ui.home.HomePins;
import me.aap.fermata.ui.view.MediaItemListView;
import me.aap.fermata.ui.view.MediaItemWrapper;

/** A finger on the real list of playlists: hold, drag, let go. */
@RunWith(ParameterizedRobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w411dp-h891dp-xhdpi")
public class PlaylistDragTest extends ScreenTest {
	@ParameterizedRobolectricTestRunner.Parameters(name = "grid={0}")
	public static List<Object[]> layouts() {
		return Arrays.asList(new Object[]{false}, new Object[]{true});
	}

	private final boolean grid;
	private MediaLibFragment f;
	private MediaItemListView list;
	private long down;

	public PlaylistDragTest(boolean grid) {
		this.grid = grid;
	}

	@Before
	public void setUp() {
		open();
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

	/** From one column to the other where the screen does not divide evenly: one of them is a pixel wider then. */
	@Test
	@Config(qualifiers = "w359dp-h780dp-480dpi")
	public void draggedAcrossTwoUnevenColumns() {
		draggedAcross();
	}

	@Test
	@Config(qualifiers = "w411dp-h891dp-420dpi")
	public void draggedAcrossThreeUnevenColumns() {
		draggedAcross();
	}

	private void draggedAcross() {
		for (String n : new String[]{"e", "f", "g", "h", "i", "j"}) get(a.getLib().getPlaylists().addItem(n));
		f.getAdapter().reload();
		run(500);
		list.select(true);
		run(300);
		Set<Integer> widths = new HashSet<>();
		for (int i = 0; i < 4; i++) widths.add(f.getAdapter().getList().get(i).getView().getWidth());
		assertEquals(widths.toString(), grid ? 2 : 1, widths.size());
		drag(3, 0);
		assertEquals("dabcefghij", order());
		drag(0, 3);
		assertEquals("abcdefghij", order());
		drag(1, 2);
		assertEquals("acbdefghij", order());
		drag(2, 1);
		assertEquals("abcdefghij", order());
		pin("d", "c", "b", "a");
		list.select(true);
		run(300);
		drag(3, 0);
		assertEquals("dabcefghij", order());
		get(a.getLib().getPlaylists().refresh());
		f.getAdapter().reload();
		run(500);
		assertEquals("dabcefghij", order());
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
