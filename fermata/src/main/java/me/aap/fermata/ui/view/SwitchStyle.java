package me.aap.fermata.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.AttrRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.graphics.ColorUtils;

import me.aap.fermata.R;

/**
 * The look of the switches the app builds in code (the settings pages): on, a track in the accent
 * colour with a thumb that reads on it; off, a dimmed track and thumb, nothing in the accent. Both
 * are opaque and drawn as one pill and one disc, so the thumb never blends into the track the way the
 * platform's semi-transparent tinted default did.
 */
public final class SwitchStyle {
	private SwitchStyle() {
	}

	/** Styles {@code s} from the music palette of {@code palette} (see {@link EffectsUi#palette}). */
	public static void apply(SwitchCompat s, Context palette) {
		int accent = EffectsUi.accent(palette);
		int secondary = color(palette, R.attr.musicTextSecondary);
		int fill = color(palette, R.attr.musicChipFill);
		apply(s, accent, EffectsUi.onAccent(accent), secondary, fill);
	}

	/**
	 * @param textSecondary the dim colour the off state is made of
	 * @param background    unused now (kept for callers): the off state no longer depends on it
	 */
	public static void apply(SwitchCompat s, int accent, int onAccent, int textSecondary, int background) {
		float d = s.getResources().getDisplayMetrics().density;
		// Off is made of the dim text colour itself, a translucent track and an opaque
		// thumb, so it reads on any card. (Not blended onto a background colour: the chip fills the
		// switches sit on are translucent, and forcing them opaque turned the whole switch white.)
		// On: the accent, a little lighter than the theme's (a dark accent made a dark, heavy switch,
		// most of all on the dark themes), and never so dark it sinks into the page. The thumb is
		// white where that reads, near-black only on a near-white track.
		int onTrack = lighten(accent);
		int white = 0xFFFFFFFF;
		int dark = 0xFF1C1B1F;
		// White (a light knob, which is what reads as "on"), unless the track is so light it wouldn't show.
		int onThumb = (ColorUtils.calculateContrast(white, onTrack) >= 1.8) ? white : dark;
		// Off, one look for every switch: a dimmed track and a solid gray thumb, both the theme's own dim
		// text colour (translucent over whatever the switch sits on, so no background is assumed).
		int offThumb = ColorUtils.setAlphaComponent(textSecondary, 0xFF);

		int w = Math.round(52 * d);
		int h = Math.round(32 * d);
		StateListDrawable track = new StateListDrawable();
		track.addState(new int[]{android.R.attr.state_checked}, pill(onTrack, 0, 0, w, h, d));
		// Off: hardly filled, with an outline.
		track.addState(new int[]{}, pill(ColorUtils.setAlphaComponent(textSecondary, 0x24), ColorUtils.setAlphaComponent(textSecondary, 0x99), 2, w, h, d));

		s.setTrackDrawable(track);
		s.setThumbDrawable(new Thumb(h, onThumb, offThumb, onTrack));
		s.setSwitchMinWidth(w);
		s.setThumbTintList(null);
		s.setTrackTintList(null);
	}

	/**
	 * The track colour for an accent: a dark accent a little lighter (never so dark it sinks into the
	 * page); a light one darker until a white thumb reads on it; a near-white one (the black themes)
	 * left as it is, where the thumb has to be dark instead.
	 */
	private static int lighten(int color) {
		int white = 0xFFFFFFFF;
		int black = 0xFF000000;
		int c = color | 0xFF000000;
		double lum = ColorUtils.calculateLuminance(c);
		if (lum >= 0.8) return c;
		if (lum < 0.3) {
			c = ColorUtils.blendARGB(c, white, 0.18f);
			for (int i = 0; (i < 4) && (ColorUtils.calculateLuminance(c) < 0.2); i++) {
				c = ColorUtils.blendARGB(c, white, 0.25f);
			}
		} else {
			for (int i = 0; (i < 5) && (ColorUtils.calculateLuminance(c) > 0.4); i++) {
				c = ColorUtils.blendARGB(c, black, 0.12f);
			}
		}
		return c;
	}

