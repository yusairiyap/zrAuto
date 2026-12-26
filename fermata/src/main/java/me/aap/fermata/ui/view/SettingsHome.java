package me.aap.fermata.ui.view;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityDelegate;

/**
 * The settings' main screen: a search box and a grid of tiles, a picture and a name each, as many across as fit. What is on it
 * is what {@link SettingsNav} lists (a wide window has the same entries as the list beside every page instead).
 */
@SuppressLint("ViewConstructor")
public final class SettingsHome extends RecyclerView {
	private static final int SEARCH = 0;
	private static final int TILE = 1;
	/** The least a tile is wide, dp. */
	private static final int TILE_DP = 148;
	private final MainActivityDelegate a;
	private final SettingsStyle.Colors colors;
	private final GridLayoutManager grid;

	public SettingsHome(@NonNull Context ctx, @NonNull MainActivityDelegate a) {
		super(ctx);
		this.a = a;
		colors = new SettingsStyle.Colors(ctx);
		grid = new GridLayoutManager(ctx, 2);
		grid.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
			@Override
			public int getSpanSize(int position) {
				return (position == 0) ? grid.getSpanCount() : 1;
			}
		});
		setLayoutManager(grid);
		setClipToPadding(false);
		int side = colors.dp(10);
		setPadding(side, colors.dp(4), side, colors.dp(12));
		setAdapter(new Tiles());
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		int w = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
		int across = Math.max(2, Math.min(6, w / colors.dp(TILE_DP)));
		// Before the grid is measured, so it is laid out once, at the right count.
		if (across != grid.getSpanCount()) grid.setSpanCount(across);
		super.onMeasure(widthSpec, heightSpec);
	}

	/**
	 * The bars' room comes as padding once they are laid out: by then the search box is above it, and the list would hold on to
	 * the first tile instead. At its top it stays at its top.
	 */
	@Override
	public void setPadding(int left, int top, int right, int bottom) {
		boolean atTop = (grid != null) && !canScrollVertically(-1);
		super.setPadding(left, top, right, bottom);
		if (atTop) scrollToPosition(0);
	}

	/** The entries changed, or this is shown again. */
	@SuppressLint("NotifyDataSetChanged")
	public void refresh() {
		if (getAdapter() != null) getAdapter().notifyDataSetChanged();
	}

	private static final class Holder extends RecyclerView.ViewHolder {
		final ImageView icon;
		final ImageView shade;
		final TextView title;
		final TextView sub;

		Holder(View v, ImageView icon, ImageView shade, TextView title, TextView sub) {
			super(v);
			this.icon = icon;
			this.shade = shade;
			this.title = title;
			this.sub = sub;
		}
	}

	private final class Tiles extends RecyclerView.Adapter<Holder> {

		@Override
		public int getItemViewType(int position) {
			return (position == 0) ? SEARCH : TILE;
		}

		@Override
		public int getItemCount() {
			return SettingsNav.entries().size() + 1;
		}

		@NonNull
		@Override
		public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
			return (viewType == SEARCH) ? new Holder(searchBox(), null, null, null, null) : tile();
		}

		@Override
		public void onBindViewHolder(@NonNull Holder h, int position) {
			List<SettingsNav.Entry> es = SettingsNav.entries();
			if ((h.icon == null) || (position < 1) || (position > es.size())) return;
			SettingsNav.Entry e = es.get(position - 1);
			h.title.setText(e.title);
			SettingsSummary.show(h.sub, a, e);
			SettingsLook.badge(h.icon, e.icon, e.colour, true);
			// The same picture again, large and faint, running off the corner.
			h.shade.setImageResource(e.icon);
			h.shade.setImageTintList(ColorStateList.valueOf(e.colour));
			GradientDrawable fill = colors.tile(20, false);
			h.itemView.setBackground(colors.pressable(fill));
			Expressive.press(h.itemView);
			h.itemView.setOnClickListener(v -> SettingsSplit.click(a, e));
		}
	}

	private TextView words(float sp, int color, boolean bold) {
		TextView t = new TextView(getContext());
		t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
		t.setTextColor(color);
		if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
		return t;
	}

	private Holder tile() {
		Context ctx = getContext();
		android.widget.FrameLayout box = new android.widget.FrameLayout(ctx);
		box.setClickable(true);
		box.setFocusable(true);
		box.setClipToOutline(true);
		float r = colors.dp(20);
		box.setOutlineProvider(new android.view.ViewOutlineProvider() {
			@Override
			public void getOutline(View v, android.graphics.Outline o) {
				o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r);
			}
		});
		ImageView shade = new ImageView(ctx);
		shade.setAlpha(0.13f);
		android.widget.FrameLayout.LayoutParams sp = new android.widget.FrameLayout.LayoutParams(colors.dp(96), colors.dp(96),
				Gravity.BOTTOM | Gravity.END);
		sp.setMargins(0, 0, -colors.dp(18), -colors.dp(18));
		sp.setMarginEnd(-colors.dp(18));
		box.addView(shade, sp);
		LinearLayout col = new LinearLayout(ctx);
		col.setOrientation(LinearLayout.VERTICAL);
		col.setPadding(colors.dp(14), colors.dp(14), colors.dp(14), colors.dp(14));
		ImageView icon = new ImageView(ctx);
		col.addView(icon, new LinearLayout.LayoutParams(colors.dp(44), colors.dp(44)));
		TextView title = words(15.5f, colors.textPrimary, true);
		title.setMaxLines(2);
		title.setEllipsize(android.text.TextUtils.TruncateAt.END);
		LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		tp.topMargin = colors.dp(12);
		col.addView(title, tp);
		TextView sub = words(12.5f, colors.textSecondary, false);
		sub.setMaxLines(2);
		sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
		LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		bp.topMargin = colors.dp(2);
		col.addView(sub, bp);
		box.addView(col, new android.widget.FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		GridLayoutManager.LayoutParams lp = new GridLayoutManager.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		int m = colors.dp(5);
		lp.setMargins(m, m, m, m);
		box.setLayoutParams(lp);
		return new Holder(box, icon, shade, title, sub);
	}

	/** Looks like the box on the search page, which a tap opens with the cursor already in it. */
	private View searchBox() {
		Context ctx = getContext();
		LinearLayout box = new LinearLayout(ctx);
		box.setOrientation(LinearLayout.HORIZONTAL);
		box.setGravity(Gravity.CENTER_VERTICAL);
		box.setPadding(colors.dp(18), 0, colors.dp(18), 0);
		box.setBackground(colors.pressable(colors.tile(26, false)));
		box.setClickable(true);
		box.setFocusable(true);
		ImageView icon = new ImageView(ctx);
		icon.setImageResource(R.drawable.search);
		icon.setImageTintList(ColorStateList.valueOf(colors.accent));
		box.addView(icon, new LinearLayout.LayoutParams(colors.dp(22), colors.dp(22)));
		TextView t = words(16, colors.textSecondary, false);
		t.setText(R.string.settings_search);
		t.setPadding(colors.dp(14), 0, 0, 0);
		box.addView(t);
		box.setOnClickListener(v -> a.showFragment(R.id.search_settings_fragment));
		GridLayoutManager.LayoutParams lp = new GridLayoutManager.LayoutParams(MATCH_PARENT, colors.dp(52));
		int m = colors.dp(5);
		lp.setMargins(m, m, m, colors.dp(8));
		box.setLayoutParams(lp);
		return box;
	}
}
