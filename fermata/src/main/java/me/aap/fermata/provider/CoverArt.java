package me.aap.fermata.provider;

import static android.os.ParcelFileDescriptor.MODE_READ_ONLY;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.utils.app.App;

/**
 * Square covers for Android Auto's media screen: it puts whatever it is given into a square, so a video's wide picture came out
 * squeezed. The middle of the picture is cut out (a song YouTube made itself has its cover exactly there). Given as an address
 * that {@link FermataContentProvider} answers when it is asked, like {@link IconTile}'s.
 */
public final class CoverArt {
	static final String SCHEME = "cover";
	private static final int SIZE = 400;
	private static final int MAX_FILES = 400;
	private static final long TIMEOUT_S = 20;

	private CoverArt() {
	}

	/** The square of the picture at {@code picture} (one the provider can open). */
	public static Uri uri(Uri picture) {
		String orig = FermataContentProvider.getOrigUri(picture.toString());
		if (orig != null) {
			// A tile or a cover already.
			if (orig.startsWith(SCHEME + ':') || orig.startsWith(IconTile.SCHEME + ':') || orig.startsWith(StationArt.SCHEME + ':')) return picture;
			return FermataContentProvider.toImgUri(Uri.parse(SCHEME + ':' + orig));
		}
		return FermataContentProvider.toImgUri(Uri.parse(SCHEME + ':' + picture));
	}

	public static Uri ofVideo(String videoId) {
		return FermataContentProvider.toImgUri(Uri.parse(SCHEME + ":https://i.ytimg.com/vi/" + videoId + "/hqdefault.jpg"));
	}

	/** The middle of {@code bm} as a square; {@code bm} itself if it is one (or nearly, where nobody would see it squeezed). */
	public static Bitmap square(Bitmap bm) {
		int w = bm.getWidth();
		int h = bm.getHeight();
		int s = Math.min(w, h);
		if ((s <= 0) || (Math.max(w, h) - s <= s / 50)) return bm;
		return draw(bm, s);
	}

	private static Bitmap draw(Bitmap bm, int size) {
		// One the drawing below can read.
		if (bm.getConfig() == Bitmap.Config.HARDWARE) bm = bm.copy(Bitmap.Config.ARGB_8888, false);
		int w = bm.getWidth();
		int h = bm.getHeight();
		int s = Math.min(w, h);
		int x = (w - s) / 2;
		int y = (h - s) / 2;
		Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
		new Canvas(out).drawBitmap(bm, new Rect(x, y, x + s, y + s), new Rect(0, 0, size, size), new Paint(Paint.FILTER_BITMAP_FLAG));
		return out;
	}

	static ParcelFileDescriptor open(Uri uri) throws FileNotFoundException {
		String src = uri.toString().substring(SCHEME.length() + 1);
		try {
			File dir = new File(App.get().getCacheDir(), "covers");
			File f = new File(dir, Integer.toHexString(src.hashCode()) + '_' + src.length() + ".jpg");
			if (!f.isFile()) {
				Bitmap bm = load(src);
				if (bm == null) return IconTile.open(Uri.parse(IconTile.SCHEME + ':' + R.drawable.music + ':' + 0x55606E));
				if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("No room for the picture");
				trim(dir);
				File tmp = File.createTempFile("cover", null, dir);
				try (FileOutputStream out = new FileOutputStream(tmp)) {
					draw(bm, Math.min(SIZE, Math.min(bm.getWidth(), bm.getHeight()))).compress(Bitmap.CompressFormat.JPEG, 90, out);
				}
				if (!tmp.renameTo(f)) throw new IOException("Failed to store the picture");
			}
			return ParcelFileDescriptor.open(f, MODE_READ_ONLY);
		} catch (IOException | RuntimeException ex) {
			throw new FileNotFoundException(src + ": " + ex.getMessage());
		}
	}

	@Nullable
	private static Bitmap load(String src) {
		Context ctx = App.get();
		try {
			Bitmap bm = FermataApplication.get().getBitmapCache().getBitmap(ctx, src, false, false).get(TIMEOUT_S, TimeUnit.SECONDS);
			if (bm != null) return bm;
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			return null;
		} catch (Exception ignore) {
			// No connection: a downloaded song has a picture of its own.
		}
		String vid = YtDownloads.thumbnailVideoId(src);
		return (vid == null) ? null : YtDownloads.get().localArt(vid);
	}

	/** The oldest half goes when there are too many. */
	private static void trim(File dir) {
		File[] l = dir.listFiles();
		if ((l == null) || (l.length < MAX_FILES)) return;
		Arrays.sort(l, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
		for (int i = 0; i < l.length / 2; i++) l[i].delete();
	}
}
