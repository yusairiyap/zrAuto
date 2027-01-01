package me.aap.fermata.ui.fragment;

import android.content.Context;

import androidx.annotation.StringRes;

import java.util.List;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.R;
import me.aap.fermata.addon.power.PowerUsageAddon;
import me.aap.fermata.addon.sleep.SleepAddon;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.view.SettingsJump;
import me.aap.fermata.ui.view.SettingsLook;

/**
 * What the code-built settings pages hold, for the settings search (the list pages are searched through their own tree). One
 * line per row: its title and its description (0 for none); a test checks that every row of these pages is here.
 */
final class SettingsNative {
	private SettingsNative() {
	}

	/** How a page is opened: as it is, on this screen's own side, on Android Auto's side, on one of its parts. */
	private enum Open {PLAIN, SCREEN, CAR, HOME, SAVER, USAGE, SLEEP}

	/** A page: the category it is in, its title, how it opens, and its rows as pairs of title and description. */
	private record Page(int id, @StringRes int category, @StringRes int title, Open open, int[] rows) {
	}

	private static final Page[] PAGES = {
			new Page(R.id.home_settings_fragment, R.string.home, R.string.home, Open.HOME, new int[]{
					R.string.home_pref_open_on_start, R.string.home_pref_open_on_start_sub,
					R.string.home_pref_auto_music, R.string.home_pref_auto_music_sub,
					R.string.home_pref_animate, R.string.home_pref_animate_sub,
					R.string.home_pref_rotate, R.string.home_pref_rotate_sub,
					R.string.home_pref_style, R.string.home_pref_style_sub,
					R.string.home_pref_card_alpha, R.string.home_pref_card_alpha_sub,
					R.string.home_pref_greet_morning, 0,
					R.string.home_pref_greet_afternoon, 0,
					R.string.home_pref_greet_evening, 0,
					R.string.home_pref_greet_night, 0,
					R.string.home_pref_snap, R.string.home_pref_snap_sub,
					R.string.home_pref_columns, R.string.home_pref_columns_sub,
					R.string.home_pref_gap, R.string.home_pref_gap_sub,
					R.string.home_pref_scale, R.string.home_pref_scale_sub,
					R.string.home_pref_padding, R.string.home_pref_padding_sub,
					R.string.home_pref_bg_source, R.string.home_pref_bg_source_sub,
					R.string.home_bg_choose, R.string.home_pref_bg_sub,
					R.string.home_bg_remove, R.string.home_bg_remove_sub,
					R.string.home_bg_dim, R.string.home_bg_dim_sub,
					R.string.home_bg_zoom, R.string.home_bg_zoom_sub,
					R.string.home_bg_blur, R.string.home_bg_blur_sub,
					R.string.home_pref_greeting, R.string.home_pref_greeting_sub,
					R.string.home_pref_edit_button, R.string.home_pref_edit_button_sub,
					R.string.home_pref_top_overlay, R.string.home_pref_top_overlay_sub,
					R.string.home_pref_top_overlay_hide, R.string.home_pref_top_overlay_hide_sub,
					R.string.home_pref_edit, R.string.home_pref_edit_sub,
					R.string.home_pref_aa_copy, R.string.home_pref_aa_copy_sub,
					R.string.home_pref_aa_reset, R.string.home_pref_aa_reset_sub,
					R.string.home_pref_reset, R.string.home_pref_reset_sub,
			}),
			new Page(R.id.theme_settings_fragment, R.string.appearance_prefs, R.string.theme, Open.PLAIN, new int[]{
					R.string.art_accent, R.string.art_accent_sub,
			}),
			new Page(R.id.glass_settings_fragment, R.string.appearance_prefs, R.string.glass_settings, Open.PLAIN, new int[]{
					R.string.glass_blur, R.string.glass_blur_sub,
					R.string.glass_tint, R.string.glass_tint_sub,
					R.string.glass_saturation, R.string.glass_saturation_sub,
					R.string.glass_grain, R.string.glass_grain_sub,
					R.string.glass_rim, R.string.glass_rim_sub,
					R.string.glass_quality, R.string.glass_quality_sub,
					R.string.glass_on_bars, R.string.glass_on_bars_sub,
					R.string.glass_on_menus, R.string.glass_on_menus_sub,
					R.string.glass_on_home, R.string.glass_on_home_sub,
					R.string.glass_on_tiles, R.string.glass_on_tiles_sub,
					R.string.glass_web, R.string.glass_web_sub,
			}),
			new Page(R.id.layout_settings_fragment, R.string.layout_settings, R.string.layout_settings, Open.SCREEN, new int[]{
					R.string.nav_tabs_prefs, R.string.prefs_sub_nav_tabs,
					R.string.secondary_fab_prefs, R.string.prefs_sub_fab,
					R.string.all_in_one, R.string.all_in_one_sub,
					R.string.info_overlay_prefs, R.string.prefs_sub_info_overlay,
					R.string.hide_bars, R.string.hide_bars_sub,
					R.string.scroll_hide_bars, R.string.scroll_hide_bars_sub,
					R.string.fullscreen_mode, 0,
					R.string.show_pg_up_down, 0,
					R.string.tool_bar_size, 0,
					R.string.control_panel_size, 0,
					R.string.text_icon_size, 0,
					R.string.icon_size, 0,
					R.string.nav_bar_pos, R.string.nav_bar_pos_hint,
					R.string.nav_bar_size, 0,
					R.string.show_track_icons, 0,
					R.string.search_history, R.string.search_history_sub,
					R.string.yt_search_library_pref, R.string.yt_search_library_pref_sub,
					R.string.yt_panel_car_keyboard, R.string.yt_panel_car_keyboard_sub,
					R.string.yt_search_tap_queues, R.string.yt_search_tap_queues_sub,
					R.string.yt_separate_panels, R.string.yt_separate_panels_sub,
					R.string.up_next_max, R.string.up_next_max_sub,
					R.string.up_next_list_preview, R.string.up_next_list_preview_sub,
			}),
			new Page(R.id.layout_settings_fragment, R.string.settings_group_car, R.string.layout_settings, Open.CAR, new int[]{
					R.string.aa_google_style, R.string.aa_google_style_sub,
					R.string.tap_action, R.string.tap_action_hint,
					R.string.use_dpad_cursor, 0,
			}),
			new Page(R.id.fab_settings_fragment, R.string.layout_settings, R.string.secondary_fab_prefs, Open.SCREEN, new int[]{
					R.string.fab_pill, R.string.fab_pill_sub,
					R.string.fab_draggable, R.string.fab_draggable_sub,
					R.string.fab_size, 0,
			}),
			new Page(R.id.info_overlay_fragment, R.string.layout_settings, R.string.info_overlay_prefs, Open.SCREEN, new int[]{
					R.string.info_overlay_only_when_control_panel_visible, 0,
					R.string.info_overlay_size, 0,
			}),
			new Page(R.id.car_media_fragment, R.string.settings_group_car, R.string.car_media, Open.CAR, new int[]{
					R.string.car_media_tab_recent, R.string.car_media_tab_recent_sub,
					R.string.car_media_tab_browse, R.string.car_media_tab_browse_sub,
					R.string.car_media_last, R.string.car_media_last_sub,
					R.string.car_media_classic, R.string.car_media_classic_sub,
			}),
			new Page(R.id.car_buttons_fragment, R.string.settings_group_car, R.string.car_buttons, Open.CAR, new int[]{
					R.string.car_buttons_playlist, R.string.car_buttons_playlist_sub,
			}),
			new Page(R.id.discover_fragment, R.string.settings_group_playback, R.string.discover, Open.PLAIN, new int[]{
					R.string.new_releases_wifi, R.string.new_releases_wifi_sub, R.string.moods_mine, R.string.moods_mine_sub, R.string.covers_mobile, R.string.covers_mobile_sub, R.string.radio_keep, R.string.radio_keep_sub,
					R.string.moods_shown, R.string.moods_shown_sub, R.string.genres_shown, R.string.genres_shown_sub,
					R.string.new_releases_look, R.string.new_releases_look_sub,
					R.string.play_history, R.string.play_history_sub, R.string.count_plays, R.string.count_plays_sub,
					R.string.recent_clear, R.string.recent_clear_sub, R.string.most_clear, R.string.most_clear_sub,
			}),
			new Page(R.id.captions_fragment, R.string.settings_group_subtitles, R.string.captions, Open.PLAIN, new int[]{
					R.string.captions_show, R.string.captions_show_sub,
					R.string.caption_font, 0,
					R.string.caption_size, 0,
					R.string.caption_bold, 0,
					R.string.caption_italic, 0,
					R.string.caption_color, 0,
					R.string.caption_opacity, 0,
					R.string.caption_edge, 0,
					R.string.caption_edge_color, 0,
					R.string.caption_edge_strength, 0,
					R.string.caption_bg_color, 0,
					R.string.caption_bg_opacity, 0,
					R.string.caption_box_fit, R.string.caption_box_fit_sub,
					R.string.caption_position, 0,
					R.string.caption_margin, 0,
					R.string.captions_lang, 0,
					R.string.captions_auto, R.string.captions_auto_sub,
					R.string.captions_translate_missing, R.string.captions_translate_missing_sub,
					R.string.captions_romaji, R.string.captions_romaji_sub,
					R.string.captions_translation, 0,
			}),
			new Page(R.id.lyrics_fragment, R.string.settings_group_subtitles, R.string.lyrics, Open.PLAIN, new int[]{
					R.string.lyrics_show, R.string.lyrics_show_sub,
					R.string.lyrics_source, 0,
					R.string.caption_font, 0,
					R.string.lyrics_size, 0,
					R.string.caption_bold, 0,
					R.string.caption_italic, 0,
					R.string.lyrics_align, 0,
					R.string.lyrics_highlight, 0,
					R.string.lyrics_veil, 0,
			}),
			new Page(R.id.network_settings_fragment, R.string.network_settings, R.string.network_settings, Open.PLAIN, new int[]{
					R.string.network_data_usage, R.string.network_data_usage_sub,
					R.string.network_offline_mode, R.string.network_offline_mode_sub,
					R.string.offline_on_stall, R.string.offline_on_stall_sub,
					R.string.offline_stall_seconds, R.string.offline_stall_seconds_sub,
			}),
			new Page(R.id.privacy_settings_fragment, R.string.private_mode_prefs, R.string.private_mode_prefs, Open.PLAIN, new int[]{
					R.string.clear_browsing_data, R.string.clear_browsing_data_sub,
					R.string.private_mode_clear_now, R.string.private_mode_clear_now_sub,
					R.string.private_listening, R.string.private_listening_sub,
					R.string.private_mode, R.string.private_mode_sub,
					R.string.private_mode_always, R.string.private_mode_always_sub,
					R.string.private_mode_block_trackers, R.string.private_mode_block_trackers_sub,
					R.string.private_mode_block_3rd_party_cookies, R.string.private_mode_block_3rd_party_cookies_sub,
			}),
			new Page(R.id.power_settings_fragment, R.string.addons, R.string.power_settings_tab_saver, Open.SAVER, new int[]{
					R.string.power_set_level, R.string.power_set_level_sub,
					R.string.power_set_car, R.string.power_set_car_sub,
					R.string.power_set_system, R.string.power_set_system_sub,
					R.string.power_set_dim, R.string.power_set_dim_sub,
					R.string.power_set_brightness, R.string.power_set_brightness_sub,
					R.string.power_set_car_screen, R.string.power_set_car_screen_sub,
					R.string.power_set_refresh, R.string.power_set_refresh_sub,
					R.string.power_set_downloads, R.string.power_set_downloads_sub,
			}),
			new Page(R.id.power_settings_fragment, R.string.addons, R.string.power_settings_tab_usage, Open.USAGE, new int[]{
					R.string.power_set_live, R.string.power_set_live_sub,
					R.string.power_set_background, R.string.power_set_background_sub,
					R.string.power_set_units, R.string.power_set_units_sub,
					R.string.power_set_sign, R.string.power_set_sign_sub,
					R.string.power_set_overlay, R.string.power_set_overlay_sub,
					R.string.power_set_reset_session, R.string.power_set_reset_session_sub,
					R.string.power_set_reset_history, R.string.power_set_reset_history_sub,
					R.string.power_set_capacity, R.string.power_set_capacity_sub,
			}),
			new Page(R.id.sleep_settings_fragment, R.string.addons, R.string.sleep_settings, Open.SLEEP, new int[]{
					R.string.sleep_set_goal, R.string.sleep_set_goal_sub,
					R.string.sleep_set_bed, R.string.sleep_set_bed_sub,
					R.string.sleep_set_wake, R.string.sleep_set_wake_sub,
					R.string.sleep_set_preset, R.string.sleep_set_preset_sub,
					R.string.sleep_set_advanced, R.string.sleep_set_advanced_sub,
					R.string.sleep_part_duration, R.string.sleep_set_w_duration,
					R.string.sleep_part_regular, R.string.sleep_set_w_regular,
					R.string.sleep_part_latency, R.string.sleep_set_w_latency,
					R.string.sleep_part_interruptions, R.string.sleep_set_w_interruptions,
					R.string.sleep_set_auto, R.string.sleep_set_auto_sub,
					R.string.sleep_set_mode, R.string.sleep_set_mode_sub,
					R.string.sleep_set_sensitivity, R.string.sleep_set_sensitivity_sub,
					R.string.sleep_set_screen, R.string.sleep_set_screen_sub,
					R.string.sleep_set_auto_stop, R.string.sleep_set_auto_stop_sub,
					R.string.sleep_set_reminder, R.string.sleep_set_reminder_sub,
					R.string.sleep_set_lead, R.string.sleep_set_lead_sub,
					R.string.sleep_set_amb_start, R.string.sleep_set_amb_start_sub,
					R.string.sleep_set_amb_stop, R.string.sleep_set_amb_stop_sub,
					R.string.sleep_set_animate, R.string.sleep_set_animate_sub,
					R.string.sleep_set_guide, R.string.sleep_set_guide_sub,
					R.string.sleep_set_clear, R.string.sleep_set_clear_sub,
			}),
			new Page(R.id.transition_settings_fragment, R.string.settings_group_playback, R.string.tr_settings, Open.SCREEN, new int[]{
					R.string.tr_where, 0,
					R.string.tr_hold, 0,
					R.string.tr_tap, R.string.tr_tap_sub,
					R.string.tr_first, R.string.tr_first_sub,
					R.string.tr_bg, 0,
					R.string.tr_pick, R.string.tr_pick_sub,
					R.string.tr_screen_in, 0,
					R.string.tr_screen_out, 0,
			}),
	};

