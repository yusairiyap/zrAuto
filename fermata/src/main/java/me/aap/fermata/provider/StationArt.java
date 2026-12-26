package me.aap.fermata.provider;

import static android.os.ParcelFileDescriptor.MODE_READ_ONLY;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import me.aap.fermata.BuildConfig;
import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.discover.Mood;
import me.aap.fermata.discover.RadioPlayer;
import me.aap.fermata.discover.Song;
import me.aap.fermata.ytdl.YtDownloads;
import me.aap.utils.app.App;
import me.aap.utils.async.Async;
import me.aap.utils.async.Completed;
import me.aap.utils.async.FutureSupplier;

/**
 * The covers of the radio stations, for Home and for Android Auto's media screen alike: a mood has the covers of four of its
 * songs in its own colour, a song's station that song's cover, both with the station's sign set into the picture. Given as an
 * address that says all that is on it ({@link FermataContentProvider} draws it when asked, like {@link IconTile}'s), so
 * another picture has another address.
 */
public final class StationArt {
	static final String SCHEME = "station";
	private static final int SIZE = 400;
	private static final int MAX_FILES = 80;
	private static final long TIMEOUT_S = 20;

	private StationArt() {
	}

	public static Uri uri(Song station) {
		return FermataContentProvider.toImgUri(Uri.parse(spec(station)));
	}

	/** {@code station:<version>:<mood, or empty>:<videos>}. */
	private static String spec(Song station) {
		Mood m = RadioPlayer.moodOf(station);
		String v = station.videoId();
		return SCHEME + ':' + BuildConfig.VERSION_CODE + ':' + ((m == null) ? "" : m.name()) + ':' +
				((m != null) ? String.join(",", RadioPlayer.get().artOf(m)) : (v == null) ? "" : v);
	}

	/** The picture of {@code station}, on the main thread. */
	public static FutureSupplier<Bitmap> load(Song station) {
		return make(spec(station)).main();
	}

	static ParcelFileDescriptor open(Uri uri) throws FileNotFoundException {
		String spec = uri.toString();
		try {
			File f = file(spec);
			if (!f.isFile()) {
				Bitmap bm = make(spec).get(TIMEOUT_S, TimeUnit.SECONDS);
				// Not kept while a cover is missing: handed over from a file all the same.
				if (!f.isFile()) f = store(bm, new File(f.getPath() + ".part"));
			}
			return ParcelFileDescriptor.open(f, MODE_READ_ONLY);
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new FileNotFoundException(spec);
		} catch (Exception ex) {
			throw new FileNotFoundException(spec + ": " + ex.getMessage());
		}
	}

	private static File file(String spec) {
		return new File(new File(App.get().getCacheDir(), "stations"), spec.substring(SCHEME.length() + 1).replaceAll("[^A-Za-z0-9_-]", "_") + ".jpg");
	}

	private static FutureSupplier<Bitmap> make(String spec) {
		return App.get().getExecutor().submitTask(() -> {
			File f = file(spec);
			return f.isFile() ? BitmapFactory.decodeFile(f.getPath()) : null;
		}).then(have -> {
			if (have != null) return Completed.completed(have);
			String[] p = spec.split(":", 4);
			Mood m = Mood.find(p[2]);
			List<String> ids = p[3].isEmpty() ? List.of() : List.of(p[3].split(","));
			List<Bitmap> covers = new ArrayList<>(ids.size());
			// One after the other, and none waited for on a thread: the pictures' own loading needs those.
			return Async.forEach(id -> cover(id).map(bm -> {
				if (bm != null) covers.add(bm);
				return (Void) null;
			}), ids).then(v -> App.get().getExecutor().submitTask(() -> {
				Bitmap bm = draw(App.get(), covers, (m == null) ? R.drawable.radio : m.icon, (m == null) ? 0 : m.color, SIZE);
				if (!ids.isEmpty() && (covers.size() == ids.size())) store(bm, file(spec));
				return bm;
			}));
		});
	}

