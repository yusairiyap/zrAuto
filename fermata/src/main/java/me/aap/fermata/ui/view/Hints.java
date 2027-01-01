package me.aap.fermata.ui.view;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;

import java.util.ArrayList;
import java.util.List;

/** Explanations as pictures with a few words, in place of a paragraph. */
public final class Hints {
	private Hints() {
	}

	/** One point of a list: its icon and one short line. */
	public static LinearLayout row(Context ctx, @DrawableRes int icon, @StringRes int text, int colour, int textColour) {
		LinearLayout row = new LinearLayout(ctx);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setGravity(Gravity.CENTER_VERTICAL);
		row.setPadding(0, dp(ctx, 5), 0, dp(ctx, 5));
		ImageView iv = new ImageView(ctx);
		SettingsLook.badge(iv, icon, colour, false);
		row.addView(iv, new LinearLayout.LayoutParams(dp(ctx, SettingsLook.BADGE), dp(ctx, SettingsLook.BADGE)));
		TextView t = new TextView(ctx);
		t.setText(text);
		t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
		t.setTextColor(textColour);
		t.setPadding(dp(ctx, 14), 0, 0, 0);
		row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
		return row;
	}

	/** Two phones and what is (or is not) between them. */
	public static final class Link extends LinearLayout {
		private final ImageView between;
		private final List<ImageView> dots = new ArrayList<>();
		private final int on;
		private final int off;
		private int icon;

		public Link(Context ctx, int on, int off) {
			super(ctx);
			this.on = on;
			this.off = off;
			setOrientation(HORIZONTAL);
			setGravity(Gravity.CENTER);
			setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
			add(R_PHONE, 44, on);
			dots();
			between = add(0, 30, on);
			dots();
			add(R_PHONE, 44, on);
		}

		private static final int R_PHONE = me.aap.fermata.R.drawable.phone;

		private ImageView add(int res, int size, int colour) {
			ImageView v = new ImageView(getContext());
			if (res != 0) v.setImageResource(res);
			v.setImageTintList(ColorStateList.valueOf(colour));
			addView(v, new LayoutParams(dp(getContext(), size), dp(getContext(), size)));
			return v;
		}

		private void dots() {
			for (int i = 0; i < 3; i++) {
				ImageView v = add(me.aap.fermata.R.drawable.data_usage_dot, 5, on);
				((LayoutParams) v.getLayoutParams()).setMargins(dp(getContext(), 4), 0, dp(getContext(), 4), 0);
				dots.add(v);
			}
		}

		/** {@code linked}: the two could reach each other. */
		public void show(@DrawableRes int res, boolean linked) {
			if (icon == res) return;
			icon = res;
			between.setImageResource(res);
			ColorStateList c = ColorStateList.valueOf(linked ? on : off);
			between.setImageTintList(c);
			for (ImageView v : dots) v.setImageTintList(c);
		}
	}

	private static int dp(Context ctx, float v) {
		return Math.round(v * ctx.getResources().getDisplayMetrics().density);
	}
}
