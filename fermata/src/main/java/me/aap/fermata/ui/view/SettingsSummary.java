package me.aap.fermata.ui.view;

import android.content.Context;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import java.util.ArrayList;
import java.util.List;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.action.Key;
import me.aap.fermata.addon.AddonInfo;
import me.aap.fermata.addon.data.DataUsageTracker;
import me.aap.fermata.backup.BackupManager;
import me.aap.fermata.discover.CarRow;
import me.aap.fermata.discover.DiscoverPrefs;
import me.aap.fermata.media.pref.MediaLibPrefs;
import me.aap.fermata.media.pref.MediaPrefs;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.activity.MainActivityPrefs;
import me.aap.fermata.ui.home.HomeModel;
import me.aap.fermata.util.NetworkState;
import me.aap.utils.log.Log;
import me.aap.utils.pref.PreferenceStore;

/**
 * What a settings category is set to now, in a few words under its name ("Dark · Frosted", "Offline mode on"): the look it
 * has or what is switched on in it, the two that matter most.
 */
public final class SettingsSummary {
	private static final int MOST = 2;

	private SettingsSummary() {
	}

	/** The line for the category titled {@code title}; null if it has none. Read from the settings each time, it is cheap. */
	@Nullable
	public static String of(@NonNull MainActivityDelegate a, @StringRes int title) {
		List<String> l = new ArrayList<>(4);
		try {
			fill(a, title, l);
		} catch (RuntimeException ex) {
			Log.e(ex, "Failed to sum up a settings category");
			return null;
		}
		if (l.isEmpty()) return null;
		return String.join(" · ", l.subList(0, Math.min(MOST, l.size())));
	}

	/** Puts the line of {@code e} in {@code t}: what it is set to, else its description if those are shown. */
	static void show(TextView t, MainActivityDelegate a, SettingsNav.Entry e) {
		CharSequence s = of(a, e.titleId);
		if ((s == null) && SettingsLook.descriptions()) s = e.subtitle;
		t.setText(s);
		t.setVisibility(((s == null) || (s.length() == 0)) ? View.GONE : View.VISIBLE);
	}

