package me.aap.fermata.ui.view;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.TextView;

import me.aap.fermata.R;
import me.aap.utils.pref.PreferenceView;

/**
 * The one look every settings page has: the rows of the PreferenceSet pages (this class), the Home, Power and other option
 * pages ({@code ReorderListFragment}) and the category list of the tablet layout ({@code SettingsSplit}) are all rounded
 * tiles in the Music tab's palette, bold titles over a quieter line, icons and ticks in the accent.
 */
public final class SettingsStyle {
	private SettingsStyle() {
	}

	/** The colours of the current theme, resolved from the Music palette. */
	public static final class Colors {
		public final int textPrimary;
		public final int textSecondary;
		public final int tileFill;
		public final int ripple;
		public final int accent;
		public final int onAccent;
		public final float density;

		public Colors(Context ctx) {
			Context pc = EffectsUi.palette(ctx);
			textPrimary = resolve(pc, R.attr.musicTextPrimary);
			textSecondary = resolve(pc, R.attr.musicTextSecondary);
			tileFill = resolve(pc, R.attr.musicChipFill);
			ripple = resolve(pc, R.attr.musicChipRipple);
			accent = EffectsUi.accent(ctx);
			onAccent = EffectsUi.onAccent(accent);
			density = ctx.getResources().getDisplayMetrics().density;
		}

		public int dp(float v) {
			return Math.round(v * density);
		}

		public GradientDrawable rounded(int color, float radiusDp) {
			GradientDrawable d = new GradientDrawable();
			d.setColor(color);
			d.setCornerRadius(dp(radiusDp));
			return d;
		}

		/** Whether the theme is light (dark text). */
		public boolean light() {
			return androidx.core.graphics.ColorUtils.calculateLuminance(textPrimary | 0xFF000000) < 0.5;
		}

		/**
		 * A row's tile: the plain fill, or with the glass UI style a faint sheen with a hairline rim (see
		 * {@link Glass#tile}); a picked one is tinted with the accent and outlined, the same width either way.
		 */
		public GradientDrawable tile(float radiusDp, boolean picked) {
			// Follows the UI style as it changes, gliding (Glass#tile).
			return Glass.tile(tileFill, dp(radiusDp), light(), picked, accent, density);
		}

		/** A rounded fill with a ripple over it when pressed. */
		public RippleDrawable pressable(GradientDrawable fill) {
			GradientDrawable mask = new GradientDrawable();
			mask.setColor(0xFF000000);
			mask.setCornerRadius(fill.getCornerRadius());
			return new RippleDrawable(ColorStateList.valueOf(ripple), fill, mask);
		}
	}

	private static int resolve(Context pc, int attr) {
		TypedValue tv = new TypedValue();
		pc.getTheme().resolveAttribute(attr, tv, true);
		return tv.data;
	}

	/** The sliders of a row in the accent, as the option pages' (the control panel's) are. */
	private static void tintSliders(android.view.View v, Colors c) {
		if (v instanceof android.widget.SeekBar sb) {
			sb.setProgressTintList(ColorStateList.valueOf(c.accent));
			sb.setThumbTintList(ColorStateList.valueOf(c.accent));
			sb.setSecondaryProgressTintList(ColorStateList.valueOf(c.textSecondary));
			sb.setProgressBackgroundTintList(ColorStateList.valueOf((c.textSecondary & 0xFFFFFF) | 0x55000000));
			Glass.knob(sb);
		} else if (v instanceof android.view.ViewGroup g) {
			for (int i = 0, n = g.getChildCount(); i < n; i++) tintSliders(g.getChildAt(i), c);
		}
	}

