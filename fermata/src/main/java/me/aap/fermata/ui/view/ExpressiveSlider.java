package me.aap.fermata.ui.view;

import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.SystemClock;
import android.widget.SeekBar;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.function.BooleanSupplier;

/**
 * Every slider of the app, as Material 3 Expressive has them: a thick track in two parts with a gap where the handle stands, an
 * upright bar that narrows while it is held, and a dot at the far end. With the glass UI style the handle is a piece of glass
 * with a bright rim. A media one ({@link #media}) has a thin track, and what was played waves while it plays.
 */
public final class ExpressiveSlider {
	/** A wave's length and how far it goes up and down, in dp, and how long it takes to move by one. */
	private static final float WAVE_LENGTH = 30f;
	private static final float WAVE_HEIGHT = 2.6f;
	private static final long WAVE_MS = 2600;
	private static final long FRAME_MS = 50;
	private static final long RISE_MS = 400;

	private ExpressiveSlider() {
	}

	/** Gives {@code sb} the look; its tints stay what they were (and may be changed later as usual). */
	public static void apply(SeekBar sb) {
		if (sb.getThumb() instanceof Handle) return;
		ColorStateList tl = sb.getThumbTintList();
		float d = sb.getResources().getDisplayMetrics().density;
		State s = new State(sb, (tl != null) ? tl.getDefaultColor() : 0xFF7FA6FF, d);
		if ((sb.getProgressDrawable() instanceof LayerDrawable pd) && (pd.mutate() instanceof LayerDrawable ld)) {
			int fill = ld.findIndexByLayerId(android.R.id.progress);
			if (fill != -1) {
				// The thin sliders of tight rows stay thinner.
				int h = ld.getLayerHeight(fill);
				boolean thin = (h > 0) && (h < 8 * d);
				s.thick = (thin ? 8 : 14) * d;
				s.dot = !thin;
				s.fill = part(ld, android.R.id.progress, s, Part.FILL, sb.getProgressTintList());
				part(ld, android.R.id.secondaryProgress, s, Part.BUFFER, sb.getSecondaryProgressTintList());
				part(ld, android.R.id.background, s, Part.BACK, sb.getProgressBackgroundTintList());
				ld.invalidateSelf();
			}
		}
		sb.setThumbTintList(null);
		sb.setSplitTrack(false);
		sb.setThumb(new Handle(s));
	}

	@Nullable
	private static Part part(LayerDrawable ld, int id, State s, int what, @Nullable ColorStateList tint) {
		Drawable was = ld.findDrawableByLayerId(id);
		if (was == null) return null;
		int color = 0;
		if ((was instanceof GradientDrawable g) && (g.getColor() != null)) color = g.getColor().getDefaultColor();
		Part p = new Part(s, what, color);
		p.setBounds(was.getBounds());
		p.setLevel(was.getLevel());
		p.setState(was.getState());
		p.setTintList(tint);
		ld.setDrawableByLayerId(id, p);
		return p;
	}

	/** A player's: thin, and waving while {@code playing} says so; the wave stands with {@code still}. */
	public static void media(SeekBar sb, BooleanSupplier playing, boolean still) {
		apply(sb);
		if (!(sb.getThumb() instanceof Handle h)) return;
		State s = h.s;
		s.thick = 5 * s.density;
		s.dot = false;
		s.playing = playing;
		s.still = still;
		Glass.drawsInside(sb);
		sb.invalidate();
	}

	/** The played part of a player's bar from {@code from} to {@code to}: a wave {@code height} (0..1) high, moved by {@code phase} (0..1). */
	public static void wave(Canvas c, Path path, Paint p, float from, float to, float y, float thick, float density, float height, float phase) {
		p.setStyle(Paint.Style.STROKE);
		p.setStrokeWidth(thick);
		p.setStrokeCap(Paint.Cap.ROUND);
		p.setStrokeJoin(Paint.Join.ROUND);
		float a = from + thick / 2f;
		float b = Math.max(a, to - thick / 2f);
		float len = WAVE_LENGTH * density;
		float high = WAVE_HEIGHT * density * height;
		path.rewind();
		if (high < 0.1f) {
			path.moveTo(a, y);
			path.lineTo(b, y);
		} else {
			float step = Math.max(2f, 1.5f * density);
			for (float x = a; ; x += step) {
				float at = Math.min(x, b);
				// Flat at both ends, so it meets the start and the handle.
				float ease = Math.min(1f, Math.min(at - a, b - at) / (len / 3f));
				float v = y + (float) Math.sin((at / len - phase) * 2 * Math.PI) * high * Math.max(0f, ease);
				if (x == a) path.moveTo(at, v);
				else path.lineTo(at, v);
				if (at >= b) break;
			}
		}
		c.drawPath(path, p);
		p.setStyle(Paint.Style.FILL);
	}

