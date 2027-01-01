package me.aap.fermata.ui.fragment;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.graphics.ColorUtils;

import me.aap.fermata.R;
import me.aap.fermata.action.Key;
import me.aap.fermata.ui.view.EffectsUi;
import me.aap.fermata.ui.view.SettingsLook;

/**
 * Settings &gt; Key bindings &gt; Car mode: the switch, and what the keys do with it on, shown rather
 * than described (a little demo of the outline moving along, and a card per key), so it can be
 * picked up at a glance. See {@link me.aap.fermata.action.CarNav}.
 */
public class CarModeFragment extends MainActivityFragment {
	private static final int DEMO_TILES = 4;
	private static final long DEMO_STEP_MS = 900;
	private Context palette;
	private int textPrimary;
	private int textSecondary;
	private int tileFill;
	private int accent;
	private int onAccent;
	private float density;
	private final GradientDrawable[] demo = new GradientDrawable[DEMO_TILES];
	private final View[] demoViews = new View[DEMO_TILES];
	@Nullable
	private TextView demoLabel;
	private int demoAt;
	private int demoTick;
	@Nullable
	private ValueAnimator demoAnim;
	private final Runnable demoStep = this::demoStep;

	@Override
	public int getFragmentId() {
		return R.id.car_mode_fragment;
	}

	/** Its keys stay where the driver expects them: the bars never move away under them. */
	@Override
	public boolean collapsesBarsOnScroll() {
		return false;
	}