	private static void dress(PreferenceView v, PreferenceView.Opts o, Colors c, ImageView icon, TextView title, TextView sub, int colour) {
		// From the row this view showed before.
		v.setOnLongClickListener(null);
		v.setLongClickable(false);
		int ic = SettingsLook.icon(v.getContext(), o.title, o.icon);
		int side = c.dp(SettingsLook.BADGE);
		int gap = (ic != 0) ? c.dp(14) : 0;
		if (ic != 0) {
			icon.setVisibility(android.view.View.VISIBLE);
			icon.getLayoutParams().width = side;
			icon.getLayoutParams().height = side;
			SettingsLook.badge(icon, ic, colour, false);
		}
		var tl = (androidx.constraintlayout.widget.ConstraintLayout.LayoutParams) title.getLayoutParams();
		var sl = (androidx.constraintlayout.widget.ConstraintLayout.LayoutParams) sub.getLayoutParams();
		tl.setMarginStart(gap);
		sl.setMarginStart(gap);
		// The value a list setting stands at, or words made for this moment, are not a description: they always show.
		boolean value = (o.csubtitle != null) || ((o instanceof PreferenceView.ListOpts l) && l.formatSubtitle);
		if (!value && (sub.getVisibility() == android.view.View.VISIBLE)) {
			android.view.View info = SettingsLook.info(sub, v, c.textSecondary);
			if (info != null) {
				// Between the texts and the switch.
				info.setId(R.id.settings_row_tag);
				var ip = new androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(c.dp(40), c.dp(36));
				ip.endToStart = me.aap.utils.R.id.pref_value;
				ip.topToTop = title.getId();
				ip.bottomToBottom = title.getId();
				v.addView(info, ip);
				tl.endToStart = info.getId();
				sl.endToStart = info.getId();
				// At the end of the row: held between the texts and it, the switch sat in the middle of what was left.
				android.view.View end = v.findViewById(me.aap.utils.R.id.pref_value);
				if (end != null) {
					((androidx.constraintlayout.widget.ConstraintLayout.LayoutParams) end.getLayoutParams()).startToEnd =
							androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.UNSET;
				}
			}
		}
		// One line of text in the middle of the row, not at its top.
		if (sub.getVisibility() != android.view.View.VISIBLE) {
			int pad = c.dp(6);
			title.setPadding(0, pad, 0, pad);
		}
	}

	/**
	 * A slider or a text box under the row's icon and name, over the whole width, with the value at the end of the name's line
	 * (as the option pages' sliders are). They shared the icon's place, which they ran through.
	 */
	private static void under(PreferenceView v, PreferenceView.Opts o, Colors c, ImageView icon, TextView title, TextView sub) {
		boolean slider = (o instanceof PreferenceView.NumberOpts<?> n) && n.showProgress;
		if (!slider && !(o instanceof PreferenceView.StringOpts)) return;
		android.view.View foot = v.findViewById(me.aap.utils.R.id.pref_footer);
		android.view.View value = v.findViewById(me.aap.utils.R.id.pref_value);
		if ((foot == null) || (value == null)) return;
		int none = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.UNSET;
		int parent = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID;
		var il = (androidx.constraintlayout.widget.ConstraintLayout.LayoutParams) icon.getLayoutParams();
		var tl = (androidx.constraintlayout.widget.ConstraintLayout.LayoutParams) title.getLayoutParams();
		var sl = (androidx.constraintlayout.widget.ConstraintLayout.LayoutParams) sub.getLayoutParams();
		var vl = (androidx.constraintlayout.widget.ConstraintLayout.LayoutParams) value.getLayoutParams();
		var fl = (androidx.constraintlayout.widget.ConstraintLayout.LayoutParams) foot.getLayoutParams();
		boolean words = sub.getVisibility() == android.view.View.VISIBLE;
		tl.bottomToTop = none;
		sl.bottomToTop = none;
		il.topToTop = title.getId();
		il.bottomToBottom = words ? sub.getId() : title.getId();
		if (!words) {
			title.setPadding(0, 0, 0, 0);
			title.setMinHeight(il.height);
			title.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
		}
		fl.topToBottom = sub.getId();
		fl.startToStart = parent;
		fl.endToStart = none;
		fl.endToEnd = parent;
		fl.topMargin = c.dp(slider ? 4 : 8);
		if (slider) {
			vl.topToTop = title.getId();
			vl.bottomToBottom = title.getId();
		} else {
			foot.setPadding(c.dp(12), c.dp(10), c.dp(12), c.dp(10));
			if (foot instanceof TextView t) {
				t.setTextColor(c.textPrimary);
				t.setHintTextColor(c.textSecondary);
			}
			if (value instanceof ImageView) {
				// The file rows' browse button stays beside the box.
				vl.startToEnd = none;
				vl.topToTop = foot.getId();
				vl.bottomToBottom = foot.getId();
				fl.endToEnd = none;
				fl.endToStart = value.getId();
				fl.setMarginEnd(c.dp(10));
				tl.endToStart = none;
				tl.endToEnd = parent;
				sl.endToStart = none;
				sl.endToEnd = parent;
			}
		}
		for (android.view.View x : new android.view.View[]{icon, title, sub, value, foot}) x.setLayoutParams(x.getLayoutParams());
	}

