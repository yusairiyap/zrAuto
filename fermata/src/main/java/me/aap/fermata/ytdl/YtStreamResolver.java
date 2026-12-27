package me.aap.fermata.ytdl;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Finds the media streams of a YouTube video, the same key-less "InnerTube" way the rest of the app
 * talks to YouTube ({@code YoutubeSearch}): the {@code player} endpoint, asked as one of YouTube's
 * own apps, answers with plain (not signature-ciphered) stream URLs that can be fetched straight
 * away.
 * <p>
 * YouTube answers "Sign in to confirm you're not a bot" to a client it has decided to distrust,
 * for a while or for some videos only -- so the apps are tried one after the other (the VR app,
 * the TV embedded player, the iPhone app) until one of them is let through. The visitor id YouTube
 * hands out is kept and sent with the next request, as a real app's session would.
 * <p>
 * YouTube changes what this endpoint accepts from time to time; when downloads suddenly start
 * failing with "no downloadable stream", the client versions below are the first thing to look at.
 * <p>
 * All methods block -- call them on a background thread.
 */
final class YtStreamResolver {
	private static final String PLAYER_URL = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false";
	private static volatile String visitorData;

	private YtStreamResolver() {
	}

	/** The way one of YouTube's apps introduces itself. */
	private static final class Client {
		final String name;
		final String version;
		final String headerId;
		final String userAgent;
		final String extra;

		Client(String name, String version, String headerId, String userAgent, String extra) {
			this.name = name;
			this.version = version;
			this.headerId = headerId;
			this.userAgent = userAgent;
			this.extra = extra;
		}
	}

	/**
	 * In the order they are tried. YouTube switches these off one after another (the VR app, the
	 * first that was used here, lost its streams in August 2026; yt-dlp moved to the Vision Pro
	 * one), so this list is what to look at first when downloads stop working.
	 */
	private static final Client[] CLIENTS = {
			new Client("VISIONOS", "1.02", "101",
					"Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15",
					"\"deviceMake\":\"Apple\",\"deviceModel\":\"RealityDevice17,1\",\"osName\":\"visionOS\"," +
							"\"osVersion\":\"26.5.23O471\""),
			new Client("ANDROID_VR", "1.65.10", "28",
					"com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; " +
							"eureka-user Build/SQ3A.220605.009.A1) gzip",
					"\"deviceMake\":\"Oculus\",\"deviceModel\":\"Quest 3\",\"osName\":\"Android\"," +
							"\"osVersion\":\"12L\",\"androidSdkVersion\":32"),
			new Client("WEB_EMBEDDED_PLAYER", "2.20260708.00.00", "56",
					"Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)", "\"clientScreen\":\"EMBED\""),
			new Client("TVHTML5_SIMPLY_EMBEDDED_PLAYER", "2.0", "85",
					"Mozilla/5.0 (PlayStation; PlayStation 4/12.00) AppleWebKit/605.1.15 (KHTML, like Gecko) " +
							"Version/15.4 Safari/605.1.15",
					"\"clientScreen\":\"EMBED\""),
			new Client("IOS", "20.10.4", "5",
					"com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
					"\"deviceMake\":\"Apple\",\"deviceModel\":\"iPhone16,2\",\"osName\":\"iPhone\"," +
							"\"osVersion\":\"18.3.2.22D82\""),
			// Videos made for children are given out to this one and the one before it only.
			new Client("ANDROID", "20.10.38", "3",
					"com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip",
					"\"osName\":\"Android\",\"osVersion\":\"11\",\"androidSdkVersion\":30"),
	};

	static final int CLIENT_COUNT = CLIENTS.length;

	/** One downloadable stream. */
	static final class Stream {
		final String url;
		final long length;
		final int height;
		final int bitrate;

		Stream(String url, long length, int height, int bitrate) {
			this.url = url;
			this.length = length;
			this.height = height;
			this.bitrate = bitrate;
		}
	}