	@Override
	public CharSequence getTitle() {
		return getResources().getString(R.string.key_car_mode);
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
													 @Nullable Bundle savedInstanceState) {
		Context ctx = inflater.getContext();
		palette = new ContextThemeWrapper(ctx, MusicPlayerFragment.isLightTheme(ctx) ?
				R.style.MusicPalette_Light : R.style.MusicPalette_Dark);
		density = ctx.getResources().getDisplayMetrics().density;
		textPrimary = paletteColor(R.attr.musicTextPrimary);
		textSecondary = paletteColor(R.attr.musicTextSecondary);
		tileFill = paletteColor(R.attr.musicChipFill);
		accent = EffectsUi.accent(ctx);
		onAccent = EffectsUi.onAccent(accent);

		ScrollView root = new ScrollView(palette);
		root.setFillViewport(true);
		root.setClipToPadding(false);
		LinearLayout content = new LinearLayout(palette);
		content.setOrientation(LinearLayout.VERTICAL);
		int pad = dp(16);
		content.setPadding(pad, dp(8), pad, pad);
		root.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT));

		content.addView(createHero());
		content.addView(createSwitch(), margins(0, dp(12), 0, 0));

		section(content, R.string.car_mode_keys);
		content.addView(keyCard(R.drawable.next, R.string.car_mode_next, false));
		content.addView(keyCard(R.drawable.prev, R.string.car_mode_prev, false));
		content.addView(keyCard(R.drawable.next, R.string.car_mode_hold_next, true));
		content.addView(keyCard(R.drawable.prev, R.string.car_mode_hold_prev, true));
		content.addView(keyCard(R.drawable.next, R.string.car_mode_sliders, true));

		// A web page moves along its links and buttons (see CarNav's web pages).
		section(content, R.string.car_mode_section_web);
		content.addView(keyCard(R.drawable.next, R.string.car_mode_web_next, false));
		content.addView(keyCard(R.drawable.prev, R.string.car_mode_web_prev, false));
		content.addView(keyCard(R.drawable.next, R.string.car_mode_web_hold_next, true));
		content.addView(keyCard(R.drawable.prev, R.string.car_mode_web_hold_prev, true));

		section(content, R.string.car_mode_where);
		content.addView(place(R.drawable.favorite, R.string.car_mode_where_lists));
		content.addView(place(R.drawable.youtube, R.string.car_mode_where_youtube));
		content.addView(place(R.drawable.web, R.string.car_mode_where_web));
		content.addView(place(R.drawable.queue_music, R.string.car_mode_where_queue));
		content.addView(place(R.drawable.playlist_add, R.string.car_mode_where_pickers));
		content.addView(place(R.drawable.view_grid, R.string.car_mode_where_all_in_one));
		content.addView(place(R.drawable.settings, R.string.car_mode_where_settings));

		TextView foot = text(R.string.car_mode_footnote, 13, textSecondary, false);
		foot.setPadding(dp(4), dp(16), dp(4), 0);
		content.addView(foot);
		me.aap.fermata.ui.view.Expressive.join(content);
		return root;
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		getActivityDelegate().insetScrollableContent((ViewGroup) view);
	}

	@Override
	public void onResume() {
		super.onResume();
		startDemo();
	}

	@Override
	public void onPause() {
		super.onPause();
		stopDemo();
	}

	@Override
	public void onHiddenChanged(boolean hidden) {
		super.onHiddenChanged(hidden);
		if (hidden) stopDemo();
		else startDemo();
	}

	@Override
	public void onDestroyView() {
		stopDemo();
		demoLabel = null;
		super.onDestroyView();
	}

	@Override
	public boolean onBackPressed() {
		getActivityDelegate().showFragment(R.id.settings_fragment);
		return true;
	}

	// ---- Hero, with the demo ----

	private View createHero() {
		LinearLayout card = new LinearLayout(palette);
		card.setOrientation(LinearLayout.VERTICAL);
		card.setGravity(Gravity.CENTER_HORIZONTAL);
		int p = dp(20);
		card.setPadding(p, p, p, p);
		GradientDrawable bg = new GradientDrawable();
		bg.setColor(ColorUtils.setAlphaComponent(accent, 0x1F));
		bg.setStroke(dp(1), ColorUtils.setAlphaComponent(accent, 0x66));
		bg.setCornerRadius(dp(24));
		card.setBackground(bg);

		TextView title = text(R.string.car_mode_title, 22, textPrimary, true);
		title.setGravity(Gravity.CENTER);
		card.addView(title);
		TextView sub = text(R.string.car_mode_tagline, 14, textSecondary, false);
		sub.setGravity(Gravity.CENTER);
		sub.setPadding(0, dp(4), 0, dp(16));
		card.addView(sub);

		// Four tiles with the outline moving along, then a "hold" flash on the last: what it looks like.
		LinearLayout row = new LinearLayout(palette);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setGravity(Gravity.CENTER);
		for (int i = 0; i < DEMO_TILES; i++) {
			View t = new View(palette);
			GradientDrawable g = new GradientDrawable();
			g.setCornerRadius(dp(12));
			g.setColor(tileFill);
			t.setBackground(g);
			demo[i] = g;
			demoViews[i] = t;
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(56), dp(56));
			lp.setMargins(dp(5), 0, dp(5), 0);
			row.addView(t, lp);
		}
		card.addView(row);

		demoLabel = text(0, 13, accent, true);
		demoLabel.setGravity(Gravity.CENTER);
		demoLabel.setPadding(0, dp(12), 0, 0);
		card.addView(demoLabel);
		return card;
	}

	private void startDemo() {
		if ((demoLabel == null) || isHidden()) return;
		stopDemo();
		demoAt = -1;
		demoTick = 0;
		demoLabel.post(demoStep);
	}

	private void stopDemo() {
		if (demoLabel != null) demoLabel.removeCallbacks(demoStep);
		if (demoAnim != null) demoAnim.cancel();
		demoAnim = null;
	}

	/** ▶ ▶ ▶ along the row, then a hold on the last one, then back to the start. */
	private void demoStep() {
		TextView label = demoLabel;
		if (label == null) return;
		int tick = demoTick++ % (DEMO_TILES + 1);
		if (tick < DEMO_TILES) {
			select(tick);
			label.setText((tick == 0) ? getString(R.string.car_mode_demo_first) :
					getString(R.string.car_mode_demo_next));
		} else {
			flash(demoAt);
			label.setText(R.string.car_mode_demo_hold);
		}
		label.postDelayed(demoStep, (tick < DEMO_TILES) ? DEMO_STEP_MS : DEMO_STEP_MS * 2);
	}

	private void select(int i) {
		for (int j = 0; j < DEMO_TILES; j++) {
			demo[j].setStroke((j == i) ? dp(3) : 0, accent);
			demo[j].setColor((j == i) ? ColorUtils.setAlphaComponent(accent, 0x30) : tileFill);
		}
		demoAt = i;
		View v = demoViews[i];
		v.setScaleX(0.9f);
		v.setScaleY(0.9f);
		v.animate().scaleX(1f).scaleY(1f).setDuration(260)
				.setInterpolator(new OvershootInterpolator(2f)).start();
	}

	private void flash(int i) {
		if (i < 0) return;
		GradientDrawable g = demo[i];
		ArgbEvaluator argb = new ArgbEvaluator();
		int from = accent;
		int to = ColorUtils.setAlphaComponent(accent, 0x30);
		if (demoAnim != null) demoAnim.cancel();
		demoAnim = ValueAnimator.ofFloat(0f, 1f);
		demoAnim.setDuration(700);
		demoAnim.addUpdateListener(a -> g.setColor((int) argb.evaluate((float) a.getAnimatedValue(),
				from, to)));
		demoAnim.start();
	}

	// ---- Switch ----

	private View createSwitch() {
		LinearLayout row = new LinearLayout(palette);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setGravity(Gravity.CENTER_VERTICAL);
		row.setPadding(dp(16), dp(12), dp(12), dp(12));
		GradientDrawable mask = new GradientDrawable();
		mask.setColor(0xFF000000);
		mask.setCornerRadius(dp(22));
		row.setBackground(new android.graphics.drawable.RippleDrawable(
				android.content.res.ColorStateList.valueOf(paletteColor(R.attr.musicChipRipple)), tile(), mask));
		SettingsLook.head(palette, row, row, R.string.car_mode_enable, 0, 0, pageColour(), textPrimary, textSecondary);
		SwitchCompat sw = new SwitchCompat(palette);
		me.aap.fermata.ui.view.SwitchStyle.apply(sw, palette);
		sw.setChecked(Key.getPrefs().getBooleanPref(Key.CAR_MODE));
		sw.setOnCheckedChangeListener((b, on) -> Key.getPrefs().applyBooleanPref(Key.CAR_MODE, on));
		row.addView(sw);
		row.setOnClickListener(v -> sw.toggle());
		return row;
	}

	// ---- Cards ----

	/** The settings' own tile: it follows the UI style, and neighbours join into a group. */
	private GradientDrawable tile() {
		return me.aap.fermata.ui.view.Glass.tile(tileFill, dp(22), ColorUtils.calculateLuminance(textPrimary | 0xFF000000) < 0.5, false, accent, density);
	}

	/** The colour of the category this page is in. */
	private static int pageColour() {
		return SettingsLook.colour(R.string.settings_group_car);
	}

	private LinearLayout tileRow(@StringRes int what, View first, LinearLayout.LayoutParams flp) {
		LinearLayout row = new LinearLayout(palette);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setGravity(Gravity.CENTER_VERTICAL);
		row.setPadding(dp(14), dp(10), dp(14), dp(10));
		row.setBackground(tile());
		row.addView(first, flp);
		TextView t = text(what, 14, textPrimary, false);
		t.setPadding(dp(14), 0, 0, 0);
		row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
		row.setLayoutParams(margins(0, dp(6), 0, 0));
		return row;
	}

	/** A key's picture in a pill (a "hold" one filled) and what it does. */
	private View keyCard(@DrawableRes int icon, @StringRes int what, boolean hold) {
		LinearLayout key = new LinearLayout(palette);
		key.setOrientation(LinearLayout.HORIZONTAL);
		key.setGravity(Gravity.CENTER);
		key.setPadding(dp(10), dp(6), dp(10), dp(6));
		GradientDrawable kb = new GradientDrawable();
		kb.setCornerRadius(dp(100));
		int colour = hold ? onAccent : accent;
		if (hold) {
			kb.setColor(accent);
			TextView t = text(0, 14, colour, true);
			t.setText(getString(R.string.car_mode_hold, "").trim());
			t.setSingleLine(true);
			t.setPadding(0, 0, dp(6), 0);
			key.addView(t);
		} else {
			kb.setColor(0);
			kb.setStroke(dp(2), accent);
		}
		android.widget.ImageView iv = new android.widget.ImageView(palette);
		iv.setImageResource(icon);
		iv.setImageTintList(android.content.res.ColorStateList.valueOf(colour));
		iv.setContentDescription(getString((icon == R.drawable.next) ? R.string.key_label_next : R.string.key_label_previous));
		key.addView(iv, new LinearLayout.LayoutParams(dp(20), dp(20)));
		key.setBackground(kb);
		// One width for every key, the longest's: the descriptions all line up.
		return tileRow(what, key, new LinearLayout.LayoutParams(dp(100), ViewGroup.LayoutParams.WRAP_CONTENT));
	}

	/** A place it works in. */
	private View place(@DrawableRes int icon, @StringRes int what) {
		android.widget.ImageView iv = new android.widget.ImageView(palette);
		SettingsLook.badge(iv, icon, pageColour(), false);
		return tileRow(what, iv, new LinearLayout.LayoutParams(dp(SettingsLook.BADGE), dp(SettingsLook.BADGE)));
	}

	private void section(LinearLayout content, @StringRes int title) {
		TextView t = text(title, 13, accent, true);
		me.aap.fermata.ui.view.Expressive.heading(t);
		t.setPadding(dp(4), dp(20), 0, dp(4));
		content.addView(t);
	}

	// ---- Helpers ----

	private TextView text(@StringRes int res, float sp, int color, boolean bold) {
		TextView t = new TextView(palette);
		if (res != 0) t.setText(res);
		t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
		t.setTextColor(color);
		if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
		return t;
	}

	private LinearLayout.LayoutParams margins(int l, int t, int r, int b) {
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
		lp.setMargins(l, t, r, b);
		return lp;
	}

	private int paletteColor(int attr) {
		TypedValue tv = new TypedValue();
		palette.getTheme().resolveAttribute(attr, tv, true);
		return tv.data;
	}

	private int dp(int v) {
		return Math.round(v * density);
	}
}
