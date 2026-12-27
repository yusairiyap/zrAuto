package me.aap.fermata.ui.fragment;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.view.View;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.discover.CarRow;
import me.aap.fermata.discover.DiscoverPrefs;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.utils.app.App;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;
import me.aap.utils.function.BooleanSupplier;

/**
 * Settings &gt; Interface &gt; Android Auto media screen: what the screen Android Auto draws itself shows (see {@code CarBrowser}),
 * and its Home rows to drag into order. What the whole app shares (New releases, the play history) is in {@link DiscoverFragment}.
 */
public class CarMediaFragment extends ReorderListFragment {

	@Override
	public int settingsEntryTitle() {
		return R.string.settings_group_car;
	}

	@Override
	public int getFragmentId() {
		return R.id.car_media_fragment;
	}

	@Override
	public CharSequence getTitle() {
		return getString(R.string.car_media);
	}

	private static PreferenceStore prefs() {
		return DiscoverPrefs.store();
	}

	@Override
	protected List<Row> loadRows() {
		Context ctx = delegate().getContext();
		Set<String> hidden = CarRow.hidden();
		List<Row> l = new ArrayList<>();
		for (CarRow r : CarRow.ordered()) {
			Row row = new Row(r.name(), r.icon, ctx.getString(r.title), ctx.getString(r.sub), !hidden.contains(r.name()));
			row.option = r.isList() ? R.string.car_row_list : R.string.car_row_covers;
			row.optionIcon = r.isList() ? R.drawable.view_list : R.drawable.view_grid;
			l.add(row);
		}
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

	/** Covers to list and back. */
	@Override
	protected void onOption(Row row) {
		CarRow r = CarRow.valueOf(row.key);
		r.setList(!r.isList());
		reload();
	}

	@Override
	protected void showRowMenu(Row row) {
		delegate().getContextMenu().show(b -> {
			b.setTitle(row.title.toString());
			boolean list = CarRow.valueOf(row.key).isList();
			b.addItem(R.id.car_row_look, list ? R.drawable.view_grid : R.drawable.view_list,
					list ? R.string.car_row_as_covers : R.string.car_row_as_list).setHandler(i -> {
				onOption(row);
				return true;
			});
			b.addItem(R.id.nav_tab_visibility, row.checked ? R.drawable.set_visibility_off : R.drawable.visibility,
					row.checked ? R.string.car_row_hide : R.string.car_row_show).setHandler(i -> {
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
			e.removePref(DiscoverPrefs.CAR_ROWS_LIST);
			e.removePref(DiscoverPrefs.CAR_COVERS);
			e.removePref(DiscoverPrefs.CAR_TAB_RECENT);
			e.removePref(DiscoverPrefs.CAR_TAB_BROWSE);
			e.removePref(DiscoverPrefs.CAR_CLASSIC);
			e.removePref(DiscoverPrefs.CAR_LAST);
		}
		if (hasCards()) setCards(false);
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

	/** How the rows are moved is worth saying. */
	@Override
	protected boolean showsHint() {
		return true;
	}

	@Override
	protected int hintRes() {
		return R.string.car_media_hint;
	}

	@Override
	protected void goBack() {
		delegate().showFragment(R.id.settings_fragment);
	}

	/** The screen of cards is a service of its own (CarCardsService, in the builds for Android Auto only): on is a car seeing it. */
	private static ComponentName cards() {
		return new ComponentName(App.get(), "me.aap.fermata.auto.cards.CarCardsService");
	}

	private static boolean hasCards() {
		try {
			App.get().getPackageManager().getServiceInfo(cards(), PackageManager.MATCH_DISABLED_COMPONENTS);
			return true;
		} catch (PackageManager.NameNotFoundException ex) {
			return false;
		}
	}

	private boolean isCards() {
		return App.get().getPackageManager().getComponentEnabledSetting(cards()) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
	}

	private void setCards(boolean on) {
		DiagnosticLog.log(LogCat.HOST, "cards screen switched", "on=" + on);
		App.get().getPackageManager().setComponentEnabledSetting(cards(), on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED :
				PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP);
	}

	private void sw(LinearLayout box, int title, int sub, Pref<BooleanSupplier> p, java.util.function.BooleanSupplier enabled) {
		addSwitchRow(box, title, sub, () -> prefs().getBooleanPref(p), on -> prefs().applyBooleanPref(p, on), enabled);
	}

	@Override
	protected View createExtraHeader() {
		LinearLayout box = new LinearLayout(palette);
		box.setOrientation(LinearLayout.VERTICAL);

		java.util.function.BooleanSupplier on = () -> !DiscoverPrefs.is(DiscoverPrefs.CAR_CLASSIC);
		section(box, R.string.car_media_section);
		sw(box, R.string.car_media_tab_recent, R.string.car_media_tab_recent_sub, DiscoverPrefs.CAR_TAB_RECENT, on);
		if (MusicPlayer.hasYoutube()) sw(box, R.string.car_media_tab_browse, R.string.car_media_tab_browse_sub, DiscoverPrefs.CAR_TAB_BROWSE, on);
		sw(box, R.string.car_media_last, R.string.car_media_last_sub, DiscoverPrefs.CAR_LAST, null);
		sw(box, R.string.car_media_classic, R.string.car_media_classic_sub, DiscoverPrefs.CAR_CLASSIC, null);
		if (hasCards()) addSwitchRow(box, R.string.car_cards_switch, R.string.car_cards_switch_sub, this::isCards, this::setCards, null);
		section(box, R.string.car_media_rows);
		for (Runnable r : syncers) r.run();
		box.setLayoutParams(new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		return box;
	}
}
