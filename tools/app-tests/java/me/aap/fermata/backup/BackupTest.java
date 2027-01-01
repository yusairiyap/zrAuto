package me.aap.fermata.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Before;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.ytdl.YtDownloads;

/** A backup brings back what was backed up, in this app or in another build of it, and only what was asked for. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BackupTest {
	private static final EnumSet<BackupPart> ALL = EnumSet.allOf(BackupPart.class);
	private static final String OTHER_APP = "com.yusairiyap.zrauto.auto.someone";
	private Context ctx;
	private byte[] song;

	@Before
	public void setUp() throws IOException {
		ctx = FermataApplication.get();
		clear();
		song = new byte[300_000];
		new Random(1).nextBytes(song);
	}

	private SharedPreferences prefs(String name) {
		return ctx.getSharedPreferences(name, Context.MODE_PRIVATE);
	}

	private File file(String path) {
		return new File(ctx.getFilesDir(), path);
	}

	private File external(String path) {
		return new File(ctx.getExternalFilesDir(null), path);
	}

	private static void write(File f, byte[] b) throws IOException {
		f.getParentFile().mkdirs();
		Files.write(f.toPath(), b);
	}

	private static void write(File f, String s) throws IOException {
		write(f, s.getBytes(StandardCharsets.UTF_8));
	}

	private static String read(File f) throws IOException {
		return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
	}

	/** As a new install. */
	private void clear() {
		for (String n : List.of("fermata", "medialib", "favorites", "playlist_1", "playlist_2", "play_history", "web", "spotify_auth")) {
			prefs(n).edit().clear().commit();
		}
		for (String n : List.of("home_bg.jpg", "transition_pic_5.jpg", "data_usage.txt", "sleep_nights.txt")) file(n).delete();
		external("Shared/Trip/a.mp3").delete();
		for (YtDownloads.Entry e : YtDownloads.get().snapshot()) YtDownloads.get().remove(e.videoId);
	}

	private void fill() throws IOException {
		String own = "/storage/emulated/0/Android/data/" + ctx.getPackageName() + "/files/";
		prefs("fermata").edit().putInt("THEME_MAIN", 3).putFloat("NAV_BAR_SIZE", 1.2f).putBoolean("LYRICS_ON", true)
				.putString("HOME_LAYOUT", "{\"a\":[]}").putString("FUEL_LOG_ENTRIES", "[{\"km\":412}]")
				.putString("AUTO_BACKUP_DIR", "content://com.android.externalstorage.documents/tree/primary%3ABackups").putBoolean("SPOTIFY_LOGGED_IN", true)
				.putString("TRANSITION_PHONE", "{\"pic\":\"" + (own + "x.jpg").replace("/", "\\/") + "\"}").commit();
		prefs("medialib").edit().putInt("CROSSFADE_SECONDS", 7).putString("PLAYLIST_IDS", "1,2")
				.putLong("youtube:abc#POSITION", 5_000_000_000L).commit();
		prefs("favorites").edit().putString("FAVORITES", "file:" + own + "youtube/aaaaaaaaaaa.m4a")
				.putStringSet("SET", Set.of("x & <y>", "é\nz")).commit();
		prefs("playlist_2").edit().putString("NAME", "Road trip").commit();
		prefs("play_history").edit().putString("songs", "[1]").commit();
		prefs("web").edit().putString("YT_SEARCH_HISTORY", "lanterns").putBoolean("YT_SKIP_ADD", false).commit();
		prefs("spotify_auth").edit().putString("token", "secret").commit();
		write(file("home_bg.jpg"), "picture");
		write(file("transition_pic_5.jpg"), "element");
		write(file("data_usage.txt"), "data");
		write(file("sleep_nights.txt"), "nights");
		write(external("Shared/Trip/a.mp3"), "received");
		File f = new File(ctx.getCacheDir(), "song");
		write(f, song);
		assertTrue(YtDownloads.get().importFile("aaaaaaaaaaa", "Song", "Band", 180_000, 720, 480, f));
		write(YtDownloads.get().getThumbnailFile("aaaaaaaaaaa"), "cover");
	}

	private byte[] backup(Set<BackupPart> parts) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		assertTrue(BackupArchive.write(ctx, parts, out, null));
		return out.toByteArray();
	}

	private boolean restore(byte[] zip, Set<BackupPart> parts) throws IOException {
		BackupArchive.Contents c = BackupArchive.read(new ByteArrayInputStream(zip));
		return BackupArchive.stage(ctx, new ByteArrayInputStream(zip), c, parts, null);
	}

	/** The next start of the app. */
	private void restart() {
		BackupArchive.applyPending(ctx);
		Throwable ex = BackupArchive.takeApplyError();
		if (ex != null) throw new AssertionError(ex);
	}

	private static List<String> entries(byte[] zip) throws IOException {
		List<String> l = new java.util.ArrayList<>();
		ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip));
		for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) l.add(e.getName());
		return l;
	}

	/** The same backup, as if another build of the app had made it. */
	private byte[] fromOtherApp(byte[] zip) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ZipOutputStream to = new ZipOutputStream(out);
		ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip));
		for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
			byte[] b = z.readAllBytes();
			if (e.getName().endsWith(".xml") || e.getName().equals("manifest.json")) {
				b = new String(b, StandardCharsets.UTF_8).replace(ctx.getPackageName(), OTHER_APP).getBytes(StandardCharsets.UTF_8);
			}
			to.putNextEntry(new ZipEntry(e.getName()));
			to.write(b);
			to.closeEntry();
		}
		to.close();
		return out.toByteArray();
	}

	private void assertAllBack() throws IOException {
		String own = "/storage/emulated/0/Android/data/" + ctx.getPackageName() + "/files/";
		assertEquals(3, prefs("fermata").getInt("THEME_MAIN", 0));
		assertEquals(1.2f, prefs("fermata").getFloat("NAV_BAR_SIZE", 0), 0);
		assertTrue(prefs("fermata").getBoolean("LYRICS_ON", false));
		assertEquals("{\"a\":[]}", prefs("fermata").getString("HOME_LAYOUT", null));
		assertEquals("[{\"km\":412}]", prefs("fermata").getString("FUEL_LOG_ENTRIES", null));
		assertEquals("{\"pic\":\"" + (own + "x.jpg").replace("/", "\\/") + "\"}", prefs("fermata").getString("TRANSITION_PHONE", null));
		assertEquals(7, prefs("medialib").getInt("CROSSFADE_SECONDS", 0));
		assertEquals("1,2", prefs("medialib").getString("PLAYLIST_IDS", null));
		assertEquals(5_000_000_000L, prefs("medialib").getLong("youtube:abc#POSITION", 0));
		assertEquals("file:" + own + "youtube/aaaaaaaaaaa.m4a", prefs("favorites").getString("FAVORITES", null));
		assertEquals(Set.of("x & <y>", "é\nz"), prefs("favorites").getStringSet("SET", null));
		assertEquals("Road trip", prefs("playlist_2").getString("NAME", null));
		assertEquals("[1]", prefs("play_history").getString("songs", null));
		assertEquals("lanterns", prefs("web").getString("YT_SEARCH_HISTORY", null));
		assertFalse(prefs("web").getBoolean("YT_SKIP_ADD", true));
		assertEquals("picture", read(file("home_bg.jpg")));
		assertEquals("element", read(file("transition_pic_5.jpg")));
		assertEquals("data", read(file("data_usage.txt")));
		assertEquals("nights", read(file("sleep_nights.txt")));
		assertEquals("received", read(external("Shared/Trip/a.mp3")));
		YtDownloads.Entry e = YtDownloads.get().getEntry("aaaaaaaaaaa");
		assertEquals("Song", e.title);
		assertEquals("Band", e.artist);
		assertEquals(180_000, e.durationMs);
		assertEquals(720, e.height);
		assertEquals(480, e.gotHeight);
		assertTrue(Arrays.equals(song, Files.readAllBytes(YtDownloads.get().getFile("aaaaaaaaaaa").toPath())));
		assertEquals("cover", read(YtDownloads.get().getThumbnailFile("aaaaaaaaaaa")));
	}

	/** The app's settings are kept by the process: a theme left behind was what the next test's screens came in. */
	@After
	public void clearSettings() {
		prefs("fermata").edit().clear().commit();
	}

	@Test
	public void everythingComesBackInAnotherBuildOfTheApp() throws IOException {
		fill();
		byte[] zip = fromOtherApp(backup(ALL));
		clear();
		assertTrue(restore(zip, ALL));
		// Not while the app runs: it would write its own state back.
		assertEquals(0, prefs("fermata").getInt("THEME_MAIN", 0));
		restart();
		assertAllBack();
		assertFalse(file("restore").exists());
		assertFalse(external("restore_tmp").exists());
		for (String f : new File(ctx.getDataDir(), "shared_prefs").list()) assertFalse(f, f.startsWith("restore_tmp"));
	}

	/** Whatever a running app writes between the restore and its end is not what counts. */
	@Test
	public void whatIsThereIsReplaced() throws IOException {
		fill();
		byte[] zip = backup(ALL);
		restore(zip, ALL);
		prefs("fermata").edit().putInt("THEME_MAIN", 9).putInt("ICON_SIZE", 9).commit();
		prefs("playlist_1").edit().putString("NAME", "Not in the backup").commit();
		write(file("data_usage.txt"), "newer");
		restart();
		assertAllBack();
		assertFalse(prefs("fermata").contains("ICON_SIZE"));
		assertTrue(prefs("playlist_1").getAll().isEmpty());
	}

	@Test
	public void loginsAndWhatBelongsToTheInstallStayOut() throws IOException {
		fill();
		String pwd = "sftp://me@server#P";
		prefs("fermata").edit().putString(pwd, "old").putString("sftp://me@server#F", "/key").putString("OPENAI_KEY", "old").commit();
		byte[] zip = backup(ALL);
		assertEquals("manifest.json", entries(zip).get(0));
		assertFalse(entries(zip).contains("spotify_auth.xml"));
		clear();
		prefs("fermata").edit().remove("OPENAI_KEY").putString(pwd, "here").commit();
		prefs("fermata").edit().putString("AUTO_BACKUP_DIR", "content://new").putBoolean("WELCOME_DONE", true).commit();
		restore(zip, ALL);
		restart();
		assertEquals("content://new", prefs("fermata").getString("AUTO_BACKUP_DIR", null));
		assertTrue(prefs("fermata").getBoolean("WELCOME_DONE", false));
		assertFalse(prefs("fermata").contains("SPOTIFY_LOGGED_IN"));
		assertEquals("here", prefs("fermata").getString(pwd, null));
		assertEquals("/key", prefs("fermata").getString("sftp://me@server#F", null));
		assertFalse(prefs("fermata").contains("OPENAI_KEY"));
	}

	@Test
	public void onlyThePartsAskedFor() throws IOException {
		fill();
		byte[] all = backup(ALL);
		byte[] some = backup(EnumSet.of(BackupPart.FUEL, BackupPart.HOME));
		assertEquals(EnumSet.of(BackupPart.HOME, BackupPart.FUEL),
				EnumSet.copyOf(BackupArchive.read(new ByteArrayInputStream(some)).parts.keySet()));

		clear();
		prefs("fermata").edit().putInt("THEME_MAIN", 8).putString("HOME_LAYOUT", "mine").commit();
		prefs("favorites").edit().putString("FAVORITES", "mine").commit();
		assertTrue(restore(all, EnumSet.of(BackupPart.FUEL, BackupPart.RECORDS)));
		restart();
		assertEquals("[{\"km\":412}]", prefs("fermata").getString("FUEL_LOG_ENTRIES", null));
		assertEquals("data", read(file("data_usage.txt")));
		assertEquals(8, prefs("fermata").getInt("THEME_MAIN", 0));
		assertEquals("mine", prefs("fermata").getString("HOME_LAYOUT", null));
		assertEquals("mine", prefs("favorites").getString("FAVORITES", null));
		assertFalse(file("home_bg.jpg").exists());
		assertFalse(YtDownloads.get().isDownloaded("aaaaaaaaaaa"));

		// Downloads alone are there at once, without a restart.
		assertFalse(restore(all, EnumSet.of(BackupPart.DOWNLOADS)));
		assertTrue(YtDownloads.get().isVideoDownloaded("aaaaaaaaaaa"));
		assertFalse(file("restore").exists());
	}

	/** Made before there were parts: every settings file as it is, and nothing about the app it came from. */
	@Test
	public void anOldBackupStillRestores() throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ZipOutputStream z = new ZipOutputStream(out);
		String head = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n";
		String[][] files = {
				{"fermata.xml", "<int name=\"THEME_MAIN\" value=\"4\" /><string name=\"HOME_LAYOUT\">old</string>"},
				{"favorites.xml", "<string name=\"FAVORITES\">file:/x/" + OTHER_APP + "/files/a.m4a</string>"},
				{"play_history.xml", "<string name=\"songs\">[2]</string>"}};
		for (String[] f : files) {
			z.putNextEntry(new ZipEntry(f[0]));
			z.write((head + f[1] + "</map>").getBytes(StandardCharsets.UTF_8));
			z.closeEntry();
		}
		z.close();
		prefs("fermata").edit().putString("FUEL_LOG_ENTRIES", "mine").commit();
		Set<BackupPart> parts = BackupArchive.read(new ByteArrayInputStream(out.toByteArray())).parts.keySet();
		assertTrue(parts.toString(), parts.containsAll(Set.of(BackupPart.SETTINGS, BackupPart.HOME, BackupPart.LIBRARY, BackupPart.HISTORY)));
		assertTrue(restore(out.toByteArray(), parts));
		restart();
		assertEquals(4, prefs("fermata").getInt("THEME_MAIN", 0));
		assertEquals("old", prefs("fermata").getString("HOME_LAYOUT", null));
		assertEquals("file:/x/" + ctx.getPackageName() + "/files/a.m4a", prefs("favorites").getString("FAVORITES", null));
		assertEquals("[2]", prefs("play_history").getString("songs", null));
		// It says nothing about the fuel log, so that one stays.
		assertEquals("mine", prefs("fermata").getString("FUEL_LOG_ENTRIES", null));
	}

	@Test
	public void halfABackupChangesNothing() throws IOException {
		fill();
		byte[] zip = backup(ALL);
		clear();
		prefs("fermata").edit().putInt("THEME_MAIN", 8).commit();
		try {
			restore(Arrays.copyOf(zip, zip.length / 2), ALL);
			fail("A broken file was taken for a whole one");
		} catch (IOException expected) {
			// As it should.
		}
		restart();
		assertEquals(8, prefs("fermata").getInt("THEME_MAIN", 0));
		assertNull(prefs("fermata").getString("HOME_LAYOUT", null));
		assertFalse(YtDownloads.get().isDownloaded("aaaaaaaaaaa"));
		assertTrue(BackupArchive.read(new ByteArrayInputStream("no zip".getBytes())).parts.isEmpty());
	}

	@Test
	public void aPathOutOfTheFolderIsNotWritten() throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ZipOutputStream z = new ZipOutputStream(out);
		for (String n : List.of("manifest.json", "external/Shared/../../evil", "external/evil", "files/../evil", "files/evil.txt",
				"downloads/../evil.mp4")) {
			z.putNextEntry(new ZipEntry(n));
			z.write((n.startsWith("man") ? "{\"parts\":{\"FILES\":{},\"RECORDS\":{},\"DOWNLOADS\":{}}}" : "evil").getBytes());
			z.closeEntry();
		}
		z.close();
		restore(out.toByteArray(), ALL);
		restart();
		for (File f : List.of(file("evil"), file("../evil"), file("evil.txt"), external("evil"), external("../evil"))) assertFalse(f.exists());
	}

	@Test
	public void itCanBeStopped() throws IOException {
		fill();
		try {
			BackupArchive.write(ctx, ALL, new ByteArrayOutputStream(), new BackupArchive.Progress() {
				@Override
				public void at(long done, long total) {
					assertTrue(done <= total);
				}

				@Override
				public boolean isCancelled() {
					return true;
				}
			});
			fail("Went on");
		} catch (BackupArchive.Cancelled expected) {
			// As it should.
		}
	}

	/** The automatic one keeps only the last few of its own; one made by hand is never deleted. */
	@Test
	public void theOnesMadeByHandAreKept() throws IOException {
		fill();
		File dir = external("backups");
		for (int i = 10; i < 20; i++) write(new File(dir, "zrAuto_auto_202001" + i + "_0300.zip"), "old");
		write(new File(dir, "zrAuto_backup_20200101_0300.zip"), "mine");
		String auto = BackupManager.runBackup(ctx);
		assertTrue(auto, auto.startsWith("zrAuto_auto_"));
		assertFalse(entries(Files.readAllBytes(new File(dir, auto).toPath())).contains("downloads/index.json"));
		assertEquals(5, dir.list((d, n) -> n.startsWith("zrAuto_auto_")).length);
		assertTrue(new File(dir, "zrAuto_backup_20200101_0300.zip").isFile());
	}
}
