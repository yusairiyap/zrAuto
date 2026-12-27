package me.aap.fermata.ui.fragment;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.content.res.ColorStateList;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.content.res.AppCompatResources;

import java.util.Collections;
import java.util.List;

import me.aap.fermata.R;
import me.aap.fermata.addon.music.MusicPlayer;
import me.aap.fermata.discover.DiscoverPrefs;
import me.aap.fermata.discover.NewReleases;
import me.aap.fermata.discover.Mood;
import me.aap.fermata.ui.home.widget.RecentWidget;
import me.aap.fermata.ui.view.ChipFlowLayout;
import me.aap.fermata.ui.view.Expressive;
import me.aap.fermata.ui.view.TopToast;
import me.aap.fermata.util.NetworkState;
import me.aap.utils.function.BooleanSupplier;
import me.aap.utils.pref.PreferenceStore;
import me.aap.utils.pref.PreferenceStore.Pref;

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
			e.removePref(DiscoverPrefs.COUNT_PLAYS);
			e.removePref(DiscoverPrefs.MOODS_MINE);
			e.removePref(DiscoverPrefs.COVERS_MOBILE);
			e.removePref(DiscoverPrefs.KEEP_STATIONS);
			e.removePref(DiscoverPrefs.MOODS_HIDDEN);
		}
		Mood.changed();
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

	/** The moods or the genres as chips: a tap shows or hides one, on the Radio card and in the car. */
	private void moodChips(LinearLayout box, int title, int sub, boolean genres) {
		LinearLayout row = new LinearLayout(palette);
		row.setOrientation(LinearLayout.VERTICAL);
		row.setPadding(dp(16), dp(12), dp(16), dp(14));
		row.setBackground(rounded(tileFill, (int) Expressive.OUTER));
		LinearLayout top = new LinearLayout(palette);
		top.setGravity(Gravity.CENTER_VERTICAL);
		top.setPadding(0, 0, 0, dp(10));
		head(top, row, title, sub, 0);
		row.addView(top);
		ChipFlowLayout chips = new ChipFlowLayout(palette);
		for (Mood m : Mood.all(genres)) {
			TextView t = text(m.title, 13.5f, textPrimary, true);
			t.setSingleLine(true);
			t.setGravity(Gravity.CENTER_VERTICAL);
			t.setPadding(dp(10), dp(9), dp(14), dp(9));
			t.setCompoundDrawablePadding(dp(6));
			GradientDrawable fill = rounded(0x1F808080, 18);
			t.setBackground(pressable(fill));
			t.setClickable(true);
			t.setFocusable(true);
			Drawable icon = AppCompatResources.getDrawable(palette, m.icon);
			if (icon != null) {
				icon = icon.mutate();
				icon.setBounds(0, 0, dp(18), dp(18));
				t.setCompoundDrawablesRelative(icon, null, null, null);
			}
			Runnable sync = () -> {
				boolean on = m.isShown();
				int c = on ? onAccent : textSecondary;
				fillColor(fill, on ? accent : 0x1F808080);
				t.setTextColor(c);
				t.setCompoundDrawableTintList(ColorStateList.valueOf(c));
				t.setPaintFlags(on ? (t.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG) : (t.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG));
				t.setSelected(on);
			};
			t.setOnClickListener(v -> {
				m.setShown(!m.isShown());
				sync.run();
			});
			syncers.add(sync);
			chips.addView(t);
		}
		row.addView(chips, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
		lp.topMargin = dp(10);
		box.addView(row, lp);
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
			sw(box, R.string.covers_mobile, R.string.covers_mobile_sub, DiscoverPrefs.COVERS_MOBILE, null);
			sw(box, R.string.radio_keep, R.string.radio_keep_sub, DiscoverPrefs.KEEP_STATIONS, null);
			moodChips(box, R.string.moods_shown, R.string.moods_shown_sub, false);
			moodChips(box, R.string.genres_shown, R.string.genres_shown_sub, true);
		}
		section(box, R.string.play_history_section);
		sw(box, R.string.play_history, R.string.play_history_sub, DiscoverPrefs.HISTORY, null);
		sw(box, R.string.count_plays, R.string.count_plays_sub, DiscoverPrefs.COUNT_PLAYS, null);
		addActionRow(box, R.string.recent_clear, R.string.recent_clear_sub, R.drawable.history,
				() -> RecentWidget.clear(delegate().getContext(), false));
		addActionRow(box, R.string.most_clear, R.string.most_clear_sub, R.drawable.most_played,
				() -> RecentWidget.clear(delegate().getContext(), true));

		for (Runnable r : syncers) r.run();
		box.setLayoutParams(new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
		return box;
	}
}
