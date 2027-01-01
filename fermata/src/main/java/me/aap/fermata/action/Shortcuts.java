package me.aap.fermata.action;

import static android.view.KeyEvent.ACTION_DOWN;
import static android.view.KeyEvent.ACTION_UP;

import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.ScrollView;

import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.view.RightClick;
import me.aap.fermata.ui.view.ShortcutsCard;
import me.aap.utils.ui.fragment.ActivityFragment;
import me.aap.utils.ui.view.NavBarView;
import me.aap.utils.ui.view.NavButtonView;
import me.aap.utils.ui.view.ToolBarView;

/**
 * A computer keyboard's shortcuts, listed in {@link ShortcutsCard}. Looked at before the view with the focus sees the key
 * ({@code MainActivity#dispatchKeyEvent}), since a web page keeps every key it gets. Single letters do nothing while something is
 * typed, nor on a page of the Browser tab, which may have its own. The keys with a binding (Settings > Key bindings) stay as they are.
 */
public final class Shortcuts {
	/** The keys whose press was taken here: letting go of them is no one else's either. */
	private static final Set<Integer> taken = new HashSet<>();

	private Shortcuts() {
	}

	public static boolean handle(MainActivityDelegate a, KeyEvent e) {
		int code = e.getKeyCode();
		if (e.getAction() == ACTION_UP) return taken.remove(code);
		if ((e.getAction() != ACTION_DOWN) || KeyTester.isActive()) return false;
		// Held down: it goes on where that makes sense, and is swallowed otherwise.
		if ((e.getRepeatCount() != 0) && taken.contains(code) && !repeats(code)) return true;
		taken.remove(code);
		Runnable r = find(a, e);
		if (r == null) return false;
		taken.add(code);
		r.run();
		return true;
	}

	private static boolean repeats(int code) {
		return switch (code) {
			case KeyEvent.KEYCODE_J, KeyEvent.KEYCODE_L, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
					 KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN -> true;
			default -> false;
		};
	}

	@Nullable
	private static Runnable find(MainActivityDelegate a, KeyEvent e) {
		int code = e.getKeyCode();
		View focus = a.getWindow().getDecorView().findFocus();
		boolean web = focus instanceof WebView;
		// A web view says so too while one of the page's fields has the cursor.
		boolean typing = (focus != null) && focus.onCheckIsTextEditor();

		if (e.isMetaPressed()) return null;
		if ((code == KeyEvent.KEYCODE_ESCAPE) && (focus instanceof EditText)) return () -> leave(a, focus);
		if (e.isCtrlPressed()) return e.isAltPressed() ? null : withCtrl(a, code, e.isShiftPressed(), typing);
		if (e.isAltPressed()) return ((code == KeyEvent.KEYCODE_DPAD_LEFT) && !typing) ? a::onBackPressed : null;

		switch (code) {
			case KeyEvent.KEYCODE_F1 -> {
				return () -> ShortcutsCard.show(a);
			}
			case KeyEvent.KEYCODE_F5 -> {
				return () -> refresh(a);
			}
			case KeyEvent.KEYCODE_F11 -> {
				return action(a, Action.FULLSCREEN_TOGGLE);
			}
			case KeyEvent.KEYCODE_F10 -> {
				return e.isShiftPressed() ? () -> RightClick.onMenuKey(focus) : null;
			}
			case KeyEvent.KEYCODE_MENU -> {
				// A remote's or a head unit's menu key keeps its binding, and so does this one with nothing selected.
				InputDevice d = e.getDevice();
				boolean keyboard = (d != null) && (d.getKeyboardType() == InputDevice.KEYBOARD_TYPE_ALPHABETIC);
				return (keyboard && !typing && RightClick.onMenuKey(focus)) ? () -> {
				} : null;
			}
		}

		if (typing || (web && (a.getActiveFragmentId() == R.id.web_browser_fragment))) return null;
		boolean menu = a.getActiveMenu() != null;

		return switch (code) {
			// In a menu it picks the entry, as Enter does.
			case KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_K -> menu ? null : action(a, Action.PLAY_PAUSE);
			case KeyEvent.KEYCODE_J -> action(a, Action.RW);
			case KeyEvent.KEYCODE_L -> action(a, Action.FF);
			case KeyEvent.KEYCODE_F -> action(a, Action.FULLSCREEN_TOGGLE);
			case KeyEvent.KEYCODE_SLASH -> e.isShiftPressed() ? () -> ShortcutsCard.show(a) : () -> search(a);
			// A video's own view and its buttons go through them by themselves.
			case KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> (a.isVideoMode() && !menu && ((focus == null) || web)) ?
					action(a, (code == KeyEvent.KEYCODE_DPAD_LEFT) ? Action.RW : Action.FF) : null;
			case KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END -> {
				View v = (web || menu) ? null : scrollable(a);
				yield (v == null) ? null : () -> scroll(v, code);
			}
			default -> null;
		};
	}