	private static GradientDrawable pill(int color, int stroke, int strokeDp, int w, int h, float d) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(color);
		g.setCornerRadius(h / 2f);
		g.setSize(w, h);
		if (strokeDp > 0) g.setStroke(Math.round(strokeDp * d), stroke);
		return g;
	}

	/** The knob: small while off, grown and with a tick in it while on, larger still while held. */
	private static final class Thumb extends Drawable {
		private final int size;
		private final int on;
		private final int off;
		private final int tick;
		private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Path path = new Path();
		private int alpha = 255;
		/** 0 off .. 1 on, and the disc's diameter as a part of the track's height; NaN before the first state. */
		private float checked = Float.NaN;
		private float disc;
		private float toChecked;
		private float toDisc;
		@Nullable
		private ValueAnimator anim;

		Thumb(int size, int on, int off, int tick) {
			this.size = size;
			this.on = on;
			this.off = off;
			this.tick = tick;
		}

		@Override
		public int getIntrinsicWidth() {
			return size;
		}

		@Override
		public int getIntrinsicHeight() {
			return size;
		}

		@Override
		public boolean isStateful() {
			return true;
		}

		@Override
		protected boolean onStateChange(@NonNull int[] state) {
			boolean c = false;
			boolean p = false;
			for (int i : state) {
				if (i == android.R.attr.state_checked) c = true;
				else if (i == android.R.attr.state_pressed) p = true;
			}
			float tc = c ? 1f : 0f;
			float td = p ? 0.875f : c ? 0.75f : 0.5f;
			if (!Float.isNaN(checked) && (tc == toChecked) && (td == toDisc)) return false;
			boolean first = Float.isNaN(checked);
			toChecked = tc;
			toDisc = td;
			if (anim != null) anim.cancel();
			if (first || !(getCallback() instanceof View v) || !v.isShown()) {
				checked = tc;
				disc = td;
				invalidateSelf();
				return true;
			}
			float fc = checked;
			float fd = disc;
			anim = ValueAnimator.ofFloat(0f, 1f);
			anim.setDuration(260);
			anim.setInterpolator(Expressive.SPRING);
			anim.addUpdateListener(a -> {
				float f = (float) a.getAnimatedValue();
				checked = Math.max(0f, Math.min(1f, fc + (tc - fc) * f));
				disc = Math.min(0.92f, fd + (td - fd) * f);
				invalidateSelf();
			});
			anim.start();
			return true;
		}

		@Override
		public void draw(@NonNull Canvas c) {
			if (Float.isNaN(checked)) return;
			float cx = getBounds().exactCenterX();
			float cy = getBounds().exactCenterY();
			paint.setStyle(Paint.Style.FILL);
			paint.setColor(ColorUtils.blendARGB(off, on, checked));
			paint.setAlpha(alpha);
			c.drawCircle(cx, cy, disc * size / 2f, paint);
			if (checked < 0.5f) return;
			float u = size / 32f;
			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(2f * u);
			paint.setStrokeCap(Paint.Cap.ROUND);
			paint.setStrokeJoin(Paint.Join.ROUND);
			paint.setColor(ArtAccent.map(tick));
			paint.setAlpha(Math.round(alpha * (checked - 0.5f) * 2f));
			path.rewind();
			path.moveTo(cx - 4.6f * u, cy + 0.4f * u);
			path.lineTo(cx - 1.4f * u, cy + 3.6f * u);
			path.lineTo(cx + 4.8f * u, cy - 3.2f * u);
			c.drawPath(path, paint);
		}

		@Override
		public void setAlpha(int alpha) {
			this.alpha = alpha;
			invalidateSelf();
		}

		@Override
		public void setColorFilter(@Nullable ColorFilter cf) {
			paint.setColorFilter(cf);
			invalidateSelf();
		}

		@Override
		public int getOpacity() {
			return PixelFormat.TRANSLUCENT;
		}
	}

	private static int color(Context ctx, @AttrRes int attr) {
		TypedValue tv = new TypedValue();
		ctx.getTheme().resolveAttribute(attr, tv, true);
		return tv.data;
	}
}
