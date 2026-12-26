package me.aap.fermata.ui.fragment;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

import me.aap.fermata.R;
import me.aap.fermata.discover.CarButton;
import me.aap.fermata.discover.DiscoverPrefs;
import me.aap.fermata.media.lib.MediaLib.Item;
import me.aap.fermata.media.lib.MediaLib.Playlist;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.ui.menu.OverlayMenu;

/**
 * Settings &gt; Android Auto &gt; Now playing buttons: which buttons the screen of what plays that Android Auto draws has, and in what
 * order ({@link CarButton}).
 */
public class CarButtonsFragment extends ReorderListFragment {

	@Override
	public int settingsEntryTitle() {
		return R.string.settings_group_car;
	}

	@Override
	public int getFragmentId() {
		return R.id.car_buttons_fragment;
	}

	@Override
	public CharSequence getTitle() {
		return getString(R.string.car_buttons);
	}

	private static PreferenceStore prefs() {
		return DiscoverPrefs.store();
	}

	@Override
	protected List<Row> loadRows() {
		Context ctx = delegate().getContext();
		List<Row> l = new ArrayList<>();
		for (var e : CarButton.all().entrySet()) {
			CarButton b = e.getKey();
			l.add(new Row(b.name(), b.icon, ctx.getString(b.title), (b.sub == 0) ? null : ctx.getString(b.sub), e.getValue()));
		}
		return l;
	}

	@Override
	protected void saveOrder(List<String> keys) {
		CarButton.setOrder(keys);
	}

	@Override
	protected void setChecked(String key, boolean checked) {
		CarButton.setShown(CarButton.valueOf(key), checked);
	}

	@Override
	protected void showRowMenu(Row row) {
		delegate().getContextMenu().show(b -> {
			b.setTitle(row.title.toString());
			b.addItem(R.id.nav_tab_visibility, row.checked ? me.aap.utils.R.drawable.check_box : me.aap.utils.R.drawable.check_box_blank,
					row.checked ? R.string.nav_tab_hide : R.string.nav_tab_show).setHandler(i -> {
				setChecked(row.key, !row.checked);
				reload();
				return true;
			});
		});
	}

	@Override
	protected void onReset() {
		try (var e = prefs().editPreferenceStore()) {
			e.removePref(DiscoverPrefs.CAR_BUTTONS);
			e.removePref(DiscoverPrefs.CAR_PLAYLIST);
		}
	}

	@Override
	protected int resetTitle() {
		return R.string.car_media_reset;
	}

	@Override
	protected int resetQuestion() {
		return R.string.car_buttons_reset_question;
	}

	@Override
	protected boolean showsHint() {
		return true;
	}

	@Override
	protected int hintRes() {
		return R.string.car_buttons_hint;
	}

	@Override
	protected void goBack() {
		delegate().showFragment(R.id.settings_fragment);
	}

	@Override
	protected View createExtraHeader() {
		LinearLayout box = new LinearLayout(palette);
		box.setOrientation(LinearLayout.VERTICAL);
		addActionRow(box, R.string.car_buttons_playlist, R.string.car_buttons_playlist_sub, R.drawable.playlist_add, this::pickPlaylist);
		section(box, R.string.car_buttons_section);
		box.setLayoutParams(new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		return box;
	}

	/** The one last added to, or always the same one; the one it is now is marked. */
	private void pickPlaylist() {
		delegate().getLib().getPlaylists().getUnsortedChildren().main().onSuccess(children -> {
			if (isHidden() || !isAdded()) return;
			String cur = prefs().getStringPref(DiscoverPrefs.CAR_PLAYLIST);
			delegate().getContextMenu().show(b -> {
				b.setTitle(R.string.car_buttons_playlist);
				boolean found = false;
				for (Item i : children) found |= i.getId().equals(cur);
				add(b, R.string.car_buttons_playlist_last, null, null, !found);
				for (Item i : children) if (i instanceof Playlist p) add(b, 0, p.getName(), p.getId(), p.getId().equals(cur));
			});
		});
	}

	private void add(OverlayMenu.Builder b, int title, String name, String id, boolean picked) {
		CharSequence t = (name != null) ? name : getString(title);
		b.addItem(View.generateViewId(), picked ? me.aap.utils.R.drawable.check : R.drawable.playlist, t).setHandler(i -> {
			if (id == null) prefs().removePref(DiscoverPrefs.CAR_PLAYLIST);
			else prefs().applyStringPref(DiscoverPrefs.CAR_PLAYLIST, id);
			return true;
		});
	}
}
