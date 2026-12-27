package me.aap.fermata.ui.view;

import static me.aap.fermata.BuildConfig.AUTO;
import static me.aap.utils.ui.UiUtils.toPx;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.activity.MainActivityPrefs;

/**
 * The Android Auto look (Settings > Layout > Car screen > Android Auto look, {@code AA_GOOGLE_STYLE}), made to
 * sit with Android Auto's redesigned screen: the app's window gets rounded corners with a soft shadow at its
 * edge ({@link Frame}), and the floating bars (nav bar, control panel, tool bar) are drawn as dark
 * panels with a soft shadow ({@link #paintPill}, over glass {@link #paintOver}) like the new system bar. Only ever on the car screen;
 * every other screen keeps its look whatever the pref says.
 */
public final class AutoLook {
	private static final String FRAME_TAG = "zrauto_frame";
	/**
	 * The corner Android Auto itself gives the app's window next to its own bar, dp, measured from a photo of the car's screen: the
	 * shadow at the edge follows it.
	 */
	static final int WINDOW_RADIUS_DP = 24;
	/**
	 * The corner the window is cut to here, dp, for where Android Auto does not round it. Always less than Android Auto's: the
	 * window is opaque black behind the cut, and with a larger corner (it was 26) that black showed between the two as a dark
	 * line round the corner.
	 */
	static final int CLIP_RADIUS_DP = 20;
	/** The largest corner of a bar that lies flat (tool bar, control panel), dp. */
	private static final int PILL_RADIUS_DP = 40;

	/** How much darker than the page (lighter, on a dark one) Android Auto's own bar is, measured from a photo of the car's screen. */
	private static final float GREY = 0.07f;
	/** How far the shadow of a bar, and of the window's edge, reaches, dp. */
	private static final float SHADOW_DP = 7;
	/** Pixels. */
	private static final float CLEAR = 1.5f;

	private AutoLook() {
	}

	/** Whether this delegate is the car screen with the look switched on. */
	public static boolean on(@Nullable MainActivityDelegate a) {
		return AUTO && (a != null) && a.isCarActivity()
				&& a.getPrefs().getBooleanPref(MainActivityPrefs.AA_GOOGLE_STYLE);
	}

	/** As above, for a view that is part of the activity. */
	public static boolean on(@NonNull View v) {
		if (!AUTO) return false;
		return on(MainActivityDelegate.getActivityDelegate(v.getContext()).peek());
	}

