package me.aap.fermata.ui.fragment;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.graphics.drawable.Drawable;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.appcompat.content.res.AppCompatResources;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.widget.SwitchCompat;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.OrientationHelper;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.view.Expressive;
import me.aap.fermata.ui.view.SettingsJump;
import me.aap.fermata.ui.view.SettingsLook;
import me.aap.fermata.ui.view.EffectsUi;
import me.aap.fermata.ui.view.SwitchStyle;
import me.aap.utils.ui.UiUtils;

/**
 * A settings page that is a list of rows to put in order, like the All in One page used to be: a
 * drag handle, the item's icon, its name and state, a switch (shown or not) and a "more" button
 * for the rest of its options (a tap on the row does the same). Under a header the subclass
 * makes (its own options) and above a Reset button.
 * <p>
 * Dragging works as on the All in One page, with its fixes: the list only scrolls along with a
 * dragged row, and only when it is in the outer half of the room the bars take (the default scrolled
 * the whole list away under it), and the row stays under the finger after a swap.
 */
public abstract class ReorderListFragment extends MainActivityFragment {
	private static final int TYPE_HEADER = 0;
	private static final int TYPE_ITEM = 1;
	private static final int TYPE_FOOTER = 2;

	/** One row: what it is called, which way it is set, and its place in the order. */
	protected static final class Row {
		public final String key;
		@DrawableRes
		public final int icon;
		public final CharSequence title;
		@Nullable
		public final CharSequence subtitle;
		/** Whether its switch is on (the item is shown); the row is dimmed when it is not. */
		public final boolean checked;
		/** What its button beside the switch says and shows (a tap: {@link #onOption}), or 0 for a row without one. */
		@StringRes
		public int option;
		@DrawableRes
		public int optionIcon;

		public Row(@NonNull String key, @DrawableRes int icon, @NonNull CharSequence title,
							 @Nullable CharSequence subtitle, boolean checked) {
			this.key = key;
			this.icon = icon;
			this.title = title;
			this.subtitle = subtitle;
			this.checked = checked;
		}
	}

	protected Context palette;
	protected int textPrimary;
	protected int textSecondary;
	protected int tileFill;
	protected int ripple;
	protected int accent;
	protected int onAccent;
	protected float density;
	private final List<Row> rows = new ArrayList<>();
	@Nullable
	private RecyclerView list;
	@Nullable
	private View header;
	@Nullable
	private View footer;
	@Nullable
	private ItemTouchHelper dragHelper;
	private final Adapter adapter = new Adapter();
	@Nullable
	private View stickyView;
	@Nullable
	private View stickySpacer;
	@Nullable
	private android.view.ViewTreeObserver.OnPreDrawListener stickySync;
	@Nullable
	private View stickySyncView;
	/** Bring the option rows above the list in line with their settings (after a reload or Reset). */
	protected final List<Runnable> syncers = new ArrayList<>();

	// ---- What a page says ----

	/** The rows, in their current order. */
	protected abstract List<Row> loadRows();

	/** The rows were dragged into a new order: the keys in it. */
	protected abstract void saveOrder(List<String> keys);

	/** A row's switch was flipped. */
	protected abstract void setChecked(String key, boolean checked);

	/** The button of a row that has one ({@link Row#option}) was tapped. */
	protected void onOption(Row row) {
	}

	/** The options of a row: opens its menu. */
	protected abstract void showRowMenu(Row row);

	/** Back to the defaults (already confirmed). */
	protected abstract void onReset();

	@StringRes
	protected abstract int resetTitle();

	@StringRes
	protected abstract int resetQuestion();

	/** A line under the page's title, what to do here. */
	@StringRes
	protected abstract int hintRes();

	/** Whether that line shows without being asked for (it is left out with descriptions hidden). */
	protected boolean showsHint() {
		return false;
	}

	/** Where Back goes. */
	protected abstract void goBack();

	private boolean recolorPending;

	/** The list's layout manager; a page can answer with one that behaves differently (the search page never scrolls to a focused row). */
	protected RecyclerView.LayoutManager createLayoutManager(Context ctx) {
		return new LinearLayoutManager(ctx);
	}

	/** Back to the first row (a page whose input is at the top: focusing it or a list change must not leave the page scrolled down). */
	protected final void scrollToTop() {
		RecyclerView rv = list;
		if (rv == null) return;
		rv.stopScroll();
		rv.scrollToPosition(0);
	}

	/**
	 * Sets a chip's or card's fill, and has the album art colouring look at the page once more (one pass for however many fills
	 * change together): a colour set from code lies in the theme's blue until a walk maps it, and nothing lays out on a tap.
	 */
	protected final void fillColor(GradientDrawable d, int color) {
		d.setColor(color);
		if (recolorPending || !me.aap.fermata.ui.view.ArtAccent.needsWalk() || (list == null)) return;
		recolorPending = true;
		list.post(() -> {
			recolorPending = false;
			if (list != null) me.aap.fermata.ui.view.ArtAccent.recolorSafe(list);
		});
	}

	/** Whether the page ends with a "Reset" button (a page with nothing to reset says no). */
	protected boolean hasReset() {
		return true;
	}

	/** The page's own options above the rows (a section title and what goes with it), if any. */
	@Nullable
	protected View createExtraHeader() {
		return null;
	}