	static final class Result {
		@Nullable
		String title;
		@Nullable
		String author;
		long durationMs;
		/** AAC in an MP4 container ({@code .m4a}). */
		Stream audio;
		/** H.264 in an MP4 container, no sound; null when only audio was asked for. */
		@Nullable
		Stream video;
		/** One 360p MP4 with picture and sound together (itag 18), the one still given out freely. */
		@Nullable
		Stream combined;
		/** What the streams' server expects to be told. */
		String userAgent;
		/** Which of the apps answered, an index into the list tried in order. */
		int client;
	}

	/** YouTube refused to talk to us ("Sign in to confirm you're not a bot"): trying again soon won't help. */
	static final class BlockedException extends IOException {
		BlockedException(String msg) {
			super(msg);
		}
	}

	/**
	 * @param wantVideo whether a picture is wanted as well
	 * @param maxHeight the tallest picture to take (lines)
	 */
	static Result resolve(String videoId, boolean wantVideo, int maxHeight, int firstClient)
			throws IOException {
		return resolve(videoId, wantVideo, maxHeight, firstClient, 0);
	}

	/** {@code not}: the apps that are not asked, a bit for each. */
	static Result resolve(String videoId, boolean wantVideo, int maxHeight, int firstClient, int not)
			throws IOException {
		IOException first = null;
		boolean blocked = false;

		for (int i = firstClient; i < CLIENTS.length; i++) {
			if ((not & (1 << i)) != 0) continue;
			Client c = CLIENTS[i];
			try {
				Result r = resolve(c, videoId, wantVideo, maxHeight);
				r.client = i;
				return r;
			} catch (BlockedException ex) {
				blocked = true;
				if (first == null) first = ex;
			} catch (IOException ex) {
				if (first == null) first = ex;
			}
		}

		if (blocked) {
			throw new BlockedException("YouTube asked to confirm you're not a bot. Try again later");
		}
		throw (first != null) ? first : new IOException("No downloadable stream");
	}

	private static Result resolve(Client c, String videoId, boolean wantVideo, int maxHeight)
			throws IOException {
		try {
			JSONObject resp = new JSONObject(post(c, videoId));
			JSONObject rc = resp.optJSONObject("responseContext");
			String vd0 = (rc != null) ? rc.optString("visitorData", null) : null;
			if ((vd0 != null) && !vd0.isEmpty()) visitorData = vd0;

			JSONObject ps = resp.optJSONObject("playabilityStatus");
			String status = (ps != null) ? ps.optString("status") : "";
			if (!"OK".equals(status)) {
				String reason = (ps != null) ? ps.optString("reason") : "";
				if (reason.toLowerCase().contains("not a bot") || reason.toLowerCase().contains("sign in")) {
					throw new BlockedException(reason);
				}
				throw new IOException(reason.isEmpty() ? ("Not playable: " + status) : reason);
			}

			JSONObject sd = resp.optJSONObject("streamingData");
			JSONArray formats = (sd != null) ? sd.optJSONArray("adaptiveFormats") : null;
			JSONArray progressive = (sd != null) ? sd.optJSONArray("formats") : null;
			if ((formats == null) && (progressive == null)) throw new IOException("No downloadable stream");

			Result r = new Result();
			r.userAgent = c.userAgent;
			JSONObject vd = resp.optJSONObject("videoDetails");
			if (vd != null) {
				r.title = vd.optString("title", null);
				r.author = vd.optString("author", null);
				r.durationMs = vd.optLong("lengthSeconds", 0) * 1000;
			}

			for (int i = 0; (formats != null) && (i < formats.length()); i++) {
				JSONObject f = formats.optJSONObject(i);
				if (f == null) continue;
				String url = f.optString("url", null);
				long len = f.optLong("contentLength", 0);
				if ((url == null) || (len <= 0)) continue;
				String mime = f.optString("mimeType");
				int bitrate = f.optInt("bitrate", 0);
				int height = f.optInt("height", 0);

				if (mime.startsWith("audio/mp4")) {
					if ((r.audio == null) || (bitrate > r.audio.bitrate)) {
						r.audio = new Stream(url, len, 0, bitrate);
					}
				} else if (wantVideo && mime.startsWith("video/mp4") && mime.contains("avc1") &&
						(height > 0) && (height <= maxHeight)) {
					Stream v = r.video;
					if ((v == null) || (height > v.height) ||
							((height == v.height) && (bitrate > v.bitrate))) {
						r.video = new Stream(url, len, height, bitrate);
					}
				}
			}

			for (int i = 0; (progressive != null) && (i < progressive.length()); i++) {
				JSONObject f = progressive.optJSONObject(i);
				if (f == null) continue;
				String url = f.optString("url", null);
				String mime = f.optString("mimeType");
				if ((url == null) || !mime.startsWith("video/mp4") || !mime.contains("mp4a")) continue;
				int height = f.optInt("height", 360);
				// Its length may not be told: asked for before it's fetched, see withLength().
				if ((r.combined == null) || (height > r.combined.height)) {
					r.combined = new Stream(url, f.optLong("contentLength", 0), height, f.optInt("bitrate", 0));
				}
			}

			boolean adaptive = (r.audio != null) && (!wantVideo || (r.video != null));
			if (!adaptive && (r.combined == null)) throw new IOException("No downloadable stream");
			return r;
		} catch (JSONException ex) {
			throw new IOException("Unexpected YouTube response", ex);
		}
	}

