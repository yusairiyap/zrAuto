package me.aap.fermata.discover;

import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import me.aap.fermata.R;
import me.aap.fermata.spotify.YoutubeMusic;

/**
 * The ready-made radio stations: moods, then genres. For the user they are made of songs that go with what they listen to
 * ({@link Taste}), tuned by YouTube Music to the mood or genre with its own {@link #codes}; without any listening to go by they
 * play from one of YouTube Music's playlists for it, another one each time and shuffled (a search for "chill songs" finds little
 * but hour-long mixes, which are no songs). Saved by name: never rename one.
 */
public enum Mood {
	CHILL(R.string.mood_chill, "chill songs", "mX", R.drawable.mood_chill, 0xFF1E8E7E,
			new Tags(false, "^chill"),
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
	ROAD(R.string.mood_road, "road trip songs", "mb,pY", R.drawable.car, 0xFFD9822B,
			new Tags(false, "upbeat|^popular"),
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
	WORKOUT(R.string.mood_workout, "workout songs", "mZ,mY", R.drawable.mood_workout, 0xFFC93C4B,
			new Tags(false, "workout|pump-up"),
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
	PARTY(R.string.mood_party, "party dance hits", "me", R.drawable.mood_party, 0xFF9B3FD0,
			new Tags(false, "party"),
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
	FOCUS(R.string.mood_focus, "lofi beats", "ma", R.drawable.ambience_window, 0xFF3F6FD0,
			new Tags(false, "focus"),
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
	HAPPY(R.string.mood_happy, "feel good songs", "mb", R.drawable.thumb_up, 0xFFB8860B,
			new Tags(false, "upbeat|feel good"),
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
	LOVE(R.string.mood_love, "love songs", "md", R.drawable.favorite_filled, 0xFFC2407F,
			new Tags(false, "romance"),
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
	ACOUSTIC(R.string.mood_acoustic, "acoustic pop songs", "gj", R.drawable.music, 0xFF8A5A3C,
			new Tags(false, "folk|acoustic"),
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
	THROWBACK(R.string.mood_throwback, "2000s hits official video", "d-,d_,dz", R.drawable.history, 0xFF5C6BC0,
			new Tags(false, "^(19[789]0s|2000s)"),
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
	CALM(R.string.mood_calm, "calm piano music", "", R.drawable.sleep, 0xFF455A9A, null,
			// Gentle Piano
			"ldooV6iHaoPy6VKyVuHDq0DT4lh-3tRqQ",
			// Mellow Solo Piano
			"lbcexX19-ShfMgzXpxayVFh_9l4Dml-kg",
			// Classical Solo Piano
			"kmK1aMjb7sJ6eWV95Co02JwJJmdi0z05M",
			// Classical Calm
			"nBOvRANXhyfsK6oGe_wTHNwOW-0kSMB8w",
			// Classical for Sleeping
			"k83Q0BJ_yGLX2nTNKxOXb3BP3Pb7uMIN0"),
	POP(R.string.genre_pop, "pop hits", "g9X", R.drawable.genre_pop, 0xFFD8447A,
			new Tags(true, "^(dance |teen |adult |synth)?pop\\b|top 40"),
			// Pop's Biggest Hits
			"nmS3YoxSwVVQk9lEQJ0UX4ZCjXsW_psU8",
			// Pop Hotlist
			"npj3EI5VV_uv_GdeeNgVpsGe5n_9YwzoI",
			// Bubble Pop
			"lGEOjy5U8xV41C8_LyqNnAZKOH6sGyutI"),
	ROCK(R.string.genre_rock, "rock hits", "gFX", R.drawable.genre_rock, 0xFFB4452F,
			new Tags(true, "rock|grunge|punk|\\bemo\\b"),
			// Classic Rock's Greatest Hits
			"nZiG9ehz_MQoWQxY5yElsLHCcG0tv9PRg",
			// Unstoppable Rock Anthems
			"km8O-Ih1wUwDSDLdsobHb0PURoU136_5Q",
			// Billion Views Club - Rock
			"k9WrixXcwLYdQ6au61ha-ZVVCM4plLuqY"),
	HIPHOP(R.string.genre_hiphop, "hip hop hits", "gr", R.drawable.genre_hiphop, 0xFFC77718,
			new Tags(true, "hip.?hop|\\brap\\b|trap|drill"),
			// On Everything: Today's Hip-Hop Hits
			"lBGRuQnsG37Akr1CY4SxL0VWFbPrbO4gs",
			// Hip-Hop Classics
			"kP2172rQNb3KFXz880xp6M98R_ME5CIKA",
			// Chilled Hip-Hop
			"myzznSrnHv4d3VAWYEFRkjuSvgiAXZshk"),
	RNB(R.string.genre_rnb, "r&b hits", "gBX", R.drawable.genre_rnb, 0xFF7E57C2,
			new Tags(true, "r&b|soul|funk"),
			// Feel-Good R&B Vibes
			"kF-D-D23zHZ5JcC1mO5EhQEPqZ9-SK4NU",
			// Essential '90s R&B
			"ne3DJMol0EVIfwcuZnx2hQak0q6EbeBlY",
			// New R&B
			"nGZRi-an-ruqiZlNJSGhCDHucdp2FBNfI"),
	ELECTRONIC(R.string.genre_electronic, "edm hits", "gi", R.drawable.genre_edm, 0xFF1597B8,
			new Tags(true, "electro|edm|house|techno|trance|dubstep|bass|step"),
			// Pure Dance Anthems
			"nE25QmHW2mSEyfGan1RwORJyb0MzZqOpI",
			// Billion Views Club - EDM
			"kHSavu4ofFfVIOzsA_wa4SuMS3dc76TYQ",
			// Chroma: Today's Dance Hits
			"kLWIr9gv1XLlPbaDS965-Db4TrBoUTxQ8"),
	INDIE(R.string.genre_indie, "indie songs", "gX", R.drawable.genre_indie, 0xFF4E8F5B,
			new Tags(true, "indie|alternative|shoegaze|dream pop"),
			// Indie Anthems
			"m9Rw_g5eCJtMhuRgP1eqU3H-XW7UL6uWQ",
			// Today's Indie Hits
			"m0Nsi5Jnn_g6qbvc7fywPRhEv1qN0PcMM",
			// Alternative Current: Hits
			"kuEc3lB_I49bqnoy24kbjutvsiOi9ZQe0"),
	KPOP(R.string.genre_kpop, "kpop songs", "g0X", R.drawable.genre_kpop, 0xFFCB5FB4,
			new Tags(true, "korea|k-?pop"),
			// K-HITLIST
			"l7wbVbkC-dG5fyEQQsBfjm_z3dLAhYyvo",
			// All about K-Pop
			"lYcZ4MYVJGyRwpiW773f6tOgQGK8rqD9Q",
			// K-RISING
			"lxJoqDuhroQAeOd42owT2IKtZJYRpx5hw"),
	JPOP(R.string.genre_jpop, "jpop songs", "", R.drawable.genre_jpop, 0xFFD4606F,
			new Tags(true, "japan|j-?pop|j-?rock|anime|vocaloid"),
			// J-Hits!
			"nbK9qSkqYZvtMXH1fLCMmC1yn8HEm0W90",
			// Japan Big Hits
			"kDTLUEleq2B4vQB6JB5P1DApC4nRayHUs",
			// Sing-along J-Pop
			"kvhjcPWzH7xZL-WnqGbiA_euQGy5_cbHI"),
	MANDOPOP(R.string.genre_mandopop, "mandopop songs", "", R.drawable.genre_mandopop, 0xFFBF3B3B,
			new Tags(true, "mandopop|cantopop|chinese|taiwan|hong kong|mandarin"),
			// Mando Flow
			"mTDHYYJLCkFv8XL1Z8AFkMqF9RfQZzeRc",
			// Feel-Good Mandopop
			"m4l9o8KGwQKrYuWFr1ej7hSrYOQDP6Jxw",
			// Mellow Mandopop Ballad
			"n_sz-xNYVBufENsdri7PFhP8ybpfkIlck"),
	LATIN(R.string.genre_latin, "latin hits", "g2X,g3X", R.drawable.genre_latin, 0xFFE0702E,
			new Tags(true, "latin|reggaeton|salsa|bachata|cumbia|mexican"),
			// Latin Now
			"lOAAW-PX5XUed76iQefCxkOXd6m6ZvyiM",
			// Reggaeton Essential Hits
			"mFaoBNPmTUVcY51UGFuAYedXv4kXuqg5M",
			// Classic Latin Hits
			"m-H5tH6XKlmMxXlwyUSgwCdGC1dCpaQsk"),
	JAZZ(R.string.genre_jazz, "jazz songs", "gy", R.drawable.genre_jazz, 0xFFA67C2D,
			new Tags(true, "jazz|swing|bossa"),
			// Essential Jazz
			"m7EF_vYZXBhXNuduyXmhT00DYapc8cobs",
			// Cool Jazz Moods
			"l3Iir9QZmCUPLjUqyR9PmYIKkkY7YEJZA",
			// Late Night Jazz
			"n2cq0PxECLzVblC6NOorWjaCtF5NwXJT4"),
	CLASSICAL(R.string.genre_classical, "classical music pieces", "", R.drawable.genre_classical, 0xFF8D6E63,
			new Tags(true, "classical|baroque|orchestra|opera"),
			// Essential Classical
			"mv1P2oVguxLCIDXavV-jcDG1lQyukfSpo",
			// Classical New & Timeless
			"mnJwDlxR05gYNAwsDSZYQNmI1eMm5qCYQ",
			// Classical Commute
			"mCXhWGz-gsaTHRXqbJ3SavV9rGzZ-tUtE"),
	COUNTRY(R.string.genre_country, "country songs", "gh", R.drawable.genre_country, 0xFFB07A3E,
			new Tags(true, "country|americana|bluegrass"),
			// Country Hotlist
			"lJ8xZWiZj2GCw7MArjakb6b0zfvqwldps",
			// Country Gold
			"mbbXOpncqzTwV0ZzuGJAlYHjInTe9oWtw",
			// Country Road Trip
			"l84KcMUeG4CFjt1GKaiURJpD3e8LuGfJg"),
	METAL(R.string.genre_metal, "metal songs", "g6X", R.drawable.genre_metal, 0xFF6B7280,
			new Tags(true, "metal|thrash|hardcore|djent"),
			// Maximum Decibels: Today's Rock Hits
			"k5vcGRXixxemtzK1eKDS7BeHys7mvYOdk",
			// Hard Rock, Hard Bod
			"lzB6nj0ob7hek-ioXrT29KKMrjqyTDN5w"),
	REGGAE(R.string.genre_reggae, "reggae songs", "", R.drawable.genre_reggae, 0xFF3E9B4F,
			new Tags(true, "reggae|dancehall|\\bska\\b|\\bdub\\b"),
			// Essential Reggae
			"lheErTnEXzx41DFOdllzXH0qFOH6I6rbo",
			// Poolside Riddims
			"lB05cV6UuwuCdQx0TXu3R-hN39P90f058",
			// Reggae Relaxation
			"lTN8j40AYIG_Mc9P2t7DECfqGn0A1uQo4"),
	SOUNDTRACK(R.string.genre_soundtrack, "movie soundtrack songs", "gKX", R.drawable.genre_soundtrack, 0xFF4C6B8A,
			new Tags(true, "soundtrack|score|musical|film"),
			// Soundtrack Hits
			"nixo3rhrzllo_TPCR0bOGV_Sw-dZdkuHU",
			// Epic Film Scores
			"lwuEBboC99qPJNGXs0Um80VvHYNtxSTFg",
			// Contemporary Musical Hits
			"kqLI4TIeh2ir4dt6TDotP3rncNX08EvmA");

	@StringRes
	public final int title;
	final String query;
	/** What YouTube Music calls the mood or genre when it tunes a song's radio to it (see {@link YoutubeMusic#tuned}); none: it can't. */
	final String[] codes;
	@DrawableRes
	public final int icon;
	public final int color;
	private final boolean genre;
	/** What YouTube Music calls the genre and its kinds, or the mood, where it tells what a song's radio can be tuned to. */
	@Nullable
	private final Pattern tags;
	/** YouTube Music's playlists, without the start they all have. */
	private final String[] playlists;

	Mood(int title, String query, String codes, int icon, int color, @Nullable Tags tags, String... playlists) {
		this.title = title;
		this.query = query;
		this.codes = codes.isEmpty() ? new String[0] : codes.split(",");
		this.icon = icon;
		this.color = color;
		genre = (tags != null) && tags.genre;
		this.tags = (tags == null) ? null : Pattern.compile(tags.regex, Pattern.CASE_INSENSITIVE);
		this.playlists = playlists;
	}

	private record Tags(boolean genre, String regex) {}

	public boolean isGenre() {
		return genre;
	}

	/** Whether {@code tag}, one YouTube Music has for a song, says that it is of this genre or suits this mood. */
	boolean isTag(String tag) {
		return (tags != null) && tags.matcher(tag).find();
	}

	/** The moods, or the genres. */
	public static List<Mood> all(boolean genres) {
		List<Mood> l = new ArrayList<>();
		for (Mood m : values()) if (m.isGenre() == genres) l.add(m);
		return l;
	}

	/** The moods, or the genres, that the user has not hidden. */
	public static List<Mood> shown(boolean genres) {
		Set<String> h = hidden();
		List<Mood> l = all(genres);
		l.removeIf(m -> h.contains(m.name()));
		return l;
	}

	private static Set<String> hidden() {
		return new HashSet<>(Arrays.asList(DiscoverPrefs.store().getStringArrayPref(DiscoverPrefs.MOODS_HIDDEN)));
	}

	/** Whether it is offered, on the Radio card and in the car. */
	public boolean isShown() {
		return !hidden().contains(name());
	}

	public void setShown(boolean show) {
		Set<String> h = hidden();
		if (show ? !h.remove(name()) : !h.add(name())) return;
		DiscoverPrefs.store().applyStringArrayPref(DiscoverPrefs.MOODS_HIDDEN, h.toArray(new String[0]));
		changed();
	}

	/** Which ones are shown was changed: tells what shows them. */
	public static void changed() {
		RadioPlayer.get().changed();
	}

	/** Its playlists' ids in random order. */
	List<String> playlists() {
		List<String> l = new ArrayList<>(playlists.length);
		for (String p : playlists) l.add("RDCLAK5uy_" + p);
		Collections.shuffle(l);
		return l;
	}

	@Nullable
	public static Mood find(String name) {
		for (Mood m : values()) if (m.name().equals(name)) return m;
		return null;
	}
}
