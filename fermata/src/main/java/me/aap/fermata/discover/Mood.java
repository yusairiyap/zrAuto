package me.aap.fermata.discover;

import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import me.aap.fermata.R;

/**
 * The ready-made radio stations. Each plays from one of YouTube Music's own playlists for the mood, another one each time and
 * shuffled: a search for "chill songs" finds little but hour-long mixes, which are no songs.
 */
public enum Mood {
	CHILL(R.string.mood_chill, "chill songs", R.drawable.mood_chill, 0xFF1E8E7E,
			// Super Chill
			"mYa86YJNGqE4Jl5jG7DZP9NKdflw0hQL0",
			// Unwind
			"np_soSTj6w3-N7Dh_xmdDpQINJ8LsVpa8",
			// Low Key
			"kKEOZ3x5ED4hNxb8lHXhOp5cHFW_CbwMk",
			// Chill R&B
			"mX4JK0m7lhZ8Egv1E7bbXox_e0k6rGejo",
			// Mellow Indie
			"l98GhjIKA5yKA4lCEq4uAyMpAvJtupQ0k",
			// Laid-Back Sofa Pop
			"m_0U5VQNyyzwwH1lRi7cPAAGXqNQnAOqY"),
	ROAD(R.string.mood_road, "road trip songs", R.drawable.car, 0xFFD9822B,
			// Rock on the Road
			"mbAnKcLof04zqrTZhycIa1i-bZaG0YdOE",
			// Feel-Good Pop Hits
			"kY7Uomg8uSGAGuvMIKc3HsVg_ipocKTrE",
			// Feel-Good Classic Rock
			"lWy02cQBnTVTlwuRauaGKeUDH3L6PXNxI",
			// Windows-Down EDM
			"npkiQvDU863KxBgX_eaYo-LCIuM3qZtqo",
			// The Hits: '00s
			"l2pHac-aawJYLcesgTf67gaKU-B9ekk1o",
			// Huge Dance Hits
			"kWiJXUNLZM9EyS3GBGznl1ku8_cOos97U"),
	WORKOUT(R.string.mood_workout, "workout songs", R.drawable.mood_workout, 0xFFC93C4B,
			// Pump-Up Pop
			"mVJ3RRi_YBfUJnZnQxLAedQQcXHujbUcg",
			// Cardio Pop
			"kPqJ_FiGk-lbXtgM4IF42uokskSJZiVTI",
			// Beast Mode Hip-Hop
			"k1VVBVsS6pu1pVkYZK2B0EWic3i4j_TY4",
			// Throwback Workout
			"n7AeQQ7AO_YuS1kymCjW_OgEkplisOXoA",
			// Sweaty EDM Workout
			"m-YJyz6cquN8dHWwbuwWJpoY7gC2dSaVo",
			// Rock & Run!
			"mx8e76iA69eSkgLpj_oxbrgchR0I5Fa1U"),
	PARTY(R.string.mood_party, "party dance hits", R.drawable.mood_party, 0xFF9B3FD0,
			// Dance Pop Bangers
			"nfs_t4FUu00E5ED6lveEBBX1VMYe1mFjk",
			// Dance Party Hits
			"mkXiaMATud8GJQ3aX7f0nCeCqvehA9wTQ",
			// Shout-Out Party Hits
			"n4PuqfjXs63tz7E3lEs2av_rSBmuJqf-k",
			// Ultimate '90s Party
			"nvu_HUY0DPNpbB_V0moUfs9s5zABAF8xQ",
			// '10s Party
			"nZgpioZcDw6oYAp4o3oUNTWdVK0j_XyWo",
			// Ultimate Hip-Hop Party
			"mdFeaJL-S0sClXygtjtCC1WlP1F0-qRRk"),
	FOCUS(R.string.mood_focus, "lofi beats", R.drawable.ambience_window, 0xFF3F6FD0,
			// Lofi Loft
			"kb7EBi6y3GrtJri4_ZH56Ms786DFEimbM",
			// Lofi Flow State
			"nZJzoZEBYRptA2XXskbxGTvKkevapT_F4",
			// deep chill
			"mPolD_J22gS1SKxufARWcTZd1UrAH_0ZI",
			// Electronic Focus
			"nvRGXHpFzon8qbPTZhuoSq3WO4ccYvmHM",
			// Instrumental Hip Hop
			"nP64-u5MXfV4txrErGCxucDQ9iyAnE9F4"),
	HAPPY(R.string.mood_happy, "feel good songs", R.drawable.thumb_up, 0xFFB8860B,
			// The Happiest Pop Hits
			"l5vsK_hF93SboJt2sqZ94fLp-aE8aO9Tw",
			// Bubble Pop
			"lGEOjy5U8xV41C8_LyqNnAZKOH6sGyutI",
			// Good Vibes Only
			"ktU_MiPyxsoBpl68TuShAvg-ZCArB772M",
			// Feelin' Good in the '00s
			"l5fqcqrL-bmWMGgd4Zot1VCpeU0tjtbLY",
			// Sunshine Indie
			"l808wsTOCKs6u9c1bqeLIpzTUOfns2BMs",
			// Feel-Good Dance Hits
			"m8UYTpmaUGhIlXpWiyukIgw4Ug_POVPNw"),
	LOVE(R.string.mood_love, "love songs", R.drawable.favorite_filled, 0xFFC2407F,
			// Ultimate Love Songs
			"kW-moSFMAFOKAIVYn9IDrZKWEJA3cP9UU",
			// Sweetheart Pop
			"l1oO11DBO4FD8U7bOrqUKK5Y_PkISUMQM",
			// Pop Ballads
			"mibxs1G4XQF8vFFlnlyBimkbFP7fKUh3U",
			// Cuddle Weather
			"mKB2zduLwMALlWPw98K0857E9c1HYkitI",
			// Acoustic Love Songs
			"np-ufHI4pLUbNNW8NVYznT2qZp3the3_o"),
	ACOUSTIC(R.string.mood_acoustic, "acoustic pop songs", R.drawable.music, 0xFF8A5A3C,
			// Acoustic Pop
			"mkPdnadBmgXk28mbGxm_5uGeKvHrec208",
			// All-Time Easy Acoustics
			"kluqSMlnog1GDp3fK-kzf787f9DMW8LB0",
			// Acoustic Covers of Love Songs
			"km8j1Msn0n8FTLRIw0krI9k2sf-t1Z4hg",
			// Acoustic Soul
			"mPmYbqPIJ2C20lzdy9hyRU1ThPlZIDdog",
			// Unplugged Commute
			"mxcaNVxJiVbP_IThqc98V5cbjqfovF36I"),
	THROWBACK(R.string.mood_throwback, "2000s hits official video", R.drawable.refresh, 0xFF5C6BC0,
			// The Hits: '00s
			"l2pHac-aawJYLcesgTf67gaKU-B9ekk1o",
			// The Hits: '90s
			"nQkPLhMF6chdzKSlWdX8NHMrLVpdci-eU",
			// The Hits: '10s
			"mGYde2Wyx9INZd6GbPcMWkxDOu6Utmedw",
			// The Hits: '80s
			"lMzHW51iFg1Kx0d_2EHpzbOgCrwtu8cgI",
			// '00s Pop-Rock Hits
			"lC09W6vB3HPTg0Q-RahemM9SF1emmSyHs",
			// '00s One-Hit Wonders
			"nY8brI_f8IYOFmw7Xcu50f9UYQGLkvW9E"),
	CALM(R.string.mood_calm, "calm piano music", R.drawable.sleep, 0xFF455A9A,
			// Gentle Piano
			"ldooV6iHaoPy6VKyVuHDq0DT4lh-3tRqQ",
			// Mellow Solo Piano
			"lbcexX19-ShfMgzXpxayVFh_9l4Dml-kg",
			// Classical Solo Piano
			"kmK1aMjb7sJ6eWV95Co02JwJJmdi0z05M",
			// Classical Calm
			"nBOvRANXhyfsK6oGe_wTHNwOW-0kSMB8w",
			// Classical for Sleeping
			"k83Q0BJ_yGLX2nTNKxOXb3BP3Pb7uMIN0");

	@StringRes
	public final int title;
	final String query;
	@DrawableRes
	public final int icon;
	public final int color;
	/** YouTube Music's playlists, without the start they all have. */
	private final String[] playlists;

	Mood(int title, String query, int icon, int color, String... playlists) {
		this.title = title;
		this.query = query;
		this.icon = icon;
		this.color = color;
		this.playlists = playlists;
	}

	/** Its playlists' ids in random order. */
	java.util.List<String> playlists() {
		java.util.List<String> l = new java.util.ArrayList<>(playlists.length);
		for (String p : playlists) l.add("RDCLAK5uy_" + p);
		java.util.Collections.shuffle(l);
		return l;
	}

	@Nullable
	public static Mood find(String name) {
		for (Mood m : values()) if (m.name().equals(name)) return m;
		return null;
	}
}
