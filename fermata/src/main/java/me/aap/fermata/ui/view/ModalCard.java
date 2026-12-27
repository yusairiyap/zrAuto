package me.aap.fermata.ui.view;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;

import me.aap.fermata.R;
import me.aap.fermata.action.CarNav;
import me.aap.fermata.ui.activity.MainActivityDelegate;

/**
 * What the cards over the whole app that are built in code share ({@link SyncPickCard}, {@link AutoSyncCard}): the dimmed
 * screen, the panel in the playlist picker's look that slides up, and the pieces it is made of.
 */
abstract class ModalCard {
	final MainActivityDelegate a;
	final ViewGroup host;
	/** The music palette's context. */
	final Context ctx;
	final SettingsStyle.Colors c;
	FrameLayout overlay;
	FrameLayout card;
	private boolean closing;

	ModalCard(MainActivityDelegate a, ViewGroup host) {
		this.a = a;
		this.host = host;
		this.ctx = EffectsUi.palette(a.getContext());
		this.c = new SettingsStyle.Colors(a.getContext());
	}

	/** The user closed the card: the close button, Back, a tap beside it. */
	abstract void onClosed();

	/** The room a card has at most, in pixels: {width, height}. */
	final int[] room(int maxWidthDp) {
		FrameLayout.LayoutParams lp = OverlayCard.params(a, host, Integer.MAX_VALUE, maxWidthDp);
		return new int[]{lp.width, lp.height};
	}

	/** Shows {@code content} as a card as wide as {@link #room} says and as tall as {@code height}, as far as there is room. */
	final void open(View content, int maxWidthDp, int height) {
		overlay = new FrameLayout(ctx);
		overlay.setClickable(true);
		overlay.setBackgroundColor(0x66000000);
		// Over the other cards, so one opened from them isn't behind; under the toasts (TopPopup).
		overlay.setElevation(c.dp(30));
		overlay.setOnClickListener(v -> close());
		// Car mode: the steering wheel moves through what is on the card, long previous closes it.
		CarNav.markModalScope(overlay, this::close);

		card = new FrameLayout(ctx);
		card.setClickable(true);
		int fill = MenuStyle.panelColor(ctx);
		card.setBackground(MenuStyle.panel(card, fill, c.dp(28)));
		if (!Glass.onMenus()) card.setElevation(c.dp(12));
		card.addView(content, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
		overlay.addView(card, OverlayCard.params(a, host, height, maxWidthDp));
		host.addView(overlay, new ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT));

		overlay.setAlpha(0f);
		overlay.animate().alpha(1f).setDuration(220).start();
		card.setTranslationY(c.dp(120));
		card.animate().translationY(0f).setDuration(260).setInterpolator(new DecelerateInterpolator(1.6f)).start();
	}

	/** How tall {@code v} is at this width. */
	static int heightOf(View v, int width) {
		v.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
		return v.getMeasuredHeight();
	}

	final boolean isShown() {
		return !closing && (overlay != null) && (overlay.getParent() != null);
	}

	final void close() {
		if (closing) return;
		dismiss();
		onClosed();
	}

	/** Takes the card away without {@link #onClosed}. */
	final void dismiss() {
		if (closing) return;
		closing = true;
		if (overlay == null) return;
		CarNav.release(overlay);
		overlay.animate().alpha(0f).setDuration(180).start();
		card.animate().translationY(c.dp(120)).setDuration(200).setInterpolator(new AccelerateInterpolator(1.4f))
				.withEndAction(() -> host.removeView(overlay)).start();
	}

	// ---- Pieces

	/** An icon in an accent disc, the title (with a line under it, if given), room for more, a close button. */
	final LinearLayout header(@DrawableRes int icon, CharSequence title, CharSequence sub) {
		LinearLayout h = new LinearLayout(ctx);
		h.setOrientation(LinearLayout.HORIZONTAL);
		h.setGravity(Gravity.CENTER_VERTICAL);
		FrameLayout disc = new FrameLayout(ctx);
		disc.setBackground(c.rounded(c.accent, 20));
		disc.addView(icon(icon, c.onAccent), new FrameLayout.LayoutParams(c.dp(20), c.dp(20), Gravity.CENTER));
		h.addView(disc, new LinearLayout.LayoutParams(c.dp(40), c.dp(40)));

		LinearLayout texts = new LinearLayout(ctx);
		texts.setOrientation(LinearLayout.VERTICAL);
		texts.setPadding(c.dp(12), 0, c.dp(8), 0);
		texts.addView(line(title, 18, c.textPrimary, true));
		if (sub != null) texts.addView(line(sub, 13, c.textSecondary, false));
		h.addView(texts, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));