	private static FutureSupplier<Bitmap> cover(String videoId) {
		String url = "https://i.ytimg.com/vi/" + videoId + "/hqdefault.jpg";
		return FermataApplication.get().getBitmapCache().getBitmap(App.get(), url, false, false).ifFail(err -> null)
				.map(bm -> (bm != null) ? bm : YtDownloads.get().localArt(videoId)).ifFail(err -> null);
	}

	private static File store(Bitmap bm, File f) throws IOException {
		File dir = f.getParentFile();
		if ((dir == null) || (!dir.isDirectory() && !dir.mkdirs())) throw new IOException("No room for the picture");
		File[] old = dir.listFiles();
		if ((old != null) && (old.length >= MAX_FILES)) for (File o : old) o.delete();
		File tmp = File.createTempFile("station", null, dir);
		try (FileOutputStream out = new FileOutputStream(tmp)) {
			bm.compress(Bitmap.CompressFormat.JPEG, 90, out);
		}
		if (!tmp.renameTo(f)) throw new IOException("Failed to store the picture");
		return f;
	}

	// ---- Drawing ----

	/** @param color the mood's; 0 for a song's station, which takes it from the cover */
	static Bitmap draw(Context ctx, List<Bitmap> covers, int icon, int color, int size) {
		Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
		Canvas c = new Canvas(out);
		boolean mood = color != 0;
		List<Bitmap> l = new ArrayList<>(4);
		for (Bitmap b : covers) l.add((b.getConfig() == Bitmap.Config.HARDWARE) ? b.copy(Bitmap.Config.ARGB_8888, false) : b);
		if (!mood) color = l.isEmpty() ? 0xFF1E8E7E : mainColor(l.get(0));
		int light = ColorUtils.blendARGB(color, Color.WHITE, 0.12f);
		int dark = ColorUtils.blendARGB(color, Color.BLACK, 0.62f);
		Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

		if (l.isEmpty()) {
			p.setShader(new LinearGradient(0, 0, size, size, light, ColorUtils.blendARGB(color, Color.BLACK, 0.35f), Shader.TileMode.CLAMP));
			c.drawRect(0, 0, size, size, p);
		} else {
			ColorMatrix cm = new ColorMatrix();
			// The four of a mood are brought together by its colour; a song's own cover stays as it is known.
			cm.setSaturation(mood ? 0.8f : 0.95f);
			p.setColorFilter(new ColorMatrixColorFilter(cm));
			int n = (l.size() >= 4) ? 2 : 1;
			int s = (size + n - 1) / n;
			for (int i = 0; i < n * n; i++) cover(c, l.get(i), (i % n) * s, (i / n) * s, s, p);
			p.setColorFilter(null);
			// The colour itself, then darker towards the corner the light does not come from.
			if (mood) {
				p.setColor(color);
				p.setAlpha(78);
				c.drawRect(0, 0, size, size, p);
				p.setAlpha(255);
			}
			p.setShader(new LinearGradient(0, 0, size, size, ColorUtils.setAlphaComponent(mood ? light : dark, mood ? 45 : 50),
					ColorUtils.setAlphaComponent(dark, mood ? 150 : 200), Shader.TileMode.CLAMP));
			c.drawRect(0, 0, size, size, p);
			// Where the sign goes the pictures step back.
			p.setShader(new RadialGradient(size / 2f, size / 2f, size * 0.42f, ColorUtils.setAlphaComponent(dark, 150),
					ColorUtils.setAlphaComponent(dark, 0), Shader.TileMode.CLAMP));
			c.drawRect(0, 0, size, size, p);
		}
		p.setShader(null);

		if (mood) {
			// The sign once more, huge and faint, running out of the picture.
			Bitmap big = sign(ctx, icon, size);
			p.setAlpha(28);
			c.drawBitmap(big, null, new Rect(size * 34 / 100, size * 30 / 100, size * 134 / 100, size * 130 / 100), p);
			p.setAlpha(255);
		} else {
			// The waves of the radio sign go on across the cover.
			Paint w = new Paint(Paint.ANTI_ALIAS_FLAG);
			w.setStyle(Paint.Style.STROKE);
			w.setColor(Color.WHITE);
			w.setStrokeCap(Paint.Cap.ROUND);
			w.setStrokeWidth(size * 0.022f);
			for (int i = 0; i < 3; i++) {
				float r = size * (0.30f + i * 0.105f);
				w.setAlpha(110 - i * 34);
				c.drawArc(size / 2f - r, size / 2f - r, size / 2f + r, size / 2f + r, -45, 90, false, w);
				c.drawArc(size / 2f - r, size / 2f - r, size / 2f + r, size / 2f + r, 135, 90, false, w);
			}
		}

		// The sign, with a soft shadow, and a breath of the colour in its white.
		int s = size * 42 / 100;
		int at = (size - s) / 2;
		Bitmap sign = sign(ctx, icon, s);
		Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
		shadow.setMaskFilter(new BlurMaskFilter(size * 0.03f, BlurMaskFilter.Blur.NORMAL));
		int[] off = new int[2];
		Bitmap soft = sign.extractAlpha(shadow, off);
		p.setColor(ColorUtils.setAlphaComponent(ColorUtils.blendARGB(color, Color.BLACK, 0.8f), 170));
		c.drawBitmap(soft, at + off[0], at + off[1] + size * 0.012f, p);
		Canvas sc = new Canvas(sign);
		Paint tint = new Paint();
		tint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
		tint.setShader(new LinearGradient(0, 0, 0, s, Color.WHITE, ColorUtils.blendARGB(Color.WHITE, color, 0.24f), Shader.TileMode.CLAMP));
		sc.drawRect(0, 0, s, s, tint);
		p.setColor(Color.WHITE);
		p.setAlpha(228);
		c.drawBitmap(sign, at, at, p);
		return out;
	}

