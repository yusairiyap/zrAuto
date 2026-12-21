package me.aap.fermata.ytbrowse;

import android.webkit.CookieManager;

import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;

import me.aap.fermata.spotify.Http;
import me.aap.fermata.ui.activity.MainActivityPrefs;

/**
 * One request to YouTube's public "InnerTube" endpoints, the ones youtube.com's own page uses (no API key, no quota), shared by
 * the comments ({@code YtComments}) and the native YouTube screens ({@link YtBrowse}).
 * <p>
 * Anonymous unless the user is signed in to YouTube in the app's browser: its cookies are then sent too, which is what makes the
 * home feed and the subscriptions theirs. Never in Private Mode, whose browser profile nothing is signed in to.
 * <p>
 * All methods block: call them on a background thread.
 */
public final class YtApi {
	public static final String ORIGIN = "https://www.youtube.com";
	private static final String API = ORIGIN + "/youtubei/v1/";
	private static final String CLIENT_VERSION = "2.20260805.01.00";
	/** YouTube's name for this anonymous visitor: some continuations (a kiosk's next page) answer nothing without it. */
	@Nullable
	private static volatile String visitorData;

	private YtApi() {
	}

	public interface Body {
		void fill(JSONObject body) throws JSONException;
	}

	/** Whether the browser the app plays YouTube in is signed in to a Google account (never in Private Mode). */
	public static boolean isLoggedIn() {
		return sapisid(cookies()) != null;
	}

	/** Posts to {@code endpoint} ("browse", "next", "search", ...); {@code hl}/{@code gl} are the answer's language and country. */
	public static JSONObject call(String endpoint, String hl, @Nullable String gl, Body fill) throws IOException {
		String cookies = cookies();
		boolean in = sapisid(cookies) != null;
		try {
			JSONObject client = new JSONObject();
			client.put("clientName", "WEB");
			client.put("clientVersion", CLIENT_VERSION);
			client.put("hl", hl);
			if (gl != null) client.put("gl", gl);
			String visitor = visitorData;
			// The account's cookies already say who is asking.
			if ((visitor != null) && !in) client.put("visitorData", visitor);
			JSONObject body = new JSONObject();
			body.put("context", new JSONObject().put("client", client));
			fill.fill(body);

			Map<String, String> h = new HashMap<>();
			h.put("X-YouTube-Client-Name", "1");
			h.put("X-YouTube-Client-Version", CLIENT_VERSION);
			h.put("Origin", ORIGIN);
			h.put("X-Origin", ORIGIN);
			h.put("Referer", ORIGIN + "/");
			String cookie = cookies;
			if (!cookie.contains("SOCS=")) cookie = (cookie.isEmpty() ? "" : cookie + "; ") + "SOCS=CAI";
			h.put("Cookie", cookie);
			if (in) {
				String auth = authorization(cookies);
				if (auth != null) h.put("Authorization", auth);
				h.put("X-Goog-AuthUser", "0");
			}

			JSONObject json = post(API + endpoint + "?prettyPrint=false", body, h);
			if (!in && !isPrivate()) {
				JSONObject rc = json.optJSONObject("responseContext");
				String v = (rc == null) ? "" : rc.optString("visitorData");
				if (!v.isEmpty()) visitorData = v;
			}
			return json;
		} catch (JSONException ex) {
			throw new IOException("Unexpected YouTube response", ex);
		}
	}

	/** YouTube Charts, a site (and a client) of its own: the trending music videos and movie trailers. */
	static JSONObject charts(String chartType, String country) throws IOException {
		try {
			JSONObject client = new JSONObject();
			client.put("clientName", "WEB_MUSIC_ANALYTICS");
			client.put("clientVersion", "2.0");
			client.put("hl", "en");
			client.put("gl", country);
			JSONObject body = new JSONObject();
			body.put("context", new JSONObject().put("client", client));
			body.put("browseId", "FEmusic_analytics_charts_home");
			body.put("query", "perspective=CHART_DETAILS&chart_params_country_code=" + country +
					"&chart_params_chart_type=" + chartType);
			Map<String, String> h = new HashMap<>();
			h.put("X-YouTube-Client-Name", "31");
			h.put("X-YouTube-Client-Version", "2.0");
			h.put("Origin", "https://charts.youtube.com");
			h.put("Referer", "https://charts.youtube.com/");
			return post("https://charts.youtube.com/youtubei/v1/browse?alt=json&prettyPrint=false", body, h);
		} catch (JSONException ex) {
			throw new IOException("Unexpected YouTube response", ex);
		}
	}

	private static JSONObject post(String url, JSONObject body, Map<String, String> headers)
			throws IOException, JSONException {
		Http.Response r = Http.post(url, body.toString(), headers);
		if (!r.isOk()) throw new IOException("YouTube returned HTTP " + r.code);
		JSONObject json = new JSONObject(r.body);
		JSONObject err = json.optJSONObject("error");
		if (err != null) throw new IOException("YouTube: " + err.optString("message", "error"));
		return json;
	}

	private static boolean isPrivate() {
		return MainActivityPrefs.get().isPrivateModeEnabled();
	}

	private static String cookies() {
		if (isPrivate()) return "";
		try {
			String c = CookieManager.getInstance().getCookie(ORIGIN);
			return (c == null) ? "" : c;
		} catch (Throwable ex) {
			// No WebView on this device.
			return "";
		}
	}

	@Nullable
	private static String cookie(String all, String name) {
		for (String part : all.split(";")) {
			String p = part.trim();
			if (p.startsWith(name + "=") && (p.length() > name.length() + 1)) {
				return p.substring(name.length() + 1);
			}
		}
		return null;
	}

	@Nullable
	private static String sapisid(String all) {
		String s = cookie(all, "SAPISID");
		return (s != null) ? s : cookie(all, "__Secure-3PAPISID");
	}

	/** The "Authorization" value YouTube's page sends: hashes of the account's SAPISID cookies. */
	@Nullable
	private static String authorization(String all) {
		long ts = System.currentTimeMillis() / 1000;
		StringBuilder sb = new StringBuilder();
		String[][] names = {{"SAPISIDHASH", "SAPISID"}, {"SAPISID1PHASH", "__Secure-1PAPISID"},
				{"SAPISID3PHASH", "__Secure-3PAPISID"}};
		for (String[] n : names) {
			String v = cookie(all, n[1]);
			if ((v == null) && n[1].equals("SAPISID")) v = cookie(all, "__Secure-3PAPISID");
			if (v == null) continue;
			if (sb.length() > 0) sb.append(' ');
			sb.append(n[0]).append(' ').append(ts).append('_').append(sha1(ts + " " + v + " " + ORIGIN));
		}
		return (sb.length() == 0) ? null : sb.toString();
	}

	private static String sha1(String s) {
		try {
			byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes("UTF-8"));
			StringBuilder sb = new StringBuilder(d.length * 2);
			for (byte b : d) sb.append(String.format("%02x", b & 0xff));
			return sb.toString();
		} catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}
}
