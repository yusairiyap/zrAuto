package me.aap.fermata.ui.view;

import android.animation.ValueAnimator;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityDelegate;

/**
 * From a search result to the setting itself: the page that opens next asks {@link #take} which setting was picked, scrolls to
 * it and lights it up with {@link #flash}. Back from that page returns to the results.
 */
public final class SettingsJump {
	/** The setting to show: its title's id, or (a row with a made-up title, a key) its text. */
	public record Target(int title, @Nullable CharSequence text) {
		public boolean is(int otherTitle, @Nullable CharSequence otherText) {
			if (title != 0) return title == otherTitle;
			return (text != null) && (otherText != null) && text.toString().contentEquals(otherText);
		}
	}

	@Nullable
	private static Target pending;
	private static long asked;
	/** The page the last result opened, 0 once it was left some other way. */
	private static int openedPage;
	private static boolean expectPage;

	private SettingsJump() {
	}

	/** The next settings page to come up shows this setting. */
	public static void ask(@NonNull Target t) {
		pending = t;
		asked = android.os.SystemClock.uptimeMillis();
	}

	/** A result is being opened: Back from the page it opens goes to the search again. */
	public static void openedFromSearch() {
		pending = null;
		expectPage = true;
		openedPage = 0;
	}

	/** The setting to show, once; one asked for long ago (its page never came) is forgotten. */
	@Nullable
	public static Target take() {
		Target t = pending;
		pending = null;
		return ((t == null) || (android.os.SystemClock.uptimeMillis() - asked > 4000)) ? null : t;
	}

	/** A settings page came up. */
	public static void pageShown(int fragmentId) {
		if (!expectPage) return;
		expectPage = false;
		openedPage = fragmentId;
	}

	/** A settings page went away (to another one, or out of the settings). */
	public static void pageHidden(int fragmentId) {
		if (openedPage == fragmentId) openedPage = 0;
	}

	/** Back on a page a search result opened: to the results. */
	public static boolean back(MainActivityDelegate a, int fragmentId) {
		if (openedPage != fragmentId) return false;
		openedPage = 0;
		a.showFragment(R.id.search_settings_fragment);
		return true;
	}

	/** The row lit last (the tests look at it). */
	private static java.lang.ref.WeakReference<View> lit = new java.lang.ref.WeakReference<>(null);

	@Nullable
	public static View lastLit() {
		return lit.get();
	}

	/** Lights the row up, a few soft pulses in the accent. */
	public static void flash(@NonNull View row) {
		lit = new java.lang.ref.WeakReference<>(row);
		SettingsStyle.Colors c = new SettingsStyle.Colors(row.getContext());
		GradientDrawable ring = new GradientDrawable();
		ring.setCornerRadius(c.dp(16));
		ring.setColor((c.accent & 0xFFFFFF) | 0x2E000000);
		ring.setStroke(c.dp(2), c.accent);
		ring.setAlpha(0);
		row.setForeground(ring);
		ValueAnimator an = ValueAnimator.ofFloat(0f, 1f);
		an.setDuration(2400);
		an.addUpdateListener(v -> {
			float t = (Float) v.getAnimatedValue();
			// Two pulses and out.
			ring.setAlpha(Math.round(255 * (float) Math.pow(Math.sin(Math.PI * 2 * t), 2)));
		});
		an.addListener(new android.animation.AnimatorListenerAdapter() {
			@Override
			public void onAnimationEnd(@NonNull android.animation.Animator animation) {
				if (row.getForeground() == ring) row.setForeground(null);
			}
		});
		an.start();
	}
}
