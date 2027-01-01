package me.aap.fermata.ui.home.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

/**
 * Over a cover: a light running around its edge while what it stands for is being got ready, which closes into a frame once
 * that plays. Nothing moves in the other two states, a cover that plays costs no frames.
 */
final class TileGlow extends View {
	static final int OFF = 0;
	static final int LOADING = 1;
	static final int ON = 2;
	private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final RectF rect = new RectF();
	private final Matrix turn = new Matrix();
	private final float radius;
	private final float width;
	private int state = OFF;
	private int color = 0xFFFFFFFF;
	private SweepGradient sweep;
	private float angle;
	/** How far the frame has closed (0 .. 1) and how dark the cover is under the running light. */
	private float closed;
	private float dim;
	private ValueAnimator anim;

	TileGlow(Context ctx, float radiusPx, float dp) {
		super(ctx);
		radius = radiusPx;
		width = 2.6f * dp;
		stroke.setStyle(Paint.Style.STROKE);
		stroke.setStrokeWidth(width);
	}

	/** {@code animate}: the same cover goes from one state to the other, rather than being shown in it. */
	void setState(int s, int color, boolean animate) {
		if (this.color != color) {
			this.color = color;
			sweep = null;
			invalidate();
		}
		if (s == state) return;
		int was = state;
		state = s;
		stop();
		if (!animate) {
			closed = (s == ON) ? 1f : 0f;
			dim = (s == LOADING) ? 1f : 0f;
			if (s == LOADING) run();
			invalidate();
			return;
		}
		if (s == LOADING) {
			closed = 0f;
			run();
		} else {
			// The light goes on to where it closes the frame (or fades away).
			float c0 = closed, d0 = dim, a0 = angle;
			boolean on = s == ON;
			anim = ValueAnimator.ofFloat(0f, 1f);
			anim.setDuration(on ? ((was == LOADING) ? 520 : 320) : 220);
			anim.setInterpolator(new DecelerateInterpolator(1.6f));
			anim.addUpdateListener(v -> {
				float f = (float) v.getAnimatedValue();
				closed = on ? c0 + (1f - c0) * f : c0 * (1f - f);
				dim = d0 * (1f - f);
				angle = a0 + 160f * f;
				invalidate();
			});
			anim.start();
		}
	}

	private void run() {
		if (!isAttachedToWindow() || !isShown()) return;
		float d0 = dim;
		anim = ValueAnimator.ofFloat(0f, 1f);
		anim.setDuration(1100);
		anim.setRepeatCount(ValueAnimator.INFINITE);
		anim.setInterpolator(new LinearInterpolator());
		anim.addUpdateListener(v -> {
			float f = (float) v.getAnimatedValue();
			angle = 360f * f;
			dim = Math.min(1f, Math.max(dim, d0 + f * 4f));
			invalidate();
		});
		anim.start();
	}

	private void stop() {
		if (anim != null) anim.cancel();
		anim = null;
	}

	@Override
	public void onVisibilityAggregated(boolean visible) {
		super.onVisibilityAggregated(visible);
		if (state != LOADING) return;
		if (!visible) stop();
		else if (anim == null) run();
	}

	@Override
	protected void onDetachedFromWindow() {
		stop();
		super.onDetachedFromWindow();
	}

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		if (state == ON) {
			closed = 1f;
			dim = 0f;
		} else if (state == OFF) {
			closed = dim = 0f;
		}
	}

	@Override
	protected void onDraw(Canvas c) {
		if ((closed <= 0f) && (dim <= 0f)) return;
		float w = getWidth();
		float h = getHeight();
		if (dim > 0f) c.drawColor(((int) (0x70 * dim)) << 24);
		float in = width / 2f;
		rect.set(in, in, w - in, h - in);
		float r = Math.max(0f, radius - in);
		if (closed < 1f) {
			if (sweep == null) {
				int clear = color & 0xFFFFFF;
				sweep = new SweepGradient(0f, 0f, new int[]{clear, clear, color, 0xFFFFFFFF, clear}, new float[]{0f, 0.45f, 0.86f, 0.96f, 1f});
			}
			turn.setRotate(angle);
			turn.postTranslate(w / 2f, h / 2f);
			sweep.setLocalMatrix(turn);
			stroke.setShader(sweep);
			stroke.setAlpha(Math.round(255 * Math.max(dim, closed)));
			c.drawRoundRect(rect, r, r, stroke);
			stroke.setShader(null);
		}
		if (closed > 0f) {
			stroke.setColor(color);
			stroke.setAlpha(Math.round(255 * closed));
			c.drawRoundRect(rect, r, r, stroke);
		}
	}
}
