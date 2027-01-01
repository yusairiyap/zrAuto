package me.aap.fermata.ui.view;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;

import androidx.annotation.Nullable;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.constraintlayout.widget.Guideline;

import me.aap.fermata.R;

/**
 * @author Andrey Pavlenko
 */
public class SplitterView extends androidx.appcompat.widget.AppCompatImageView {

	public SplitterView(Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	public SplitterView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
	}

	@Override
	public boolean onTouchEvent(MotionEvent event) {
		switch (event.getActionMasked()) {
			case MotionEvent.ACTION_DOWN:
				return true;
			case MotionEvent.ACTION_MOVE:
				ConstraintLayout p = (ConstraintLayout) getParent();
				Guideline gl = p.findViewById(R.id.guideline);
				ConstraintLayout.LayoutParams params = (ConstraintLayout.LayoutParams) gl.getLayoutParams();
				// From the window's corner, which is not the screen's in a floating window.
				int[] at = new int[2];
				p.getRootView().getLocationOnScreen(at);
				params.guidePercent = (event.getRawY() - at[1]) / p.getRootView().getHeight();
				gl.setLayoutParams(params);
				return true;
			default:
				return false;
		}
	}
}
