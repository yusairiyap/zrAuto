package me.aap.fermata.ui.view;

import static me.aap.fermata.BuildConfig.AUTO;
import static me.aap.utils.ui.UiUtils.toPx;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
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
 * sit with Android Auto's redesigned screen: the app's window gets rounded corners with a rim light running
 * around them ({@link Frame}), and the floating bars (nav bar, control panel, tool bar) are drawn as dark
 * panels with a thin edge ({@link #paintPill}, over glass {@link #paintOver}) like the new system bar. Only ever on the car screen;
 * every other screen keeps its look whatever the pref says.
 */
public final class AutoLook {
	private static final String FRAME_TAG = "zrauto_frame";
	/**
	 * The corner Android Auto itself gives the app's window next to its own bar, dp, measured from a photo of the car's screen: the
	 * rim light follows it.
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
	 * A floating bar's panel: a dark body with a slight lift at the top, a soft bloom and a thin edge that is
	 * brightest at the top left and bottom right, the way the new Android Auto system bar is lit. {@code rgb}
	 * is the bar's own colour, {@code alpha} how much of the bar shows (a fading bar).
	 */
	public static void paintPill(Canvas c, RectF r, float radius, int rgb, float alpha, float density, Paint p) {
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
		rim(c, r, radius, alpha, density, light, p);
	}

	/**
	 * What the look adds to a bar painted as glass: the grey of Android Auto's own bar over the glass, and the edge. The glass alone
	 * has the page's own colour, and beside Android Auto's bar it could hardly be told from the page.
	 */
	public static void paintOver(Canvas c, RectF r, float radius, int rgb, float alpha, float density, Paint p) {
		if (r.isEmpty() || (alpha <= 0f)) return;
		boolean light = isLight(rgb);
		p.setShader(null);
		p.clearShadowLayer();
		p.setStyle(Paint.Style.FILL);
		p.setColor((light ? 0 : 0x00FFFFFF) | a(GREY * alpha));
		c.drawRoundRect(r, radius, radius, p);
		rim(c, r, radius, alpha, density, light, p);
	}

	private static boolean isLight(int rgb) {
		return ColorUtils.calculateLuminance(rgb | 0xFF000000) > 0.5;
	}

	/**
	 * The edge: a wide faint bloom under a thin line. On a light screen the line is grey and the same all round, as Android Auto's
	 * is; on a dark one it is lit, brightest at the top left and bottom right, and never gone in between.
	 */
	static void rim(Canvas c, RectF r, float radius, float alpha, float density, boolean light, Paint p) {
		int hi = light ? 0x00000000 : 0x00DCE6FF;
		int lo = light ? 0x00000000 : 0x00FFFFFF;
		float peak = light ? 0.24f : 0.80f;
		float dim = light ? 0.24f : 0.30f;
		Shader edge = new LinearGradient(r.left, r.top, r.right, r.bottom,
				new int[]{hi | a(peak * alpha), lo | a(dim * alpha), lo | a(dim * alpha), hi | a(peak * (light ? 1f : 0.7f) * alpha)},
				new float[]{0f, 0.38f, 0.62f, 1f}, Shader.TileMode.CLAMP);
		p.setStyle(Paint.Style.STROKE);
		p.setShader(edge);
		// The bloom: a wide, faint stroke inside the edge.
		float bw = Math.max(3f, 3.5f * density);
		p.setStrokeWidth(bw);
		p.setAlpha(Math.round(255 * 0.16f));
		float hb = bw / 2f;
		c.drawRoundRect(r.left + hb, r.top + hb, r.right - hb, r.bottom - hb, Math.max(0f, radius - hb),
				Math.max(0f, radius - hb), p);
		// The hairline.
		float sw = Math.max(1.25f, 1.25f * density);
		p.setStrokeWidth(sw);
		p.setAlpha(255);
		float h = sw / 2f;
		c.drawRoundRect(r.left + h, r.top + h, r.right - h, r.bottom - h, Math.max(0f, radius - h),
				Math.max(0f, radius - h), p);
		p.setShader(null);
		p.setStyle(Paint.Style.FILL);
	}

	private static int a(float f) {
		return Math.round(255 * Math.max(0f, Math.min(1f, f))) << 24;
	}

	/** The rim light round the rounded window: drawn over everything, takes no touches. */
	private static final class Frame extends View {
		private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final RectF rect = new RectF();
		private final float radius;
		private final float density;
		/** A lit line is not to be seen on a light screen, which has a grey one. */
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
			rim(canvas, rect, radius, 1f, density, light, paint);
		}
	}
}
