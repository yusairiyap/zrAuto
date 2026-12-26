package me.aap.fermata.ui.fragment;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.view.View;
import android.widget.LinearLayout;

import java.util.Collections;
import java.util.List;

import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.discover.DiscoverPrefs;
import me.aap.fermata.discover.NewReleases;
import me.aap.fermata.discover.PlayHistory;
import me.aap.fermata.ui.view.TopToast;
import me.aap.fermata.util.NetworkState;
import me.aap.utils.function.BooleanSupplier;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;
import me.aap.utils.ui.UiUtils;

/**
 * Settings &gt; Interface &gt; Music discovery: New releases and the play history, for the whole app: the Home widgets as well as
 * Android Auto's media screen (whose own settings are in {@link CarMediaFragment}).
 */
public class DiscoverFragment extends ReorderListFragment {

	@Override
	public int settingsEntryTitle() {
		return R.string.settings_group_playback;
	}

	@Override
	public int getFragmentId() {
		return R.id.discover_fragment;
	}

	@Override
	public CharSequence getTitle() {
		return getString(R.string.discover);
	}

	private static PreferenceStore prefs() {
		return DiscoverPrefs.store();
	}

	@Override
	protected List<Row> loadRows() {
		return Collections.emptyList();
	}

	@Override
	protected void saveOrder(List<String> keys) {
	}

	@Override
	protected void setChecked(String key, boolean checked) {
	}

	@Override
	protected void showRowMenu(Row row) {
	}

	@Override
	protected void onReset() {
		try (var e = prefs().editPreferenceStore()) {
			e.removePref(DiscoverPrefs.NEW_WIFI_ONLY);
			e.removePref(DiscoverPrefs.HISTORY);
			e.removePref(DiscoverPrefs.MOODS_MINE);
			e.removePref(DiscoverPrefs.KEEP_STATIONS);
		}
		for (Runnable r : syncers) r.run();
	}

	@Override
	protected int resetTitle() {
		return R.string.car_media_reset;
	}

	@Override
	protected int resetQuestion() {
		return R.string.discover_reset_question;
	}

	@Override
	protected int hintRes() {
		return R.string.discover_hint;
	}

	@Override
	protected void goBack() {
		delegate().showFragment(R.id.settings_fragment);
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
		if (MusicPlayer.hasYoutube()) {
			section(box, R.string.radio);
			sw(box, R.string.moods_mine, R.string.moods_mine_sub, DiscoverPrefs.MOODS_MINE, null);
			sw(box, R.string.radio_keep, R.string.radio_keep_sub, DiscoverPrefs.KEEP_STATIONS, null);
		}
		section(box, R.string.recently_played);
		sw(box, R.string.play_history, R.string.play_history_sub, DiscoverPrefs.HISTORY, null);
		addActionRow(box, R.string.play_history_clear, R.string.play_history_clear_sub, R.drawable.history, () ->
				UiUtils.showQuestion(delegate().getContext(), R.string.play_history_clear, R.string.play_history_clear_question,
						R.drawable.history).onSuccess(v -> {
					PlayHistory.get().clear();
					TopToast.show(R.drawable.history, R.string.play_history_cleared);
				}));

		for (Runnable r : syncers) r.run();
		box.setLayoutParams(new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		return box;
	}
}
