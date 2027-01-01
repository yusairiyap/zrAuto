package me.aap.fermata.ui.view;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.StateListAnimator;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.view.animation.OvershootInterpolator;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import me.aap.fermata.R;
import me.aap.fermata.addon.power.PowerSaver;
import me.aap.fermata.ui.activity.MainActivityDelegate;

/**
 * What the app takes from Material 3 Expressive: rows joined into groups, shapes that change with what they stand for, and
 * springs. Shapes and motion only: colours and glass stay {@link Glass}'s and the palettes'. See docs/notes/glass-and-ui.md.
 */
public final class Expressive {
	/** The corners of a group's ends and of the joints inside it, and the gap between its rows, in dp. */
	public static final float OUTER = 22f;
	public static final float INNER = 6f;
	public static final float GAP = 3f;
	private static final int SPRING_MS = 380;
	/** Lets go with a little bounce. */
	public static final TimeInterpolator SPRING = new OvershootInterpolator(1.8f);

	private Expressive() {
	}

	/** Whether nothing should move for as long as it shows (it costs the car's video link and the battery). */
	static boolean isStill(View v) {
		MainActivityDelegate a = MainActivityDelegate.getActivityDelegate(v.getContext()).peek();
		return ((a != null) && a.isCarActivity()) || PowerSaver.get().isActive();
	}

	/** {@code v} gives in while pressed and springs back. */
	public static void press(View v) {
		press(v, 0.97f);
	}

	public static void press(View v, float to) {
		StateListAnimator l = new StateListAnimator();
		l.addState(new int[]{android.R.attr.state_pressed, android.R.attr.state_enabled}, scale(v, to, 110, null));
		l.addState(new int[0], scale(v, 1f, SPRING_MS, SPRING));
		v.setStateListAnimator(l);
	}

	private static AnimatorSet scale(View v, float to, int ms, @Nullable TimeInterpolator i) {
		AnimatorSet s = new AnimatorSet();
		s.playTogether(ObjectAnimator.ofFloat(v, View.SCALE_X, to), ObjectAnimator.ofFloat(v, View.SCALE_Y, to));
		s.setDuration(ms);
		if (i != null) s.setInterpolator(i);
		return s;
	}

	/**
	 * One button of a connected row of {@code count}: round at the row's ends, nearly square where it meets the next one, and a
	 * pill of its own while it is the picked one. {@code v}'s background is a ripple over a fill ({@link SettingsStyle.Colors#pressable}).
	 */
	public static void segment(View v, int index, int count, boolean picked, boolean animate) {
		if (!(v.getBackground() instanceof RippleDrawable r) || (r.getNumberOfLayers() == 0)) return;
		float d = v.getResources().getDisplayMetrics().density;
		float full = 22 * d;
		float left = (picked || (index == 0)) ? full : INNER * d;
		float right = (picked || (index == count - 1)) ? full : INNER * d;
		float[] was = (v.getTag(R.id.expressive_shape) instanceof float[] f) ? f : null;
		float[] to = {left, right};
		if ((was != null) && (was[0] == left) && (was[1] == right)) return;
		v.setTag(R.id.expressive_shape, to);
		if ((was == null) || !animate || !v.isShown()) {
			corners(r, left, right);
			return;
		}
		ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
		a.setDuration(220);
		a.addUpdateListener(va -> {
			if (v.getTag(R.id.expressive_shape) != to) {
				a.cancel();
				return;
			}
			float f = (float) va.getAnimatedValue();
			corners(r, was[0] + (left - was[0]) * f, was[1] + (right - was[1]) * f);
		});
		a.start();
	}

	private static void corners(RippleDrawable r, float left, float right) {
		float[] radii = {left, left, right, right, right, right, left, left};
		for (int i = 0; i < r.getNumberOfLayers(); i++) {
			if (r.getDrawable(i) instanceof GradientDrawable g) g.setCornerRadii(radii);
		}
	}