	/** Called when the rows are laid out again from their settings. */
	protected void onReloaded() {
	}

	// ---- Fragment ----

	@Override
	public boolean isSettingsPage() {
		return true;
	}

	/** The title bar carries a Search chip on every settings page. */
	@Override
	public me.aap.utils.ui.view.ToolBarView.Mediator getToolBarMediator() {
		return SettingsSearchChip.MEDIATOR;
	}

	/** The rows stay put under a drag: the bars never move away under them. */
	@Override
	public boolean collapsesBarsOnScroll() {
		return false;
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
													 @Nullable Bundle savedInstanceState) {
		Context ctx = inflater.getContext();
		initPalette(ctx);

		RecyclerView rv = new RecyclerView(palette);
		rv.setLayoutManager(createLayoutManager(palette));
		rv.setClipToPadding(false);
		int pad = dp(16);
		rv.setPadding(pad, dp(8), pad, pad);
		rv.setAdapter(adapter);
		rv.addItemDecoration(new Expressive.JoinedRows());
		dragHelper = new ItemTouchHelper(new DragCallback());
		dragHelper.attachToRecyclerView(rv);
		list = rv;
		header = createHeader();
		View st = createStickyTop();
		if (st != null) {
			// Room for it at the top of the list; it floats over, so it stays in view while the page scrolls.
			stickySpacer = new View(palette);
			((LinearLayout) header).addView(stickySpacer, 0, new LinearLayout.LayoutParams(MATCH_PARENT, dp(160)));
		}
		footer = createFooter();
		joinRows(header);
		joinRows(footer);
		reload();
		if (st == null) return rv;
		stickyView = st;
		FrameLayout root = new FrameLayout(ctx);
		root.addView(rv, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
		FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP);
		slp.setMargins(dp(12), 0, dp(12), 0);
		root.addView(st, slp);
		st.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
			if (((b - t) == (ob - ot)) || (stickySpacer == null)) return;
			ViewGroup.LayoutParams sl = stickySpacer.getLayoutParams();
			sl.height = (b - t) + dp(8);
			stickySpacer.setLayoutParams(sl);
		});
		return root;
	}

	/** The colours and sizes the rows are drawn with; a page that builds its own root calls it first. */
	protected final void initPalette(Context ctx) {
		palette = EffectsUi.palette(ctx);
		density = ctx.getResources().getDisplayMetrics().density;
		textPrimary = paletteColor(R.attr.musicTextPrimary);
		textSecondary = paletteColor(R.attr.musicTextSecondary);
		tileFill = paletteColor(R.attr.musicChipFill);
		ripple = paletteColor(R.attr.musicChipRipple);
		accent = EffectsUi.accent(ctx);
		onAccent = EffectsUi.onAccent(accent);
	}

	/**
	 * A card that stays at the top of the page while it scrolls (a preview of what the options do), or null for none. It rises
	 * with the tool bar when that slides away.
	 */
	@Nullable
	protected View createStickyTop() {
		return null;
	}

	private static float statusBarBottom(View v) {
		androidx.core.view.WindowInsetsCompat i = androidx.core.view.ViewCompat.getRootWindowInsets(v);
		if (i == null) return 0f;
		int top = i.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() |
				androidx.core.view.WindowInsetsCompat.Type.displayCutout()).top;
		int[] loc = new int[2];
		v.getLocationOnScreen(loc);
		return Math.max(0, top - loc[1]);
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		SettingsJump.pageShown(getFragmentId());
		showPicked();
		MainActivityDelegate a = getActivityDelegate();
		a.insetScrollableContent((list != null) ? list : (ViewGroup) view);
		if ((stickyView != null) && (list != null)) {
			RecyclerView rv = list;
			stickySync = () -> {
				View sv = stickyView;
				if (sv == null) return true;
				float rest = rv.getPaddingTop() + dp(4);
				float ty = rest;
				me.aap.utils.ui.view.ToolBarView tb = a.getToolBar();
				me.aap.fermata.ui.activity.ScrollBarsController sbc = a.getScrollBars();
				float hiddenBar = ((tb == null) || (tb.getVisibility() != View.VISIBLE)) ? 1f :
						(sbc != null) ? Math.max(0f, Math.min(1f, sbc.getToolBarHidden())) : 0f;
				if (hiddenBar > 0f) {
					float limit = Math.min(rest, statusBarBottom(rv) + dp(4));
					ty = rest + (limit - rest) * hiddenBar;
				}
				if (sv.getTranslationY() != ty) sv.setTranslationY(ty);
				return true;
			};
			rv.getViewTreeObserver().addOnPreDrawListener(stickySync);
			stickySyncView = rv;
		}
	}

	@Override
	public void onHiddenChanged(boolean hidden) {
		super.onHiddenChanged(hidden);
		// Something may have changed from elsewhere meanwhile.
		if (!hidden) {
			if (SettingsLook.descriptions() != builtWithDescriptions) rebuildHeader();
			reload();
			SettingsJump.pageShown(getFragmentId());
			showPicked();
		} else {
			SettingsJump.pageHidden(getFragmentId());
		}
	}

	/** Whether the page was made with every description showing (Appearance's switch may have changed since). */
	private boolean builtWithDescriptions;

	private void rebuildHeader() {
		if ((header == null) || (list == null)) return;
		syncers.clear();
		header = createHeader();
		if (stickySpacer != null) {
			if (stickySpacer.getParent() instanceof ViewGroup g) g.removeView(stickySpacer);
			((LinearLayout) header).addView(stickySpacer, 0);
		}
		// The holder keeps the old one: a new adapter run makes new holders.
		list.setAdapter(null);
		list.getRecycledViewPool().clear();
		list.setAdapter(adapter);
	}

	@Override
	public void onDestroyView() {
		if ((stickySync != null) && (stickySyncView != null)) {
			android.view.ViewTreeObserver o = stickySyncView.getViewTreeObserver();
			if (o.isAlive()) o.removeOnPreDrawListener(stickySync);
		}
		stickySync = null;
		stickySyncView = null;
		stickyView = null;
		stickySpacer = null;
		list = null;
		header = null;
		footer = null;
		dragHelper = null;
		syncers.clear();
		super.onDestroyView();
	}

	@Override
	public boolean onBackPressed() {
		if (SettingsJump.back(delegate(), getFragmentId())) return true;
		goBack();
		return true;
	}

	/** Reads the rows again from their settings. */
	@SuppressLint("NotifyDataSetChanged")
	protected final void reload() {
		rows.clear();
		rows.addAll(loadRows());
		adapter.notifyDataSetChanged();
		for (Runnable r : syncers) r.run();
		onReloaded();
	}

	protected final MainActivityDelegate delegate() {
		return getActivityDelegate();
	}

	// ---- Header and footer ----

	private View createHeader() {
		LinearLayout h = new LinearLayout(palette);
		h.setOrientation(LinearLayout.VERTICAL);
		builtWithDescriptions = SettingsLook.descriptions();
		// Only a list to drag needs a word on how; a page of options speaks for itself.
		if (builtWithDescriptions || showsHint()) {
			TextView intro = text(hintRes(), 14, textSecondary, false);
			intro.setPadding(dp(4), dp(4), dp(4), dp(4));
			h.addView(intro);
		}
		View extra = createExtraHeader();
		if (extra != null) h.addView(extra, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		h.setLayoutParams(new RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		return h;
	}

	/** The page's own button(s) above Reset, if any. */
	@Nullable
	protected View createFooterExtra() {
		return null;
	}

	private View createFooter() {
		LinearLayout f = new LinearLayout(palette);
		f.setOrientation(LinearLayout.VERTICAL);
		f.setPadding(0, dp(16), 0, dp(8));
		View extra = createFooterExtra();
		if (extra != null) {
			LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(MATCH_PARENT, dp(48));
			elp.bottomMargin = dp(10);
			f.addView(extra, elp);
		}
		if (!hasReset()) {
			f.setLayoutParams(new RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
			return f;
		}
		TextView reset = text(resetTitle(), 15, textPrimary, true);
		reset.setGravity(Gravity.CENTER);
		reset.setSingleLine(true);
		reset.setBackground(pressable(rounded(tileFill, 24)));
		reset.setClickable(true);
		reset.setFocusable(true);
		reset.setOnClickListener(v -> UiUtils.showQuestion(requireContext(), resetTitle(),
				resetQuestion(), R.drawable.view_grid).onSuccess(ok -> {
			onReset();
			reload();
		}));
		f.addView(reset, new LinearLayout.LayoutParams(MATCH_PARENT, dp(48)));
		f.setLayoutParams(new RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		return f;
	}

	// ---- The rows ----

	private static final class Holder extends RecyclerView.ViewHolder {
		@Nullable
		final ImageView icon;
		@Nullable
		final TextView name;
		@Nullable
		final TextView sub;
		@Nullable
		final SwitchCompat toggle;
		@Nullable
		final View texts;
		@Nullable
		TextView option;
		/** The same button under the title, where the row is too narrow for one beside the switch. */
		@Nullable
		TextView optionUnder;

		Holder(View v) {
			super(v);
			icon = null;
			name = null;
			sub = null;
			toggle = null;
			texts = null;
		}

		Holder(View v, ImageView icon, TextView name, TextView sub, SwitchCompat toggle, View texts) {
			super(v);
			this.icon = icon;
			this.name = name;
			this.sub = sub;
			this.toggle = toggle;
			this.texts = texts;
		}
	}

	private final class Adapter extends RecyclerView.Adapter<Holder> {

		@Override
		public int getItemViewType(int position) {
			if (position == 0) return TYPE_HEADER;
			return (position > rows.size()) ? TYPE_FOOTER : TYPE_ITEM;
		}

		@Override
		public int getItemCount() {
			return (header == null) ? 0 : rows.size() + 2;
		}

		@NonNull
		@Override
		public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
			if ((viewType == TYPE_HEADER) || (viewType == TYPE_FOOTER)) {
				View v = (viewType == TYPE_HEADER) ? header : footer;
				// One of each, ever: a recycled one is reused, never a second made.
				if ((v.getParent() instanceof ViewGroup g)) g.removeView(v);
				return new Holder(v);
			}
			return createRow();
		}

		@Override
		public void onBindViewHolder(@NonNull Holder h, int position) {
			if ((h.name == null) || (h.icon == null) || (h.sub == null) || (h.toggle == null) ||
					(h.texts == null) || (position < 1) || (position > rows.size())) {
				return;
			}
			Row r = rows.get(position - 1);
			h.name.setText(r.title);
			h.sub.setText(r.subtitle);
			h.sub.setVisibility(((r.subtitle == null) || (r.subtitle.length() == 0)) ? View.GONE : View.VISIBLE);
			h.icon.setImageResource(r.icon);
			h.texts.setAlpha(r.checked ? 1f : 0.5f);
			if ((h.option != null) && (h.optionUnder != null)) {
				// A phone's row has no room for it beside the switch: it takes the place of the line under the title.
				boolean wide = (list != null) && (list.getWidth() >= dp(560));
				showOption(h.option, r, wide);
				showOption(h.optionUnder, r, !wide);
				if ((r.option != 0) && !wide) h.sub.setVisibility(View.GONE);
			}
			// Set without telling anyone: the row is only being drawn.
			h.toggle.setOnCheckedChangeListener(null);
			h.toggle.setChecked(r.checked);
			h.toggle.setOnCheckedChangeListener((b, on) -> {
				int i = h.getBindingAdapterPosition() - 1;
				if ((i >= 0) && (i < rows.size())) {
					setChecked(rows.get(i).key, on);
					reload();
				}
			});
		}
	}

	private void showOption(TextView v, Row r, boolean show) {
		show &= r.option != 0;
		v.setVisibility(show ? View.VISIBLE : View.GONE);
		if (!show) return;
		v.setText(r.option);
		v.setContentDescription(r.title + ", " + getString(r.option));
		Drawable d = AppCompatResources.getDrawable(palette, r.optionIcon);
		if (d != null) {
			d = d.mutate();
			d.setBounds(0, 0, dp(18), dp(18));
			d.setTint(accent);
		}
		v.setCompoundDrawablesRelative(d, null, null, null);
		v.setAlpha(r.checked ? 1f : 0.5f);
	}

	private TextView optionButton() {
		TextView t = text(0, 13, textPrimary, true);
		t.setSingleLine(true);
		t.setGravity(Gravity.CENTER_VERTICAL);
		t.setPadding(dp(12), 0, dp(14), 0);
		t.setCompoundDrawablePadding(dp(8));
		t.setBackground(pressable(rounded(0x1F808080, 20)));
		t.setClickable(true);
		t.setFocusable(true);
		t.setVisibility(View.GONE);
		return t;
	}

	@SuppressLint("ClickableViewAccessibility")
	private Holder createRow() {
		LinearLayout row = new LinearLayout(palette);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setGravity(Gravity.CENTER_VERTICAL);
		row.setPadding(dp(4), dp(6), dp(4), dp(6));
		row.setBackground(pressable(rounded(tileFill, (int) Expressive.OUTER)));
		row.setClickable(true);
		row.setFocusable(true);
		RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		lp.topMargin = dp((int) Expressive.GAP);
		row.setLayoutParams(lp);

		ImageView handle = new ImageView(palette);
		handle.setImageResource(R.drawable.drag_handle);
		handle.setImageTintList(ColorStateList.valueOf(textSecondary));
		handle.setPadding(dp(12), dp(12), dp(12), dp(12));
		row.addView(handle, new LinearLayout.LayoutParams(dp(48), dp(48)));

		FrameLayout disc = new FrameLayout(palette);
		GradientDrawable d = new GradientDrawable();
		d.setShape(GradientDrawable.OVAL);
		d.setColor(pageColour());
		disc.setBackground(d);
		ImageView icon = new ImageView(palette);
		icon.setImageTintList(ColorStateList.valueOf((pageColour() == accent) ? onAccent : 0xFFFFFFFF));
		disc.addView(icon, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
		LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(36), dp(36));
		dlp.setMarginStart(dp(2));
		row.addView(disc, dlp);

		LinearLayout texts = new LinearLayout(palette);
		texts.setOrientation(LinearLayout.VERTICAL);
		texts.setPadding(dp(12), 0, dp(8), 0);
		TextView name = text(0, 15, textPrimary, true);
		name.setMaxLines(2);
		TextView sub = text(0, 12.5f, textSecondary, false);
		sub.setMaxLines(2);
		texts.addView(name);
		texts.addView(sub);
		row.addView(texts, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));

		TextView under = optionButton();
		LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(WRAP_CONTENT, dp(36));
		ulp.topMargin = dp(6);
		texts.addView(under, ulp);
		TextView option = optionButton();
		LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(WRAP_CONTENT, dp(40));
		olp.setMarginEnd(dp(10));
		row.addView(option, olp);

		SwitchCompat toggle = new SwitchCompat(palette);
		SwitchStyle.apply(toggle, palette);
		row.addView(toggle, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));

		ImageView more = new ImageView(palette);
		more.setImageResource(R.drawable.more);
		more.setImageTintList(ColorStateList.valueOf(textSecondary));
		more.setPadding(dp(10), dp(10), dp(10), dp(10));
		more.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), null, null));
		more.setClickable(true);
		more.setFocusable(true);
		more.setContentDescription(getString(R.string.row_options));
		row.addView(more, new LinearLayout.LayoutParams(dp(44), dp(44)));

		Holder h = new Holder(row, icon, name, sub, toggle, texts);
		h.option = option;
		h.optionUnder = under;
		View.OnClickListener change = v -> {
			int i = h.getBindingAdapterPosition() - 1;
			if ((i >= 0) && (i < rows.size())) onOption(rows.get(i));
		};
		option.setOnClickListener(change);
		under.setOnClickListener(change);
		// The handle and the icon pick a row up at once (the rest of the row scrolls the list, or
		// picks the row up after a hold).
		View.OnTouchListener grab = (v, e) -> {
			if ((e.getActionMasked() == MotionEvent.ACTION_DOWN) && (dragHelper != null)) {
				if (list != null) list.getParent().requestDisallowInterceptTouchEvent(true);
				dragHelper.startDrag(h);
				return true;
			}
			return false;
		};
		handle.setOnTouchListener(grab);
		disc.setOnTouchListener(grab);
		View.OnClickListener options = v -> {
			int i = h.getBindingAdapterPosition() - 1;
			if ((i >= 0) && (i < rows.size())) showRowMenu(rows.get(i));
		};
		row.setOnClickListener(options);
		more.setOnClickListener(options);
		return h;
	}

	/** The rows of options become groups, again when some are shown or hidden. */
	private static void joinRows(View v) {
		if (!(v instanceof LinearLayout l)) return;
		Expressive.join(l);
		// (Posted: nothing is changed from inside a layout. It changes nothing once all is as it should be.)
		l.addOnLayoutChangeListener((x, a, b, c, d, oa, ob, oc, od) -> {
			if ((d - b) != (od - ob)) l.post(() -> Expressive.join(l));
		});
	}

	/** Drags the rows (only) up and down; saved once dropped. */
	private final class DragCallback extends ItemTouchHelper.Callback {
		private boolean moved;
		/** Which way the row is being dragged: the list only scrolls along with it, never against. */
		private float lastDy;
		private int dragDir;

		@Override
		public void onChildDraw(@NonNull Canvas c, @NonNull RecyclerView rv,
														@NonNull RecyclerView.ViewHolder vh, float dX, float dY, int state,
														boolean active) {
			if ((state == ItemTouchHelper.ACTION_STATE_DRAG) && active) {
				if (Math.abs(dY - lastDy) > dp(2)) {
					dragDir = (dY > lastDy) ? 1 : -1;
					lastDy = dY;
				}
			}
			super.onChildDraw(c, rv, vh, dX, dY, state, active);
		}

		@Override
		public int interpolateOutOfBoundsScroll(@NonNull RecyclerView rv, int viewSize,
																						int viewSizeOutOfBounds, int totalSize,
																						long msSinceStartScroll) {
			// Under the see-through tool bar a row counts as out of bounds already: without this the
			// list scrolled up while a row was dragged down from near the top.
			if (Integer.signum(viewSizeOutOfBounds) != dragDir) return 0;
			// The list's padding is the room the bars take, a lot of it at the bottom (nav bar, control
			// panel, the floating buttons): a row counts as out of bounds as soon as it enters it, so
			// the list scrolled away under a row only just moved. Only the outer half of it scrolls.
			int slack = ((viewSizeOutOfBounds > 0) ? rv.getPaddingBottom() : rv.getPaddingTop()) / 2;
			int out = Math.abs(viewSizeOutOfBounds) - slack;
			if (out <= 0) return 0;
			return super.interpolateOutOfBoundsScroll(rv, viewSize,
					Integer.signum(viewSizeOutOfBounds) * out, totalSize, msSinceStartScroll);
		}

		/**
		 * Keeps the dragged row where the finger is after a swap: the default asks the layout
		 * manager to put it at the swapped row's place, measured from the list's top edge, which,
		 * with the tool bar's room as top padding here, could jump the list by that padding.
		 */
		@Override
		public void onMoved(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder vh, int fromPos,
												@NonNull RecyclerView.ViewHolder target, int toPos, int x, int y) {
			if (!(rv.getLayoutManager() instanceof LinearLayoutManager lm)) {
				super.onMoved(rv, vh, fromPos, target, toPos, x, y);
				return;
			}
			OrientationHelper h = OrientationHelper.createVerticalHelper(lm);
			int pad = h.getStartAfterPadding();
			if (fromPos > toPos) {
				lm.scrollToPositionWithOffset(toPos, h.getDecoratedStart(target.itemView) - pad);
			} else {
				lm.scrollToPositionWithOffset(toPos, h.getDecoratedEnd(target.itemView) -
						h.getDecoratedMeasurement(vh.itemView) - pad);
			}
		}

		@Override
		public int getMovementFlags(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder vh) {
			if (vh.getItemViewType() != TYPE_ITEM) return 0;
			return makeMovementFlags(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0);
		}

		@Override
		public boolean onMove(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder from,
													@NonNull RecyclerView.ViewHolder to) {
			if (to.getItemViewType() != TYPE_ITEM) return false;
			int f = from.getBindingAdapterPosition();
			int t = to.getBindingAdapterPosition();
			if ((f < 1) || (t < 1) || (f > rows.size()) || (t > rows.size())) return false;
			Collections.swap(rows, f - 1, t - 1);
			adapter.notifyItemMoved(f, t);
			moved = true;
			return true;
		}

		@Override
		public void onSwiped(@NonNull RecyclerView.ViewHolder vh, int direction) {
		}

		@Override
		public boolean isLongPressDragEnabled() {
			return true;
		}

		@Override
		public void onSelectedChanged(@Nullable RecyclerView.ViewHolder vh, int state) {
			super.onSelectedChanged(vh, state);
			if ((state == ItemTouchHelper.ACTION_STATE_DRAG) && (vh != null)) {
				lastDy = 0;
				dragDir = 0;
				vh.itemView.animate().scaleX(1.03f).scaleY(1.03f).setDuration(120).start();
				vh.itemView.setElevation(dp(6));
			}
		}

		@Override
		public void clearView(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder vh) {
			super.clearView(rv, vh);
			vh.itemView.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
			vh.itemView.setElevation(0);
			if (moved) {
				moved = false;
				List<String> keys = new ArrayList<>(rows.size());
				for (Row r : rows) keys.add(r.key);
				saveOrder(keys);
			}
		}
	}

	/**
	 * A row of options above the list: a title, a line under it and a switch on the right. The
	 * switch follows {@code get} (also after a Reset), and {@code enabled}, if given, greys the row
	 * out (and shows it off) while it is false.
	 */
	protected final void addSwitchRow(LinearLayout parent, @StringRes int title, @StringRes int sub,
																		java.util.function.BooleanSupplier get,
																		java.util.function.Consumer<Boolean> set,
																		@Nullable java.util.function.BooleanSupplier enabled) {
		LinearLayout row = new LinearLayout(palette);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setGravity(Gravity.CENTER_VERTICAL);
		row.setPadding(dp(16), dp(12), dp(12), dp(12));
		row.setBackground(pressable(rounded(tileFill, (int) Expressive.OUTER)));
		row.setClickable(true);
		row.setFocusable(true);
		View labels = head(row, row, title, sub, 0);
		SwitchCompat sw = new SwitchCompat(palette);
		SwitchStyle.apply(sw, palette);
		row.addView(sw);
		boolean[] syncing = {false};
		sw.setOnCheckedChangeListener((b, on) -> {
			if (!syncing[0]) set.accept(on);
			for (Runnable r : syncers) r.run();
		});
		row.setOnClickListener(v -> {
			if ((enabled == null) || enabled.getAsBoolean()) sw.toggle();
		});
		syncers.add(() -> {
			boolean on = get.getAsBoolean();
			boolean usable = (enabled == null) || enabled.getAsBoolean();
			syncing[0] = true;
			sw.setChecked(on && usable);
			syncing[0] = false;
			sw.setEnabled(usable);
			labels.setAlpha(usable ? 1f : 0.45f);
		});
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		lp.topMargin = dp(10);
		parent.addView(row, lp);
	}

	/**
	 * A slider row above the list: the title and the value ("1.00×") over a seek bar in the control
	 * panel's own style, from {@code min} to {@code max} in steps of {@code step}.
	 */
	protected final void addSliderRow(LinearLayout parent, @StringRes int title, int min, int max,
																		float step, java.util.function.DoubleSupplier get,
																		java.util.function.DoubleConsumer set) {
		LinearLayout row = new LinearLayout(palette);
		row.setOrientation(LinearLayout.VERTICAL);
		row.setPadding(dp(16), dp(12), dp(16), dp(6));
		row.setBackground(rounded(tileFill, (int) Expressive.OUTER));
		LinearLayout top = new LinearLayout(palette);
		top.setOrientation(LinearLayout.HORIZONTAL);
		top.setGravity(Gravity.CENTER_VERTICAL);
		head(top, row, title, 0, 0);
		TextView value = text(0, 14, textSecondary, true);
		top.addView(value);
		row.addView(top);
		SeekBar bar = newSeekBar();
		bar.setMax(max - min);
		bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
			@Override
			public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
				float v = (min + progress) * step;
				value.setText(String.format(java.util.Locale.getDefault(), "%.2f×", v));
				if (fromUser) set.accept(v);
			}

			@Override
			public void onStartTrackingTouch(SeekBar s) {
			}

			@Override
			public void onStopTrackingTouch(SeekBar s) {
			}
		});
		row.addView(bar, new LinearLayout.LayoutParams(MATCH_PARENT, dp(36)));
		syncers.add(() -> {
			int progress = Math.max(0, Math.min(max - min, Math.round((float) get.getAsDouble() / step) - min));
			if (bar.getProgress() != progress) bar.setProgress(progress);
			else value.setText(String.format(java.util.Locale.getDefault(), "%.2f×", (min + progress) * step));
		});
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		lp.topMargin = dp(10);
		parent.addView(row, lp);
	}

	/** A seek bar in the style of the control panel's (same track thickness, thumb and colours). */
	protected final SeekBar newSeekBar() {
		Context ctx = requireContext();
		TypedValue tv = new TypedValue();
		SeekBar bar;
		if (ctx.getTheme().resolveAttribute(R.attr.appSeekBarStyle, tv, true) && (tv.resourceId != 0)) {
			bar = new SeekBar(ctx, null, 0, tv.resourceId);
		} else {
			bar = new SeekBar(ctx);
		}
		// The thumb is drawn centred on the track's ends: with no padding half of it was cut off at
		// the lowest and the highest value. A thumb's radius of room on each side keeps it whole.
		bar.setPadding(dp(12), 0, dp(12), 0);
		me.aap.fermata.ui.view.Glass.knob(bar);
		return bar;
	}

	// ---- Helpers for the pages ----

	protected final void section(LinearLayout content, @StringRes int title) {
		TextView t = text(title, 13, accent, true);
		me.aap.fermata.ui.view.Expressive.heading(t);
		t.setPadding(dp(4), dp(20), 0, dp(6));
		content.addView(t);
	}

	protected final TextView text(@StringRes int res, float sp, int color, boolean bold) {
		TextView t = new TextView(palette);
		if (res != 0) t.setText(res);
		t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
		t.setTextColor(color);
		if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
		return t;
	}

	/** A rounded fill with a ripple over it when pressed. */
	protected final RippleDrawable pressable(GradientDrawable fill) {
		GradientDrawable mask = new GradientDrawable();
		mask.setColor(0xFF000000);
		mask.setCornerRadius(fill.getCornerRadius());
		return new RippleDrawable(ColorStateList.valueOf(ripple), fill, mask);
	}

	protected final GradientDrawable rounded(int color, int radiusDp) {
		// The tiles follow the UI style (the glass tile with glass on), gliding as it changes.
		if (color == tileFill) {
			return me.aap.fermata.ui.view.Glass.tile(tileFill, dp(radiusDp),
					androidx.core.graphics.ColorUtils.calculateLuminance(textPrimary | 0xFF000000) < 0.5, false, accent,
					density);
		}
		GradientDrawable d = new GradientDrawable();
		d.setColor(color);
		d.setCornerRadius(dp(radiusDp));
		return d;
	}

	protected final int paletteColor(int attr) {
		TypedValue tv = new TypedValue();
		palette.getTheme().resolveAttribute(attr, tv, true);
		return tv.data;
	}

	protected final int dp(int v) {
		return Math.round(v * density);
	}

	// ---- Rows shared by the option pages (Power, Home) ----

	/** The colour of the category this page is in: its icons are drawn in it. */
	protected final int pageColour() {
		int c = SettingsLook.colour(settingsEntryTitle());
		return (c != 0) ? c : accent;
	}

	/**
	 * What every row starts with: its picture, its title and its description, which stays behind an (i) until asked for (see
	 * {@link SettingsLook#info}). The search finds the row again by its title ({@link SettingsJump}).
	 *
	 * @param line what the picture and the texts go into, side by side
	 * @param row  the whole row (the same view, or the one {@code line} is the first line of)
	 * @return the texts
	 */
	protected final View head(LinearLayout line, View row, @StringRes int title, @StringRes int sub, @DrawableRes int icon) {
		return SettingsLook.head(palette, line, row, title, sub, icon, pageColour(), textPrimary, textSecondary);
	}

	// ---- A setting picked in the search ----

	/** The row a search result points at is scrolled to and lit up, once the page is laid out. */
	private void showPicked() {
		RecyclerView rv = list;
		if (rv == null) return;
		rv.postDelayed(() -> showPicked(rv, SettingsJump.take(), 0), 60);
	}

	private void showPicked(RecyclerView rv, @Nullable SettingsJump.Target t, int tries) {
		View h = header;
		if ((t == null) || (rv != list) || (h == null)) return;
		if (!h.isLaidOut() || (h.getHeight() == 0) || (h.getParent() != rv)) {
			if (tries < 12) rv.postDelayed(() -> showPicked(rv, t, tries + 1), 60);
			return;
		}
		View row = findRow(h, t.title(), true);
		if (row == null) {
			row = findRow(h, t.title(), false);
			if (row == null) return;
			if (tries < 12) {
				unhide(row);
				rv.postDelayed(() -> showPicked(rv, t, 12), 60);
			}
			return;
		}
		android.graphics.Rect r = new android.graphics.Rect();
		row.getDrawingRect(r);
		((ViewGroup) h).offsetDescendantRectToMyCoords(row, r);
		int room = rv.getHeight() - rv.getPaddingTop() - rv.getPaddingBottom();
		if (rv.getLayoutManager() instanceof LinearLayoutManager lm) {
			lm.scrollToPositionWithOffset(0, Math.min(0, room / 4 - r.top));
		}
		SettingsJump.flash(row);
	}

	/** The row with this title under {@code v}; {@code shown} leaves out the ones on a part of the page not showing. */
	@Nullable
	private static View findRow(View v, int title, boolean shown) {
		if (shown && (v.getVisibility() != View.VISIBLE)) return null;
		if (Integer.valueOf(title).equals(v.getTag(R.id.settings_title_tag))) return v;
		if (v instanceof ViewGroup g) {
			for (int i = 0, n = g.getChildCount(); i < n; i++) {
				View f = findRow(g.getChildAt(i), title, shown);
				if (f != null) return f;
			}
		}
		return null;
	}

	/** A row picked in the search is on a part of the page that is folded away: opens it. A page with tabs switches to the row's. */
	protected void unhide(View row) {
		for (View v = row; (v != null) && (v != header); v = (v.getParent() instanceof View p) ? p : null) v.setVisibility(View.VISIBLE);
	}

	/** A slider with its title, a line under it and the value on the right, from {@code min} to {@code max}. */
	protected final void addValueSliderRow(LinearLayout parent, @StringRes int title, @StringRes int sub, int min,
																 int max, java.util.function.IntSupplier get, java.util.function.IntConsumer set,
																 java.util.function.IntFunction<String> format,
																 @Nullable java.util.function.BooleanSupplier enabled) {
		LinearLayout row = new LinearLayout(palette);
		row.setOrientation(LinearLayout.VERTICAL);
		row.setPadding(dp(16), dp(12), dp(16), dp(6));
		row.setBackground(rounded(tileFill, (int) Expressive.OUTER));
		LinearLayout top = new LinearLayout(palette);
		top.setOrientation(LinearLayout.HORIZONTAL);
		top.setGravity(Gravity.CENTER_VERTICAL);
		head(top, row, title, sub, 0);
		TextView value = text(0, 14, textSecondary, true);
		top.addView(value);
		row.addView(top);
		SeekBar bar = newSeekBar();
		bar.setMax(max - min);
		bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
			@Override
			public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
				value.setText(format.apply(min + progress));
				if (fromUser) {
					set.accept(min + progress);
					for (Runnable r : syncers) r.run();
				}
			}

			@Override
			public void onStartTrackingTouch(SeekBar s) {
			}

			@Override
			public void onStopTrackingTouch(SeekBar s) {
			}
		});
		row.addView(bar, new LinearLayout.LayoutParams(MATCH_PARENT, dp(36)));
		syncers.add(() -> {
			boolean usable = (enabled == null) || enabled.getAsBoolean();
			int progress = Math.max(0, Math.min(max - min, get.getAsInt() - min));
			if (bar.getProgress() != progress) bar.setProgress(progress);
			else value.setText(format.apply(min + progress));
			bar.setEnabled(usable);
			row.setAlpha(usable ? 1f : 0.45f);
		});
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		lp.topMargin = dp(10);
		parent.addView(row, lp);
	}

	/** A title and a line under it over a row of options, the picked one filled with the accent. */
	protected final void addChoiceRow(LinearLayout parent, @StringRes int title, @StringRes int sub, int[] labels,
														java.util.function.IntSupplier get, java.util.function.IntConsumer set) {
		addChoiceRow(parent, title, sub, labels, get, set, null);
	}

	/** As above; {@code enabled}, if given, greys the row out (and ignores taps) while it is false. */
	protected final void addChoiceRow(LinearLayout parent, @StringRes int title, @StringRes int sub, int[] labels,
														java.util.function.IntSupplier get, java.util.function.IntConsumer set,
														@Nullable java.util.function.BooleanSupplier enabled) {
		LinearLayout row = new LinearLayout(palette);
		row.setOrientation(LinearLayout.VERTICAL);
		row.setPadding(dp(16), dp(12), dp(16), dp(14));
		row.setBackground(rounded(tileFill, (int) Expressive.OUTER));
		LinearLayout top = new LinearLayout(palette);
		top.setOrientation(LinearLayout.HORIZONTAL);
		top.setGravity(Gravity.CENTER_VERTICAL);
		top.setPadding(0, 0, 0, dp(10));
		head(top, row, title, sub, 0);
		row.addView(top);
		LinearLayout chips = new LinearLayout(palette);
		chips.setOrientation(LinearLayout.HORIZONTAL);
		TextView[] views = new TextView[labels.length];
		Runnable refresh = () -> {
			int sel = get.getAsInt();
			for (int i = 0; i < views.length; i++) {
				boolean on = i == sel;
				views[i].setTextColor(on ? onAccent : textPrimary);
				fillColor((GradientDrawable) views[i].getTag(R.id.settings_row_tag), on ? accent : 0x1F808080);
				Expressive.segment(views[i], i, views.length, on, true);
			}
		};
		for (int i = 0; i < labels.length; i++) {
			int fi = i;
			TextView t = text(labels[i], 13.5f, textPrimary, true);
			t.setGravity(Gravity.CENTER);
			t.setSingleLine(true);
			t.setPadding(dp(6), dp(10), dp(6), dp(10));
			GradientDrawable fill = rounded(0x1F808080, 14);
			t.setTag(R.id.settings_row_tag, fill);
			t.setBackground(pressable(fill));
			t.setClickable(true);
			t.setFocusable(true);
			t.setOnClickListener(v -> {
				if ((enabled != null) && !enabled.getAsBoolean()) return;
				set.accept(fi);
				for (Runnable r : syncers) r.run();
			});
			views[i] = t;
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f);
			if (i > 0) lp.setMarginStart(dp(2));
			chips.addView(t, lp);
		}
		row.addView(chips);
		syncers.add(refresh);
		if (enabled != null) syncers.add(() -> row.setAlpha(enabled.getAsBoolean() ? 1f : 0.45f));
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		lp.topMargin = dp(10);
		parent.addView(row, lp);
	}

	/** A row that does something when tapped: an icon, a title with a line under it, and a chevron. */
	protected final void addActionRow(LinearLayout parent, @StringRes int title, @StringRes int sub, @DrawableRes int icon,
														Runnable click) {
		LinearLayout row = new LinearLayout(palette);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setGravity(Gravity.CENTER_VERTICAL);
		row.setPadding(dp(16), dp(12), dp(12), dp(12));
		row.setBackground(pressable(rounded(tileFill, (int) Expressive.OUTER)));
		row.setClickable(true);
		row.setFocusable(true);
		head(row, row, title, sub, icon);
		ImageView chevron = new ImageView(palette);
		chevron.setImageResource(me.aap.utils.R.drawable.chevron_right);
		chevron.setImageTintList(ColorStateList.valueOf(textSecondary));
		row.addView(chevron, new LinearLayout.LayoutParams(dp(24), dp(24)));
		row.setOnClickListener(v -> click.run());
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		lp.topMargin = dp(10);
		parent.addView(row, lp);
	}
}
