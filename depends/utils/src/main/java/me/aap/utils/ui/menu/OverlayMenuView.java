package me.aap.utils.ui.menu;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static java.util.Objects.requireNonNull;
import static me.aap.utils.R.styleable.OverlayMenuView_android_colorBackground;
import static me.aap.utils.R.styleable.OverlayMenuView_colorPrimarySurface;
import static me.aap.utils.ui.UiUtils.toPx;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ScrollView;

import androidx.annotation.ColorInt;
import androidx.annotation.LayoutRes;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.LinearLayoutCompat;
import androidx.core.graphics.ColorUtils;

import com.google.android.material.textview.MaterialTextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import me.aap.utils.R;
import me.aap.utils.async.FutureSupplier;
import me.aap.utils.function.Function;
import me.aap.utils.ui.activity.ActivityDelegate;

/**
 * @author Andrey Pavlenko
 */
public class OverlayMenuView extends ScrollView implements OverlayMenu {
	private static final long FADE_DURATION = 150L;
	// Slight rounding for the menu's own body and its optional title header, so this floating
	// popup/context menu no longer reads as a sharp-cornered rectangle against the page behind it.
	private static final int CORNER_RADIUS_DP = 12;
	@ColorInt
	private final int headerColor;
	@ColorInt
	private final int bgColor;

	/**
	 * Restyles every menu as it is shown (its card, header and items) and hears when it closes; set
	 * once by the app (see {@link #setStyler}). Null leaves the menus as built here.
	 */
	public interface Styler {
		/** {@code content} holds the header (id {@code overlay_menu_title}, if any) and the items. */
		void onShow(OverlayMenuView menu, ViewGroup content);

		void onHide(OverlayMenuView menu);
	}

	@Nullable
	private static Styler styler;

	public static void setStyler(@Nullable Styler s) {
		styler = s;
	}

	@Nullable
	MenuBuilder builder;
	/** The content of a menu that was just closed, kept on screen while the menu fades out. */
	@Nullable
	private View fadingOut;

	public OverlayMenuView(Context ctx, AttributeSet attrs) {
		super(ctx, attrs, androidx.appcompat.R.attr.popupMenuStyle);

		TypedArray ta = ctx.obtainStyledAttributes(attrs, R.styleable.OverlayMenuView,
				androidx.appcompat.R.attr.popupMenuStyle,
				R.style.Theme_Utils_Base_PopupMenuStyle);
		headerColor = ta.getColor(OverlayMenuView_colorPrimarySurface, Color.TRANSPARENT);
		bgColor = ta.getColor(OverlayMenuView_android_colorBackground, Color.TRANSPARENT);
		setBackgroundColor(bgColor);
		ta.recycle();
	}

	/**
	 * Overridden (rather than left as plain {@code View.setBackgroundColor}, a flat rectangle) so
	 * every caller setting this menu's background color -- the constructor above, and external
	 * callers such as {@code CustomizableNavBarMediator#createOverlayMenu} restyling the menu to
	 * match a nav bar's own background -- gets the same rounded corners, instead of a caller further
	 * down the line unknowingly overwriting the rounded {@link GradientDrawable} the constructor
	 * originally set with a sharp-cornered fill again.
	 */
	@Override
	public void setBackgroundColor(int color) {
		fillColor = color;
		GradientDrawable bg = new GradientDrawable();
		bg.setColor(color);
		bg.setCornerRadius(toPx(getContext(), CORNER_RADIUS_DP));
		setBackground(bg);
	}

	@Override
	public void showFuture(Function<? super Builder, FutureSupplier<Void>> consumer) {
		hide();
		finishFade();
		MenuBuilder b = new MenuBuilder(consumer, null);
		b.focus = ActivityDelegate.get(getContext()).getCurrentFocus();
		showMenu(b);
	}

	private boolean fitted;
	private int covered;

	/**
	 * Keeps a menu with many entries a card on the screen, not one from edge to edge: no taller than a good part of the screen,
	 * scrolled inside, its content fading out where there is more. Off for a dialog, which has its own layout.
	 *
	 * @param coveredBottom how much of the screen's bottom (px) the bars there take, with the gap to keep above them
	 */
	public void setFitted(boolean fit, int coveredBottom) {
		if (covered != coveredBottom) {
			covered = coveredBottom;
			requestLayout();
		}
		if (fitted == fit) return;
		fitted = fit;
		setVerticalFadingEdgeEnabled(fit);
		setFadingEdgeLength(fit ? (int) toPx(getContext(), 36) : 0);
		setOverScrollMode(fit ? OVER_SCROLL_NEVER : OVER_SCROLL_IF_CONTENT_SCROLLS);
		requestLayout();
	}

