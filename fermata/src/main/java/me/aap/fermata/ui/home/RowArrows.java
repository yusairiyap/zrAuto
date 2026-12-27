package me.aap.fermata.ui.home;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import me.aap.fermata.R;

/**
 * Holds a row that scrolls sideways (covers, chips) with a small round button over each end that has more: a tap glides
 * most of a card's width on. They come and go with what there is to scroll to, so the user sees that there is more.
 */
@SuppressLint("ViewConstructor")
public final class RowArrows extends FrameLayout {
	private static final int SIZE = 30;
	private static final long GLIDE_MS = 520;
	private final View row;
	private final ImageView left;
	private final ImageView right;
	private boolean on = true;
	@Nullable
	private ValueAnimator glide;

	public RowArrows(Context ctx, View row) {
		super(ctx);
		this.row = row;
		addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
		left = button(ctx, true);
		right = button(ctx, false);
		if (row instanceof RecyclerView rv) {
			rv.addOnScrollListener(new RecyclerView.OnScrollListener() {
				@Override
				public void onScrolled(@NonNull RecyclerView v, int dx, int dy) {
					sync();
				}
			});
		} else {
			row.setOnScrollChangeListener((v, x, y, ox, oy) -> sync());
		}
		// What there is to scroll to is known once the row is laid out; the buttons change after that, never during it.
		row.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> post(sync));
		setTone(true, 0xFF000000);
	}

	private final Runnable sync = this::sync;

	private ImageView button(Context ctx, boolean back) {
		ImageView b = new ImageView(ctx);
		b.setImageResource(me.aap.utils.R.drawable.chevron_right);
		b.setRotation(back ? 180f : 0f);
		int pad = HomeUi.dp(ctx, 6);
		b.setPadding(pad, pad, pad, pad);
		b.setContentDescription(ctx.getString(back ? R.string.home_row_back : R.string.home_row_more));
		b.setElevation(HomeUi.dp(ctx, 2));
		b.setFocusable(true);
		b.setOnClickListener(v -> go(back ? -1 : 1));
		b.setAlpha(0f);
		b.setVisibility(INVISIBLE);
		LayoutParams lp = new LayoutParams(HomeUi.dp(ctx, SIZE), HomeUi.dp(ctx, SIZE), Gravity.CENTER_VERTICAL | (back ? Gravity.LEFT : Gravity.RIGHT));
		addView(b, lp);
		return b;
	}

	/** The colours for a light or a dark card. */
	public void setTone(boolean light, int icon) {
		for (ImageView b : new ImageView[]{left, right}) {
			b.setImageTintList(ColorStateList.valueOf(icon));
			b.setBackground(HomeUi.pressable(light ? 0x33000000 : 0x44FFFFFF, light ? 0xF2FFFFFF : 0xE62A2C36, HomeUi.dp(getContext(), SIZE) / 2f));
		}
	}

	/** The buttons at the height of the covers' middle, {@code dy} px above that of the row (their names are under them). */
	public void setLift(int dy) {
		left.setTranslationY(-dy);
		right.setTranslationY(-dy);
	}

	/** Off for a list, which scrolls up and down. */
	public void setOn(boolean on) {
		if (this.on == on) return;
		this.on = on;
		post(sync);
	}

	private void sync() {
		show(left, on && row.canScrollHorizontally(-1));
		show(right, on && row.canScrollHorizontally(1));
	}

	private void show(ImageView b, boolean show) {
		if ((b.getTag() != null) == show) return;
		b.setTag(show ? Boolean.TRUE : null);
		b.animate().cancel();
		if (show) b.setVisibility(VISIBLE);
		b.animate().alpha(show ? 1f : 0f).setDuration(180).withEndAction(() -> {
			if (b.getTag() == null) b.setVisibility(INVISIBLE);
		}).start();
	}

	private void go(int dir) {
		int by = Math.round(row.getWidth() * 0.8f) * dir;
		PathInterpolator ease = new PathInterpolator(0.3f, 0f, 0.1f, 1f);
		if (row instanceof RecyclerView rv) {
			rv.smoothScrollBy(by, 0, ease, (int) GLIDE_MS);
			return;
		}
		if (glide != null) glide.cancel();
		ValueAnimator a = ValueAnimator.ofInt(row.getScrollX(), row.getScrollX() + by);
		a.setDuration(GLIDE_MS);
		a.setInterpolator(ease);
		a.addUpdateListener(v -> row.scrollTo((int) v.getAnimatedValue(), 0));
		glide = a;
		a.start();
	}
}
