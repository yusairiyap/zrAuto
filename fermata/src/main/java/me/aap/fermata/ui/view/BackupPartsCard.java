package me.aap.fermata.ui.view;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.AttrRes;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.appcompat.widget.SwitchCompat;

import java.util.EnumSet;
import java.util.Map;
import java.util.function.Consumer;

import me.aap.fermata.R;
import me.aap.fermata.action.CarNav;
import me.aap.fermata.backup.BackupArchive;
import me.aap.fermata.backup.BackupPart;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.utils.log.Log;

/**
 * What to back up, or what to restore: a card in the look of {@link DownloadPicker} with a switch per {@link BackupPart} there
 * is, all of them on, and one button, which says how much it comes to.
 */
public final class BackupPartsCard {
	private static BackupPartsCard open;

	private final Context ctx;
	private final ViewGroup host;
	private final float density;
	private final int primary;
	private final int secondary;
	private final int accent;
	private final int onAccent;
	private final BackupArchive.Contents contents;
	private final EnumSet<BackupPart> on;
	private FrameLayout overlay;
	private FrameLayout card;
	private TextView button;
	@StringRes
	private int buttonText;
	private boolean dismissing;

	private BackupPartsCard(Context ctx, ViewGroup host, BackupArchive.Contents contents) {
		this.ctx = ctx;
		this.host = host;
		this.contents = contents;
		on = EnumSet.copyOf(contents.parts.keySet());
		density = ctx.getResources().getDisplayMetrics().density;
		primary = color(R.attr.musicTextPrimary);
		secondary = color(R.attr.musicTextSecondary);
		accent = EffectsUi.accent(ctx);
		onAccent = EffectsUi.onAccent(accent);
	}

	/** @param contents what there is to choose from, at least one part */
	public static void show(@NonNull MainActivityDelegate a, @DrawableRes int icon, @StringRes int title, @StringRes int sub,
													@StringRes int button, @NonNull BackupArchive.Contents contents,
													@NonNull Consumer<EnumSet<BackupPart>> chosen) {
		dismissOpen();
		ViewGroup host = a.findViewById(R.id.main_activity);
		if (host == null) {
			Log.e("No view to show the backup card over");
			return;
		}
		BackupPartsCard c = new BackupPartsCard(EffectsUi.palette(a.getContext()), host, contents);
		c.buttonText = button;
		open = c;
		c.build(a, icon, title, sub, chosen);
	}

	/** Closes the card if it is open (for the back button); returns whether it was. */
	public static boolean dismissOpen() {
		BackupPartsCard c = open;
		if ((c == null) || (c.overlay == null) || (c.overlay.getParent() == null)) {
			open = null;
			return false;
		}
		c.dismiss();
		return true;
	}