	public boolean isFitted() {
		return fitted;
	}

	/** See {@link #setFitted}. */
	public int getCoveredBottom() {
		return covered;
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		if (fitted && (MeasureSpec.getMode(heightSpec) != MeasureSpec.EXACTLY)) {
			int room = (getParent() instanceof View p) ? p.getHeight() : 0;
			if (room <= 0) room = getResources().getDisplayMetrics().heightPixels;
			// A low screen (the car's, a phone held sideways) has no room to give away.
			int max = (room >= toPx(getContext(), 600)) ? Math.round(room * 0.68f) : room - (int) toPx(getContext(), 32);
			// Above the bars at the bottom too, unless that leaves room for no more than a few entries.
			int clear = room - covered - (int) toPx(getContext(), 24);
			if (clear >= toPx(getContext(), 260)) max = Math.min(max, clear);
			if ((MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED) || (MeasureSpec.getSize(heightSpec) > max)) {
				heightSpec = MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST);
			}
		}
		super.onMeasure(widthSpec, heightSpec);
	}

	private void showMenu(MenuBuilder builder) {
		// Not where the menu before was scrolled to.
		scrollTo(0, 0);
		ActivityDelegate a = ActivityDelegate.get(getContext());
		// A child menu (or back from it) is this same view: setting it again would first hide it, and so close the menu it
		// belongs to and forget where on the screen that was opened.
		if (a.getActiveMenu() != this) a.setActiveMenu(this);
		this.builder = builder;
		animate().cancel();
		setAlpha(0f);
		setVisibility(VISIBLE);
		animate().alpha(1f).setDuration(FADE_DURATION).start();

		ViewGroup g = builder.view;
		builder.consumer.apply(builder).main().onSuccess(ignore -> {
			int count = g.getChildCount();
			if (count == 0) return;
			if (styler != null) styler.onShow(this, g);

			List<View> items = new ArrayList<>(count);

			for (int i = 0; i < count; i++) {
				View c = g.getChildAt(i);
				if (c.getId() == R.id.overlay_menu_title) continue;
				if (!(c instanceof OverlayMenuItemView)) return;
				if (c.getVisibility() != VISIBLE) continue;
				items.add(c);
			}

			int size = items.size();
			if (size == 0) return;

			View focus = items.get(0);
			int firstId = focus.getId();
			int lastId = items.get(size - 1).getId();

			for (int i = 0; i < size; i++) {
				View c = items.get(i);
				int downId = (i == (size - 1)) ? firstId : items.get(i + 1).getId();
				c.setNextFocusDownId(downId);
				c.setNextFocusForwardId(downId);
				c.setNextFocusUpId((i == 0) ? lastId : items.get(i - 1).getId());
				c.setNextFocusLeftId(firstId);
				c.setNextFocusRightId(lastId);

				if (c == builder.selectedItem) {
					focus = c;
					focus.setSelected(true);
				}
			}

			focus.requestFocus();
			invalidate();
		});
	}

	@Override
	public void hide() {
		if (builder == null) return;

		ActivityDelegate a = ActivityDelegate.get(getContext());
		// Closed from a child menu, the menus it was opened from close too.
		List<CloseHandler> ch = new ArrayList<>(2);
		View f = null;
		for (MenuBuilder b = builder; b != null; b = b.parent) {
			if (b.closeHandler != null) ch.add(b.closeHandler);
			if (b.focus != null) f = b.focus;
		}
		// The content stays until the fade is over: removing it at once left the menu fading out as an
		// empty box, which read as a hard cut.
		finishFade();
		View content = builder.release();
		fadingOut = content;
		builder = null;
		animate().cancel();
		animate().alpha(0f).setDuration(FADE_DURATION).withEndAction(() -> {
			if ((content == null) || (fadingOut != content)) return;
			finishFade();
			setVisibility(GONE);
		}).start();
		a.setActiveMenu(null);
		if (styler != null) styler.onHide(this);
		for (CloseHandler h : ch) h.menuClosed(this);
		if (f != null) f.requestFocus();
	}

	/** Whether it is up, and not only fading away. */
	public boolean isOpen() {
		return builder != null;
	}

	/** Whether a child menu is shown: {@link #back()} goes to the menu it was opened from. */
	public boolean isSubmenu() {
		return (builder != null) && (builder.parent != null);
	}

	/** The colour last given to {@link #setBackgroundColor}: the menu's own fill. */
	@ColorInt
	public int getFillColor() {
		return fillColor;
	}

	@ColorInt
	private int fillColor;

	/** Removes the content kept for the closing fade, if any. */
	private void finishFade() {
		View v = fadingOut;
		if (v == null) return;
		fadingOut = null;
		removeView(v);
	}

	@Override
	public boolean onInterceptTouchEvent(android.view.MotionEvent ev) {
		// Nothing can be tapped while it fades away.
		return (fadingOut != null) || super.onInterceptTouchEvent(ev);
	}

	@Override
	public boolean back() {
		if (builder == null) return false;

		MenuBuilder b = builder.parent;
		if (b == null) return false;

		int parentItemId = builder.parentItemId;
		CloseHandler ch = builder.closeHandler;
		if (ch != null) ch.menuClosed(this);
		builder.cleanUp();
		b.init();
		if (b.title != null) b.setTitle(b.title);
		showMenu(b);

		if (parentItemId != NO_ID) {
			View f = findViewById(parentItemId);
			if (f != null) f.requestFocus();
		}

		return true;
	}

	@Override
	public OverlayMenuItem findItem(int id) {
		return super.findViewById(id);
	}

	@Override
	public List<OverlayMenuItem> getItems() {
		if ((builder == null) || (builder.view == null)) return Collections.emptyList();
		int count = builder.view.getChildCount();
		List<OverlayMenuItem> items = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			View c = builder.view.getChildAt(i);
			if (c instanceof OverlayMenuItem) items.add((OverlayMenuItem) c);
		}
		return items;
	}

	@Override
	public View findFocus() {
		for (var i : getItems()) {
			if (i instanceof View v && v.isFocused()) return v;
		}
		return focusSearch(FOCUS_DOWN);
	}

	@Override
	public View focusSearch(int direction) {
		List<OverlayMenuItem> items = getItems();
		for (int i = 0, n = items.size(); i < n; i++) {
			OverlayMenuItem item = items.get(i);
			if ((item instanceof View v) && v.isFocused()) {
				int nextIdx;
				if (direction == FOCUS_DOWN) nextIdx = (i < n - 1) ? i + 1 : 0;
				else nextIdx = (i > 0) ? i - 1 : n - 1;
				OverlayMenuItem next = items.get(nextIdx);
				if (next instanceof View nv) return nv;
			}
		}
		for (int i = 0, n = items.size(); i < n; i++) {
			OverlayMenuItem item = items.get(i);
			if (item instanceof View v) return v;
		}
		return null;
	}

	void menuItemSelected(OverlayMenuItemView item) {
		if (builder == null) return;
		if (item.submenuBuilder == null) {
			SelectionHandler handler = item.handler;
			if (handler == null) handler = requireNonNull(builder).selectionHandler;
			hide();
			if (handler != null) handler.menuItemSelected(item);
		} else {
			MenuBuilder builder = requireNonNull(this.builder);
			builder.cleanUp();
			MenuBuilder b = new MenuBuilder(item.submenuBuilder, builder);
			b.setParentItem(item);
			showMenu(b);
		}
	}

	final class MenuBuilder implements Builder {
		final Function<? super Builder, FutureSupplier<Void>> consumer;
		final MenuBuilder parent;
		final float scale;
		ViewGroup view;
		SelectionHandler selectionHandler;
		CloseHandler closeHandler;
		OverlayMenuItemView selectedItem;
		View focus;
		String title;
		int parentItemId = NO_ID;

		MenuBuilder(Function<? super Builder, FutureSupplier<Void>> consumer, MenuBuilder parent) {
			this.consumer = consumer;
			this.parent = parent;
			scale = ActivityDelegate.get(getContext()).getTextIconSize();
			init();
		}

		void init() {
			LinearLayoutCompat view = new LinearLayoutCompat(getContext());
			view.setOrientation(LinearLayoutCompat.VERTICAL);
			view.setLayoutParams(new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
			view.setPadding(0, 0, 0, 0);
			addView(view);
			this.view = view;
		}

		void cleanUp() {
			if (view == null) return;
			removeView(view);
			view = null;
			selectionHandler = null;
			// The close handler stays: a menu left for its child menu has not closed yet, see hide().
			selectedItem = null;
		}

		/** Detaches the content from this builder without removing it from the menu. */
		@Nullable
		View release() {
			View v = view;
			view = null;
			selectionHandler = null;
			closeHandler = null;
			selectedItem = null;
			return v;
		}

		void setParentItem(OverlayMenuItemView item) {
			parentItemId = item.getItemId();
			setTitle(item.getTitle());
		}

		@Override
		public OverlayMenuView getMenu() {
			return OverlayMenuView.this;
		}

		@Override
		public OverlayMenuItem addItem(int id, Drawable icon, CharSequence title) {
			OverlayMenuItemView i = new OverlayMenuItemView(OverlayMenuView.this, id, icon, title,
					scale);
			view.addView(i);
			return i;
		}

		@Override
		public OverlayMenuItem addItem(int id, Drawable icon, CharSequence title, int relativeToId,
																	 boolean after) {
			OverlayMenuItemView i = (OverlayMenuItemView) findItem(relativeToId);
			if (i == null) return addItem(id, icon, title);

			int idx = view.indexOfChild(i);
			if (after) idx++;

			i = new OverlayMenuItemView(OverlayMenuView.this, id, icon, title, scale);
			view.addView(i, idx);
			return i;
		}

		@Override
		public Builder setSelectedItem(OverlayMenuItem item) {
			selectedItem = (OverlayMenuItemView) item;
			return this;
		}

		@Override
		public Builder setTitle(CharSequence title) {
			ViewGroup g = view;
			this.title = title.toString();

			if (g.getChildCount() > 0) {
				View v = g.getChildAt(0);

				if (v.getId() == R.id.overlay_menu_title) {
					((MaterialTextView) v).setText(this.title);
					return this;
				}
			}

			Context ctx = getContext();
			MaterialTextView v = new MaterialTextView(ctx);
			LinearLayoutCompat.LayoutParams p =
					new LinearLayoutCompat.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
			int padding = (int) toPx(ctx, 10);
			int elevation = (int) toPx(ctx, 5);
			v.setId(R.id.overlay_menu_title);
			v.setGravity(Gravity.CENTER);
			v.setText(this.title);
			// The theme's default text color can be the same light shade as the header on a light
			// theme, leaving the title invisible: pick a color that reads on the header itself.
			v.setTextColor(titleColor());
			v.setTypeface(v.getTypeface(), Typeface.BOLD);
			v.setLayoutParams(p);
			v.setElevation(elevation);
			v.setTranslationZ(elevation);
			GradientDrawable headerBg = new GradientDrawable();
			headerBg.setColor(headerColor);
			float radius = toPx(ctx, CORNER_RADIUS_DP);
			headerBg.setCornerRadii(new float[]{radius, radius, radius, radius, 0, 0, 0, 0});
			v.setBackground(headerBg);
			v.setPadding(0, padding, 0, padding);
			view.addView(v, 0);
			v.setVisibility(VISIBLE);
			return this;
		}

		/** Dark text on a light header, white on a dark one (the menu's own body if it has none). */
		@ColorInt
		private int titleColor() {
			int c = (Color.alpha(headerColor) != 0) ? headerColor : bgColor;
			if (Color.alpha(c) == 0) return 0xFFFFFFFF;
			return (ColorUtils.calculateLuminance(c | 0xFF000000) > 0.5) ? 0xDE000000 : 0xFFFFFFFF;
		}

		@Override
		public View inflate(@LayoutRes int content) {
			return inflateLayout(content);
		}

		@Override
		public Builder setView(View view) {
			initMenuItems(this.view);
			this.view.addView(view);
			return this;
		}

		private View inflateLayout(@LayoutRes int content) {
			ViewGroup g = view;
			View.inflate(getContext(), content, g);
			initMenuItems(g);
			return g;
		}

		private void initMenuItems(ViewGroup g) {
			for (int i = 0, count = g.getChildCount(); i < count; i++) {
				View c = g.getChildAt(i);
				if (c instanceof OverlayMenuItemView) {
					((OverlayMenuItemView) c).parent = OverlayMenuView.this;
				}
			}
		}

		@Override
		public Builder setSelectionHandler(SelectionHandler selectionHandler) {
			this.selectionHandler = selectionHandler;
			return this;
		}

		@Override
		public Builder setCloseHandlerHandler(CloseHandler closeHandler) {
			this.closeHandler = closeHandler;
			return this;
		}
	}
}
