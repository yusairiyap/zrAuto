package me.aap.fermata.backup;

import static java.nio.charset.StandardCharsets.UTF_8;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.ytdl.YtDownloads;

/**
 * A backup's zip, written and read as a stream (it can be gigabytes, on any storage the system's file picker offers):
 * <pre>
 * manifest.json          first: the parts in it, their sizes and the app id it was made by
 * fermata.xml ...        the preferences, as Android stores them (as in the backups made before there were parts)
 * files/...              from the app's files folder: pictures, usage records
 * downloads/index.json   the YouTube downloads, then their files
 * external/...           other files the app keeps: received with Share, dictionaries
 * </pre>
 * Downloads and other files are put in place while restoring. Everything else is held in memory by the running app, which
 * would write it back over what was restored; so it is laid down in a folder ({@link #stage}) and put in place by the next
 * start, before anything is read ({@link #applyPending}).
 */
public final class BackupArchive {
	static final String TMP_PREFS = "restore_tmp_";
	private static final String MANIFEST = "manifest.json";
	private static final String FILES = "files/";
	private static final String DOWNLOADS = "downloads/";
	private static final String INDEX = DOWNLOADS + "index.json";
	private static final String EXTERNAL = "external/";
	/** Folders of the app's external files that hold files which exist nowhere else. */
	private static final String[] EXTERNAL_DIRS = {"Shared", "addons"};
	private static final String STAGE = "restore";
	private static final String READY = "ready.json";
	/** The app's files, whichever build of it (each has an id of its own) wrote the path. */
	private static final String ANY_APP_ID = "com\\.yusairiyap\\.zrauto[A-Za-z0-9_.]*";
	/** What the last start put in place, for the log, which is not up yet at that time. */
	@Nullable
	private static String applied;
	@Nullable
	private static Throwable applyError;

	private BackupArchive() {
	}

	/** How much of a part there is. {@code items} are files or stored values. */
	public static final class Size {
		public int items;
		public long bytes;
	}

	/** What a backup holds. */
	public static final class Contents {
		public final EnumMap<BackupPart, Size> parts = new EnumMap<>(BackupPart.class);
		/** The id of the app that made it; null for a backup from before there were parts. */
		@Nullable
		String appId;

		private Size of(BackupPart p) {
			return parts.computeIfAbsent(p, k -> new Size());
		}

		public long bytes(Set<BackupPart> of) {
			long n = 0;
			for (Map.Entry<BackupPart, Size> e : parts.entrySet()) if (of.contains(e.getKey())) n += e.getValue().bytes;
			return n;
		}
	}

	/** Told how far it is; may ask to stop. */
	public interface Progress {
		void at(long done, long total);

		boolean isCancelled();
	}

	public static final class Cancelled extends IOException {
	}

	// ---------------------------------------------------------------------------------------------
	// What there is

	private static File prefsDir(Context ctx) {
		return new File(ctx.getDataDir(), "shared_prefs");
	}

	private static Set<String> prefNames(Context ctx) {
		Set<String> l = new TreeSet<>();
		String[] files = prefsDir(ctx).list();
		if (files != null) {
			for (String n : files) if (n.endsWith(".xml")) l.add(n.substring(0, n.length() - 4));
		}
		return l;
	}

	/** Files of the app's files folder, by their path in there. */
	private static Map<String, File> files(Context ctx) {
		Map<String, File> m = new java.util.TreeMap<>();
		collect(ctx.getFilesDir(), "", 1, m);
		m.keySet().removeIf(p -> BackupPart.ofFile(p) == null);
		return m;
	}

	private static Map<String, File> external(Context ctx) {
		Map<String, File> m = new java.util.TreeMap<>();
		File base = ctx.getExternalFilesDir(null);
		if (base == null) return m;
		for (String d : EXTERNAL_DIRS) collect(new File(base, d), d + '/', 16, m);
		return m;
	}

	private static void collect(File dir, String path, int depth, Map<String, File> to) {
		File[] l = dir.listFiles();
		if (l == null) return;
		for (File f : l) {
			if (f.isFile()) {
				// Parts of a transfer still going on.
				if (!f.getName().startsWith(".part")) to.put(path + f.getName(), f);
			} else if ((depth > 0) && f.isDirectory() && !Files.isSymbolicLink(f.toPath())) {
				collect(f, path + f.getName() + '/', depth - 1, to);
			}
		}
	}

