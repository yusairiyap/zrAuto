package me.aap.utils.ui.menu;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.View;

import androidx.annotation.DrawableRes;
import androidx.annotation.IdRes;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import java.util.ArrayList;
import java.util.List;

import me.aap.utils.async.FutureSupplier;
import me.aap.utils.function.Consumer;
import me.aap.utils.function.Function;
import me.aap.utils.ui.menu.OverlayMenu.Builder;
import me.aap.utils.ui.menu.OverlayMenu.CloseHandler;
import me.aap.utils.ui.menu.OverlayMenu.SelectionHandler;

/**
 * Entries of a menu that belong together, put in a child menu to keep the menu itself short. Which of them apply is often
 * known only once they are added, so they are collected first: with none there is no child menu, and a single one goes
 * straight into the menu, as a child menu for it would only be one more tap.
 */
public final class MenuGroup implements Builder {
	private final Builder parent;
	private final List<Entry> entries = new ArrayList<>();
	@Nullable
	private SelectionHandler handler;
	@Nullable
	private OverlayMenuItem selected;

	private MenuGroup(Builder parent, @Nullable SelectionHandler handler) {
		this.parent = parent;
		this.handler = handler;
	}

	/**
	 * @param handler hears the entries that have no handler of their own
	 * @param fill    adds the entries, as it would to the menu itself (views can't be added)
	 */
	public static void add(Builder b, @IdRes int id, @DrawableRes int icon, @StringRes int title,
												 @Nullable SelectionHandler handler, Consumer<Builder> fill) {
		add(b, id, icon, b.getMenu().getContext().getString(title), handler, fill);
	}

	public static void add(Builder b, @IdRes int id, @DrawableRes int icon, CharSequence title,
												 @Nullable SelectionHandler handler, Consumer<Builder> fill) {
		MenuGroup g = new MenuGroup(b, handler);
		fill.accept(g);
		if (g.entries.isEmpty()) return;
		if (g.entries.size() == 1) {
			g.entries.get(0).addTo(b);
			return;
		}
		b.addItem(id, icon, title).setSubmenu(s -> {
			s.setSelectionHandler(g.handler);
			for (Entry e : g.entries) {
				OverlayMenuItem i = e.addTo(s);
				if (e == g.selected) s.setSelectedItem(i);
			}
		});
	}

	@Override
	public OverlayMenu getMenu() {
		return parent.getMenu();
	}

	@Override
	public OverlayMenuItem addItem(int id, Drawable icon, CharSequence title) {
		Entry e = new Entry(id, icon, title);
		entries.add(e);
		return e;
	}

	@Override
	public OverlayMenuItem addItem(int id, Drawable icon, CharSequence title, int relativeToId, boolean after) {
		for (int i = 0; i < entries.size(); i++) {
			if (entries.get(i).id != relativeToId) continue;
			Entry e = new Entry(id, icon, title);
			entries.add(after ? i + 1 : i, e);
			return e;
		}
		return addItem(id, icon, title);
	}

	@Override
	public Builder setSelectedItem(OverlayMenuItem item) {
		selected = item;
		return this;
	}

	/** The child menu's title is the group's own. */
	@Override
	public Builder setTitle(CharSequence title) {
		return this;
	}

	@Override
	public Builder setSelectionHandler(SelectionHandler selectionHandler) {
		handler = selectionHandler;
		return this;
	}

	@Override
	public View inflate(int layout) {
		throw new UnsupportedOperationException();
	}

	@Override
	public Builder setView(View view) {
		throw new UnsupportedOperationException();
	}

	@Override
	public Builder setCloseHandlerHandler(CloseHandler closeHandler) {
		throw new UnsupportedOperationException();
	}

	/** What was asked of an entry, done to the real one once it is known where that goes. */
	private final class Entry implements OverlayMenuItem {
		private final int id;
		private final Drawable icon;
		private final List<Consumer<OverlayMenuItem>> setup = new ArrayList<>(2);
		private CharSequence title;
		private Object data;
		private boolean hasHandler;

		Entry(int id, Drawable icon, CharSequence title) {
			this.id = id;
			this.icon = icon;
			this.title = title;
		}

		OverlayMenuItem addTo(Builder b) {
			OverlayMenuItem i = b.addItem(id, icon, title);
			if (!hasHandler && (handler != null)) i.setHandler(handler);
			for (Consumer<OverlayMenuItem> s : setup) s.accept(i);
			return i;
		}

		private OverlayMenuItem set(Consumer<OverlayMenuItem> s) {
			setup.add(s);
			return this;
		}

		@Override
		public Context getContext() {
			return getMenu().getContext();
		}

		@Override
		public int getItemId() {
			return id;
		}

		@Override
		public OverlayMenu getMenu() {
			return MenuGroup.this.getMenu();
		}

		@Override
		public boolean isLongClick() {
			return false;
		}

		@Override
		public CharSequence getTitle() {
			return title;
		}

		@Override
		public OverlayMenuItem setTitle(int title) {
			return setTitle(getContext().getString(title));
		}

		@Override
		public OverlayMenuItem setTitle(CharSequence title) {
			this.title = title;
			return this;
		}

		@Override
		public <T> OverlayMenuItem setData(T data) {
			this.data = data;
			return set(i -> i.setData(data));
		}

		@SuppressWarnings("unchecked")
		@Override
		public <T> T getData() {
			return (T) data;
		}

		@Override
		public OverlayMenuItem setChecked(boolean checked, boolean selectChecked) {
			return set(i -> i.setChecked(checked, selectChecked));
		}

		@Override
		public OverlayMenuItem setVisible(boolean visible) {
			return set(i -> i.setVisible(visible));
		}

		@Override
		public OverlayMenuItem setMultiLine(boolean multiLine) {
			return set(i -> i.setMultiLine(multiLine));
		}

		@Override
		public OverlayMenuItem setHandler(SelectionHandler h) {
			hasHandler = true;
			return set(i -> i.setHandler(h));
		}

		@Override
		public OverlayMenuItem setFutureSubmenu(Function<? super Builder, FutureSupplier<Void>> builder) {
			return set(i -> i.setFutureSubmenu(builder));
		}
	}
}