	/**
	 * Puts the window frame and the rounded clip in place, or takes them away: called when the delegate is set
	 * up and whenever the pref changes.
	 */
	public static void sync(@NonNull MainActivityDelegate a) {
		if (!AUTO) return;
		View root = a.findViewById(me.aap.fermata.R.id.main_activity);
		if (!(root instanceof ViewGroup g)) return;
		boolean on = on(a);
		View frame = g.findViewWithTag(FRAME_TAG);
		if (on) {
			if (frame == null) {
				Frame f = new Frame(g.getContext());
				f.setTag(FRAME_TAG);
				// Above the bars (10dp) and the menus, below the wizard and the top cards (24 and 26dp).
				f.setElevation(toPx(g.getContext(), 20));
				g.addView(f, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
						ViewGroup.LayoutParams.MATCH_PARENT));
			}
			float radius = toPx(g.getContext(), CLIP_RADIUS_DP);
			g.setOutlineProvider(new ViewOutlineProvider() {
				@Override
				public void getOutline(View view, Outline outline) {
					outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
				}
			});
			g.setClipToOutline(true);
		} else {
			if (frame != null) g.removeView(frame);
			g.setClipToOutline(false);
			g.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
		}
		// The bars take their look from the same switch.
		View fb = a.findViewById(me.aap.fermata.R.id.floating_bars);
		if (fb != null) fb.invalidate();
		if (a.getNavBar() != null) a.getNavBar().invalidate();
		View tb = a.getToolBar();
		if (tb != null) {
			tb.invalidateOutline();
			tb.invalidate();
		}
	}

	/**
	 * The corner of a floating bar with the bounds {@code r}, whatever paints it (this look or the glass one): a side nav bar has
	 * fully round ends, as Android Auto's own bar has. {@code usual} is the largest corner without the look.
	 */
	public static float barRadius(@NonNull View v, @NonNull RectF r, float usual) {
		float round = Math.min(r.width(), r.height()) / 2f;
		if (!on(v)) return Math.min(usual, round);
		return (r.height() > r.width()) ? round : Math.min(toPx(v.getContext(), PILL_RADIUS_DP), round);
	}

	/**
	 * A floating bar's panel: a body a little greyer than the page. {@link FloatingBarsView} draws the soft shadow round it. {@code rgb}
	 * is the bar's own colour, {@code alpha} how much of the bar shows (a fading bar).
	 */
	public static void paintPill(Canvas c, RectF r, float radius, int rgb, float alpha, Paint p) {
		if (r.isEmpty() || (alpha <= 0f)) return;
		boolean light = isLight(rgb);
		int base = (light ? ColorUtils.blendARGB(rgb | 0xFF000000, Color.BLACK, GREY) : rgb) & 0x00FFFFFF;
		int top = light ? base : ColorUtils.blendARGB(base | 0xFF000000, Color.WHITE, 0.09f);
		p.setShader(new LinearGradient(0, r.top, 0, r.bottom, (top & 0x00FFFFFF) | (Math.round(0xEE * alpha) << 24),
				base | (Math.round(0xF4 * alpha) << 24), Shader.TileMode.CLAMP));
		p.setStyle(Paint.Style.FILL);
		p.clearShadowLayer();
		c.drawRoundRect(r, radius, radius, p);
		p.setShader(null);
	}

	/**
	 * What the look adds to a bar painted as glass: the grey of Android Auto's own bar over the glass. The glass alone
	 * has the page's own colour, and beside Android Auto's bar it could hardly be told from the page.
	 */
	public static void paintOver(Canvas c, RectF r, float radius, int rgb, float alpha, Paint p) {
		if (r.isEmpty() || (alpha <= 0f)) return;
		boolean light = isLight(rgb);
		p.setShader(null);
		p.clearShadowLayer();
		p.setStyle(Paint.Style.FILL);
		p.setColor((light ? 0 : 0x00FFFFFF) | a(GREY * alpha));
		c.drawRoundRect(r, radius, radius, p);
	}

	static boolean isLight(int rgb) {
		return ColorUtils.calculateLuminance(rgb | 0xFF000000) > 0.5;
	}

	/**
	 * The soft shadow round a bar, and no line: a line of its own, however thin, looked like a drawn border beside Android Auto's bar.
	 * Only outside the bar, which may be see-through.
	 */
	static void shadow(Canvas c, RectF r, float radius, float alpha, float density, boolean light, Paint p) {
		if (r.isEmpty() || (alpha <= 0f)) return;
		Path bar = new Path();
		bar.addRoundRect(r, radius, radius, Path.Direction.CW);
		c.save();
		c.clipOutPath(bar);
		p.setStyle(Paint.Style.FILL);
		p.setColor(Color.BLACK);
		p.setShadowLayer(SHADOW_DP * density, 0, density, a((light ? 0.30f : 0.60f) * alpha));
		// What casts it stays off the rim of the clip, whose soft edge let it through as a thin black line.
		c.drawRoundRect(r.left + CLEAR, r.top + CLEAR, r.right - CLEAR, r.bottom - CLEAR, radius - CLEAR, radius - CLEAR, p);
		p.clearShadowLayer();
		c.restore();
	}

	/** The same shadow at the edge of the window: it can only fall inwards, there is nothing of ours outside. */
	private static void edge(Canvas c, RectF r, float radius, float density, boolean light, Paint p) {
		Path window = new Path();
		window.addRoundRect(r, radius, radius, Path.Direction.CW);
		float out = 4 * SHADOW_DP * density;
		Path around = new Path();
		around.setFillType(Path.FillType.EVEN_ODD);
		around.addRect(r.left - out, r.top - out, r.right + out, r.bottom + out, Path.Direction.CW);
		around.addRoundRect(r.left - CLEAR, r.top - CLEAR, r.right + CLEAR, r.bottom + CLEAR, radius + CLEAR, radius + CLEAR, Path.Direction.CW);
		c.save();
		c.clipPath(window);
		p.setStyle(Paint.Style.FILL);
		p.setColor(Color.BLACK);
		p.setShadowLayer(SHADOW_DP * density, 0, 0, a(light ? 0.28f : 0.55f));
		c.drawPath(around, p);
		p.clearShadowLayer();
		c.restore();
	}

	private static int a(float f) {
		return Math.round(255 * Math.max(0f, Math.min(1f, f))) << 24;
	}

	/** The soft shadow at the edge of the rounded window: drawn over everything, takes no touches. */
	private static final class Frame extends View {
		private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final RectF rect = new RectF();
		private final float radius;
		private final float density;
		/** A dark screen takes a stronger shadow to be seen. */
		private final boolean light;

		Frame(Context ctx) {
			super(ctx);
			setClickable(false);
			setFocusable(false);
			setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
			radius = toPx(ctx, WINDOW_RADIUS_DP);
			density = ctx.getResources().getDisplayMetrics().density;
			light = isLight(com.google.android.material.color.MaterialColors.getColor(ctx, android.R.attr.colorBackground, Color.BLACK));
		}

		@Override
		public boolean onTouchEvent(android.view.MotionEvent event) {
			return false;
		}

		@Override
		protected void onDraw(@NonNull Canvas canvas) {
			rect.set(0, 0, getWidth(), getHeight());
			edge(canvas, rect, radius, density, light, paint);
		}
	}
}