	/** Between two steps of a wave. With real glass every step has what is behind the bars blurred anew: half as many. */
	public static long frameMs() {
		return Glass.realBlur() ? 2 * FRAME_MS : FRAME_MS;
	}

	/** Where the wave of {@code now} is, 0..1. */
	public static float phase(long now) {
		return (now % WAVE_MS) / (float) WAVE_MS;
	}

	/** What the parts of one slider share. */
	private static final class State implements Runnable {
		final SeekBar bar;
		final float density;
		int accent;
		float thick;
		boolean dot;
		@Nullable
		Part fill;
		/** 0 at rest .. 1 held. */
		float held;
		@Nullable
		BooleanSupplier playing;
		/** The wave stands (a car's screen, power saver): it rises, but does not run. */
		boolean still;

		/** Asked anew each time: the power saver comes and goes while the bar is there. */
		boolean stands() {
			return still || Expressive.isStill(bar);
		}

		float wave;
		private long last;
		private boolean running;

		State(SeekBar bar, int accent, float density) {
			this.bar = bar;
			this.accent = accent;
			this.density = density;
			thick = 14 * density;
			dot = true;
		}

		/** How far the handle stands from the track's parts. */
		float gap() {
			return ((playing != null) ? 4 : 6) * density + handleWidth() / 2f;
		}

		float handleWidth() {
			float w = ((playing != null) ? 4f : 4.5f) - 1.8f * held;
			// Glass needs some room for its rim.
			return (w + 1.5f * Glass.amount()) * density;
		}

		float handleHeight() {
			return Math.min(bar.getHeight(), thick + ((playing != null) ? 15 : 16) * density);
		}

		float x(Rect b) {
			return b.left + b.width() * (((fill == null) ? 0 : fill.getLevel()) / 10000f);
		}

		boolean waving() {
			return (playing != null) && playing.getAsBoolean() && (held == 0f);
		}

		/** Runs while the wave rises, runs or falls; started by the drawing, so nothing runs while nothing shows. */
		void wake() {
			if (running || (playing == null) || (!waving() && (wave == 0f)) || (stands() && waving() && (wave == 1f))) return;
			running = true;
			last = SystemClock.uptimeMillis();
			bar.postDelayed(this, frameMs());
		}

		@Override
		public void run() {
			running = false;
			if (!bar.isAttachedToWindow() || !bar.isShown()) return;
			long now = SystemClock.uptimeMillis();
			float by = (now - last) / (float) RISE_MS;
			wave = waving() ? Math.min(1f, wave + by) : Math.max(0f, wave - by);
			bar.invalidate();
			// (The drawing goes on with it; a bar that is not drawn stops.)
		}
	}

	private abstract static class Shape extends Drawable {
		final State s;
		final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
		final RectF rect = new RectF();
		int alpha = 255;

		Shape(State s) {
			this.s = s;
		}

		@Override
		public void setAlpha(int alpha) {
			this.alpha = alpha;
			invalidateSelf();
		}

		@Override
		public void setColorFilter(@Nullable ColorFilter cf) {
			paint.setColorFilter(cf);
		}

		@Override
		public int getOpacity() {
			return PixelFormat.TRANSLUCENT;
		}

		@Override
		public boolean isStateful() {
			return true;
		}
	}

	/** One part of the track. */
	private static final class Part extends Shape {
		static final int BACK = 0;
		static final int BUFFER = 1;
		static final int FILL = 2;
		private final int what;
		private final int color;
		private final Path path = new Path();
		private final float[] radii = new float[8];
		@Nullable
		private ColorStateList tint;

		Part(State s, int what, int color) {
			super(s);
			this.what = what;
			this.color = color;
		}

		@Override
		public void draw(@NonNull Canvas c) {
			Rect b = getBounds();
			if (b.width() <= 0) return;
			float cy = b.exactCenterY();
			float x = s.x(b);
			float gap = s.gap();
			float t = s.thick;
			int col = (tint != null) ? tint.getColorForState(getState(), tint.getDefaultColor()) :
					(what == FILL) ? ArtAccent.map(s.accent) : (color != 0) ? color : 0x40808080;
			paint.setColor(col);
			// The part to come is quiet, however solid the theme has it: it is wide.
			int a = (what == FILL) ? (col >>> 24) : Math.min(col >>> 24, (what == BACK) ? 0x48 : 0x60);
			paint.setAlpha(Math.round(a * (alpha / 255f)));
			switch (what) {
				case FILL -> {
					float to = x - gap;
					s.wake();
					if (to <= b.left) return;
					if (s.playing != null) {
						wave(c, path, paint, b.left, to, cy, t, s.density, s.wave, s.stands() ? 0f : phase(SystemClock.uptimeMillis()));
					} else {
						bar(c, b.left, to, cy, t, t / 2f, 2 * s.density);
					}
				}
				case BUFFER -> {
					float to = b.left + b.width() * (getLevel() / 10000f);
					if (to > x + gap + 1) bar(c, x + gap, to, cy, t, 2 * s.density, 2 * s.density);
				}
				default -> {
					float from = x + gap;
					if (from < b.right) bar(c, from, b.right, cy, t, 2 * s.density, t / 2f);
					// Where the slider ends.
					if (s.dot && s.bar.isEnabled() && (b.right - from > t)) {
						paint.setColor(ArtAccent.map(s.accent));
						paint.setAlpha(Math.round(0.9f * alpha));
						c.drawCircle(b.right - t / 2f, cy, 2 * s.density, paint);
					}
				}
			}
		}