	private void build(MainActivityDelegate a, @DrawableRes int icon, @StringRes int title, @StringRes int sub,
										 Consumer<EnumSet<BackupPart>> chosen) {
		overlay = new FrameLayout(ctx);
		overlay.setClickable(true);
		overlay.setFocusable(false);
		overlay.setElevation(dp(30));
		overlay.setBackgroundColor(0x55000000);
		overlay.setOnClickListener(v -> dismiss());
		// Car mode: the steering wheel moves through the rows, long previous closes.
		CarNav.markModalScope(overlay, this::dismiss);
		overlay.setAlpha(0f);

		LinearLayout root = new LinearLayout(ctx);
		root.setOrientation(LinearLayout.VERTICAL);
		root.setPadding(dp(16), dp(16), dp(16), dp(16));

		LinearLayout header = new LinearLayout(ctx);
		header.setOrientation(LinearLayout.HORIZONTAL);
		header.setGravity(Gravity.CENTER_VERTICAL);
		header.setPadding(dp(8), dp(2), dp(8), dp(10));
		ImageView hi = new ImageView(ctx);
		hi.setImageResource(icon);
		hi.setImageTintList(ColorStateList.valueOf(accent));
		header.addView(hi, new LinearLayout.LayoutParams(dp(26), dp(26)));
		LinearLayout titles = new LinearLayout(ctx);
		titles.setOrientation(LinearLayout.VERTICAL);
		titles.setPadding(dp(12), 0, 0, 0);
		titles.addView(text(ctx.getString(title), 18, primary, true));
		TextView st = text(ctx.getString(sub), 13, secondary, false);
		st.setMaxLines(3);
		titles.addView(st);
		header.addView(titles, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
		root.addView(header, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

		LinearLayout rows = new LinearLayout(ctx);
		rows.setOrientation(LinearLayout.VERTICAL);
		int i = 0;
		int n = contents.parts.size();
		for (Map.Entry<BackupPart, BackupArchive.Size> e : contents.parts.entrySet()) {
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
			lp.topMargin = (i == 0) ? 0 : dp(3);
			rows.addView(row(e.getKey(), e.getValue(), i++, n), lp);
		}
		ScrollView scroll = new ScrollView(ctx);
		scroll.setVerticalScrollBarEnabled(false);
		scroll.addView(rows, new ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		root.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f));

		LinearLayout buttons = new LinearLayout(ctx);
		buttons.setOrientation(LinearLayout.HORIZONTAL);
		TextView cancel = pill(ctx.getString(R.string.cancel), color(R.attr.musicChipFill), primary);
		cancel.setOnClickListener(v -> dismiss());
		buttons.addView(cancel, new LinearLayout.LayoutParams(0, dp(48), 2f));
		button = pill("", accent, onAccent);
		button.setOnClickListener(v -> {
			if (on.isEmpty() || dismissing) return;
			dismiss();
			chosen.accept(EnumSet.copyOf(on));
		});
		LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, dp(48), 3f);
		blp.setMarginStart(dp(8));
		buttons.addView(button, blp);
		LinearLayout.LayoutParams bslp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		bslp.topMargin = dp(12);
		root.addView(buttons, bslp);
		updateButton();

		card = new FrameLayout(ctx);
		card.setClickable(true);
		int fill = color(R.attr.musicPanelFill);
		// Glass with the UI style's glass on menus and dialogs (MenuStyle#panel).
		card.setBackground(MenuStyle.panel(card, fill, dp(28)));
		card.setElevation(dp(12));
		card.addView(root, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

		FrameLayout.LayoutParams lp = OverlayCard.params(a, host, 0);
		int w = View.MeasureSpec.makeMeasureSpec(Math.max(0, lp.width - dp(32)), View.MeasureSpec.EXACTLY);
		header.measure(w, View.MeasureSpec.UNSPECIFIED);
		rows.measure(w, View.MeasureSpec.UNSPECIFIED);
		overlay.addView(card, OverlayCard.params(a, host, header.getMeasuredHeight() + rows.getMeasuredHeight() + dp(32 + 12 + 48)));
		host.addView(overlay, new ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT));

		card.setTranslationY(dp(120));
		card.setAlpha(0f);
		card.animate().translationY(0f).alpha(1f).setDuration(260)
				.setInterpolator(new DecelerateInterpolator(1.6f)).start();
		overlay.animate().alpha(1f).setDuration(220).start();
	}