	@Nullable
	private static Runnable withCtrl(MainActivityDelegate a, int code, boolean shift, boolean typing) {
		if ((code >= KeyEvent.KEYCODE_1) && (code <= KeyEvent.KEYCODE_9)) return () -> tab(a, code - KeyEvent.KEYCODE_1);
		switch (code) {
			case KeyEvent.KEYCODE_TAB -> {
				return () -> nextTab(a, !shift);
			}
			case KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_L -> {
				return () -> search(a);
			}
			case KeyEvent.KEYCODE_R -> {
				return () -> refresh(a);
			}
		}
		// The rest moves the cursor in a text.
		if (typing) return null;
		return switch (code) {
			case KeyEvent.KEYCODE_DPAD_LEFT -> action(a, Action.PREV);
			case KeyEvent.KEYCODE_DPAD_RIGHT -> action(a, Action.NEXT);
			case KeyEvent.KEYCODE_DPAD_UP -> action(a, Action.VOLUME_UP);
			case KeyEvent.KEYCODE_DPAD_DOWN -> action(a, Action.VOLUME_DOWN);
			case KeyEvent.KEYCODE_M -> action(a, Action.VOLUME_MUTE_UNMUTE);
			default -> null;
		};
	}

	private static Runnable action(MainActivityDelegate a, Action action) {
		return () -> KeyEventHandler.performAction(action, a.getMediaSessionCallback(), a, android.os.SystemClock.uptimeMillis());
	}

	// ---------------------------------------------------------------------------------------------
	// Tabs

	private static List<NavButtonView> tabs(MainActivityDelegate a) {
		List<NavButtonView> l = new ArrayList<>();
		NavBarView nb = a.getNavBar();
		if (nb != null) collect(nb, l);
		return l;
	}

	private static void collect(ViewGroup g, List<NavButtonView> l) {
		for (int i = 0, n = g.getChildCount(); i < n; i++) {
			View c = g.getChildAt(i);
			if (c.getVisibility() != View.VISIBLE) continue;
			if (c instanceof NavButtonView b) l.add(b);
			else if (c instanceof ViewGroup cg) collect(cg, l);
		}
	}

	private static void tab(MainActivityDelegate a, int i) {
		List<NavButtonView> l = tabs(a);
		if (i < l.size()) l.get(i).performClick();
	}

	private static void nextTab(MainActivityDelegate a, boolean forward) {
		List<NavButtonView> l = tabs(a);
		int n = l.size();
		if (n == 0) return;
		int at = -1;
		for (int i = 0; i < n; i++) {
			if (l.get(i).isSelected()) at = i;
		}
		if (at < 0) at = forward ? n - 1 : 0;
		l.get((at + (forward ? 1 : n - 1)) % n).performClick();
	}

	// ---------------------------------------------------------------------------------------------
	// The page shown

	private static void refresh(MainActivityDelegate a) {
		ActivityFragment f = a.getActiveFragment();
		if (f != null) f.onRefresh(r -> {
		});
	}

