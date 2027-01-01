package me.aap.fermata.ui.view;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.drawable.GradientDrawable;
import android.util.SparseIntArray;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import java.util.HashMap;
import java.util.Map;

import me.aap.fermata.R;
import me.aap.fermata.ui.activity.MainActivityPrefs;

/**
 * The pictures of the settings, in one table: the icon of each setting (by its title) and the colour of each category of the
 * main screen, which every page of that category uses. The list pages ({@link SettingsStyle}), the pages built in code
 * ({@code ReorderListFragment}), the main screen ({@link SettingsHome}) and the search all ask here, so a setting looks the
 * same wherever it is met. A new setting needs a line in {@link #ICONS} (a test checks it).
 */
public final class SettingsLook {
	/** The side of the coloured square an icon sits in, dp. */
	public static final int BADGE = 34;
	private static final SparseIntArray ICONS = new SparseIntArray(320);
	private static final SparseIntArray COLOURS = new SparseIntArray();
	/** The add-on modules' own titles, by resource name (their ids are not known here). */
	private static final Map<String, Integer> MODULES = new HashMap<>();

	private SettingsLook() {
	}

	private static void put(@StringRes int title, @DrawableRes int icon) {
		ICONS.put(title, icon);
	}

	static {
		COLOURS.put(R.string.home, 0xFF4C8DFF);
		COLOURS.put(R.string.appearance_prefs, 0xFFAF63F0);
		COLOURS.put(R.string.layout_settings, 0xFF12A594);
		COLOURS.put(R.string.settings_group_car, 0xFF34A853);
		COLOURS.put(R.string.settings_group_playback, 0xFFE5484D);
		COLOURS.put(R.string.video_settings, 0xFFF2762E);
		COLOURS.put(R.string.settings_group_subtitles, 0xFFD99A00);
		COLOURS.put(R.string.settings_group_controls, 0xFF5B6CF0);
		COLOURS.put(R.string.network_settings, 0xFF1E9BD7);
		COLOURS.put(R.string.private_mode_prefs, 0xFF7C6BD6);
		COLOURS.put(R.string.addons, 0xFFE0508E);
		COLOURS.put(R.string.settings_group_backup, 0xFF6E8496);

		put(R.string.home, R.drawable.home_page);
		put(R.string.appearance_prefs, R.drawable.set_palette);
		put(R.string.layout_settings, R.drawable.set_dashboard);
		put(R.string.settings_group_car, R.drawable.car);
		put(R.string.settings_group_playback, R.drawable.set_play_circle);
		put(R.string.video_settings, R.drawable.video);
		put(R.string.settings_group_subtitles, R.drawable.subtitles);
		put(R.string.settings_group_controls, R.drawable.set_gamepad);
		put(R.string.network_settings, R.drawable.wifi);
		put(R.string.private_mode_prefs, R.drawable.set_shield);
		put(R.string.addons, R.drawable.set_extension);
		put(R.string.settings_group_backup, R.drawable.set_backup);
		put(R.string.theme, R.drawable.set_dark_mode);
		put(R.string.art_accent, R.drawable.set_colorize);
		put(R.string.glass_settings, R.drawable.glass_style);
		put(R.string.lang, R.drawable.set_language);
		put(R.string.settings_descriptions, R.drawable.about);
		put(R.string.car_media, R.drawable.car);
		put(R.string.car_buttons, R.drawable.set_call_to_action);
		put(R.string.car_buttons_playlist, R.drawable.playlist_add);
		put(R.string.car_home, R.drawable.home_page);
		put(R.string.car_layout, R.drawable.set_dashboard);
		put(R.string.key_car_mode, R.drawable.set_directions_car);
		put(R.string.discover, R.drawable.set_explore);
		put(R.string.new_releases_wifi, R.drawable.wifi);
		put(R.string.moods_mine, R.drawable.mood_chill);
		put(R.string.covers_mobile, R.drawable.set_data_usage);
		put(R.string.radio_keep, R.drawable.radio);
		put(R.string.new_releases_look, R.drawable.new_releases);
		put(R.string.play_history, R.drawable.history);
		put(R.string.count_plays, R.drawable.most_played);
		put(R.string.recent_clear, R.drawable.delete);
		put(R.string.most_clear, R.drawable.delete);
		put(R.string.moods_shown, R.drawable.mood_party);
		put(R.string.genres_shown, R.drawable.genre_rock);
		put(R.string.car_media_tab_recent, R.drawable.history);
		put(R.string.car_media_tab_browse, R.drawable.set_explore);
		put(R.string.car_media_last, R.drawable.music);
		put(R.string.car_media_classic, R.drawable.set_folder_open);
		put(R.string.nav_tabs_prefs, R.drawable.set_tab);
		put(R.string.secondary_fab_prefs, R.drawable.fab);
		put(R.string.all_in_one, R.drawable.view_grid);
		put(R.string.info_overlay_prefs, R.drawable.set_data_usage);
		put(R.string.hide_bars, R.drawable.set_visibility_off);
		put(R.string.scroll_hide_bars, R.drawable.set_swipe_vertical);
		put(R.string.fullscreen_mode, R.drawable.video_fullscreen);
		put(R.string.show_pg_up_down, R.drawable.pg_down);
		put(R.string.tool_bar_size, R.drawable.set_web_asset);
		put(R.string.control_panel_size, R.drawable.set_call_to_action);
		put(R.string.text_icon_size, R.drawable.set_format_size);
		put(R.string.icon_size, R.drawable.set_photo_size_select_small);
		put(R.string.nav_bar_pos, R.drawable.set_swap_horiz);
		put(R.string.nav_bar_size, R.drawable.set_web_asset);
		put(R.string.show_track_icons, R.drawable.set_image);
		put(R.string.up_next_prefs, R.drawable.up_next);
		put(R.string.search_history, R.drawable.history);
		put(R.string.yt_search_library_pref, R.drawable.search);
		put(R.string.yt_panel_car_keyboard, R.drawable.keyboard);
		put(R.string.yt_search_tap_queues, R.drawable.set_queue);
		put(R.string.yt_separate_panels, R.drawable.vertical_split);
		put(R.string.up_next_max, R.drawable.up_next);
		put(R.string.up_next_list_preview, R.drawable.playlist);
		put(R.string.aa_google_style, R.drawable.set_auto_awesome);
		put(R.string.tap_action, R.drawable.set_touch_app);
		put(R.string.use_dpad_cursor, R.drawable.set_mouse);
		put(R.string.fab_pill, R.drawable.fab);
		put(R.string.fab_draggable, R.drawable.set_drag_indicator);
		put(R.string.fab_size, R.drawable.set_photo_size_select_small);
		put(R.string.info_overlay_only_when_control_panel_visible, R.drawable.visibility);
		put(R.string.info_overlay_size, R.drawable.set_photo_size_select_small);
		put(R.string.glass_blur, R.drawable.set_blur_on);
		put(R.string.glass_tint, R.drawable.set_opacity);
		put(R.string.glass_saturation, R.drawable.set_palette);
		put(R.string.glass_grain, R.drawable.set_grain);
		put(R.string.glass_rim, R.drawable.set_light_mode);
		put(R.string.glass_quality, R.drawable.quality);
		put(R.string.glass_on_bars, R.drawable.set_web_asset);
		put(R.string.glass_on_menus, R.drawable.set_menu_open);
		put(R.string.glass_on_home, R.drawable.home_page);
		put(R.string.glass_on_tiles, R.drawable.settings);
		put(R.string.glass_web, R.drawable.web);
		put(R.string.home_pref_open_on_start, R.drawable.set_rocket_launch);
		put(R.string.home_pref_auto_music, R.drawable.music);
		put(R.string.home_pref_animate, R.drawable.set_animation);
		put(R.string.home_pref_rotate, R.drawable.repeat);
		put(R.string.home_pref_style, R.drawable.set_style);
		put(R.string.home_pref_card_alpha, R.drawable.set_opacity);
		put(R.string.home_pref_snap, R.drawable.set_grid_on);
		put(R.string.home_pref_columns, R.drawable.set_view_column);
		put(R.string.home_pref_gap, R.drawable.set_space_bar);
		put(R.string.home_pref_scale, R.drawable.set_photo_size_select_small);
		put(R.string.home_pref_padding, R.drawable.set_padding);
		put(R.string.home_pref_bg_source, R.drawable.set_wallpaper);
		put(R.string.home_bg_choose, R.drawable.set_image);
		put(R.string.home_bg_remove, R.drawable.delete);
		put(R.string.home_bg_dim, R.drawable.dim_screen);
		put(R.string.home_bg_zoom, R.drawable.set_zoom_in);
		put(R.string.home_bg_blur, R.drawable.set_blur_on);
		put(R.string.home_pref_greeting, R.drawable.set_waving_hand);
		put(R.string.home_pref_greet_morning, R.drawable.set_wb_twilight);
		put(R.string.home_pref_greet_afternoon, R.drawable.set_light_mode);
		put(R.string.home_pref_greet_evening, R.drawable.set_wb_twilight);
		put(R.string.home_pref_greet_night, R.drawable.set_dark_mode);
		put(R.string.home_pref_edit_button, R.drawable.edit);
		put(R.string.home_pref_top_overlay, R.drawable.set_data_usage);
		put(R.string.home_pref_top_overlay_hide, R.drawable.set_visibility_off);
		put(R.string.home_pref_edit, R.drawable.edit);
		put(R.string.home_pref_aa_copy, R.drawable.copy);
		put(R.string.home_pref_aa_reset, R.drawable.refresh);
		put(R.string.home_pref_reset, R.drawable.refresh);
		put(R.string.network_data_usage, R.drawable.data_usage);
		put(R.string.network_offline_mode, R.drawable.network_off);
		put(R.string.offline_on_stall, R.drawable.download);
		put(R.string.offline_stall_seconds, R.drawable.timer);
		put(R.string.power_set_level, R.drawable.battery);
		put(R.string.power_set_car, R.drawable.car);
		put(R.string.power_set_system, R.drawable.power_saver);
		put(R.string.power_set_dim, R.drawable.dim_screen);
		put(R.string.power_set_brightness, R.drawable.set_brightness_6);
		put(R.string.power_set_car_screen, R.drawable.car);
		put(R.string.power_set_refresh, R.drawable.speed);
		put(R.string.power_set_downloads, R.drawable.download);
		put(R.string.power_set_live, R.drawable.power_usage);
		put(R.string.power_set_background, R.drawable.power_usage);
		put(R.string.power_set_units, R.drawable.set_straighten);
		put(R.string.power_set_sign, R.drawable.set_swap_vert);
		put(R.string.power_set_overlay, R.drawable.set_data_usage);
		put(R.string.power_set_capacity, R.drawable.battery);
		put(R.string.power_set_reset_session, R.drawable.refresh);
		put(R.string.power_set_reset_history, R.drawable.delete);
		put(R.string.clear_browsing_data, R.drawable.delete);
		put(R.string.private_mode_clear_now, R.drawable.delete);
		put(R.string.private_listening, R.drawable.private_listening);
		put(R.string.private_mode, R.drawable.private_mode);
		put(R.string.private_mode_always, R.drawable.set_lock);
		put(R.string.private_mode_block_trackers, R.drawable.set_block);
		put(R.string.private_mode_block_3rd_party_cookies, R.drawable.set_cookie);
		put(R.string.sleep_set_goal, R.drawable.set_flag);
		put(R.string.sleep_set_bed, R.drawable.set_bedtime);
		put(R.string.sleep_set_wake, R.drawable.set_alarm);
		put(R.string.sleep_set_preset, R.drawable.set_favorite);
		put(R.string.sleep_set_advanced, R.drawable.set_tune);
		put(R.string.sleep_part_duration, R.drawable.timer);
		put(R.string.sleep_part_regular, R.drawable.set_event_repeat);
		put(R.string.sleep_part_latency, R.drawable.set_hourglass_top);
		put(R.string.sleep_part_interruptions, R.drawable.set_notifications_active);
		put(R.string.sleep_set_auto, R.drawable.set_auto_awesome);
		put(R.string.sleep_set_mode, R.drawable.record_voice);
		put(R.string.sleep_set_sensitivity, R.drawable.set_tune);
		put(R.string.sleep_set_screen, R.drawable.phone);
		put(R.string.sleep_set_auto_stop, R.drawable.stop);
		put(R.string.sleep_set_reminder, R.drawable.set_notifications_active);
		put(R.string.sleep_set_lead, R.drawable.timer);
		put(R.string.sleep_set_amb_start, R.drawable.ambience);
		put(R.string.sleep_set_amb_stop, R.drawable.stop);
		put(R.string.sleep_set_animate, R.drawable.set_animation);
		put(R.string.sleep_set_guide, R.drawable.about);
		put(R.string.sleep_set_clear, R.drawable.delete);
		put(R.string.sleep_settings, R.drawable.sleep);
		put(R.string.tr_settings, R.drawable.transition);
		put(R.string.tr_where, R.drawable.video_fullscreen);
		put(R.string.tr_hold, R.drawable.timer);
		put(R.string.tr_tap, R.drawable.set_touch_app);
		put(R.string.tr_first, R.drawable.play);
		put(R.string.tr_bg, R.drawable.set_wallpaper);
		put(R.string.tr_pick, R.drawable.set_image);
		put(R.string.tr_screen_in, R.drawable.transition);
		put(R.string.tr_screen_out, R.drawable.transition);
		put(R.string.playback_settings, R.drawable.playback_settings);
		put(R.string.playback_control, R.drawable.speed);
		put(R.string.engine_prefs, R.drawable.media_engine);
		put(R.string.play_next_on_completion, R.drawable.next);
		put(R.string.default_play_mode, R.drawable.music);
		put(R.string.gapless_playback, R.drawable.set_all_inclusive);
		put(R.string.crossfade, R.drawable.set_compare_arrows);
		put(R.string.normalize_volume, R.drawable.volume_up);
		put(R.string.rw_ff_click, R.drawable.ff);
		put(R.string.rw_ff_long_click, R.drawable.set_touch_app);
		put(R.string.prev_next_long_click, R.drawable.next);
		put(R.string.prev_restarts, R.drawable.prev);
		put(R.string.play_pause_stop, R.drawable.stop);
		put(R.string.video_control, R.drawable.video);
		put(R.string.time, R.drawable.timer);
		put(R.string.time_unit, R.drawable.set_straighten);
		put(R.string.video_control_start_delay, R.drawable.play);
		put(R.string.video_control_touch_delay, R.drawable.set_touch_app);
		put(R.string.video_control_seek_delay, R.drawable.ff);
		put(R.string.video_aa_show_status, R.drawable.set_web_asset);
		put(R.string.enable, R.drawable.set_power_settings_new);
		put(R.string.enable_exoplayer, R.drawable.media_engine);
		put(R.string.enable_vlcplayer, R.drawable.media_engine);
		put(R.string.preferred_audio_engine, R.drawable.music);
		put(R.string.preferred_video_engine, R.drawable.video);
		put(R.string.preferred_media_scanner, R.drawable.search);
		put(R.string.video_scaling, R.drawable.set_aspect_ratio);
		put(R.string.hw_accel, R.drawable.set_memory);
		put(R.string.sys_bars_on_video_touch, R.drawable.set_web_asset);
		put(R.string.keys_hide_video_ui, R.drawable.set_visibility_off);
		put(R.string.skip_hide_video_ui, R.drawable.set_visibility_off);
		put(R.string.play_video_landscape, R.drawable.set_screen_rotation);
		put(R.string.change_brightness, R.drawable.set_brightness_6);
		put(R.string.video_brightness, R.drawable.set_brightness_6);
		put(R.string.watched_threshold, R.drawable.set_done_all);
		put(R.string.in_video_panel, R.drawable.vertical_split);
		put(R.string.comments_split, R.drawable.comments);
		put(R.string.comments_split_width, R.drawable.set_width_normal);
		put(R.string.side_panel_effects_width, R.drawable.equalizer);
		put(R.string.side_panel_youtube, R.drawable.up_next);
		put(R.string.side_panel_youtube_width, R.drawable.set_width_normal);
		put(R.string.side_panel_captions, R.drawable.captions);
		put(R.string.side_panel_captions_width, R.drawable.set_width_normal);
		put(R.string.dim_prefs, R.drawable.dim_screen);
		put(R.string.dim_enable, R.drawable.set_power_settings_new);
		put(R.string.dim_opacity, R.drawable.set_opacity);
		put(R.string.dim_color, R.drawable.set_palette);
		put(R.string.dim_color_r, R.drawable.set_colorize);
		put(R.string.dim_color_g, R.drawable.set_colorize);
		put(R.string.dim_color_b, R.drawable.set_colorize);
		put(R.string.audio, R.drawable.audiotrack);
		put(R.string.audio_delay, R.drawable.timer);
		put(R.string.audio_delay_aa, R.drawable.car);
		put(R.string.preferred_audio_lang, R.drawable.set_language);
		put(R.string.preferred_audio_key, R.drawable.set_key);
		put(R.string.subtitles, R.drawable.subtitles);
		put(R.string.captions, R.drawable.captions);
		put(R.string.lyrics, R.drawable.lyrics);
		put(R.string.display_subtitles, R.drawable.subtitles);
		put(R.string.subtitles_size, R.drawable.set_format_size);
		put(R.string.subtitle_delay, R.drawable.timer);
		put(R.string.preferred_sub_lang, R.drawable.set_language);
		put(R.string.preferred_sub_key, R.drawable.set_key);
		put(R.string.subtitles_auto, R.drawable.subgen);
		put(R.string.sub_gen_translate, R.drawable.translate);
		put(R.string.trans_lang, R.drawable.set_language);
		put(R.string.sub_gen_buf, R.drawable.set_hourglass_top);
		put(R.string.sub_gen_chunk, R.drawable.set_straighten);
		put(R.string.sub_gen_cleanup, R.drawable.delete);
		put(R.string.sub_gen_model, R.drawable.set_memory);
		put(R.string.key_bindings, R.drawable.keyboard);
		put(R.string.key_bind_transport, R.drawable.car);
		put(R.string.key_tester, R.drawable.key_simulator);
		put(R.string.keyboard_shortcuts, R.drawable.set_mouse);
		put(R.string.key_on_click, R.drawable.set_touch_app);
		put(R.string.key_on_long_click, R.drawable.set_hourglass_top);
		put(R.string.key_on_dbl_click, R.drawable.set_ads_click);
		put(R.string.voice_control, R.drawable.record_voice);
		put(R.string.voice_control_fb, R.drawable.fab);
		put(R.string.voice_control_subst, R.drawable.set_find_replace);
		put(R.string.backup_restore, R.drawable.set_backup);
		put(R.string.auto_backup_folder, R.drawable.set_folder_open);
		put(R.string.auto_backup_now, R.drawable.save);
		put(R.string.import_prefs, R.drawable.set_restore);
		put(R.string.auto_backup, R.drawable.set_event_repeat);
		put(R.string.auto_backup_interval, R.drawable.set_date_range);
		put(R.string.auto_backup_time, R.drawable.clock);
		put(R.string.auto_backup_keep, R.drawable.set_inventory_2);
		put(R.string.storage_prefs, R.drawable.set_storage);
		put(R.string.thumb_quality, R.drawable.quality);
		put(R.string.image_cache_limit, R.drawable.set_data_usage);
		put(R.string.clear_image_cache, R.drawable.delete);
		put(R.string.other, R.drawable.set_tune);
		put(R.string.welcome_settings_title, R.drawable.set_waving_hand);
		put(R.string.check_updates, R.drawable.set_update);
		put(R.string.open_log, R.drawable.diagnostic_log);
		put(R.string.diagnostics, R.drawable.diagnostic_log);
		put(R.string.spotify_import, R.drawable.set_library_add);
		put(R.string.spotify_import_source, R.drawable.playlist);
		put(R.string.spotify_setup_title, R.drawable.account);
		put(R.string.spotify_likes_limit, R.drawable.set_favorite);
		put(R.string.spotify_client_id, R.drawable.set_key);
		put(R.string.spotify_login, R.drawable.account);
		put(R.string.spotify_logout, R.drawable.set_logout);
		put(R.string.lastfm, R.drawable.scrobble);
		put(R.string.lastfm_scrobble, R.drawable.scrobble);
		put(R.string.lastfm_videos, R.drawable.video);
		put(R.string.lastfm_setup, R.drawable.set_info);
		put(R.string.lastfm_key, R.drawable.set_key);
		put(R.string.lastfm_secret, R.drawable.set_lock);
		put(R.string.lastfm_login, R.drawable.account);
		put(R.string.lastfm_logout, R.drawable.set_logout);
		put(R.string.share, R.drawable.share);
		put(R.string.share_receive, R.drawable.download);
		put(R.string.share_device_name, R.drawable.phone);
		put(R.string.share_app, R.drawable.share);
		put(R.string.music_bg_blur, R.drawable.set_blur_on);
		put(R.string.music_bg_zoom, R.drawable.set_zoom_in);
		put(R.string.cover_chip_pref, R.drawable.cover_hidden);
		put(R.string.data_usage_networks, R.drawable.wifi);
		put(R.string.data_usage_limit_gb, R.drawable.set_block);
		put(R.string.data_usage_warning_gb, R.drawable.set_notifications_active);
		put(R.string.data_usage_cycle, R.drawable.set_date_range);
		put(R.string.data_usage_cycle_start, R.drawable.set_event_repeat);
		put(R.string.info_overlay_show_data_usage, R.drawable.data_usage);
		put(R.string.info_overlay_show_data_remaining, R.drawable.data_usage);
		put(R.string.info_overlay_show_data_icon, R.drawable.visibility);
		put(R.string.data_usage_reset, R.drawable.refresh);
		put(R.string.ambience_set_fade, R.drawable.set_compare_arrows);
		put(R.string.ambience_set_follow, R.drawable.set_play_pause);
		put(R.string.ambience_set_noisy, R.drawable.set_headphones);
		put(R.string.ambience_set_anim_music, R.drawable.set_animation);
		put(R.string.ambience_set_anim_tab, R.drawable.set_animation);
		put(R.string.power_settings_tab_saver, R.drawable.power_saver);
		put(R.string.power_settings_tab_usage, R.drawable.power_usage);
		put(R.string.ytdl_pref_quality, R.drawable.quality);
		put(R.string.ytdl_pref_toolbar, R.drawable.download);
		put(R.string.captions_show, R.drawable.captions);
		put(R.string.captions_lang, R.drawable.set_language);
		put(R.string.captions_auto, R.drawable.subgen);
		put(R.string.captions_translate_missing, R.drawable.translate);
		put(R.string.captions_romaji, R.drawable.set_translate);
		put(R.string.captions_translation, R.drawable.translate);
		put(R.string.caption_font, R.drawable.set_text_fields);
		put(R.string.caption_size, R.drawable.set_format_size);
		put(R.string.caption_bold, R.drawable.set_format_bold);
		put(R.string.caption_italic, R.drawable.set_format_italic);
		put(R.string.caption_color, R.drawable.set_palette);
		put(R.string.caption_opacity, R.drawable.set_opacity);
		put(R.string.caption_edge, R.drawable.set_format_color_text);
		put(R.string.caption_edge_color, R.drawable.set_colorize);
		put(R.string.caption_edge_strength, R.drawable.set_tune);
		put(R.string.caption_bg_color, R.drawable.set_format_color_fill);
		put(R.string.caption_bg_opacity, R.drawable.set_opacity);
		put(R.string.caption_box_fit, R.drawable.set_padding);
		put(R.string.caption_position, R.drawable.set_vertical_align_bottom);
		put(R.string.caption_margin, R.drawable.set_space_bar);
		put(R.string.lyrics_show, R.drawable.lyrics);
		put(R.string.lyrics_source, R.drawable.set_swap_horiz);
		put(R.string.lyrics_size, R.drawable.set_format_size);
		put(R.string.lyrics_align, R.drawable.set_format_align_center);
		put(R.string.lyrics_highlight, R.drawable.set_colorize);
		put(R.string.lyrics_veil, R.drawable.set_opacity);

		put(R.string.car_mode_enable, R.drawable.set_directions_car);
		put(R.string.all_in_one_music_more, R.drawable.music);
		put(R.string.debug_log_toasts, R.drawable.set_notifications_active);
		put(R.string.debug_log_menu, R.drawable.set_menu_open);

		MODULES.put("force_dark", R.drawable.set_dark_mode);
		MODULES.put("home_bg_enabled", R.drawable.set_wallpaper);
		MODULES.put("home_bg_source", R.drawable.set_image);
		MODULES.put("home_bg_image_url", R.drawable.link);
		MODULES.put("user_agent", R.drawable.set_tune);
		MODULES.put("user_agent_desktop", R.drawable.set_tune);
		MODULES.put("sponsorblock", R.drawable.set_block);
		MODULES.put("sponsorblock_enable", R.drawable.set_power_settings_new);
		MODULES.put("preferred_video_quality", R.drawable.quality);
		MODULES.put("try_to_skip_ad", R.drawable.set_fast_forward);
		MODULES.put("yt_start_warmup", R.drawable.volume_up);
		MODULES.put("yt_preload_next", R.drawable.set_downloading);
		MODULES.put("yt_fullscreen_tap", R.drawable.video_fullscreen);
		MODULES.put("yt_bubbles_show_thumbs", R.drawable.set_image);
		MODULES.put("yt_bubbles_show_text", R.drawable.title);
		MODULES.put("yt_bubbles_count", R.drawable.set_grid_on);
		MODULES.put("yt_bubbles_tap", R.drawable.set_touch_app);
		MODULES.put("yt_bubbles_speed", R.drawable.speed);
		MODULES.put("sub_gen_use_gpu", R.drawable.set_memory);
		MODULES.put("openai_key", R.drawable.set_key);
		MODULES.put("openai_model", R.drawable.set_memory);
		MODULES.put("openai_model_other", R.drawable.set_memory);
		MODULES.put("stt_service", R.drawable.record_voice);
		MODULES.put("fuel_log_distance_km", R.drawable.set_straighten);
		MODULES.put("fuel_log_location", R.drawable.set_place);
		MODULES.put("poi_file_or_url", R.drawable.link);
	}

