package me.aap.fermata.ui.view;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewTreeObserver;
import android.webkit.WebView;
import android.widget.EditText;

import androidx.annotation.Nullable;

/**
 * An accent outline around what a keyboard's Tab and arrow keys are on, drawn over everything else, so nothing needs a look of its
 * own for it. It comes with the first of those keys and goes with the next touch or click. Not around a page, a video or a text
 * field, which show for themselves where the keys go.
 */
public final class FocusRing implements ViewTreeObserver.OnPreDrawListener {
	private final View decor;
	private final int out;
	private final float density;
	private final Rect at = new Rect();
	private final Rect now = new Rect();
	@Nullable
	private GradientDrawable ring;

	public FocusRing(Activity a) {
		decor = a.getWindow().getDecorView();
		density = a.getResources().getDisplayMetrics().density;
		out = Math.round(2 * density);
	}

	public boolean isShown() {
		return ring != null;
	}

	public void show() {
		if (ring != null) return;
		ring = new GradientDrawable();
		ring.setColor(Color.TRANSPARENT);
		ring.setStroke(Math.round(2.5f * density), EffectsUi.accent(decor.getContext()));
		at.setEmpty();
		decor.getOverlay().add(ring);
		decor.getViewTreeObserver().addOnPreDrawListener(this);
		decor.invalidate();
	}

	public void hide() {
		if (ring == null) return;
		decor.getViewTreeObserver().removeOnPreDrawListener(this);
		decor.getOverlay().remove(ring);
		ring = null;
	}

	@Override
	public boolean onPreDraw() {
		if (ring == null) return true;
		View f = decor.findFocus();
		if (!outlined(f) || !f.getGlobalVisibleRect(now)) now.setEmpty();
		else now.inset(-out, -out);
		// (Empty ones differ in where they are.)
		if (now.equals(at) || (now.isEmpty() && at.isEmpty())) return true;
		at.set(now);
		ring.setCornerRadius((f instanceof com.google.android.material.floatingactionbutton.FloatingActionButton) ?
				now.height() / 2f : 14 * density);
		ring.setBounds(at);
		return true;
	}

	private boolean outlined(@Nullable View f) {
		if ((f == null) || !f.isShown() || (f instanceof WebView) || (f instanceof VideoView) || (f instanceof EditText)) return false;
		// The whole tab, or its list.
		return (f.getWidth() < decor.getWidth() * 0.9f) || (f.getHeight() < decor.getHeight() * 0.5f);
	}
}