	/** Out of a text field, before Escape closes anything else. */
	private static void leave(MainActivityDelegate a, View field) {
		if (a.getActiveMenu() != null) {
			a.onBackPressed();
			return;
		}
		ToolBarView tb = a.getToolBar();
		if ((tb != null) && tb.onBackPressed()) return;
		View body = a.getBody();
		if ((body == null) || !body.requestFocus() || field.isFocused()) field.clearFocus();
		InputMethodManager imm = a.getContext().getSystemService(InputMethodManager.class);
		if (imm != null) imm.hideSoftInputFromWindow(field.getWindowToken(), 0);
	}

	/** The tab's own search, filter or address; YouTube's where it has none. */
	private static void search(MainActivityDelegate a) {
		ToolBarView tb = a.getToolBar();
		if ((tb != null) && (a.getActiveFragmentId() != R.id.youtube_fragment) && tb.isShown()) {
			EditText t = field(tb);
			if (t != null) {
				t.requestFocus();
				InputMethodManager imm = a.getContext().getSystemService(InputMethodManager.class);
				if (imm != null) imm.showSoftInput(t, 0);
				return;
			}
			for (int id : new int[]{me.aap.utils.R.id.tool_bar_filter_button, R.id.settings_search_chip}) {
				View v = tb.findViewById(id);
				if ((v == null) || !v.isShown()) continue;
				if (id == R.id.settings_search_chip) a.showFragment(R.id.search_settings_fragment);
				else v.performClick();
				return;
			}
		}
		if (a.getActiveFragmentId() == R.id.settings_fragment) a.showFragment(R.id.search_settings_fragment);
		else action(a, Action.YOUTUBE_SEARCH).run();
	}

	@Nullable
	private static EditText field(ViewGroup g) {
		for (int i = 0, n = g.getChildCount(); i < n; i++) {
			View c = g.getChildAt(i);
			if (c.getVisibility() != View.VISIBLE) continue;
			if (c instanceof EditText t) return t;
			if (c instanceof ViewGroup cg) {
				EditText t = field(cg);
				if (t != null) return t;
			}
		}
		return null;
	}

	/** The biggest list or page on the screen that scrolls up and down. */
	@Nullable
	private static View scrollable(MainActivityDelegate a) {
		View body = a.getBody();
		return (body == null) ? null : biggest(body, null);
	}

	@Nullable
	private static View biggest(View v, @Nullable View best) {
		if (v.getVisibility() != View.VISIBLE) return best;
		boolean scrolls = (v instanceof RecyclerView) || (v instanceof ScrollView) || (v instanceof NestedScrollView);
		if (scrolls && (v.canScrollVertically(1) || v.canScrollVertically(-1)) && v.isShown() &&
				((best == null) || ((long) v.getWidth() * v.getHeight() > (long) best.getWidth() * best.getHeight()))) {
			best = v;
		}
		if (v instanceof ViewGroup g) {
			for (int i = 0, n = g.getChildCount(); i < n; i++) best = biggest(g.getChildAt(i), best);
		}
		return best;
	}

	private static void scroll(View v, int code) {
		int page = Math.round(v.getHeight() * 0.85f);
		boolean up = (code == KeyEvent.KEYCODE_PAGE_UP) || (code == KeyEvent.KEYCODE_MOVE_HOME);
		boolean all = (code == KeyEvent.KEYCODE_MOVE_HOME) || (code == KeyEvent.KEYCODE_MOVE_END);
		if (v instanceof RecyclerView r) {
			RecyclerView.Adapter<?> ad = r.getAdapter();
			if (!all) r.smoothScrollBy(0, up ? -page : page);
			else if (up) r.scrollToPosition(0);
			else if ((ad != null) && (ad.getItemCount() > 0)) r.scrollToPosition(ad.getItemCount() - 1);
		} else if (v instanceof ScrollView s) {
			if (all) s.fullScroll(up ? View.FOCUS_UP : View.FOCUS_DOWN);
			else s.smoothScrollBy(0, up ? -page : page);
		} else if (v instanceof NestedScrollView s) {
			if (all) s.fullScroll(up ? View.FOCUS_UP : View.FOCUS_DOWN);
			else s.smoothScrollBy(0, up ? -page : page);
		}
	}
}