	/** The icon of the setting titled {@code title}, else {@code fallback}. */
	@DrawableRes
	public static int icon(Context ctx, @StringRes int title, @DrawableRes int fallback) {
		if (title == 0) return fallback;
		int i = ICONS.get(title);
		if (i != 0) return i;
		Integer m = MODULES.get(name(ctx, title));
		return (m != null) ? m : fallback;
	}

	/** Whether the table has an icon for it. */
	public static boolean hasIcon(Context ctx, @StringRes int title) {
		return icon(ctx, title, 0) != 0;
	}

	/** The colour of the category titled {@code title}, 0 when it is not one. */
	public static int colour(@StringRes int title) {
		return COLOURS.get(title);
	}

	/** The resource name of a title: the same in every language. */
	public static String name(Context ctx, @StringRes int title) {
		if (title == 0) return "";
		try {
			return ctx.getResources().getResourceEntryName(title);
		} catch (Resources.NotFoundException ex) {
			return "";
		}
	}

	/** Shows {@code icon} in a rounded square: solid with a white icon (the main screen), or a tint of the colour (a row). */
	public static void badge(ImageView v, @DrawableRes int icon, int colour, boolean solid) {
		float d = v.getResources().getDisplayMetrics().density;
		GradientDrawable bg = new GradientDrawable();
		if (solid) {
			bg.setOrientation(GradientDrawable.Orientation.TL_BR);
			bg.setColors(new int[]{lighter(colour), colour});
		} else {
			bg.setColor((colour & 0xFFFFFF) | 0x33000000);
		}
		bg.setCornerRadius((solid ? 14 : 11) * d);
		v.setBackground(bg);
		int pad = Math.round((solid ? 10 : 7) * d);
		v.setPadding(pad, pad, pad, pad);
		v.setScaleType(ImageView.ScaleType.FIT_CENTER);
		if (icon != 0) v.setImageResource(icon);
		else v.setImageDrawable(null);
		v.setImageTintList(ColorStateList.valueOf(solid ? 0xFFFFFFFF : colour));
	}