	/** The picture streams of a video for taking a still of it: tallest first (see {@link #frames}). */
	static final class Frames {
		String userAgent;
		long durationMs;
		final List<Stream> streams = new ArrayList<>();
	}

	/**
	 * Every MP4 picture stream of {@code videoId} up to {@code maxHeight} lines: H.264 or AV1. Tallest first, and at the same
	 * height AV1 then H.264. WebM (VP9) streams are left out: the frame reader here could not open a 4K WebM stream, and
	 * 4K is also given as AV1 MP4 where the video has it. The same apps and fallbacks as {@link #resolve}.
	 */
	static Frames frames(String videoId, int maxHeight) throws IOException {
		IOException first = null;
		boolean blocked = false;

		for (Client c : CLIENTS) {
			try {
				return frames(c, videoId, maxHeight);
			} catch (BlockedException ex) {
				blocked = true;
				if (first == null) first = ex;
			} catch (IOException ex) {
				if (first == null) first = ex;
			}
		}

		if (blocked) throw new BlockedException("YouTube asked to confirm you're not a bot. Try again later");
		throw (first != null) ? first : new IOException("No picture stream");
	}

	private static Frames frames(Client c, String videoId, int maxHeight) throws IOException {
		try {
			JSONObject resp = new JSONObject(post(c, videoId));
			JSONObject rc = resp.optJSONObject("responseContext");
			String vd0 = (rc != null) ? rc.optString("visitorData", null) : null;
			if ((vd0 != null) && !vd0.isEmpty()) visitorData = vd0;

			JSONObject ps = resp.optJSONObject("playabilityStatus");
			String status = (ps != null) ? ps.optString("status") : "";
			if (!"OK".equals(status)) {
				String reason = (ps != null) ? ps.optString("reason") : "";
				if (reason.toLowerCase().contains("not a bot") || reason.toLowerCase().contains("sign in")) {
					throw new BlockedException(reason);
				}
				throw new IOException(reason.isEmpty() ? ("Not playable: " + status) : reason);
			}

			Frames f = new Frames();
			f.userAgent = c.userAgent;
			JSONObject vd = resp.optJSONObject("videoDetails");
			if (vd != null) f.durationMs = vd.optLong("lengthSeconds", 0) * 1000;

			JSONObject sd = resp.optJSONObject("streamingData");
			JSONArray formats = (sd != null) ? sd.optJSONArray("adaptiveFormats") : null;
			List<Pic> pics = new ArrayList<>();
			for (int i = 0; (formats != null) && (i < formats.length()); i++) {
				JSONObject fmt = formats.optJSONObject(i);
				if (fmt == null) continue;
				String url = fmt.optString("url", null);
				String mime = fmt.optString("mimeType");
				int height = fmt.optInt("height", 0);
				if ((url == null) || !mime.startsWith("video/mp4") || (height <= 0) || (height > maxHeight)) continue;
				int rank = mime.contains("av01") ? 0 : mime.contains("avc1") ? 1 : -1;
				if (rank < 0) continue;
				pics.add(new Pic(new Stream(url, fmt.optLong("contentLength", 0), height,
						fmt.optInt("bitrate", 0)), rank));
			}
			if (pics.isEmpty()) throw new IOException("No picture stream");

			pics.sort(Comparator.comparingInt((Pic p) -> -p.stream.height).thenComparingInt(p -> p.rank));
			for (Pic p : pics) f.streams.add(p.stream);
			return f;
		} catch (JSONException ex) {
			throw new IOException("Unexpected YouTube response", ex);
		}
	}

