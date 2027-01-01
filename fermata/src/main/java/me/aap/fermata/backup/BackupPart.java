package me.aap.fermata.backup;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import java.util.EnumSet;
import java.util.Set;

import me.aap.fermata.R;

/**
 * What a backup is made of: each part can be backed up and restored without the others. Every stored preference and file
 * belongs to one part, or to none: what only makes sense on this very install (see {@link #ofPref}).
 */
public enum BackupPart {
	SETTINGS(R.string.backup_part_settings, R.string.backup_part_settings_sub, R.drawable.settings),
	HOME(R.string.backup_part_home, R.string.backup_part_home_sub, R.drawable.set_dashboard),
	LIBRARY(R.string.backup_part_library, R.string.backup_part_library_sub, R.drawable.playlist),
	HISTORY(R.string.backup_part_history, R.string.backup_part_history_sub, R.drawable.set_restore),
	RECORDS(R.string.backup_part_records, R.string.backup_part_records_sub, R.drawable.set_data_usage),
	FUEL(R.string.backup_part_fuel, R.string.backup_part_fuel_sub, R.drawable.fuel),
	DOWNLOADS(R.string.backup_part_downloads, R.string.backup_part_downloads_sub, R.drawable.download),
	FILES(R.string.backup_part_files, R.string.backup_part_files_sub, R.drawable.set_folder_open);

	/** The shared_prefs files that hold the library. */
	private static final Set<String> LIBRARY_PREFS = Set.of("favorites", "folders", "music_queue", "uri_to_path", "m3u",
			"tvm3u", "atv", "song_loudness", "lyrics_source");
	private static final Set<String> HISTORY_PREFS = Set.of("play_history", "long_plays", "new_releases", "radio_stations");
	/** Never backed up: a cache's index, the Spotify and Last.fm logins (no login belongs in a file in the cloud) and what
	 * Last.fm has not been told yet, Android's own. */
	private static final Set<String> NO_PREFS = Set.of("image-cache", "spotify_auth", "lastfm_auth", "lastfm_queue",
			"WebViewChromiumPrefs");
	/**
	 * Of the app's settings, what belongs to this install: whether its welcome wizard has been through, the folder it was
	 * given access to, its alarm, what its traffic was counted from, whether it is logged in to Spotify and
	 * Last.fm, whether listening is private right now.
	 */
	private static final Set<String> INSTALL_KEYS = Set.of("WELCOME_FRESH", "WELCOME_DONE", "AUTO_BACKUP_DIR",
			"AUTO_BACKUP_DIR_LABEL", "AUTO_BACKUP_LAST", "AUTO_BACKUP_DUE", "DATA_USAGE_LAST_BYTES", "DATA_USAGE_LAST_BOOT",
			"SPOTIFY_LOGGED_IN", "LASTFM_LOGGED_IN", "PRIVATE_LISTENING");
	/** Passwords of servers (see NetFileSystemBase#saveCredentials) and the chat's and Last.fm's keys: no login belongs in a file in the cloud. */
	private static final java.util.regex.Pattern SECRET_KEY = java.util.regex.Pattern.compile("OPENAI_KEY|LASTFM_API_(KEY|SECRET)|[a-z]+://.*#[PK]");
	private static final Set<String> WEB_LIBRARY_KEYS = Set.of("BOOKMARKS", "YT_BOOKMARKS", "YT_VIDEO_TITLES",
			"YT_VIDEO_INFO", "YT_UP_NEXT");

	@StringRes
	public final int title;
	@StringRes
	public final int sub;
	@DrawableRes
	public final int icon;

	BackupPart(@StringRes int title, @StringRes int sub, @DrawableRes int icon) {
		this.title = title;
		this.sub = sub;
		this.icon = icon;
	}

	/** What the automatic backup saves: all but the big files, as it runs often and keeps several. */
	@NonNull
	public static EnumSet<BackupPart> small() {
		return EnumSet.complementOf(EnumSet.of(DOWNLOADS, FILES));
	}

	/** Whether it only comes back with a restart (it is held in memory while the app runs). */
	public boolean needsRestart() {
		return (this != DOWNLOADS) && (this != FILES);
	}

	/** The part a stored preference belongs to, by its shared_prefs file and key; null: not in a backup. */
	@Nullable
	static BackupPart ofPref(String file, String key) {
		if (NO_PREFS.contains(file) || file.startsWith(BackupArchive.TMP_PREFS)) return null;
		if (LIBRARY_PREFS.contains(file) || file.startsWith("playlist_")) return LIBRARY;
		if (HISTORY_PREFS.contains(file)) return HISTORY;

		switch (file) {
			case "fermata":
				if (INSTALL_KEYS.contains(key) || SECRET_KEY.matcher(key).matches()) return null;
				if (key.startsWith("HOME_")) return HOME;
				if (key.startsWith("FUEL_LOG_")) return FUEL;
				if (key.equals("PINNED_PLAYLISTS") || key.startsWith("SPOTIFY_SYNC_")) return LIBRARY;
				if (key.equals("DATA_USAGE_SINCE") || key.equals("POWER_SINCE")) return RECORDS;
				return SETTINGS;
			case "medialib":
				// With a '#': of one item (its position, sorting, bookmarks); without: of the whole app.
				return ((key.indexOf('#') != -1) || key.equals("PLAYLIST_COUNTER") || key.equals("PLAYLIST_IDS") ||
						key.startsWith("LAST_PLAYED_") || key.startsWith("RESUME_EXT_")) ? LIBRARY : SETTINGS;
			case "web":
				if (key.equals("YT_SEARCH_HISTORY")) return HISTORY;
				return WEB_LIBRARY_KEYS.contains(key) ? LIBRARY : SETTINGS;
			default:
				return SETTINGS;
		}
	}

	/** The part a file of the app's files folder belongs to, by its path in there; null: not in a backup. */
	@Nullable
	static BackupPart ofFile(String path) {
		if (path.contains("..") || path.contains("\\")) return null;
		if (path.equals("home_bg.jpg") || path.equals("home_bg_aa.jpg")) return HOME;
		if (path.equals("data_usage.txt") || path.equals("power_usage.txt") || path.equals("sleep_nights.txt")) return RECORDS;
		if (path.matches("transition_(bg|bg_aa|pic_\\d+)\\.jpg")) return SETTINGS;
		if (path.matches("web_thumbs/[0-9a-f]+\\.jpg")) return LIBRARY;
		return null;
	}
}