	private static int lighter(int c) {
		return androidx.core.graphics.ColorUtils.blendARGB(c, 0xFFFFFFFF, 0.22f);
	}

	/**
	 * What a row of a page built in code starts with: its picture, its title and its description, which stays behind an (i) until
	 * asked for (see {@link #info}). The search finds the row again by its title ({@link SettingsJump}).
	 *
	 * @param palette the page's context, with the Music palette
	 * @param line    what the picture and the texts go into, side by side
	 * @param row     the whole row (the same view, or the one {@code line} is the first line of)
	 * @param icon    for a title that is not in the table, 0 for none
	 * @param colour  of the picture: the category's
	 * @return the texts
	 */
	public static LinearLayout head(Context palette, LinearLayout line, View row, @StringRes int title, @StringRes int sub,
																	@DrawableRes int icon, int colour, int textPrimary, int textSecondary) {
		row.setTag(R.id.settings_title_tag, title);
		float d = palette.getResources().getDisplayMetrics().density;
		int ic = icon(palette, title, icon);
		if (ic != 0) {
			ImageView iv = new ImageView(palette);
			badge(iv, ic, colour, false);
			line.addView(iv, new LinearLayout.LayoutParams(Math.round(BADGE * d), Math.round(BADGE * d)));
		}
		LinearLayout labels = new LinearLayout(palette);
		labels.setOrientation(LinearLayout.VERTICAL);
		labels.setPadding((ic != 0) ? Math.round(14 * d) : 0, 0, Math.round(8 * d), 0);
		labels.addView(text(palette, title, 15, textPrimary, true));
		line.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
		if (sub != 0) {
			TextView st = text(palette, sub, 12.5f, textSecondary, false);
			labels.addView(st);
			View info = info(st, row, textSecondary);
			if (info != null) line.addView(info);
		}
		return labels;
	}