	private static final class Pic {
		final Stream stream;
		final int rank;

		Pic(Stream stream, int rank) {
			this.stream = stream;
			this.rank = rank;
		}
	}

	/**
	 * What downloading {@code videoId} would take, without downloading anything: the sound alone
	 * (index 0), then sound and picture for each of {@code heights}, picked the way {@link #resolve}
	 * picks them. 0 where it can't be told. One player request (the formats' lengths are in it).
	 */
	static long[] estimate(String videoId, int[] heights) throws IOException {
		IOException first = null;
		for (Client c : CLIENTS) {
			try {
				JSONObject resp = new JSONObject(post(c, videoId));
				JSONObject ps = resp.optJSONObject("playabilityStatus");
				if ((ps == null) || !"OK".equals(ps.optString("status"))) continue;
				JSONObject sd = resp.optJSONObject("streamingData");
				JSONArray formats = (sd != null) ? sd.optJSONArray("adaptiveFormats") : null;
				if (formats == null) continue;
				long audio = 0;
				int audioBr = -1;
				for (int i = 0; i < formats.length(); i++) {
					JSONObject f = formats.optJSONObject(i);
					if ((f == null) || !f.optString("mimeType").startsWith("audio/mp4")) continue;
					long len = f.optLong("contentLength", 0);
					int br = f.optInt("bitrate", 0);
					if ((len > 0) && (br > audioBr)) {
						audio = len;
						audioBr = br;
					}
				}
				long combined = 0;
				JSONArray progressive = sd.optJSONArray("formats");
				for (int i = 0; (progressive != null) && (i < progressive.length()); i++) {
					JSONObject f = progressive.optJSONObject(i);
					if (f != null) combined = Math.max(combined, f.optLong("contentLength", 0));
				}
				long[] out = new long[heights.length + 1];
				out[0] = audio;
				for (int j = 0; j < heights.length; j++) {
					int bestH = -1;
					int bestBr = -1;
					long bestLen = 0;
					for (int i = 0; i < formats.length(); i++) {
						JSONObject f = formats.optJSONObject(i);
						if (f == null) continue;
						String mime = f.optString("mimeType");
						int h = f.optInt("height", 0);
						long len = f.optLong("contentLength", 0);
						int br = f.optInt("bitrate", 0);
						if (!mime.startsWith("video/mp4") || !mime.contains("avc1") || (h <= 0) ||
								(h > heights[j]) || (len <= 0)) {
							continue;
						}
						if ((h > bestH) || ((h == bestH) && (br > bestBr))) {
							bestH = h;
							bestBr = br;
							bestLen = len;
						}
					}
					out[j + 1] = ((audio > 0) && (bestLen > 0)) ? audio + bestLen : combined;
				}
				if (audio > 0) return out;
			} catch (JSONException ex) {
				if (first == null) first = new IOException("Unexpected YouTube response", ex);
			} catch (IOException ex) {
				if (first == null) first = ex;
			}
		}
		throw (first != null) ? first : new IOException("No downloadable stream");
	}