	/** What a backup made now would hold. Blocks. */
	@NonNull
	public static Contents contents(Context ctx) {
		Contents c = new Contents();
		for (String n : prefNames(ctx)) {
			// The names nothing of is backed up are not even opened: Android's own among them.
			if (BackupPart.ofPref(n, "") == null) continue;
			for (String k : ctx.getSharedPreferences(n, Context.MODE_PRIVATE).getAll().keySet()) {
				BackupPart p = BackupPart.ofPref(n, k);
				if (p != null) c.of(p).items++;
			}
		}
		for (Map.Entry<String, File> e : files(ctx).entrySet()) add(c.of(BackupPart.ofFile(e.getKey())), e.getValue());
		for (File f : external(ctx).values()) add(c.of(BackupPart.FILES), f);
		YtDownloads dl = YtDownloads.get();
		for (YtDownloads.Entry e : dl.getDownloaded()) {
			File f = dl.getFile(e.videoId);
			if (f != null) add(c.of(BackupPart.DOWNLOADS), f);
		}
		return c;
	}

	private static void add(Size s, File f) {
		s.items++;
		s.bytes += f.length();
	}

	// ---------------------------------------------------------------------------------------------
	// Writing

	/** Writes {@code parts} into {@code os}, which stays open. Blocks. False if there is nothing to write. */
	@SuppressLint("ApplySharedPref")
	public static boolean write(Context ctx, Set<BackupPart> parts, OutputStream os, @Nullable Progress progress)
			throws IOException {
		Contents c = contents(ctx);
		c.parts.keySet().retainAll(parts);
		if (c.parts.isEmpty()) return false;
		Copier copier = new Copier(progress, c.bytes(parts));
		ZipOutputStream zos = new ZipOutputStream(os, UTF_8);

		try {
			JSONObject sizes = new JSONObject();
			for (Map.Entry<BackupPart, Size> e : c.parts.entrySet()) {
				sizes.put(e.getKey().name(), new JSONObject().put("items", e.getValue().items).put("bytes", e.getValue().bytes));
			}
			put(zos, MANIFEST, new JSONObject().put("format", 2).put("app", BuildConfig.VERSION_NAME)
					.put("appId", ctx.getPackageName()).put("time", System.currentTimeMillis()).put("parts", sizes).toString());

			for (String n : prefNames(ctx)) {
				if (BackupPart.ofPref(n, "") != null) writePrefs(ctx, n, parts, zos);
			}
			for (Map.Entry<String, File> e : files(ctx).entrySet()) {
				if (!parts.contains(BackupPart.ofFile(e.getKey()))) continue;
				zos.putNextEntry(new ZipEntry(FILES + e.getKey()));
				// The usage records are atomic files: a write under way is not seen.
				try (InputStream in = e.getKey().endsWith(".txt") ? new AtomicFile(e.getValue()).openRead() :
						new FileInputStream(e.getValue())) {
					copier.copy(in, zos);
				}
				zos.closeEntry();
			}

			// Sound and video do not get any smaller: only packed, not compressed.
			zos.setLevel(Deflater.NO_COMPRESSION);
			if (parts.contains(BackupPart.DOWNLOADS)) writeDownloads(zos, copier);
			if (parts.contains(BackupPart.FILES)) {
				for (Map.Entry<String, File> e : external(ctx).entrySet()) writeFile(zos, EXTERNAL + e.getKey(), e.getValue(), copier);
			}
		} catch (JSONException ex) {
			throw new IOException(ex);
		}

		// Not closing the stream the caller gave: finish() writes the zip's end without closing it.
		zos.finish();
		zos.flush();
		return true;
	}

