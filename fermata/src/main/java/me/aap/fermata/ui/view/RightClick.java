package me.aap.fermata.ui.view;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.utils.ui.menu.OverlayMenuView;
import me.aap.utils.ui.view.ImageButton;

/**
 * A mouse's right button (a touchpad's two-finger tap, a pen's button) does what holding a finger on the same spot does, at once
 * and without a click. Found from the window down, in one place ({@code MainActivity#dispatchTouchEvent}), so a list, a widget
 * or a button only needs its long click listener. What reads its touches itself says what to do as a {@link Target}. The keyboard's
 * menu key does the same to what has the focus ({@link #onMenuKey}).
 */
public final class RightClick {
	private static final int BUTTONS = MotionEvent.BUTTON_SECONDARY | MotionEvent.BUTTON_STYLUS_PRIMARY;

	/** A view that holds a long press of its own, without a long click listener. */
	public interface Target {
		/** At (x, y) of this view. Whether that was all there is to do. */
		boolean onRightClick(float x, float y);

		/** Whether what is inside it gets no touches now. */
		default boolean isCovering() {
			return false;
		}

		/** The same for what has the focus in it. */
		default boolean onMenuKey() {
			return false;
		}
	}

	private RightClick() {
	}

	/** Whether this is the press of the right button. */
	public static boolean is(MotionEvent e) {
		return (e.getActionMasked() == MotionEvent.ACTION_DOWN) && ((e.getButtonState() & BUTTONS) != 0);
	}

	/**
	 * Right click at (x, y) of {@code root}. False when the system is to have it: a web page and a text field have menus of
	 * their own for it.
	 */
	public static boolean perform(View root, float x, float y) {
		List<Hit> hits = hit(root, x, y);
		if (hits == null) return true;
		for (Hit h : hits) {
			View v = h.view;
			if (v instanceof Target t) {
				if (t.onRightClick(h.x, h.y)) return log(v);
			} else if ((v instanceof WebView) || isText(v)) {
				return false;
			}
			if (canHold(v) && hold(v, h.x, h.y)) return log(v);
		}
		return true;
	}

	private static boolean log(View v) {
		DiagnosticLog.d(LogCat.UI, "right click", "on=" + v.getClass().getSimpleName());
		return true;
	}

	/** Whether a touch at (x, y) of {@code root} is a web page's, with nothing over it there. */
	public static boolean isPage(View root, float x, float y) {
		List<Hit> hits = hit(root, x, y);
		return (hits != null) && isPage(hits.get(0).view);
	}

	/** The menu key (or Shift+F10) with {@code focus} selected: the menu opens beside it. */
	public static boolean onMenuKey(@Nullable View focus) {
		for (View v = focus; v != null; v = (v.getParent() instanceof View p) ? p : null) {
			if (!(v instanceof Target) && !canHold(v)) continue;
			MenuStyle.recordTouch(v);
			if ((v instanceof Target t) && t.onMenuKey()) return true;
			if (canHold(v) && hold(v, v.getWidth() / 2f, v.getHeight() / 2f)) return true;
		}
		return false;
	}

	private static boolean canHold(View v) {
		// An image button always listens, to animate: only one with something to do for it counts.
		return v.isLongClickable() && v.isEnabled() && (!(v instanceof ImageButton b) || b.hasLongClickListener());
	}

	private static boolean hold(View v, float x, float y) {
		boolean done = v.performLongClick(x, y);
		// It grows while held, and nobody lets go of it here.
		if (v instanceof ImageButton) {
			v.setScaleX(1f);
			v.setScaleY(1f);
		}
		return done;
	}

	/** A web view, or what one puts up for a page's fullscreen: a view of the web view's own code, which is not this app's. */
	private static boolean isPage(View v) {
		if (v instanceof WebView) return true;
		ClassLoader l = v.getClass().getClassLoader();
		return (l != null) && (l != RightClick.class.getClassLoader()) && (l != View.class.getClassLoader());
	}

	private static boolean isText(View v) {
		return (v instanceof TextView t) && (t.onCheckIsTextEditor() || t.isTextSelectable());
	}

	/** Whether a touch on it goes no further down. */
	private static boolean takes(View v) {
		return v.isClickable() || v.isLongClickable() || (v instanceof Target) || isPage(v) || (v instanceof RecyclerView) ||
				(v instanceof ScrollView) || (v instanceof HorizontalScrollView) || (v instanceof NestedScrollView) || isText(v);
	}

	/** What is under (x, y) of {@code v}, the innermost first, as a touch would find it; null with nothing there. */
	@Nullable
	private static List<Hit> hit(View v, float x, float y) {
		List<Hit> found = null;
		if ((v instanceof ViewGroup g) && !(v instanceof WebView) && !((v instanceof Target t) && t.isCovering())) {
			float[] p = new float[2];
			for (View c : topFirst(g)) {
				if (c.getVisibility() != View.VISIBLE) continue;
				// A menu on its way out.
				if ((c instanceof OverlayMenuView m) && !m.isOpen()) continue;
				p[0] = x + g.getScrollX() - c.getLeft();
				p[1] = y + g.getScrollY() - c.getTop();
				if (!c.getMatrix().isIdentity()) {
					android.graphics.Matrix inv = new android.graphics.Matrix();
					if (!c.getMatrix().invert(inv)) continue;
					inv.mapPoints(p);
				}
				if ((p[0] < 0) || (p[1] < 0) || (p[0] >= c.getWidth()) || (p[1] >= c.getHeight())) continue;
				if ((found = hit(c, p[0], p[1])) != null) break;
			}
		}
		if (found == null) {
			if (!takes(v)) return null;
			found = new ArrayList<>();
		}
		found.add(new Hit(v, x, y));
		return found;
	}

	/** The children as they are drawn, the topmost first. */
	@NonNull
	private static List<View> topFirst(ViewGroup g) {
		int n = g.getChildCount();
		List<View> l = new ArrayList<>(n);
		for (int i = n - 1; i >= 0; i--) l.add(g.getChildAt(i));
		l.sort((a, b) -> Float.compare(b.getZ(), a.getZ()));
		return l;
	}

	private record Hit(View view, float x, float y) {
	}
}
