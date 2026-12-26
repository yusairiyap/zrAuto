package me.aap.fermata.ui.fragment;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.discover.CarRow;
import me.aap.fermata.discover.DiscoverPrefs;
import me.aap.fermata.discover.NewReleases;
import me.aap.fermata.discover.PlayHistory;
import me.aap.fermata.ui.view.TopToast;
import me.aap.fermata.util.NetworkState;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;
import me.aap.utils.function.BooleanSupplier;
import me.aap.utils.ui.UiUtils;

/**
 * Settings &gt; Interface &gt; Android Auto media screen: what the screen Android Auto draws itself shows (see {@code CarBrowser}),
 * its Home rows to drag into order, and what New releases and Recently played, which are Home widgets too, may do.
 */
public class CarMediaFragment extends ReorderListFragment {

	@Override
	public int settingsEntryTitle() {
		return R.string.layout_settings;
	}

	@Override
	public int getFragmentId() {
		return R.id.car_media_fragment;
	}

	@Override
	public CharSequence getTitle() {
		return getString(title());
	}

	static int title() {
		return BuildConfig.AUTO ? R.string.car_media : R.string.discover;
	}

	static int subtitle() {
		return BuildConfig.AUTO ? R.string.car_media_sub : R.string.discover_sub;
	}

	private static PreferenceStore prefs() {
		return DiscoverPrefs.store();
	}

	@Override
	protected List<Row> loadRows() {
		if (!BuildConfig.AUTO) return Collections.emptyList();
		Context ctx = delegate().getContext();
		Set<String> hidden = CarRow.hidden();
		List<Row> l = new ArrayList<>();
		for (CarRow r : CarRow.ordered()) l.add(new Row(r.name(), r.icon, ctx.getString(r.title), ctx.getString(r.sub), !hidden.contains(r.name())));
		return l;
	}

	@Override
	protected void saveOrder(List<String> keys) {
		prefs().applyStringArrayPref(DiscoverPrefs.CAR_ROWS, keys.toArray(new String[0]));
	}

	@Override
	protected void setChecked(String key, boolean checked) {
		CarRow.setShown(CarRow.valueOf(key), checked);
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
			e.removePref(DiscoverPrefs.CAR_ROWS);
			e.removePref(DiscoverPrefs.CAR_ROWS_HIDDEN);
			e.removePref(DiscoverPrefs.CAR_COVERS);
			e.removePref(DiscoverPrefs.CAR_TAB_RECENT);
			e.removePref(DiscoverPrefs.CAR_TAB_BROWSE);
			e.removePref(DiscoverPrefs.CAR_CLASSIC);
			e.removePref(DiscoverPrefs.NEW_WIFI_ONLY);
			e.removePref(DiscoverPrefs.HISTORY);
		}
		for (Runnable r : syncers) r.run();
	}

	@Override
	protected int resetTitle() {
		return R.string.car_media_reset;
	}

	@Override
	protected int resetQuestion() {
		return R.string.car_media_reset_question;
	}

	@Override
	protected int hintRes() {
		return BuildConfig.AUTO ? R.string.car_media_hint : R.string.discover_sub;
	}

	@Override
	protected void goBack() {
		delegate().showFragment(R.id.layout_settings_fragment, delegate().isCarActivity());
	}

	private void sw(LinearLayout box, int title, int sub, Pref<BooleanSupplier> p, java.util.function.BooleanSupplier enabled) {
		addSwitchRow(box, title, sub, () -> prefs().getBooleanPref(p), on -> prefs().applyBooleanPref(p, on), enabled);
	}

	@Override
	protected View createExtraHeader() {
		LinearLayout box = new LinearLayout(palette);
		box.setOrientation(LinearLayout.VERTICAL);

		if (MusicPlayer.hasYoutube()) {
			section(box, R.string.new_releases);
			sw(box, R.string.new_releases_wifi, R.string.new_releases_wifi_sub, DiscoverPrefs.NEW_WIFI_ONLY, null);
			addActionRow(box, R.string.new_releases_look, R.string.new_releases_look_sub, R.drawable.new_releases, () -> {
				if (!NetworkState.isOnline()) {
					TopToast.show(R.drawable.network_off, R.string.no_network_now);
					return;
				}
				NewReleases.get().refresh(delegate().getLib(), true);
				TopToast.show(R.drawable.new_releases, R.string.new_releases_looking);
			});
		}
		section(box, R.string.recently_played);
		sw(box, R.string.play_history, R.string.play_history_sub, DiscoverPrefs.HISTORY, null);
		addActionRow(box, R.string.play_history_clear, R.string.play_history_clear_sub, R.drawable.history, () ->
				UiUtils.showQuestion(delegate().getContext(), R.string.play_history_clear, R.string.play_history_clear_question,
						R.drawable.history).onSuccess(v -> {
					PlayHistory.get().clear();
					TopToast.show(R.drawable.history, R.string.play_history_cleared);
				}));

		if (BuildConfig.AUTO) {
			java.util.function.BooleanSupplier on = () -> !DiscoverPrefs.is(DiscoverPrefs.CAR_CLASSIC);
			section(box, R.string.car_media_section);
			sw(box, R.string.car_media_covers, R.string.car_media_covers_sub, DiscoverPrefs.CAR_COVERS, on);
			sw(box, R.string.car_media_tab_recent, R.string.car_media_tab_recent_sub, DiscoverPrefs.CAR_TAB_RECENT, on);
			if (MusicPlayer.hasYoutube()) sw(box, R.string.car_media_tab_browse, R.string.car_media_tab_browse_sub, DiscoverPrefs.CAR_TAB_BROWSE, on);
			sw(box, R.string.car_media_classic, R.string.car_media_classic_sub, DiscoverPrefs.CAR_CLASSIC, null);
			section(box, R.string.car_media_rows);
		}
		for (Runnable r : syncers) r.run();
		box.setLayoutParams(new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		return box;
	}
}