	private static TextView text(Context ctx, @StringRes int res, float sp, int color, boolean bold) {
		TextView t = new TextView(ctx);
		t.setText(res);
		t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sp);
		t.setTextColor(color);
		if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
		return t;
	}

	/** Whether every description is always shown (Appearance); off, a row shows its own when its (i) is tapped. */
	public static boolean descriptions() {
		return MainActivityPrefs.get().getBooleanPref(MainActivityPrefs.SETTINGS_DESCRIPTIONS);
	}

	/**
	 * Tucks a row's description away behind a small (i): a tap on it, or holding the row (the way to it with the car's keys),
	 * shows or hides the text.
	 *
	 * @return the (i), to add to the row; null when there is nothing to hide or descriptions are always shown
	 */
	@Nullable
	public static View info(TextView description, View row, int colour) {
		if (description.getText().length() == 0) {
			description.setVisibility(View.GONE);
			return null;
		}
		if (descriptions()) {
			description.setVisibility(View.VISIBLE);
			return null;
		}
		description.setVisibility(View.GONE);
		Context ctx = description.getContext();
		float d = ctx.getResources().getDisplayMetrics().density;
		FrameLayout box = new FrameLayout(ctx);
		ImageView i = new ImageView(ctx);
		i.setImageResource(R.drawable.set_info);
		i.setImageTintList(ColorStateList.valueOf(colour));
		i.setAlpha(0.55f);
		box.addView(i, new FrameLayout.LayoutParams(Math.round(18 * d), Math.round(18 * d), Gravity.CENTER));
		box.setMinimumWidth(Math.round(40 * d));
		box.setMinimumHeight(Math.round(36 * d));
		box.setContentDescription(ctx.getString(R.string.settings_about_this));
		box.setClickable(true);
		// Not a stop of its own for the car's keys: holding the row does the same.
		box.setFocusable(false);
		Runnable flip = () -> {
			boolean show = description.getVisibility() != View.VISIBLE;
			if ((row.getParent() instanceof ViewGroup g) && !(g instanceof androidx.recyclerview.widget.RecyclerView)) {
				android.transition.AutoTransition t = new android.transition.AutoTransition();
				t.setDuration(160);
				android.transition.TransitionManager.beginDelayedTransition(g, t);
			}
			description.setVisibility(show ? View.VISIBLE : View.GONE);
			i.setAlpha(show ? 1f : 0.55f);
		};
		box.setOnClickListener(v -> flip.run());
		row.setOnLongClickListener(v -> {
			flip.run();
			return true;
		});
		return box;
	}
}
