package me.aap.utils.ui.view;

import android.graphics.Canvas;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.OrientationHelper;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.RecyclerView.ViewHolder;

import java.util.Collections;
import java.util.List;

import me.aap.utils.ui.UiUtils;

/**
 * @author Andrey Pavlenko
 */
public abstract class MovableRecyclerViewAdapter<VH extends ViewHolder>
		extends RecyclerView.Adapter<VH> {
	private boolean isCallbackCall;

	protected abstract void onItemDismiss(int position);

	protected abstract boolean onItemMove(int fromPosition, int toPosition);

	protected boolean isLongPressDragEnabled() {
		return true;
	}

	protected boolean isItemViewSwipeEnabled() {
		return true;
	}

	/** Called when an item starts being dragged (by a long press or {@code ItemTouchHelper#startDrag}). */
	protected void onDragStarted(@NonNull ViewHolder vh) {
	}

	/** Called when the user releases an item after a drag or swipe gesture. */
	protected void onDragEnded(@NonNull ViewHolder vh) {
	}

	public boolean isCallbackCall() {
		return isCallbackCall;
	}

	public ItemTouchHelper.Callback getItemTouchCallback() {
		return new ItemTouchHelper.Callback() {
			/** Which way the item is being dragged: the list only scrolls along with it, never against. */
			private float lastDy;
			private int dragDir;

			@Override
			public void onChildDraw(@NonNull Canvas c, @NonNull RecyclerView rv, @NonNull ViewHolder vh,
															float dX, float dY, int state, boolean active) {
				if ((state == ItemTouchHelper.ACTION_STATE_DRAG) && active &&
						(Math.abs(dY - lastDy) > UiUtils.toPx(rv.getContext(), 2))) {
					dragDir = (dY > lastDy) ? 1 : -1;
					lastDy = dY;
				}
				super.onChildDraw(c, rv, vh, dX, dY, state, active);
			}

			/**
			 * The list's padding is the room the bars take (the tool bar above, the nav bar and control panel below), and an
			 * item counts as out of bounds as soon as it enters it: the list scrolled away under an item only just moved.
			 * Only the outer half of the padding scrolls, and only the way the item is going.
			 */
			@Override
			public int interpolateOutOfBoundsScroll(@NonNull RecyclerView rv, int viewSize,
																							int viewSizeOutOfBounds, int totalSize,
																							long msSinceStartScroll) {
				if (Integer.signum(viewSizeOutOfBounds) != dragDir) return 0;
				int slack = ((viewSizeOutOfBounds > 0) ? rv.getPaddingBottom() : rv.getPaddingTop()) / 2;
				int out = Math.abs(viewSizeOutOfBounds) - slack;
				if (out <= 0) return 0;
				return super.interpolateOutOfBoundsScroll(rv, viewSize, dragDir * out, totalSize, msSinceStartScroll);
			}

			/** As the default, but without jumping by the list's top padding, which it leaves out of the offset. */
			@Override
			public void onMoved(@NonNull RecyclerView rv, @NonNull ViewHolder vh, int fromPos,
													@NonNull ViewHolder target, int toPos, int x, int y) {
				if (!(rv.getLayoutManager() instanceof LinearLayoutManager lm)) {
					super.onMoved(rv, vh, fromPos, target, toPos, x, y);
					return;
				}
				OrientationHelper h = OrientationHelper.createVerticalHelper(lm);
				int pad = h.getStartAfterPadding();
				int start = (fromPos > toPos) ? h.getDecoratedStart(target.itemView) :
						h.getDecoratedEnd(target.itemView) - h.getDecoratedMeasurement(vh.itemView);
				lm.scrollToPositionWithOffset(toPos, start - pad);
			}

			/**
			 * The default swaps two items only once the dragged one is past the far edge of the other: a card of a grid at
			 * the side of the screen, or the last row, has no room for that. Here it is enough that its middle is over the
			 * other one. Only for items of about one size (with others the two would keep changing places): the columns of a grid
			 * differ by a pixel when the screen's width does not divide evenly.
			 */
			@Override
			public ViewHolder chooseDropTarget(@NonNull ViewHolder selected, @NonNull List<ViewHolder> targets,
																				 int curX, int curY) {
				int w = selected.itemView.getWidth();
				int h = selected.itemView.getHeight();
				int cx = curX + w / 2;
				int cy = curY + h / 2;
				ViewHolder over = null;
				for (ViewHolder t : targets) {
					View v = t.itemView;
					if (differ(v.getWidth(), w) || differ(v.getHeight(), h)) return super.chooseDropTarget(selected, targets, curX, curY);
					if ((cx >= v.getLeft()) && (cx < v.getRight()) && (cy >= v.getTop()) && (cy < v.getBottom())) over = t;
				}
				return over;
			}

			private boolean differ(int size1, int size2) {
				return Math.abs(size1 - size2) > Math.max(size1, size2) / 10;
			}

			@Override
			public boolean isLongPressDragEnabled() {
				return MovableRecyclerViewAdapter.this.isLongPressDragEnabled();
			}

			@Override
			public boolean isItemViewSwipeEnabled() {
				return MovableRecyclerViewAdapter.this.isItemViewSwipeEnabled();
			}

			@Override
			public int getMovementFlags(@NonNull RecyclerView recyclerView,
																	@NonNull ViewHolder viewHolder) {
				int dragFlags = ItemTouchHelper.UP | ItemTouchHelper.DOWN | ItemTouchHelper.LEFT |
						ItemTouchHelper.RIGHT;
				int swipeFlags = ItemTouchHelper.START | ItemTouchHelper.END;
				return makeMovementFlags(dragFlags, swipeFlags);
			}

			@Override
			public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull ViewHolder viewHolder,
														@NonNull ViewHolder target) {
				int from = viewHolder.getAdapterPosition();
				int to = target.getAdapterPosition();
				isCallbackCall = true;

				if (MovableRecyclerViewAdapter.this.onItemMove(from, to)) {
					notifyItemMoved(from, to);
					isCallbackCall = false;
					return true;
				} else {
					isCallbackCall = false;
					return false;
				}
			}

			@Override
			public void onSelectedChanged(@Nullable ViewHolder viewHolder, int actionState) {
				super.onSelectedChanged(viewHolder, actionState);
				if ((viewHolder != null) && (actionState == ItemTouchHelper.ACTION_STATE_DRAG)) {
					lastDy = 0;
					dragDir = 0;
					MovableRecyclerViewAdapter.this.onDragStarted(viewHolder);
				}
			}

			@Override
			public void clearView(@NonNull RecyclerView recyclerView, @NonNull ViewHolder viewHolder) {
				super.clearView(recyclerView, viewHolder);
				MovableRecyclerViewAdapter.this.onDragEnded(viewHolder);
			}

			@Override
			public void onSwiped(@NonNull ViewHolder viewHolder, int direction) {
				int pos = viewHolder.getAdapterPosition();
				isCallbackCall = true;
				MovableRecyclerViewAdapter.this.onItemDismiss(pos);
				isCallbackCall = false;
				notifyItemRemoved(pos);
			}
		};
	}

	protected void move(List<?> list, int fromPosition, int toPosition) {
		if (fromPosition < toPosition) {
			for (int i = fromPosition; i < toPosition; i++) {
				swap(list, i, i + 1);
			}
		} else {
			for (int i = fromPosition; i > toPosition; i--) {
				swap(list, i, i - 1);
			}
		}
	}

	protected void swap(List<?> list, int fromPosition, int toPosition) {
		Collections.swap(list, fromPosition, toPosition);
	}
}