	private static String post(Client c, String videoId) throws IOException, JSONException {
		JSONObject client = new JSONObject("{" + c.extra + "}")
				.put("clientName", c.name)
				.put("clientVersion", c.version)
				.put("hl", "en");
		// Only for the other apps: the VR one was let through without it before, keep it as it was.
		String vd = "ANDROID_VR".equals(c.name) ? null : visitorData;
		if (vd != null) client.put("visitorData", vd);

		JSONObject context = new JSONObject().put("client", client);
		if ("TVHTML5_SIMPLY_EMBEDDED_PLAYER".equals(c.name)) {
			context.put("thirdParty", new JSONObject()
					.put("embedUrl", "https://www.youtube.com/watch?v=" + videoId));
		}
		JSONObject body = new JSONObject()
				.put("context", context)
				.put("videoId", videoId)
				.put("contentCheckOk", true)
				.put("racyCheckOk", true);

		HttpURLConnection h = (HttpURLConnection) new URL(PLAYER_URL).openConnection();
		try {
			h.setConnectTimeout(15_000);
			h.setReadTimeout(20_000);
			h.setRequestMethod("POST");
			h.setDoOutput(true);
			h.setRequestProperty("Content-Type", "application/json");
			h.setRequestProperty("User-Agent", c.userAgent);
			h.setRequestProperty("X-YouTube-Client-Name", c.headerId);
			h.setRequestProperty("X-YouTube-Client-Version", c.version);
			if (vd != null) h.setRequestProperty("X-Goog-Visitor-Id", vd);
			try (OutputStream out = h.getOutputStream()) {
				out.write(body.toString().getBytes(StandardCharsets.UTF_8));
			}

			int code = h.getResponseCode();
			if (code != 200) throw new IOException("YouTube answered HTTP " + code);
			try (InputStream in = h.getInputStream()) {
				ByteArrayOutputStream bos = new ByteArrayOutputStream(64 * 1024);
				byte[] buf = new byte[16 * 1024];
				for (int n; (n = in.read(buf)) != -1; ) bos.write(buf, 0, n);
				return new String(bos.toByteArray(), StandardCharsets.UTF_8);
			}
		} finally {
			h.disconnect();
		}
	}

	/** {@code s} with its length filled in, asked of the server if the player answer didn't say. */
	static Stream withLength(Stream s, String userAgent) throws IOException {
		if (s.length > 0) return s;
		HttpURLConnection c = (HttpURLConnection) new URL(s.url).openConnection();
		try {
			c.setConnectTimeout(15_000);
			c.setReadTimeout(20_000);
			applyStreamHeaders(c, userAgent);
			c.setRequestProperty("Range", "bytes=0-0");
			int code = c.getResponseCode();
			if ((code == 403) || (code == 410)) throw new YtDownloads.RefusedException();
			String range = c.getHeaderField("Content-Range");
			int slash = (range == null) ? -1 : range.lastIndexOf('/');
			long total = (slash > 0) ? Long.parseLong(range.substring(slash + 1).trim()) : -1;
			if (total <= 0) throw new IOException("Unknown length of the download");
			return new Stream(s.url, total, s.height, s.bitrate);
		} catch (NumberFormatException ex) {
			throw new IOException("Unknown length of the download", ex);
		} finally {
			c.disconnect();
		}
	}

	/** The request headers a stream URL expects. */
	static void applyStreamHeaders(HttpURLConnection c, String userAgent) {
		c.setRequestProperty("User-Agent", userAgent);
	}
}
