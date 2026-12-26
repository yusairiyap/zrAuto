package me.aap.fermata.provider;

import static android.os.ParcelFileDescriptor.MODE_READ_ONLY;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import androidx.annotation.ColorInt;
import androidx.annotation.DrawableRes;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.graphics.ColorUtils;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;

import me.aap.fermata.BuildConfig;
import me.aap.utils.app.App;

/**
 * Pictures made from the app's icons for Android Auto's media screen, which draws no icons of its own for the lists: a white
 * icon on a coloured tile where covers go, and the plain white shape for the tabs. A tile is given as an address that
 * {@link FermataContentProvider} draws when it is asked for, so a list of them stays small.
 */
public final class IconTile {
	static final String SCHEME = "tile";
	private static final int SIZE = 320;
	private static final int TAB_SIZE = 96;
	private static final int MAX_FILES = 150;

	private IconTile() {
	}

	public static Uri uri(@DrawableRes int icon, @ColorInt int color) {
		// With the version: the ids change with each build, and the car keeps pictures by their address.
		return FermataContentProvider.toImgUri(Uri.parse(SCHEME + ':' + icon + ':' + (color & 0xFFFFFF) + ':' + BuildConfig.VERSION_CODE));
	}

	/** The icon alone, white on nothing: a tab's, which Android Auto colours by its shape (an opaque picture is a black square). */
	public static Bitmap tab(Context ctx, @DrawableRes int icon) {
		Bitmap bm = Bitmap.createBitmap(TAB_SIZE, TAB_SIZE, Bitmap.Config.ARGB_8888);
		draw(ctx, new Canvas(bm), icon, 0, TAB_SIZE);
		return bm;
	}

	private static void draw(Context ctx, Canvas c, int icon, int from, int to) {
		Drawable d = AppCompatResources.getDrawable(ctx, icon);
		if (d == null) return;
		d = d.mutate();
		d.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
		d.setBounds(from, from, to, to);
		d.draw(c);
	}

	static ParcelFileDescriptor open(Uri uri) throws FileNotFoundException {
		try {
			String[] p = uri.getSchemeSpecificPart().split(":");
			int icon = Integer.parseInt(p[0]);
			int color = Integer.parseInt(p[1]) | 0xFF000000;
			Context ctx = App.get();
			File dir = new File(ctx.getCacheDir(), "tiles");
			File f = new File(dir, BuildConfig.VERSION_CODE + "_" + icon + '_' + Integer.toHexString(color) + ".png");
			if (!f.isFile()) {
				if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("No room for the picture");
				// The provider answers other apps too: whatever they ask for, this stays small.
				File[] old = dir.listFiles();
				if ((old != null) && (old.length >= MAX_FILES)) for (File o : old) o.delete();
				// Complete before it has its name: two may be asked for it at once.
				File tmp = File.createTempFile("tile", null, dir);
				try (FileOutputStream out = new FileOutputStream(tmp)) {
					tile(ctx, icon, color).compress(Bitmap.CompressFormat.PNG, 100, out);
				}
				if (!tmp.renameTo(f)) throw new IOException("Failed to store the picture");
			}
			return ParcelFileDescriptor.open(f, MODE_READ_ONLY);
		} catch (IOException | RuntimeException ex) {
			throw new FileNotFoundException(uri + ": " + ex.getMessage());
		}
	}

	private static Bitmap tile(Context ctx, int icon, int color) {
		Bitmap bm = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
		Canvas c = new Canvas(bm);
		Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
		p.setShader(new LinearGradient(0, 0, SIZE, SIZE, ColorUtils.blendARGB(color, Color.WHITE, 0.12f),
				ColorUtils.blendARGB(color, Color.BLACK, 0.35f), Shader.TileMode.CLAMP));
		c.drawRect(0, 0, SIZE, SIZE, p);
		draw(ctx, c, icon, SIZE * 29 / 100, SIZE * 71 / 100);
		return bm;
	}
}