	private static void fill(MainActivityDelegate a, int title, List<String> l) {
		Context c = a.getContext();
		MainActivityPrefs p = a.getPrefs();
		PreferenceStore app = FermataApplication.get().getPreferenceStore();
		boolean car = a.isCarActivity();
		if (title == R.string.home) {
			int n = 0;
			for (HomeModel.Cell cell : new HomeModel(p, car).cells()) n += cell.items.size();
			l.add(c.getResources().getQuantityString(R.plurals.summary_widgets, n, n));
			if (p.getBooleanPref(MainActivityPrefs.HOME_OPEN_ON_START)) l.add(c.getString(R.string.summary_home_start));
		} else if (title == R.string.appearance_prefs) {
			l.add(c.getString(theme(p.getIntPref((car && BuildConfig.AUTO) ? MainActivityPrefs.THEME_AA : MainActivityPrefs.THEME_MAIN))));
			l.add(c.getString(glass(p.getIntPref(MainActivityPrefs.GLASS_STYLE))));
		} else if (title == R.string.layout_settings) {
			int pos = p.getIntPref((car && BuildConfig.AUTO) ? MainActivityPrefs.NAV_BAR_POS_AA : MainActivityPrefs.NAV_BAR_POS);
			l.add(c.getString((pos == 1) ? R.string.summary_tabs_left : (pos == 2) ? R.string.summary_tabs_right : R.string.summary_tabs_bottom));
			if (p.getBooleanPref((car && BuildConfig.AUTO) ? MainActivityPrefs.SCROLL_HIDE_BARS_AA : MainActivityPrefs.SCROLL_HIDE_BARS))
				l.add(c.getString(R.string.summary_bars_hide));
		} else if (title == R.string.settings_group_car) {
			if (Key.getPrefs().getBooleanPref(Key.CAR_MODE)) l.add(c.getString(R.string.summary_car_mode));
			PreferenceStore d = DiscoverPrefs.store();
			if (d.getBooleanPref(DiscoverPrefs.CAR_CLASSIC)) l.add(c.getString(R.string.car_media_classic));
			else {
				int rows = 0, lists = 0;
				for (CarRow r : CarRow.shown()) {
					rows++;
					if (r.isList()) lists++;
				}
				l.add(c.getString((lists == 0) ? R.string.car_media_covers : (lists == rows) ? R.string.summary_car_lists : R.string.summary_car_mixed));
			}
		} else if (title == R.string.settings_group_playback) {
			MediaLibPrefs m = a.getMediaServiceBinder().getLib().getPrefs();
			if (m.getBooleanPref(MediaLibPrefs.GAPLESS)) {
				int s = m.getIntPref(MediaLibPrefs.CROSSFADE);
				l.add((s > 0) ? c.getString(R.string.summary_crossfade, s) : c.getString(R.string.summary_gapless));
			}
			if (m.getBooleanPref(MediaLibPrefs.NORMALIZE)) l.add(c.getString(R.string.summary_even));
			l.add(c.getString((p.getIntPref(MainActivityPrefs.TAP_ACTION) == MainActivityPrefs.TAP_OPENS_MENU) ? R.string.summary_tap_menu :
					R.string.summary_tap_play));
		} else if (title == R.string.video_settings) {
			MediaLibPrefs m = a.getMediaServiceBinder().getLib().getPrefs();
			int[] scales = {R.string.video_scaling_best, R.string.video_scaling_fill, R.string.video_scaling_orig, R.string.video_scaling_4,
					R.string.video_scaling_16};
			int s = m.getIntPref(MediaPrefs.VIDEO_SCALE);
			l.add(c.getString(scales[((s < 0) || (s >= scales.length)) ? 0 : s]));
			if (p.getBooleanPref(MainActivityPrefs.DIM_ENABLED)) l.add(c.getString(R.string.summary_dimmed));
			if (p.getBooleanPref(MainActivityPrefs.LANDSCAPE_VIDEO)) l.add(c.getString(R.string.summary_landscape));
		} else if (title == R.string.settings_group_subtitles) {
			if (p.getBooleanPref(MainActivityPrefs.CAPTIONS_ON)) l.add(c.getString(R.string.summary_captions));
			if (p.getBooleanPref(MainActivityPrefs.LYRICS_ON)) l.add(c.getString(R.string.summary_lyrics));
			if (a.getMediaServiceBinder().getLib().getPrefs().getBooleanPref(MediaLibPrefs.SUB_ENABLED)) l.add(c.getString(R.string.summary_subtitles));
			if (l.isEmpty()) l.add(c.getString(R.string.summary_all_off));
		} else if (title == R.string.settings_group_controls) {
			if (!a.isCarActivityNotMirror())
				l.add(c.getString(p.getBooleanPref(MainActivityPrefs.VOICE_CONTROl_ENABLED) ? R.string.summary_voice : R.string.summary_voice_off));
			else if (Key.getPrefs().getBooleanPref(Key.CAR_MODE)) l.add(c.getString(R.string.summary_car_mode));
		} else if (title == R.string.network_settings) {
			if (NetworkState.isForcedOffline()) l.add(c.getString(R.string.summary_offline));
			long limit = DataUsageTracker.getLimit();
			l.add((limit > 0) ? c.getString(R.string.summary_limit, Formatter.formatShortFileSize(c, limit)) : c.getString(R.string.summary_no_limit));
		} else if (title == R.string.private_mode_prefs) {
			if (me.aap.fermata.discover.PrivateListening.isSwitchedOn()) l.add(c.getString(R.string.summary_private_listening));
			l.add(c.getString(p.getBooleanPref(MainActivityPrefs.PRIVATE_MODE_ENABLED) ? R.string.private_mode_on : R.string.private_mode_off));
		} else if (title == R.string.addons) {
			int on = 0;
			for (AddonInfo i : BuildConfig.ADDONS) if (i.hasSettings && app.getBooleanPref(i.enabledPref)) on++;
			l.add(c.getString(R.string.summary_addons, on));
		} else if (title == R.string.settings_group_backup) {
			long last = app.getLongPref(BackupManager.AUTO_BACKUP_LAST);
			l.add(c.getString(app.getBooleanPref(BackupManager.AUTO_BACKUP) ? R.string.summary_backup : R.string.summary_backup_off));
			if (last > 0) l.add(DateUtils.getRelativeTimeSpanString(last, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS,
					DateUtils.FORMAT_ABBREV_RELATIVE).toString());
		}
	}

	@StringRes
	private static int theme(int t) {
		return switch (t) {
			case MainActivityPrefs.THEME_DARK -> R.string.theme_dark;
			case MainActivityPrefs.THEME_LIGHT -> R.string.theme_light;
			case MainActivityPrefs.THEME_BLACK -> R.string.theme_black;
			case MainActivityPrefs.THEME_PURPLE -> R.string.theme_purple;
			case MainActivityPrefs.THEME_STAR_WARS -> R.string.theme_star_wars;
			case MainActivityPrefs.THEME_DYNAMIC -> R.string.theme_dynamic;
			case MainActivityPrefs.THEME_SYSTEM -> R.string.theme_system;
			default -> R.string.theme_classic;
		};
	}

	@StringRes
	private static int glass(int s) {
		return switch (s) {
			case Glass.FROSTED -> R.string.glass_style_frosted;
			case Glass.CLEAR -> R.string.glass_style_clear;
			case Glass.ACRYLIC -> R.string.glass_style_acrylic;
			default -> R.string.glass_style_normal;
		};
	}
}