		private void bar(Canvas c, float from, float to, float cy, float t, float left, float right) {
			rect.set(from, cy - t / 2f, to, cy + t / 2f);
			// Shorter than its own ends.
			float max = rect.width() / 2f;
			left = Math.min(left, max);
			right = Math.min(right, max);
			radii[0] = radii[1] = radii[6] = radii[7] = left;
			radii[2] = radii[3] = radii[4] = radii[5] = right;
			path.rewind();
			path.addRoundRect(rect, radii, Path.Direction.CW);
			c.drawPath(path, paint);
		}

		@Override
		protected boolean onLevelChange(int level) {
			// All parts are cut at the handle.
			if (getCallback() instanceof Drawable d) d.invalidateSelf();
			invalidateSelf();
			return true;
		}

		@Override
		protected boolean onStateChange(@NonNull int[] state) {
			return (tint != null) && tint.isStateful();
		}

		@Override
		public void setTintList(@Nullable ColorStateList t) {
			tint = t;
			invalidateSelf();
		}
	}

	private static final class Handle extends Shape {
		private boolean pressed;
		@Nullable
		private android.animation.ValueAnimator anim;

		Handle(State s) {
			super(s);
		}

		/** A thumb tint given to the seek bar later (a slider in another colour) is the handle's colour. */
		@Override
		public void setTintList(@Nullable ColorStateList tint) {
			if (tint == null) return;
			s.accent = tint.getDefaultColor();
			invalidateSelf();
		}

		/** Wider than it looks, for the finger. */
		@Override
		public int getIntrinsicWidth() {
			return Math.round(20 * s.density);
		}

		@Override
		public int getIntrinsicHeight() {
			return Math.round(24 * s.density);
		}

		@Override
		protected boolean onStateChange(@NonNull int[] state) {
			boolean on = false;
			for (int i : state) if (i == android.R.attr.state_pressed) on = true;
			if (on == pressed) return true;
			pressed = on;
			if (anim != null) anim.cancel();
			anim = android.animation.ValueAnimator.ofFloat(s.held, on ? 1f : 0f);
			anim.setDuration(160);
			anim.addUpdateListener(a -> {
				s.held = (float) a.getAnimatedValue();
				s.bar.invalidate();
			});
			anim.start();
			return true;
		}

		@Override
		public void draw(@NonNull Canvas c) {
			Rect b = getBounds();
			float cx = b.exactCenterX();
			float cy = b.exactCenterY();
			float w = s.handleWidth() / 2f;
			float h = s.handleHeight() / 2f;
			float g = Glass.amount();
			float a = alpha / 255f;
			rect.set(cx - w, cy - h, cx + w, cy + h);
			paint.setStyle(Paint.Style.FILL);
			paint.setShader(null);
			if (g < 1f) {
				paint.setColor(ArtAccent.map(s.accent));
				paint.setAlpha(Math.round(255 * a * (1f - g)));
				c.drawRoundRect(rect, w, w, paint);
			}
			if (g <= 0f) return;
			// See-through white, brighter at the top, with a light rim.
			paint.setShader(new LinearGradient(0, rect.top, 0, rect.bottom, 0xF2FFFFFF, 0x99FFFFFF, Shader.TileMode.CLAMP));
			paint.setAlpha(Math.round(255 * a * g));
			c.drawRoundRect(rect, w, w, paint);
			paint.setShader(null);
			float sw = Math.max(1f, 0.75f * s.density);
			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(sw);
			paint.setColor(ArtAccent.map(s.accent));
			paint.setAlpha(Math.round(110 * a * g));
			rect.inset(-sw / 2f, -sw / 2f);
			c.drawRoundRect(rect, w + sw / 2f, w + sw / 2f, paint);
			paint.setStyle(Paint.Style.FILL);
		}
	}
}
