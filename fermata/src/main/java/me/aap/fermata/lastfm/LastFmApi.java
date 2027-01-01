package me.aap.fermata.lastfm;

import static java.nio.charset.StandardCharsets.UTF_8;

import androidx.annotation.NonNull;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.spotify.Http;

/** Calls of Last.fm's web service (last.fm/api), signed with the user's own key. Blocking. */
final class LastFmApi {
	private static final String URL = "https://ws.audioscrobbler.com/2.0/";
	static final int INVALID_TOKEN = 4;
	static final int INVALID_PARAMETERS = 6;
	static final int INVALID_RESOURCE = 7;
	static final int INVALID_SESSION = 9;
	static final int INVALID_KEY = 10;
	static final int BAD_SIGNATURE = 13;
	static final int NOT_ALLOWED_YET = 14;
	static final int TOKEN_EXPIRED = 15;

	private LastFmApi() {
	}

	/** What Last.fm answered instead of doing it. Neither the message nor the log ever has a key in it. */
	static final class Refused extends IOException {
		final int error;

		Refused(int error, String message) {
			super("Last.fm: " + message + " (" + error + ')');
			this.error = error;
		}

		/** Whether the same call may work later: Last.fm is busy, offline or wants it slower. Anything else is refused for good. */
		boolean isTemporary() {
			return (error == 8) || (error == 11) || (error == 16) || (error == 29);
		}
	}

	@NonNull
	static JSONObject call(String method, Map<String, String> params) throws IOException {
		TreeMap<String, String> p = new TreeMap<>(params);
		p.put("method", method);
		p.put("api_key", LastFmPrefs.text(LastFmPrefs.API_KEY));
		String sig = sign(p, LastFmPrefs.text(LastFmPrefs.API_SECRET));
		StringBuilder b = new StringBuilder();
		for (Map.Entry<String, String> e : p.entrySet()) b.append(enc(e.getKey())).append('=').append(enc(e.getValue())).append('&');
		b.append("api_sig=").append(sig).append("&format=json");
		Http.Response r = Http.postForm(URL, b.toString(), Map.of("User-Agent", "zrAuto/" + BuildConfig.VERSION_NAME));
		return read(r.code, r.body);
	}

	static JSONObject read(int code, String body) throws IOException {
		JSONObject o;
		try {
			o = new JSONObject(body);
		} catch (JSONException ex) {
			throw new IOException("Last.fm returned HTTP " + code);
		}
		// It says what is wrong with an error number, whatever the HTTP code is.
		if (o.has("error")) throw new Refused(o.optInt("error"), o.optString("message"));
		if ((code < 200) || (code >= 300)) throw new IOException("Last.fm returned HTTP " + code);
		return o;
	}

	/** Names and values one after the other in the order of the names, then the secret, as an MD5. */
	static String sign(SortedMap<String, String> params, String secret) {
		StringBuilder b = new StringBuilder();
		for (Map.Entry<String, String> e : params.entrySet()) b.append(e.getKey()).append(e.getValue());
		b.append(secret);
		try {
			byte[] d = MessageDigest.getInstance("MD5").digest(b.toString().getBytes(UTF_8));
			StringBuilder h = new StringBuilder(32);
			for (byte x : d) h.append(Character.forDigit((x >> 4) & 0xF, 16)).append(Character.forDigit(x & 0xF, 16));
			return h.toString();
		} catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static String enc(String s) throws IOException {
		return URLEncoder.encode(s, "UTF-8");
	}
}
