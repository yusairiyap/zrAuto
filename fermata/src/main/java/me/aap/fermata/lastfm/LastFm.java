package me.aap.fermata.lastfm;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.discover.PrivateListening;
import me.aap.fermata.discover.SongName;
import me.aap.fermata.lastfm.LastFmApi.Refused;
import me.aap.fermata.lastfm.ScrobbleQueue.Scrobble;
import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.ui.view.TopToast;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.fermata.util.NetworkState;
import me.aap.fermata.util.Utils;
import me.aap.utils.log.Log;
import me.aap.utils.ui.UiUtils;

/**
 * Tells Last.fm what is listened to ({@link Scrobbler} finds out what that is). Last.fm wants each app to have a key; a key in an open
 * source app would be everybody's, so the user makes their own (free) one and enters it in Settings, as for the Spotify import.
 * <p>
 * The login is on Last.fm's own page in the user's browser, the app never sees the password: it asks for a token, the page lets that
 * token in, and once the user is back in the app the token is exchanged for a session, which does not run out.
 */
public final class LastFm {
	private static final String KEY_SESSION = "session";
	private static final String KEY_USER = "user";
	private static final String KEY_TOKEN = "token";
	private static final String KEY_TOKEN_AT = "token_at";
	/** So long Last.fm lets the user take to say yes. */
	private static final long TOKEN_MS = 55 * 60_000;
	private static final ExecutorService executor = Executors.newSingleThreadExecutor(r -> new Thread(() -> {
		android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
		r.run();
	}, "LastFm"));
	private static final AtomicBoolean finishing = new AtomicBoolean();

	private LastFm() {
	}

	private static SharedPreferences auth() {
		return FermataApplication.get().getSharedPreferences("lastfm_auth", Context.MODE_PRIVATE);
	}

	public static boolean isLoggedIn() {
		return auth().getString(KEY_SESSION, null) != null;
	}

	/** Who is logged in. */
	@NonNull
	public static String getUser() {
		return auth().getString(KEY_USER, "");
	}

	/** Whether songs are scrobbled: logged in and not paused. Private listening goes before it, see {@link #isAllowed}. */
	public static boolean isScrobbling() {
		return isLoggedIn() && LastFmPrefs.store().getBooleanPref(LastFmPrefs.SCROBBLE);
	}

	/** Whether Last.fm may hear of what plays now. */
	static boolean isAllowed() {
		return isScrobbling() && !PrivateListening.isActive();
	}

	/** The action: paused, or on again. */
	public static void toggle(MainActivityDelegate a) {
		if (!isLoggedIn()) {
			TopToast.show(R.drawable.scrobble, R.string.lastfm_log_in_first);
			return;
		}
		boolean on = !isScrobbling();
		LastFmPrefs.store().applyBooleanPref(LastFmPrefs.SCROBBLE, on);
		TopToast.show(R.drawable.scrobble, !on ? R.string.lastfm_paused : PrivateListening.isActive() ? R.string.lastfm_resumed_private : R.string.lastfm_resumed);
		if (on) flush();
	}

	// ---------------------------------------------------------------------------------------------
	// Login