	/** The look of a heading over a group of rows. */
	public static void heading(android.widget.TextView t) {
		t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15);
		t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
		t.setLetterSpacing(0f);
	}

	// ---- Play buttons ----

	/**
	 * A play button's fill: a circle while nothing plays, a rounded square while something does. Made of plain shapes, so the
	 * album art's colour reaches them ({@link ArtAccent}).
	 */
	public static final class PlayShape {
		private static final float SQUARE = 0.30f;
		private final View view;
		private final GradientDrawable fill = new GradientDrawable();
		private final GradientDrawable mask = new GradientDrawable();
		private float size;
		/** The corner's radius as a part of the side: 0.5 is a circle. */
		private float corner = 0.5f;
		private boolean playing;
		@Nullable
		private ValueAnimator anim;

		/** Gives {@code v}, {@code sizePx} wide and high, the fill in {@code color} (0 leaves it to {@link #setColor}) under a ripple. */
		public PlayShape(View v, int color, int ripple, float sizePx) {
			view = v;
			fill.setColor(color);
			mask.setColor(0xFFFFFFFF);
			setSize(sizePx);
			v.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), fill, mask));
		}

		public void setSize(float px) {
			if (size == px) return;
			size = px;
			set(corner);
		}

		public void setPlaying(boolean on, boolean animate) {
			if (on == playing) return;
			playing = on;
			if (anim != null) anim.cancel();
			float to = on ? SQUARE : 0.5f;
			if (!animate || !view.isShown()) {
				set(to);
				return;
			}
			anim = ValueAnimator.ofFloat(corner, to);
			anim.setDuration(SPRING_MS);
			anim.setInterpolator(SPRING);
			anim.addUpdateListener(a -> set((float) a.getAnimatedValue()));
			anim.start();
		}

		private void set(float c) {
			corner = Math.max(0.1f, Math.min(0.5f, c));
			fill.setCornerRadius(corner * size);
			mask.setCornerRadius(corner * size);
			// Its shadow.
			view.invalidateOutline();
		}
	}

	// ---- Rows joined into groups ----

	/** Whether {@code v} is a row with a settings tile behind it. */
	private static boolean isRow(@Nullable View v) {
		return (v != null) && (v.getVisibility() == View.VISIBLE) && Glass.isTile(Glass.tileOf(v.getBackground()));
	}

	private static void shape(View v, boolean first, boolean last) {
		float d = v.getResources().getDisplayMetrics().density;
		Glass.corners(v.getBackground(), (first ? OUTER : INNER) * d, (last ? OUTER : INNER) * d);
	}

	/**
	 * The rows in {@code l} (and in the columns inside it) that follow each other become one group: close together, round at the
	 * group's ends. Changes only what is not so yet, so it may be called whenever something was shown or hidden, but never from
	 * inside a layout callback (post it).
	 */
	public static void join(LinearLayout l) {
		if (l.getOrientation() != LinearLayout.VERTICAL) return;
		int gap = Math.round(GAP * l.getResources().getDisplayMetrics().density);
		View before = null;
		for (int i = 0, n = l.getChildCount(); i < n; i++) {
			View v = l.getChildAt(i);
			if (v.getVisibility() != View.VISIBLE) continue;
			boolean row = isRow(v);
			if (!row && (v instanceof LinearLayout c)) join(c);
			boolean joined = row && isRow(before);
			if (row) {
				shape(v, !joined, !isRow(next(l, i)));
				if (v.getLayoutParams() instanceof LinearLayout.LayoutParams lp) {
					// Its own distance, for when it is a group's first again.
					Integer own = (v.getTag(R.id.expressive_margin) instanceof Integer m) ? m : null;
					if (own == null) v.setTag(R.id.expressive_margin, own = lp.topMargin);
					int top = joined ? gap : own;
					if (lp.topMargin != top) {
						lp.topMargin = top;
						v.setLayoutParams(lp);
					}
				}
			}
			before = v;
		}
	}

	@Nullable
	private static View next(LinearLayout l, int i) {
		for (int n = l.getChildCount(); ++i < n; ) {
			if (l.getChildAt(i).getVisibility() == View.VISIBLE) return l.getChildAt(i);
		}
		return null;
	}

	/** Shapes the rows of a list as {@link #join} does: neighbours of the same kind are one group. */
	public static final class JoinedRows extends RecyclerView.ItemDecoration {
		@Override
		public void onDraw(@NonNull Canvas c, @NonNull RecyclerView rv, @NonNull RecyclerView.State state) {
			RecyclerView.Adapter<?> a = rv.getAdapter();
			if (a == null) return;
			int n = a.getItemCount();
			for (int i = 0, k = rv.getChildCount(); i < k; i++) {
				View v = rv.getChildAt(i);
				int at = rv.getChildAdapterPosition(v);
				if ((at < 0) || (at >= n) || !isRow(v)) continue;
				// One that is dragged is on its own.
				boolean alone = v.getElevation() > 0f;
				shape(v, alone || !joins(rv, a, at, -1, n), alone || !joins(rv, a, at, 1, n));
			}
		}

		/** Whether there is a row beside the one at {@code at}, past those that are hidden just now. */
		private static boolean joins(RecyclerView rv, RecyclerView.Adapter<?> a, int at, int step, int n) {
			for (int i = at + step; (i >= 0) && (i < n); i += step) {
				if (a.getItemViewType(i) != a.getItemViewType(at)) return false;
				RecyclerView.ViewHolder h = rv.findViewHolderForAdapterPosition(i);
				if ((h == null) || ((h.itemView.getVisibility() == View.VISIBLE) && (h.itemView.getHeight() > 0))) return true;
			}
			return false;
		}
	}
}