		FrameLayout close = new FrameLayout(ctx);
		close.addView(icon(R.drawable.close_small, c.textSecondary), new FrameLayout.LayoutParams(c.dp(24), c.dp(24), Gravity.CENTER));
		button(close, 0, 22, R.string.close, this::close);
		h.addView(close, new LinearLayout.LayoutParams(c.dp(44), c.dp(44)));
		return h;
	}

	/** The one main button, as wide as the card. */
	final TextView mainButton() {
		TextView b = line("", 16, c.onAccent, true);
		b.setGravity(Gravity.CENTER);
		b.setPadding(c.dp(16), 0, c.dp(16), 0);
		b.setBackground(c.pressable(c.rounded(c.accent, 26)));
		b.setClickable(true);
		b.setFocusable(true);
		return b;
	}

	final void button(View v, int fill, float radiusDp, @StringRes int description, Runnable onClick) {
		v.setBackground(c.pressable(c.rounded(fill, radiusDp)));
		v.setClickable(true);
		v.setFocusable(true);
		if (description != 0) v.setContentDescription(ctx.getString(description));
		v.setOnClickListener(x -> onClick.run());
	}

	final ImageView icon(@DrawableRes int res, int color) {
		ImageView iv = new ImageView(ctx);
		iv.setImageResource(res);
		iv.setImageTintList(ColorStateList.valueOf(color));
		return iv;
	}

	/** One line of text, cut with "…" where it is too long. */
	final TextView line(CharSequence s, float sp, int color, boolean bold) {
		TextView t = new TextView(ctx);
		t.setText(s);
		t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
		t.setTextColor(color);
		t.setSingleLine(true);
		t.setEllipsize(TextUtils.TruncateAt.END);
		if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
		return t;
	}

	/** A picture with round corners; {@link #placeholder} until it has one. */
	final ImageView picture(float radiusDp) {
		ImageView iv = new ImageView(ctx);
		iv.setClipToOutline(true);
		iv.setOutlineProvider(new ViewOutlineProvider() {
			@Override
			public void getOutline(View v, Outline o) {
				o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), c.dp(radiusDp));
			}
		});
		return iv;
	}

	final void placeholder(ImageView iv, @DrawableRes int res) {
		iv.setBackgroundColor(c.tileFill);
		iv.setScaleType(ImageView.ScaleType.CENTER);
		iv.setImageResource(res);
		iv.setImageTintList(ColorStateList.valueOf(c.textSecondary));
	}

	final void setPicture(ImageView iv, android.graphics.Bitmap bm) {
		iv.setImageTintList(null);
		iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
		iv.setImageBitmap(bm);
	}

	/** A round tick: filled when on, a ring when off. */
	final class Tick extends FrameLayout {
		private final ImageView mark;
		private final float size;

		Tick(float sizeDp) {
			super(ModalCard.this.ctx);
			size = sizeDp;
			mark = icon(me.aap.utils.R.drawable.check, c.onAccent);
			int m = c.dp(sizeDp * 0.18f);
			LayoutParams lp = new LayoutParams(MATCH_PARENT, MATCH_PARENT);
			lp.setMargins(m, m, m, m);
			addView(mark, lp);
			set(false);
		}

		void set(boolean on) {
			mark.setVisibility(on ? VISIBLE : INVISIBLE);
			GradientDrawable d = c.rounded(on ? c.accent : 0x33000000, size / 2f);
			d.setStroke(c.dp(2), on ? c.accent : (c.textSecondary & 0x00FFFFFF) | 0xB0000000);
			setBackground(d);
		}
	}
}