	static void addAll(MainActivityDelegate a, List<SettingsFragment.Hit> out) {
		Context ctx = a.getContext();
		for (Page p : PAGES) {
			if ((p.open == Open.CAR) && !BuildConfig.AUTO) continue;
			if ((p.open == Open.SLEEP) && !SleepAddon.isEnabled()) continue;
			if (((p.open == Open.SAVER) || (p.open == Open.USAGE)) && !PowerUsageAddon.isEnabled()) continue;
			String path = ctx.getString(p.title);
			// Which category it is in, unless the page is the category itself.
			if (p.category != p.title) path = ctx.getString(p.category) + " > " + path;
			for (int i = 0; i < p.rows.length; i += 2) {
				int title = p.rows[i];
				String sub = (p.rows[i + 1] == 0) ? null : ctx.getString(p.rows[i + 1]);
				out.add(new SettingsFragment.Hit(path, ctx.getString(title), sub, SettingsLook.icon(ctx, title, SettingsLook.icon(ctx, p.title, 0)),
						title, SettingsLook.colour(p.category), null, () -> {
					SettingsJump.ask(new SettingsJump.Target(title, null));
					a.showFragment(p.id, input(a, p.open));
				}));
			}
		}
	}

	private static Object input(MainActivityDelegate a, Open open) {
		return switch (open) {
			case SCREEN -> a.isCarActivity();
			case CAR -> true;
			case HOME -> a.isCarActivity() ? HomeSettingsFragment.AA : HomeSettingsFragment.PHONE;
			case SAVER -> PowerSettingsFragment.SAVER;
			case USAGE -> PowerSettingsFragment.USAGE;
			default -> null;
		};
	}

	/** The titles listed for a page, for the test. */
	static java.util.Set<Integer> titles(int page) {
		java.util.Set<Integer> s = new java.util.HashSet<>();
		for (Page p : PAGES) {
			if (p.id != page) continue;
			for (int i = 0; i < p.rows.length; i += 2) s.add(p.rows[i]);
		}
		return s;
	}
}