	/** Only the keys of {@code parts}, in the format Android itself stores: as a file of its own, copied, then gone. */
	@SuppressLint("ApplySharedPref")
	private static void writePrefs(Context ctx, String name, Set<BackupPart> parts, ZipOutputStream zos) throws IOException {
		Map<String, Object> m = new HashMap<>();
		for (Map.Entry<String, ?> e : ctx.getSharedPreferences(name, Context.MODE_PRIVATE).getAll().entrySet()) {
			BackupPart p = BackupPart.ofPref(name, e.getKey());
			if ((p != null) && parts.contains(p)) m.put(e.getKey(), e.getValue());
		}
		if (m.isEmpty()) return;
		String tmp = TMP_PREFS + "out_" + name;
		try {
			SharedPreferences.Editor ed = ctx.getSharedPreferences(tmp, Context.MODE_PRIVATE).edit().clear();
			for (Map.Entry<String, Object> e : m.entrySet()) put(ed, e.getKey(), e.getValue());
			if (!ed.commit()) throw new IOException("Failed to write " + name);
			zos.putNextEntry(new ZipEntry(name + ".xml"));
			Files.copy(new File(prefsDir(ctx), tmp + ".xml").toPath(), zos);
			zos.closeEntry();
		} finally {
			ctx.deleteSharedPreferences(tmp);
		}
	}

	private static void writeDownloads(ZipOutputStream zos, Copier copier) throws IOException, JSONException {
		YtDownloads dl = YtDownloads.get();
		JSONArray index = new JSONArray();
		Map<String, File> files = new java.util.LinkedHashMap<>();
		for (YtDownloads.Entry e : dl.getDownloaded()) {
			File f = dl.getFile(e.videoId);
			if (f == null) continue;
			index.put(new JSONObject().put("id", e.videoId).put("title", e.title).put("artist", e.artist)
					.put("dur", e.durationMs).put("height", e.height).put("got", e.gotHeight).put("file", f.getName()));
			files.put(f.getName(), f);
			File t = dl.getThumbnailFile(e.videoId);
			if (t.isFile()) files.put(t.getName(), t);
		}
		put(zos, INDEX, index.toString());
		for (Map.Entry<String, File> e : files.entrySet()) writeFile(zos, DOWNLOADS + e.getKey(), e.getValue(), copier);
	}

	private static void writeFile(ZipOutputStream zos, String name, File f, Copier copier) throws IOException {
		// Deleted since it was listed: left out.
		if (!f.isFile()) return;
		try (InputStream in = new FileInputStream(f)) {
			zos.putNextEntry(new ZipEntry(name));
			copier.copy(in, zos);
			zos.closeEntry();
		}
	}

	private static void put(ZipOutputStream zos, String name, String text) throws IOException {
		zos.putNextEntry(new ZipEntry(name));
		zos.write(text.getBytes(UTF_8));
		zos.closeEntry();
	}

	// ---------------------------------------------------------------------------------------------
	// Reading

	/** What the backup {@code in} holds; empty if it is none of the app's. Blocks. */
	@NonNull
	public static Contents read(InputStream in) throws IOException {
		Contents c = new Contents();
		ZipInputStream zis = new ZipInputStream(new BufferedInputStream(in), UTF_8);
		for (ZipEntry e = zis.getNextEntry(); e != null; e = zis.getNextEntry()) {
			if (e.getName().equals(MANIFEST)) return readManifest(zis);
			// Made before there were parts: every settings file, nothing else.
			String n = prefName(e.getName());
			if (n == null) continue;
			if (n.equals("fermata")) {
				c.of(BackupPart.SETTINGS);
				c.of(BackupPart.HOME);
				c.of(BackupPart.FUEL);
			} else {
				BackupPart p = BackupPart.ofPref(n, "");
				if (p != null) c.of(p);
			}
			if (n.equals("medialib")) c.of(BackupPart.LIBRARY);
		}
		return c;
	}

	private static Contents readManifest(InputStream in) throws IOException {
		try {
			Contents c = new Contents();
			JSONObject o = new JSONObject(text(in));
			c.appId = o.optString("appId", null);
			JSONObject parts = o.getJSONObject("parts");
			for (BackupPart p : BackupPart.values()) {
				JSONObject s = parts.optJSONObject(p.name());
				if (s == null) continue;
				c.of(p).items = s.optInt("items");
				c.of(p).bytes = s.optLong("bytes");
			}
			return c;
		} catch (JSONException ex) {
			throw new IOException(ex);
		}
	}

