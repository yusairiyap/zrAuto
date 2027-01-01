package me.aap.fermata.ui.view;

import android.content.Context;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.StringRes;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityDelegate;

/** What a keyboard and a mouse do ({@link me.aap.fermata.action.Shortcuts}, {@link RightClick}): the keys as caps, beside what they do. */
public final class ShortcutsCard {
	private ShortcutsCard() {
	}

	public static void show(MainActivityDelegate a) {
		Context ctx = a.getContext();
		SettingsStyle.Colors c = new SettingsStyle.Colors(ctx);
		LinearLayout list = new LinearLayout(ctx);
		list.setOrientation(LinearLayout.VERTICAL);
		list.setPadding(c.dp(4), 0, c.dp(4), c.dp(4));
		row(list, c, R.string.sc_play, "Space", "K");
		row(list, c, R.string.sc_seek, "J", "L");
		row(list, c, R.string.sc_song, "Ctrl \u2190", "Ctrl \u2192");
		row(list, c, R.string.sc_volume, "Ctrl \u2191", "Ctrl \u2193");
		row(list, c, R.string.sc_mute, "Ctrl M");
		row(list, c, R.string.sc_fullscreen, "F", "F11");
		row(list, c, R.string.sc_search, "/", "Ctrl F");
		row(list, c, R.string.sc_tab, "Ctrl 1-9", "Ctrl Tab");
		row(list, c, R.string.sc_refresh, "F5");
		row(list, c, R.string.sc_move, "\u2190 \u2191 \u2192 \u2193", "Enter");
		row(list, c, R.string.sc_scroll, "PgUp", "PgDn");
		row(list, c, R.string.sc_menu, ctx.getString(R.string.sc_right_click), "Shift F10");
		row(list, c, R.string.sc_back, "Esc");
		row(list, c, R.string.sc_list, "F1", "?");
		ScrollView scroll = new ScrollView(ctx);
		scroll.addView(list);
		a.createDialogBuilder(ctx)
				.setTitle(R.drawable.keyboard, R.string.keyboard_shortcuts)
				.setView(scroll)
				.setPositiveButton(android.R.string.ok, (d, i) -> d.dismiss())
				.show();
	}

	private static void row(LinearLayout list, SettingsStyle.Colors c, @StringRes int what, String... keys) {
		Context ctx = list.getContext();
		LinearLayout r = new LinearLayout(ctx);
		r.setGravity(Gravity.CENTER_VERTICAL);
		r.setMinimumHeight(c.dp(36));
		TextView t = text(ctx, c.textPrimary, 14);
		t.setText(what);
		r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
		for (String k : keys) {
			TextView cap = text(ctx, c.accent, 13);
			cap.setText(k);
			cap.setTypeface(Typeface.DEFAULT_BOLD);
			cap.setGravity(Gravity.CENTER);
			cap.setMinWidth(c.dp(28));
			cap.setPadding(c.dp(8), c.dp(4), c.dp(8), c.dp(4));
			cap.setBackground(c.rounded(c.tileFill, 8));
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
			lp.setMarginStart(c.dp(6));
			r.addView(cap, lp);
		}
		r.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
		r.setContentDescription(t.getText() + ": " + String.join(", ", keys));
		list.addView(r);
	}

	private static TextView text(Context ctx, int color, int sp) {
		TextView t = new com.google.android.material.textview.MaterialTextView(ctx);
		t.setTextColor(color);
		t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
		return t;
	}
}
