package me.aap.fermata.ui.home.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.NonNull;

/** A thin round bar filled as far as {@code share} says: how much a song was played against the one played most. */
final class ShareBar extends View {
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private float share;
	private float shown;
	private int track;
	private int fill;
	private ValueAnimator grow;

	ShareBar(Context ctx) {
		super(ctx);
	}

	void set(float share, int track, int fill, boolean animate) {
		boolean same = (share == this.share) && (track == this.track) && (fill == this.fill);
		if (same && !animate) return;
		this.share = share;
		this.track = track;
		this.fill = fill;
		if (grow != null) grow.cancel();
		if (animate) {
			grow = ValueAnimator.ofFloat(0f, share);
			grow.setDuration(450);
			grow.setInterpolator(new DecelerateInterpolator(1.8f));
			grow.addUpdateListener(a -> {
				shown = (float) a.getAnimatedValue();
				invalidate();
			});
			grow.start();
		} else {
			shown = share;
			invalidate();
		}
	}

	@Override
	protected void onDetachedFromWindow() {
		super.onDetachedFromWindow();
		if (grow != null) grow.cancel();
		shown = share;
	}

	@Override
	protected void onDraw(@NonNull Canvas c) {
		float w = getWidth(), h = getHeight(), r = h / 2f;
		paint.setColor(track);
		c.drawRoundRect(0, 0, w, h, r, r, paint);
		// Never less than a dot, or a song played twice next to one played a hundred times seems to have no bar.
		float f = Math.max(h, w * shown);
		paint.setColor(fill);
		if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) c.drawRoundRect(w - f, 0, w, h, r, r, paint);
		else c.drawRoundRect(0, 0, f, h, r, r, paint);
	}
}