	private static Bitmap sign(Context ctx, int icon, int size) {
		Bitmap bm = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
		IconTile.draw(ctx, new Canvas(bm), icon, 0, size);
		return bm;
	}

	private static void cover(Canvas c, Bitmap bm, int x, int y, int size, Paint p) {
		int s = Math.min(bm.getWidth(), bm.getHeight());
		// The bands above and below a wide picture in YouTube's square-ish one are not part of it.
		if (bm.getWidth() * 3 == bm.getHeight() * 4) s = bm.getHeight() * 3 / 4;
		int l = (bm.getWidth() - s) / 2;
		int t = (bm.getHeight() - s) / 2;
		c.drawBitmap(bm, new Rect(l, t, l + s, t + s), new Rect(x, y, x + size, y + size), p);
	}

	/** The colour there is most of, made a little stronger. */
	private static int mainColor(Bitmap bm) {
		Bitmap small = Bitmap.createScaledBitmap(bm, 12, 12, true);
		float r = 0, g = 0, b = 0, sum = 0;
		float[] hsl = new float[3];
		for (int i = 0; i < 144; i++) {
			int px = small.getPixel(i % 12, i / 12);
			ColorUtils.colorToHSL(px, hsl);
			float w = 0.05f + hsl[1] * (1f - Math.abs(2 * hsl[2] - 1f));
			r += Color.red(px) * w;
			g += Color.green(px) * w;
			b += Color.blue(px) * w;
			sum += w;
		}
		ColorUtils.colorToHSL(Color.rgb(Math.round(r / sum), Math.round(g / sum), Math.round(b / sum)), hsl);
		hsl[1] = Math.min(0.75f, hsl[1] * 1.3f);
		hsl[2] = Math.max(0.28f, Math.min(0.5f, hsl[2]));
		return ColorUtils.HSLToColor(hsl);
	}
}