	private View row(BackupPart part, BackupArchive.Size size, int index, int count) {
		LinearLayout row = new LinearLayout(ctx);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setGravity(Gravity.CENTER_VERTICAL);
		row.setPadding(dp(14), dp(6), dp(12), dp(6));
		row.setMinimumHeight(dp(64));
		// Joined into one block, as the rows of the settings are.
		float top = (index == 0) ? Expressive.OUTER : Expressive.INNER;
		float bottom = (index == count - 1) ? Expressive.OUTER : Expressive.INNER;
		row.setBackground(pressable(color(R.attr.musicChipFill), top, bottom, accent));
		row.setClickable(true);
		row.setFocusable(true);

		ImageView iv = new ImageView(ctx);
		iv.setImageResource(part.icon);
		iv.setImageTintList(ColorStateList.valueOf(accent));
		row.addView(iv, new LinearLayout.LayoutParams(dp(24), dp(24)));

		LinearLayout texts = new LinearLayout(ctx);
		texts.setOrientation(LinearLayout.VERTICAL);
		texts.setPadding(dp(14), 0, dp(10), 0);
		TextView name = text(ctx.getString(part.title), 15, primary, true);
		name.setSingleLine(true);
		texts.addView(name);
		// The big ones say how big, which is what one decides by; the others what they are.
		boolean big = !part.needsRestart() && (size.bytes > 0);
		TextView detail = text(big ? ctx.getResources().getQuantityString(R.plurals.backup_part_size, size.items, size.items,
						Formatter.formatShortFileSize(ctx, size.bytes)) :
				ctx.getString(part.sub), 12, secondary, false);
		detail.setMaxLines(3);
		detail.setEllipsize(TextUtils.TruncateAt.END);
		texts.addView(detail);
		row.addView(texts, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));

		SwitchCompat s = new SwitchCompat(ctx);
		SwitchStyle.apply(s, ctx);
		s.setChecked(true);
		// The row is the button; its switch only shows the state.
		s.setClickable(false);
		s.setFocusable(false);
		row.addView(s, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
		row.setTag(part);
		row.setContentDescription(ctx.getString(part.title));
		row.setOnClickListener(v -> {
			boolean checked = !s.isChecked();
			s.setChecked(checked);
			if (checked) on.add(part);
			else on.remove(part);
			updateButton();
		});
		return row;
	}

	private void updateButton() {
		long bytes = contents.bytes(on);
		String t = ctx.getString(buttonText);
		button.setText((bytes < 1_000_000) ? t : t + " · " + Formatter.formatShortFileSize(ctx, bytes));
		button.setEnabled(!on.isEmpty());
		button.setAlpha(on.isEmpty() ? 0.4f : 1f);
	}

	private void dismiss() {
		if (dismissing) return;
		dismissing = true;
		overlay.animate().alpha(0f).setDuration(180).start();
		card.animate().translationY(dp(120)).alpha(0f).setDuration(200)
				.setInterpolator(new AccelerateInterpolator(1.4f)).withEndAction(() -> {
					host.removeView(overlay);
					if (open == this) open = null;
				}).start();
	}

	private TextView text(String s, float sp, int color, boolean bold) {
		TextView t = new TextView(ctx);
		t.setText(s);
		t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
		t.setTextColor(color);
		if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
		return t;
	}

	private TextView pill(String label, int fill, int color) {
		TextView t = text(label, 14, color, true);
		t.setGravity(Gravity.CENTER);
		t.setSingleLine(true);
		t.setPadding(dp(8), 0, dp(8), 0);
		t.setBackground(pressable(fill, 24, 24, primary));
		t.setClickable(true);
		t.setFocusable(true);
		return t;
	}

	private Drawable pressable(int fill, float top, float bottom, int focus) {
		StateListDrawable states = new StateListDrawable();
		GradientDrawable focused = shape(fill, top, bottom);
		focused.setStroke(dp(2), focus);
		states.addState(new int[]{android.R.attr.state_focused}, focused);
		states.addState(new int[]{}, shape(fill, top, bottom));
		return new RippleDrawable(ColorStateList.valueOf(color(R.attr.musicChipRipple)), states, shape(0xFF000000, top, bottom));
	}

	private GradientDrawable shape(int fill, float top, float bottom) {
		GradientDrawable d = new GradientDrawable();
		d.setColor(fill);
		float t = dp(top);
		float b = dp(bottom);
		d.setCornerRadii(new float[]{t, t, t, t, b, b, b, b});
		return d;
	}

	private int color(@AttrRes int attr) {
		TypedValue tv = new TypedValue();
		ctx.getTheme().resolveAttribute(attr, tv, true);
		return tv.data;
	}

	private int dp(float v) {
		return Math.round(v * density);
	}
}