	/** The settings file an entry is, null if it is none. */
	@Nullable
	private static String prefName(String entry) {
		if (!entry.endsWith(".xml") || entry.contains("/") || entry.contains("\\")) return null;
		return entry.substring(0, entry.length() - 4);
	}

	private static String text(InputStream in) throws IOException {
		ByteArrayOutputStream b = new ByteArrayOutputStream();
		byte[] buf = new byte[8192];
		for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
		return b.toString("UTF-8");
	}

	/**
	 * Restores {@code parts} of the backup {@code in}, as far as it can be done while the app runs; the rest is put in place
	 * by the next start. If it fails, the next start changes nothing, and only downloads and files may have been added.
	 * Blocks.
	 *
	 * @param c what {@link #read} said
	 * @return whether the app has to restart for the rest
	 */
	public static boolean stage(Context ctx, InputStream in, Contents c, Set<BackupPart> parts, @Nullable Progress progress)
			throws IOException {
		Copier copier = new Copier(progress, c.bytes(parts));
		File stage = new File(ctx.getFilesDir(), STAGE);
		File ext = ctx.getExternalFilesDir(null);
		if (ext == null) ext = ctx.getFilesDir();
		File tmp = new File(ext, "restore_tmp");
		delete(stage);
		delete(tmp);
		boolean ok = false;
		boolean restart = false;
		for (BackupPart p : parts) restart |= p.needsRestart();

		try {
			mkdirs(new File(stage, "prefs"));
			mkdirs(tmp);
			Pattern ownPath = Pattern.compile("(?<=/|%2F)(" +
					((c.appId != null) ? Pattern.quote(c.appId) : ANY_APP_ID) + ")(?=\\\\?/|%2F)");
			String appId = Matcher.quoteReplacement(ctx.getPackageName());
			Map<String, JSONObject> index = new HashMap<>();
			ZipInputStream zis = new ZipInputStream(new BufferedInputStream(in, 1 << 16), UTF_8);

			for (ZipEntry e = zis.getNextEntry(); e != null; e = zis.getNextEntry()) {
				String name = e.getName();
				String pref = prefName(name);

				if (pref != null) {
					if (!restart) continue;
					// Paths of the app's own files have its id in them, and this may be another build of it.
					String xml = ownPath.matcher(text(zis)).replaceAll(appId);
					Files.write(new File(stage, "prefs/" + pref + ".xml").toPath(), xml.getBytes(UTF_8));
				} else if (name.startsWith(FILES)) {
					String path = name.substring(FILES.length());
					BackupPart p = BackupPart.ofFile(path);
					if ((p == null) || !parts.contains(p)) continue;
					copier.copy(zis, new File(stage, name));
				} else if (name.equals(INDEX)) {
					readIndex(text(zis), index);
				} else if (name.startsWith(DOWNLOADS)) {
					if (parts.contains(BackupPart.DOWNLOADS)) {
						readDownload(zis, name.substring(DOWNLOADS.length()), index, tmp, copier);
					}
				} else if (name.startsWith(EXTERNAL) && parts.contains(BackupPart.FILES)) {
					readExternal(zis, name.substring(EXTERNAL.length()), ext, tmp, copier);
				}
			}

			if (restart) {
				JSONArray a = new JSONArray();
				for (BackupPart p : parts) if (p.needsRestart()) a.put(p.name());
				// Last: without it the next start throws the rest away.
				Files.write(new File(stage, READY).toPath(), a.toString().getBytes(UTF_8));
			}
			ok = true;
			return restart;
		} catch (JSONException ex) {
			throw new IOException(ex);
		} finally {
			delete(tmp);
			if (!ok || !restart) delete(stage);
		}
	}

	private static void readIndex(String json, Map<String, JSONObject> index) throws JSONException {
		JSONArray a = new JSONArray(json);
		for (int i = 0; i < a.length(); i++) {
			JSONObject o = a.getJSONObject(i);
			index.put(o.getString("file"), o);
		}
	}

