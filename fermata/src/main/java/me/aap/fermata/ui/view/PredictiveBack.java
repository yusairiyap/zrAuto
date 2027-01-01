package me.aap.fermata.ui.view;

import static android.view.View.VISIBLE;

import android.animation.ValueAnimator;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

import androidx.activity.BackEventCompat;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.welcome.WelcomeWizard;
import me.aap.utils.ui.fragment.ActivityFragment;

/**
 * The back gesture shown while the finger still moves (Android 14 and later): what Back would close, the card or menu on top, else the
 * settings page or folder, shrinks a little and leans the way of the finger. Let go, it closes and what it was opened from
 * settles in; moved back, it returns. Nothing moves where Back would only leave the app or do something else: a tab's own
 * first page, a web page, video, the welcome pages.
 */
public final class PredictiveBack {
	private static final float PAGE_SHRINK = 0.08f;
	private static final float CARD_SHRINK = 0.1f;
	private static final long SETTLE_MS = 260;
	private static final PathInterpolator EASE = new PathInterpolator(0.1f, 0.1f, 0f, 1f);

	/** What moves with the finger now, and how it may move. */
	@Nullable
	private View view;
	private boolean card;
	@Nullable
	private ValueAnimator settling;
	@Nullable
	private View settled;

	public void started(MainActivityDelegate a) {
		started(find(a));
	}

	private void started(@Nullable View v) {
		finishSettling();
		view = v;
	}

	public void progressed(float progress, boolean fromLeft) {
		View v = view;
		if ((v == null) || (v.getWidth() == 0)) return;
		float p = EASE.getInterpolation(Math.max(0f, Math.min(1f, progress)));
		float s = 1f - (card ? CARD_SHRINK : PAGE_SHRINK) * p;
		v.setScaleX(s);
		v.setScaleY(s);
		// As far as the shrinking leaves room for on that side.
		v.setTranslationX((fromLeft ? 1 : -1) * v.getWidth() * (1f - s) / 2f * 0.6f);
	}

	public void cancelled() {
		View v = view;
		view = null;
		if (v != null) settle(v, v.getScaleX());
	}

	/** The gesture went through: {@code back} does it, and what is on screen after it settles from where the page was held. */
	public void done(@Nullable MainActivityDelegate a, Runnable back) {
		View v = view;
		view = null;
		float s = (v == null) ? 1f : v.getScaleX();
		back.run();
		if ((v == null) || (s == 1f)) return;
		if (card) {
			// Slides or fades away as it is, by its own closing; one that stayed (a menu back at the one before it) returns.
			v.postDelayed(() -> {
				if (view != v) settle(v, v.getScaleX());
			}, 320);
			return;
		}
		ActivityFragment f = (a == null) ? null : a.getActiveFragment();
		View now = (f == null) ? null : f.getView();
		if ((now == null) || (now == v)) {
			settle(v, s);
			return;
		}
		// Another page: this one fades out where it is, that one comes up to its size.
		v.postDelayed(() -> {
			if ((view != v) && (settled != v)) place(v, 1f, 0f);
		}, 400);
		settle(now, s);
	}

	private static void place(View v, float scale, float x) {
		v.setScaleX(scale);
		v.setScaleY(scale);
		v.setTranslationX(x);
	}

	private void finishSettling() {
		ValueAnimator a = settling;
		if (a != null) a.end();
	}

	/** With an animator of its own: the pages fade with the view's, and starting or cancelling that one would end the other. */
	private void settle(View v, float from) {
		finishSettling();
		float x = v.getTranslationX();
		if ((from == 1f) && (x == 0f)) return;
		place(v, from, x);
		ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
		a.setDuration(SETTLE_MS);
		a.setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f));
		a.addUpdateListener(u -> {
			float f = (float) u.getAnimatedValue();
			place(v, from + (1f - from) * f, x * (1f - f));
		});
		a.addListener(new android.animation.AnimatorListenerAdapter() {
			@Override
			public void onAnimationEnd(android.animation.Animator an) {
				place(v, 1f, 0f);
				if (settling == an) {
					settling = null;
					settled = null;
				}
			}
		});
		settling = a;
		settled = v;
		a.start();
	}

	// ---- What Back would close ----

	/** In the order MainActivityDelegate#onBackPressed asks them. */
	@Nullable
	private View find(MainActivityDelegate a) {
		card = true;
		if (WelcomeWizard.isOpen()) return null;
		View c = topCard(a.findViewById(R.id.main_activity));
		if (c != null) return c;
		if (a.isVideoMode() || a.isKeyboardShown()) return null;
		if ((a.getActiveMenu() instanceof View m) && m.isShown()) return m;
		card = false;
		ActivityFragment f = a.getActiveFragment();
		View v = (f == null) ? null : f.getView();
		if ((v == null) || !isPage(f, a.getActiveNavItemId())) return null;
		return v;
	}

	/** Whether Back goes from the page {@code f} shows to the one before it. */
	private static boolean isPage(ActivityFragment f, int tab) {
		int id = f.getFragmentId();
		if ((id == R.id.youtube_fragment) || (id == R.id.web_browser_fragment)) return false;
		return !f.isRootPage() || (id != tab);
	}

	/** The card on top of the app: they all are a plain full size layer on the app's root, dimming it, with the card in it. */
	@Nullable
	static View topCard(@Nullable ViewGroup root) {
		if (root == null) return null;
		View top = null;
		for (int i = 0; i < root.getChildCount(); i++) {
			View v = root.getChildAt(i);
			if ((v.getClass() != FrameLayout.class) || (v.getId() != View.NO_ID) || !v.isClickable() || (v.getVisibility() != VISIBLE)) continue;
			if ((v.getAlpha() > 0f) && ((top == null) || (v.getElevation() >= top.getElevation()))) top = v;
		}
		if (!(top instanceof ViewGroup g)) return null;
		for (int i = g.getChildCount() - 1; i >= 0; i--) if (g.getChildAt(i).getVisibility() == VISIBLE) return g.getChildAt(i);
		return null;
	}

	// ---- Cards with a Back of their own ----

	/** For a card that is asked before a fullscreen web page is: {@code back} closes it, and it follows the finger too. */
	@RequiresApi(33)
	public static android.window.OnBackInvokedCallback guard(View card, Runnable back) {
		return (Build.VERSION.SDK_INT >= 34) ? new Guard(card, back) : back::run;
	}

	@RequiresApi(34)
	private static final class Guard implements android.window.OnBackAnimationCallback {
		private final PredictiveBack back = new PredictiveBack();
		private final View view;
		private final Runnable close;

		Guard(View view, Runnable close) {
			this.view = view;
			this.close = close;
		}

		@Override
		public void onBackStarted(@NonNull android.window.BackEvent e) {
			back.card = true;
			back.started(view);
		}

		@Override
		public void onBackProgressed(@NonNull android.window.BackEvent e) {
			back.progressed(e.getProgress(), e.getSwipeEdge() != android.window.BackEvent.EDGE_RIGHT);
		}

		@Override
		public void onBackCancelled() {
			back.cancelled();
		}

		@Override
		public void onBackInvoked() {
			back.done(null, close);
		}
	}

	public static boolean isFromLeft(BackEventCompat e) {
		return e.getSwipeEdge() != BackEventCompat.EDGE_RIGHT;
	}
}