	/** Opens Last.fm's page, where the user lets the app in; {@link #onAppVisible} goes on from there. */
	public static void startLogin(MainActivityDelegate a) {
		Context ctx = a.getContext();
		if (LastFmPrefs.text(LastFmPrefs.API_KEY).isEmpty() || LastFmPrefs.text(LastFmPrefs.API_SECRET).isEmpty()) {
			showSetupHelp(a);
			return;
		}
		if (a.isCarActivity()) {
			TopToast.show(R.drawable.scrobble, R.string.lastfm_login_on_phone);
			return;
		}
		executor.execute(() -> {
			try {
				// The user may have said yes already, and only now be back.
				if ((pendingToken() != null) && finish()) return;
				String token = LastFmApi.call("auth.getToken", Map.of()).optString("token");
				if (token.isEmpty()) throw new IOException("Last.fm gave no token");
				auth().edit().putString(KEY_TOKEN, token).putLong(KEY_TOKEN_AT, System.currentTimeMillis()).apply();
				Uri u = Uri.parse("https://www.last.fm/api/auth/").buildUpon().appendQueryParameter("api_key", LastFmPrefs.text(LastFmPrefs.API_KEY))
						.appendQueryParameter("token", token).build();
				main(() -> {
					try {
						ctx.startActivity(new Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
					} catch (Exception ex) {
						Log.e(ex, "Failed to open the Last.fm login page");
						UiUtils.showAlert(ctx, R.string.lastfm_no_browser);
					}
				});
			} catch (Exception ex) {
				DiagnosticLog.w(LogCat.LASTFM, "login not started", ex);
				main(() -> UiUtils.showAlert(ctx, describe(ctx, ex)));
			}
		});
	}

	/** The token the user was sent to Last.fm with, if that was not long ago. */
	@Nullable
	private static String pendingToken() {
		SharedPreferences p = auth();
		String t = p.getString(KEY_TOKEN, null);
		long ago = System.currentTimeMillis() - p.getLong(KEY_TOKEN_AT, 0);
		return ((t == null) || (ago < 0) || (ago > TOKEN_MS)) ? null : t;
	}

	/** The app came up: back from the login page maybe, and a good moment to send what is left. */
	public static void onAppVisible(Context ctx) {
		if (!isLoggedIn() && (pendingToken() != null) && NetworkState.isOnline() && finishing.compareAndSet(false, true)) {
			executor.execute(() -> {
				try {
					finish();
				} catch (Exception ex) {
					DiagnosticLog.w(LogCat.LASTFM, "login failed", ex);
					// Without an answer it is tried again the next time.
					if ((ex instanceof Refused r) && !r.isTemporary()) main(() -> UiUtils.showAlert(ctx, describe(ctx, ex)));
				} finally {
					finishing.set(false);
				}
			});
			return;
		}
		flush();
	}

	/** The token becomes the session. False when the user has not said yes yet: it is tried again the next time they are back. */
	private static boolean finish() throws IOException {
		String token = pendingToken();
		if (token == null) return false;
		try {
			JSONObject s = LastFmApi.call("auth.getSession", Map.of("token", token)).optJSONObject("session");
			String key = (s == null) ? "" : s.optString("key");
			if (key.isEmpty()) throw new IOException("Last.fm gave no session");
			auth().edit().clear().putString(KEY_SESSION, key).putString(KEY_USER, s.optString("name")).apply();
			main(() -> {
				LastFmPrefs.store().applyBooleanPref(LastFmPrefs.LOGGED_IN, true);
				TopToast.show(R.drawable.scrobble, R.string.lastfm_logged_in, getUser());
			});
			DiagnosticLog.log(LogCat.LASTFM, "logged in");
			return true;
		} catch (Refused ex) {
			if (ex.error == LastFmApi.NOT_ALLOWED_YET) return false;
			// Used up or too old: the next login starts with a new one.
			if (!ex.isTemporary()) auth().edit().remove(KEY_TOKEN).remove(KEY_TOKEN_AT).apply();
			if ((ex.error == LastFmApi.TOKEN_EXPIRED) || (ex.error == LastFmApi.INVALID_TOKEN)) return false;
			throw ex;
		}
	}

	/** Forgets the login and what was not sent yet. */
	public static void logout() {
		auth().edit().clear().apply();
		ScrobbleQueue.clear();
		LastFmPrefs.store().applyBooleanPref(LastFmPrefs.LOGGED_IN, false);
		TopToast.show(R.drawable.scrobble, R.string.lastfm_logged_out);
	}

	private static String describe(Context ctx, Exception ex) {
		if (ex instanceof Refused r) {
			if ((r.error == LastFmApi.INVALID_KEY) || (r.error == LastFmApi.BAD_SIGNATURE)) return ctx.getString(R.string.lastfm_wrong_key);
			return ex.getMessage();
		}
		return ctx.getString(R.string.lastfm_unreachable);
	}

	/** Where the key comes from. */
	public static void showSetupHelp(MainActivityDelegate a) {
		Context ctx = a.getContext();
		a.createDialogBuilder(ctx).setTitle(R.drawable.scrobble, R.string.lastfm_setup).setMessage(R.string.lastfm_setup_steps)
				.setNeutralButton(R.string.lastfm_open_page, (d, i) -> Utils.openUrl(ctx, "https://www.last.fm/api/account/create"))
				.setPositiveButton(android.R.string.ok, (d, i) -> d.dismiss()).show();
	}

	// ---------------------------------------------------------------------------------------------
	// Songs

	/** What plays now, shown on the user's page while it does. Not worth a second try. */
	static void nowPlaying(SongName s) {
		if (!NetworkState.isOnline()) return;
		executor.execute(() -> {
			String session = auth().getString(KEY_SESSION, null);
			if ((session == null) || !isAllowed()) return;
			try {
				Map<String, String> p = Scrobble.of(s, 0).params("");
				p.put("sk", session);
				LastFmApi.call("track.updateNowPlaying", p);
				DiagnosticLog.d(LogCat.LASTFM, "now playing sent");
			} catch (Exception ex) {
				DiagnosticLog.w(LogCat.LASTFM, "now playing not sent", ex);
				lost(ex, session);
			}
		});
	}

	/** {@code s} was listened to, from {@code at} (in seconds) on. */
	static void scrobble(SongName s, long at) {
		ScrobbleQueue.add(Scrobble.of(s, at));
		flush();
	}

	/** Sends what was not sent yet. Nothing goes out while scrobbling is paused or listening is private: it waits. */
	static void flush() {
		if (isAllowed() && NetworkState.isOnline()) executor.execute(LastFm::send);
	}

	private static void send() {
		int max = ScrobbleQueue.BATCH;
		while (isAllowed()) {
			String session = auth().getString(KEY_SESSION, null);
			List<Scrobble> l = ScrobbleQueue.next(System.currentTimeMillis() / 1000, max);
			if ((session == null) || l.isEmpty()) return;
			try {
				Map<String, String> p = new HashMap<>(ScrobbleQueue.params(l));
				p.put("sk", session);
				JSONObject r = LastFmApi.call("track.scrobble", p).optJSONObject("scrobbles");
				JSONObject n = (r == null) ? null : r.optJSONObject("@attr");
				ScrobbleQueue.remove(l);
				DiagnosticLog.log(LogCat.LASTFM, "scrobbled", "songs=" + l.size(), "accepted=" + ((n == null) ? "?" : n.optString("accepted")),
						"ignored=" + ((n == null) ? "?" : n.optString("ignored")));
			} catch (Exception ex) {
				DiagnosticLog.w(LogCat.LASTFM, "not scrobbled", "songs=" + l.size(), ex);
				if (lost(ex, session)) return;
				if (!(ex instanceof Refused r) || ((r.error != LastFmApi.INVALID_PARAMETERS) && (r.error != LastFmApi.INVALID_RESOURCE))) return;
				// One of them would be refused every time, and hold up all that come after it: it is found out which, and dropped.
				if (l.size() == 1) ScrobbleQueue.remove(l);
				max = 1;
			}
		}
	}

	/** The user took the app off their Last.fm account: logged out here too, what was not sent is kept for the next login. */
	private static boolean lost(Exception ex, String session) {
		if (!(ex instanceof Refused r) || (r.error != LastFmApi.INVALID_SESSION)) return false;
		if (!session.equals(auth().getString(KEY_SESSION, null))) return true;
		auth().edit().clear().apply();
		main(() -> {
			LastFmPrefs.store().applyBooleanPref(LastFmPrefs.LOGGED_IN, false);
			TopToast.show(R.drawable.scrobble, R.string.lastfm_login_lost);
		});
		return true;
	}

	private static void main(Runnable r) {
		FermataApplication.get().getHandler().post(r);
	}
}