	private static void readDownload(InputStream in, String name, Map<String, JSONObject> index, File tmp, Copier copier)
			throws IOException {
		if (!name.matches("[A-Za-z0-9_-]+\\.(mp4|m4a|jpg)")) return;
		String id = name.substring(0, name.length() - 4);
		YtDownloads dl = YtDownloads.get();

		if (name.endsWith(".jpg")) {
			if (!dl.isDownloaded(id) || dl.getThumbnailFile(id).isFile()) return;
			File f = new File(tmp, name);
			copier.copy(in, f, false);
			move(f, dl.getThumbnailFile(id));
			return;
		}

		JSONObject o = index.get(name);
		// Already downloaded here: nothing to unpack.
		if ((o == null) || dl.isDownloaded(id)) {
			copier.skip(in);
			return;
		}
		File f = new File(tmp, name);
		copier.copy(in, f);
		if (!dl.importFile(id, o.isNull("title") ? null : o.optString("title"), o.isNull("artist") ? null : o.optString("artist"),
				o.optLong("dur"), o.optInt("height"), o.optInt("got"), f)) {
			throw new IOException("Failed to store " + name);
		}
	}

	private static void readExternal(InputStream in, String path, File ext, File tmp, Copier copier) throws IOException {
		boolean known = false;
		for (String d : EXTERNAL_DIRS) known |= path.startsWith(d + '/');
		File to = new File(ext, path);
		// A path that leads out of the folder is none of ours.
		if (!known || !to.getCanonicalPath().startsWith(ext.getCanonicalPath() + File.separator)) return;
		// Files are added: one that is here may have been worked on since (a dictionary).
		if (to.isFile()) {
			copier.skip(in);
			return;
		}
		File f = new File(tmp, "file");
		copier.copy(in, f);
		move(f, to);
	}

	// ---------------------------------------------------------------------------------------------
	// Putting it in place

	/**
	 * Puts a restored backup in place. Called with the application's first context, before anything of the app is read. Of the
	 * parts restored, what is there now goes, so the app is as it was when the backup was made.
	 */
	public static void applyPending(Context ctx) {
		File stage = new File(ctx.getFilesDir(), STAGE);
		if (!stage.isDirectory()) return;
		try {
			File ready = new File(stage, READY);
			if (ready.isFile()) {
				JSONArray a = new JSONArray(new String(Files.readAllBytes(ready.toPath()), UTF_8));
				// First: if this goes wrong, the next start must not run into it again.
				Files.delete(ready.toPath());
				EnumSet<BackupPart> parts = EnumSet.noneOf(BackupPart.class);
				for (int i = 0; i < a.length(); i++) parts.add(BackupPart.valueOf(a.getString(i)));
				apply(ctx, stage, parts);
				applied = parts.toString();
			}
		} catch (Throwable ex) {
			applyError = ex;
		} finally {
			delete(stage);
		}
	}

	@SuppressLint("ApplySharedPref")
	private static void apply(Context ctx, File stage, Set<BackupPart> parts) throws IOException {
		Map<String, Map<String, ?>> prefs = new HashMap<>();
		Set<BackupPart> present = EnumSet.noneOf(BackupPart.class);
		File[] xmls = new File(stage, "prefs").listFiles();

		if (xmls != null) {
			mkdirs(prefsDir(ctx));
			for (int i = 0; i < xmls.length; i++) {
				String name = xmls[i].getName().substring(0, xmls[i].getName().length() - 4);
				// Read by Android itself, as a preferences file of its own.
				String tmp = TMP_PREFS + "in_" + i;
				Files.move(xmls[i].toPath(), new File(prefsDir(ctx), tmp + ".xml").toPath(), StandardCopyOption.REPLACE_EXISTING);
				Map<String, Object> m = new HashMap<>(ctx.getSharedPreferences(tmp, Context.MODE_PRIVATE).getAll());
				ctx.deleteSharedPreferences(tmp);
				m.keySet().removeIf(k -> {
					BackupPart p = BackupPart.ofPref(name, k);
					return (p == null) || !parts.contains(p);
				});
				for (String k : m.keySet()) present.add(BackupPart.ofPref(name, k));
				if (!m.isEmpty()) prefs.put(name, m);
			}
		}

		Map<String, File> files = new HashMap<>();
		collect(new File(stage, "files"), "", 1, files);
		for (String p : files.keySet()) present.add(BackupPart.ofFile(p));

		Set<String> names = prefNames(ctx);
		names.addAll(prefs.keySet());
		for (String n : names) {
			if (BackupPart.ofPref(n, "") == null) continue;
			SharedPreferences sp = ctx.getSharedPreferences(n, Context.MODE_PRIVATE);
			SharedPreferences.Editor ed = sp.edit();
			boolean changed = false;
			for (String k : sp.getAll().keySet()) {
				BackupPart p = BackupPart.ofPref(n, k);
				if ((p == null) || !present.contains(p)) continue;
				ed.remove(k);
				changed = true;
			}
			Map<String, ?> m = prefs.get(n);
			if (m != null) {
				for (Map.Entry<String, ?> e : m.entrySet()) put(ed, e.getKey(), e.getValue());
				changed = true;
			}
			if (changed && !ed.commit()) throw new IOException("Failed to restore " + n);
		}

		for (Map.Entry<String, File> e : files(ctx).entrySet()) {
			// AtomicFile#delete also takes the file's own backup.
			if (present.contains(BackupPart.ofFile(e.getKey()))) new AtomicFile(e.getValue()).delete();
		}
		for (Map.Entry<String, File> e : files.entrySet()) move(e.getValue(), new File(ctx.getFilesDir(), e.getKey()));
	}