	/** Restyles one row of a PreferenceSet page; set as {@link PreferenceView#setRowStyler}. */
	public static void apply(PreferenceView v, PreferenceView.Opts o) {
		Colors c = new Colors(v.getContext());
		v.setBackground(c.pressable(c.tile(Expressive.OUTER, false)));
		v.setPadding(c.dp(16), c.dp(12), c.dp(16), c.dp(12));
		Expressive.press(v, 0.98f);

		// The same sizes as the option pages built in code and the category list: 15sp over 12.5sp.
		TextView title = v.getTitleView();
		title.setTextColor(c.textPrimary);
		title.setTypeface(Typeface.DEFAULT_BOLD);
		title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
		TextView sub = v.getSubtitleView();
		sub.setTextColor(c.textSecondary);
		sub.setTypeface(Typeface.DEFAULT);
		sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
		// Two lines of a name belong together (the text style's own line height is for larger text), and no text touches the switch.
		title.setLineSpacing(0f, 1f);
		for (TextView t : new TextView[]{title, sub}) {
			((android.view.ViewGroup.MarginLayoutParams) t.getLayoutParams()).setMarginEnd(c.dp(12));
		}
		tintSliders(v, c);
		if (o.carOnly) {
			// "Car screen" after the title, small and in the accent: this setting only does something on Android Auto.
			android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(title.getText());
			int from = sb.length() + 2;
			sb.append("  ").append(v.getContext().getString(me.aap.fermata.R.string.settings_car_only).replace(' ', '\u00A0'));
			sb.setSpan(new android.text.style.RelativeSizeSpan(0.72f), from, sb.length(), 0);
			sb.setSpan(new android.text.style.ForegroundColorSpan(c.accent), from, sb.length(), 0);
			sb.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), from, sb.length(), 0);
			title.setText(sb);
		}

		ImageView icon = v.getIconView();
		// A settings page: the icon of the table in its category's colour, the description behind an (i). A popup with a few of
		// these rows (audio effects, sort) stays as compact as it was.
		if (v.getTag(R.id.settings_colour_tag) instanceof Integer colour) dress(v, o, c, icon, title, sub, colour);
		else if (icon.getVisibility() == android.view.View.VISIBLE) icon.setImageTintList(ColorStateList.valueOf(c.accent));

		if (icon.getVisibility() == android.view.View.VISIBLE) under(v, o, c, icon, title, sub);

		android.view.View value = v.findViewById(me.aap.utils.R.id.pref_value);
		if (value instanceof ImageView chevron) {
			chevron.setImageTintList(ColorStateList.valueOf(c.textSecondary));
		} else if (value instanceof CheckBox box) {
			box.setButtonTintList(ColorStateList.valueOf(c.accent));
		} else if (value instanceof TextView t && !(value instanceof CompoundButton)) {
			t.setTextColor(c.accent);
		}
	}
}
