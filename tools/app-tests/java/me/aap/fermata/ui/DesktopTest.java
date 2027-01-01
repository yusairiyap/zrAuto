package me.aap.fermata.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileOutputStream;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.media.lib.MediaLib.BrowsableItem;
import me.aap.fermata.media.lib.MediaLib.Folders;
import me.aap.fermata.media.lib.MediaLib.Playlist;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.view.MediaItemView;
import me.aap.fermata.ui.view.MenuStyle;
import me.aap.fermata.ui.welcome.WelcomeWizard;
import me.aap.utils.ui.menu.OverlayMenu;
import me.aap.utils.ui.menu.OverlayMenuItem;
import me.aap.utils.ui.view.FloatingButton;

/** A mouse, a keyboard and a floating window: the tablet as a desktop. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1000dp-h700dp-night-hdpi")
public class DesktopTest extends Pictures {
	/** Where the floating window is on the screen. */
	private static final float WIN_X = 420, WIN_Y = 260;
	private float winX;
	private float winY;

	@Override
	@Before
	public void setUp() throws Exception {
		if (System.getenv("SHOTS") != null) System.setProperty("robolectric.pixelCopyRenderMode", "hardware");
		MainActivityPrefs.get().applyBooleanPref(WelcomeWizard.DONE, true);
		open();
		Playlist pl = get(a.getLib().getPlaylists().addItem("Mine"));
		File dir = new File(FermataApplication.get().getFilesDir(), "desktop");
		dir.mkdirs();
		for (String n : new String[]{"one", "two", "three"}) {
			try (FileOutputStream o = new FileOutputStream(new File(dir, n + ".wav"))) {
				o.write(new byte[64]);
			}
		}
		BrowsableItem folder = (BrowsableItem) get(((Folders) a.getLib().getFolders()).addItem(android.net.Uri.fromFile(dir)));
		get(pl.addItems(get(folder.getPlayableChildren(false))));
		a.showFragment(R.id.playlists_fragment);
		run(1500);
		// The system leaves it with the first key or click.
		ReflectionHelpers.setField(ReflectionHelpers.getField(root(), "mAttachInfo"), "mInTouchMode", false);
	}

	private View root() {
		return a.getAppActivity().getWindow().getDecorView();
	}

	private static <T extends View> T find(View v, Class<T> type) {
		if (type.isInstance(v) && v.isShown()) return type.cast(v);
		if (v instanceof ViewGroup g) {
			for (int i = 0, n = g.getChildCount(); i < n; i++) {
				T f = find(g.getChildAt(i), type);
				if (f != null) return f;
			}
		}
		return null;
	}

	private static boolean shows(View v, String text) {
		if ((v instanceof TextView t) && t.isShown() && text.contentEquals(t.getText())) return true;
		if (v instanceof ViewGroup g) {
			for (int i = 0, n = g.getChildCount(); i < n; i++) {
				if (shows(g.getChildAt(i), text)) return true;
			}
		}
		return false;
	}

	private void send(int action, long down, float x, float y, int buttons) {
		MotionEvent.PointerProperties p = new MotionEvent.PointerProperties();
		p.id = 0;
		p.toolType = (buttons == 0) ? MotionEvent.TOOL_TYPE_FINGER : MotionEvent.TOOL_TYPE_MOUSE;
		MotionEvent.PointerCoords c = new MotionEvent.PointerCoords();
		c.x = x + winX;
		c.y = y + winY;
		c.pressure = c.size = 1;
		MotionEvent e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1, new MotionEvent.PointerProperties[]{p},
				new MotionEvent.PointerCoords[]{c}, 0, (action == MotionEvent.ACTION_DOWN) ? buttons : 0, 1, 1, 0, 0,
				(buttons == 0) ? InputDevice.SOURCE_TOUCHSCREEN : InputDevice.SOURCE_MOUSE, 0);
		// As the system does it: the window's own place is taken off, the raw one stays.
		e.offsetLocation(-winX, -winY);
		assertEquals(x, e.getX(), 0.5f);
		assertEquals(x + winX, e.getRawX(), 0.5f);
		if ((action == MotionEvent.ACTION_DOWN) || (action == MotionEvent.ACTION_UP)) a.getAppActivity().getWindow().getCallback().dispatchTouchEvent(e);
		else a.getAppActivity().getWindow().getCallback().dispatchGenericMotionEvent(e);
		e.recycle();
	}

	private void click(float x, float y, int buttons) {
		long down = SystemClock.uptimeMillis();
		send(MotionEvent.ACTION_DOWN, down, x, y, buttons);
		if (buttons != 0) send(MotionEvent.ACTION_BUTTON_PRESS, down, x, y, buttons);
		run(40);
		if (buttons != 0) send(MotionEvent.ACTION_BUTTON_RELEASE, down, x, y, buttons);
		send(MotionEvent.ACTION_UP, down, x, y, buttons);
		run(500);
	}

	private void click(View v, int buttons) {
		Rect r = new Rect();
		assertTrue(v.getGlobalVisibleRect(r));
		click(r.centerX(), r.centerY(), buttons);
	}

	private boolean key(int code, int meta) {
		long now = SystemClock.uptimeMillis();
		boolean r = a.getAppActivity().getWindow().getCallback().dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta));
		a.getAppActivity().getWindow().getCallback().dispatchKeyEvent(new KeyEvent(now, now + 20, KeyEvent.ACTION_UP, code, 0, meta));
		run(500);
		return r;
	}

	private void shot(String name) throws Exception {
		if (System.getenv("SHOTS") == null) return;
		run(900);
		draw(name);
	}

	/** Opens a menu of two entries, and says which was picked. */
	private String[] menu() {
		String[] picked = new String[1];
		OverlayMenu m = a.getContextMenu();
		// As long after the last touch, so it opens in its own place: Robolectric gives a moved view's touches to what is under it.
		ReflectionHelpers.setStaticField(MenuStyle.class, "touchAt", -100_000L);
		m.show(b -> {
			for (int i = 0; i < 2; i++) {
				String t = "Entry " + i;
				b.addItem(View.generateViewId(), t).setHandler(x -> {
					picked[0] = t;
					return true;
				});
			}
		});
		run(500);
		assertNotNull(a.getActiveMenu());
		return picked;
	}

	private void entryCanBePicked(int buttons) {
		String[] picked = menu();
		OverlayMenuItem i = a.getActiveMenu().getItems().get(1);
		assertEquals(0f, ((View) a.getActiveMenu()).getTranslationX() + ((View) a.getActiveMenu()).getTranslationY(), 0f);
		View mv = (View) a.getActiveMenu();
		StringBuilder s = new StringBuilder("PROBE ");
		Rect ir = new Rect();
		((View) i).getGlobalVisibleRect(ir);
		s.append(ir).append(' ');
		ViewGroup pg = (ViewGroup) mv.getParent();
		for (int k = 0; k < pg.getChildCount(); k++) {
			View c = pg.getChildAt(k);
			if (c.getVisibility() != View.VISIBLE) continue;
			s.append(c.getClass().getSimpleName()).append(c == mv ? "*" : "").append(" z").append(c.getZ()).append(' ').append(c.getLeft()).append(',').append(c.getTop()).append('-')
					.append(c.getRight()).append(',').append(c.getBottom()).append(c.getMatrix().isIdentity()).append(' ').append(ReflectionHelpers.<Boolean>callInstanceMethod(c, "hasIdentityMatrix")).append("; ");
		}
		for (int variant = 0; variant < 5; variant++) {
			if (a.getActiveMenu() == null) {
				picked = menu();
				i = a.getActiveMenu().getItems().get(1);
				((View) i).getGlobalVisibleRect(ir);
				s.append("reopened ").append(ir).append(' ');
			}
			((View) i).setOnTouchListener((v, e) -> {
				s.append("<item ").append(e.getActionMasked()).append(' ').append(e.getX()).append(',').append(e.getY()).append('>');
				return false;
			});
			mv.setOnTouchListener((v, e) -> {
				s.append("<menu ").append(e.getActionMasked()).append('>');
				return false;
			});
			long now = SystemClock.uptimeMillis();
			s.append(" V").append(variant).append(':');
			if (variant < 3) {
				for (int act : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
					MotionEvent e = MotionEvent.obtain(now, SystemClock.uptimeMillis(), act, ir.centerX(), ir.centerY(), 0);
					if (variant > 0) e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
					s.append((variant == 2) ? root().dispatchTouchEvent(e) : a.getAppActivity().getWindow().superDispatchTouchEvent(e));
					run(40);
				}
				run(500);
			} else {
				click((View) i, (variant == 3) ? 0 : MotionEvent.BUTTON_PRIMARY);
			}
			s.append(a.getActiveMenu() != null).append(picked[0]);
		}
		picked[0] = null;
		assertEquals(s.toString(), "Entry 1", picked[0]);
		assertNull(a.getActiveMenu());

		// Beside it: it closes, and what is there is not clicked.
		picked = menu();
		Rect r = new Rect();
		assertTrue(((View) a.getActiveMenu()).getGlobalVisibleRect(r));
		float x = (r.left > 60) ? r.left - 30 : r.right + 30;
		click(x, r.centerY(), buttons);
		assertNull(picked[0]);
		assertNull(a.getActiveMenu());
	}

	@Test
	public void aMenuWorksInAFullWindow() {
		entryCanBePicked(0);
		entryCanBePicked(MotionEvent.BUTTON_PRIMARY);
	}

	@Test
	public void aMenuWorksInAFloatingWindow() {
		winX = WIN_X;
		winY = WIN_Y;
		entryCanBePicked(0);
		entryCanBePicked(MotionEvent.BUTTON_PRIMARY);
	}

	/** A page hears of the mouse's button apart from the touch, also through what is drawn over it. */
	@Test
	public void aClickOnAMenuDoesNotReachThePageUnderIt() {
		int[] clicks = new int[1];
		WebView page = new WebView(a.getContext()) {
			@Override
			public boolean onGenericMotionEvent(MotionEvent e) {
				if (e.getActionMasked() == MotionEvent.ACTION_BUTTON_PRESS) clicks[0]++;
				return true;
			}
		};
		// Over the tab, under the menus.
		((ViewGroup) a.findViewById(R.id.main_activity)).addView(page, new ViewGroup.LayoutParams(1400, 900));
		run(300);
		// Robolectric's web view has no size.
		ReflectionHelpers.setField(View.class, page, "mRight", 1400);
		ReflectionHelpers.setField(View.class, page, "mBottom", 900);
		Rect r = new Rect(0, 0, 1400, 900);
		click(r.centerX(), r.centerY(), MotionEvent.BUTTON_PRIMARY);
		assertEquals(1, clicks[0]);
		entryCanBePicked(MotionEvent.BUTTON_PRIMARY);
		assertEquals(1, clicks[0]);
		// The page's own menu for it.
		click(r.centerX(), r.centerY(), MotionEvent.BUTTON_SECONDARY);
		assertEquals(2, clicks[0]);
	}

	@Test
	public void theRightButtonIsALongPressInAList() throws Exception {
		winX = WIN_X;
		winY = WIN_Y;
		MediaItemView row = find(a.getBody(), MediaItemView.class);
		assertNotNull(row);
		var page = row.getItem();
		click(row, MotionEvent.BUTTON_SECONDARY);
		OverlayMenu m = a.getActiveMenu();
		assertNotNull("no menu", m);
		assertFalse(m.getItems().isEmpty());
		// Not opened as well.
		assertEquals(page, find(a.getBody(), MediaItemView.class).getItem());
		shot("listening-right-click");

		// On something else right away: that one's menu, in one click.
		Rect r = new Rect();
		assertTrue(((View) m).getGlobalVisibleRect(r));
		FloatingButton fb = find(root(), FloatingButton.class);
		assertNotNull(fb);
		click(fb, MotionEvent.BUTTON_SECONDARY);
		assertNotNull(a.getActiveMenu());
		assertNotSame(m, a.getActiveMenu());
		assertEquals(1f, fb.getScaleX() / fb.getScale(), 0.01f);
	}

	@Test
	public void theRightButtonArrangesHome() {
		a.showFragment(R.id.home_fragment);
		run(2500);
		View cell = find(a.getBody(), me.aap.fermata.ui.home.HomeWidgetView.class);
		assertNotNull(cell);
		View card = cell;
		while (!"HomeCellView".equals(card.getClass().getSimpleName())) card = (View) card.getParent();
		assertFalse(ReflectionHelpers.<Boolean>getField(card, "editing"));
		// Its corner: no row of a list and no button there.
		Rect r = new Rect();
		assertTrue(cell.getGlobalVisibleRect(r));
		click(r.left + 6, r.top + 6, MotionEvent.BUTTON_SECONDARY);
		run(800);
		assertTrue(ReflectionHelpers.<Boolean>getField(card, "editing"));
	}

	@Test
	public void theKeysMoveOpenAndShowTheMenu() throws Exception {
		MediaItemView row = find(a.getBody(), MediaItemView.class);
		assertNotNull(row);
		assertTrue(row.requestFocus());
		assertTrue(key(KeyEvent.KEYCODE_F10, KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON));
		assertNotNull(a.getActiveMenu());
		key(KeyEvent.KEYCODE_DPAD_DOWN, 0);
		shot("listening-keyboard");
		assertTrue(key(KeyEvent.KEYCODE_ESCAPE, 0));
		run(1500);
		assertNull(a.getActiveMenu());
	}

	@Test
	public void theShortcutsAreListed() throws Exception {
		assertTrue(key(KeyEvent.KEYCODE_F1, 0));
		run(500);
		assertTrue(shows(root(), "Ctrl Tab"));
		shot("listening-shortcuts");
	}

	@Test
	public void controlAndANumberIsATab() {
		int was = a.getActiveFragmentId();
		assertTrue(key(KeyEvent.KEYCODE_1, KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON));
		run(800);
		int first = a.getActiveFragmentId();
		assertTrue(key(KeyEvent.KEYCODE_TAB, KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON));
		run(800);
		assertTrue((was != first) || (first != a.getActiveFragmentId()));
		assertTrue(first != a.getActiveFragmentId());
	}

	@Test
	public void lettersAreTypedInATextField() {
		// Opens the tab's own filter, with the cursor in it.
		assertTrue(key(KeyEvent.KEYCODE_F, KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON));
		run(500);
		assertTrue(String.valueOf(root().findFocus()), root().findFocus() instanceof EditText);
		EditText t = (EditText) root().findFocus();
		key(KeyEvent.KEYCODE_J, 0);
		key(KeyEvent.KEYCODE_SPACE, 0);
		key(KeyEvent.KEYCODE_F, 0);
		assertEquals("j f", t.getText().toString());
		key(KeyEvent.KEYCODE_ESCAPE, 0);
		assertFalse(t.isShown() && t.isFocused());
	}
}