	/** What {@link #applyPending} did at this start, for the log; null if there was nothing to do. */
	@Nullable
	static String takeApplied() {
		String s = applied;
		applied = null;
		return s;
	}

	@Nullable
	static Throwable takeApplyError() {
		Throwable t = applyError;
		applyError = null;
		return t;
	}

	// ---------------------------------------------------------------------------------------------
	// Helpers

	@SuppressWarnings("unchecked")
	private static void put(SharedPreferences.Editor ed, String k, Object v) {
		if (v instanceof Boolean b) ed.putBoolean(k, b);
		else if (v instanceof Float f) ed.putFloat(k, f);
		else if (v instanceof Integer i) ed.putInt(k, i);
		else if (v instanceof Long l) ed.putLong(k, l);
		else if (v instanceof String s) ed.putString(k, s);
		else if (v instanceof Set) ed.putStringSet(k, (Set<String>) v);
	}

	private static void move(File from, File to) throws IOException {
		mkdirs(to.getParentFile());
		Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
	}

	private static void mkdirs(@Nullable File d) throws IOException {
		if ((d != null) && !d.isDirectory() && !d.mkdirs()) throw new IOException("Failed to create " + d);
	}

	private static void delete(File f) {
		if (f.isDirectory()) {
			File[] l = f.listFiles();
			if (l != null) for (File c : l) delete(c);
		}
		//noinspection ResultOfMethodCallIgnored
		f.delete();
	}

	/** Copies, counting towards the whole. */
	private static final class Copier {
		private final byte[] buf = new byte[1 << 16];
		@Nullable
		private final Progress progress;
		private final long total;
		private long done;

		Copier(@Nullable Progress progress, long total) {
			this.progress = progress;
			this.total = total;
		}

		void copy(InputStream in, OutputStream out) throws IOException {
			copy(in, out, true);
		}

		void skip(InputStream in) throws IOException {
			copy(in, (OutputStream) null, true);
		}

		private void copy(InputStream in, @Nullable OutputStream out, boolean count) throws IOException {
			for (int n; (n = in.read(buf)) > 0; ) {
				if (out != null) out.write(buf, 0, n);
				if (progress == null) continue;
				if (progress.isCancelled()) throw new Cancelled();
				if (count) progress.at(done += n, total);
			}
		}

		void copy(InputStream in, File to) throws IOException {
			copy(in, to, true);
		}

		void copy(InputStream in, File to, boolean count) throws IOException {
			mkdirs(to.getParentFile());
			try (OutputStream out = new BufferedOutputStream(new FileOutputStream(to))) {
				copy(in, out, count);
			}
		}
	}

	/** The parts' names, for the log. */
	static String names(Set<BackupPart> parts) {
		List<String> l = new ArrayList<>(parts.size());
		for (BackupPart p : parts) l.add(p.name());
		return String.join(",", l);
	}
}
