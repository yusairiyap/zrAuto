package me.aap.fermata.provider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Rect;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

import me.aap.fermata.R;
import me.aap.fermata.discover.Mood;

/** The covers of the radio stations. With SHOTS set to the folder of the pictures (it holds the covers), a sheet of them too. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, application = Application.class)
public class StationArtTest {
	private static Bitmap plain(int color) {
		Bitmap b = Bitmap.createBitmap(480, 360, Bitmap.Config.ARGB_8888);
		b.eraseColor(color);
		return b;
	}

	@Test
	public void drawnWithAnyNumberOfCovers() {
		var ctx = RuntimeEnvironment.getApplication();
		List<Bitmap> l = new ArrayList<>();
		for (int i = 0; i < 5; i++) {
			Bitmap b = StationArt.draw(ctx, l, Mood.CHILL.icon, Mood.CHILL.color, 400);
			assertEquals(400, b.getWidth());
			assertEquals(255, b.getPixel(399, 399) >>> 24);
			StationArt.draw(ctx, l, R.drawable.radio, 0, 400);
			l.add(plain(0xFF000000 | (0x334455 * (i + 1))));
		}
		// Four covers: each corner has its own.
		Bitmap b = StationArt.draw(ctx, List.of(plain(0xFFFFFFFF), plain(0xFF000000), plain(0xFF000000), plain(0xFF000000)), Mood.LOVE.icon, Mood.LOVE.color, 400);
		assertNotEquals(b.getPixel(20, 60), b.getPixel(380, 60));
	}

	@Test
	public void sheet() throws Exception {
		String out = System.getenv("SHOTS");
		org.junit.Assume.assumeNotNull(out);
		var ctx = RuntimeEnvironment.getApplication();
		List<Bitmap> covers = new ArrayList<>();
		File[] files = new File(out, "covers").listFiles((d, n) -> n.endsWith(".jpg") && !n.startsWith("video"));
		java.util.Arrays.sort(files);
		for (File f : files) covers.add(BitmapFactory.decodeFile(f.getPath()));
		Bitmap sheet = Bitmap.createBitmap(7 * 310, 5 * 310, Bitmap.Config.ARGB_8888);
		Canvas c = new Canvas(sheet);
		c.drawColor(0xFF15161C);
		int n = 0;
		for (Mood m : Mood.values()) {
			List<Bitmap> l = new ArrayList<>();
			for (int i = 0; i < 4; i++) l.add(covers.get((n * 3 + i * 2 + i / 2) % covers.size()));
			c.drawBitmap(StationArt.draw(ctx, l, m.icon, m.color, 400), null, new Rect(n % 7 * 310 + 5, n / 7 * 310 + 5, n % 7 * 310 + 305, n / 7 * 310 + 305), null);
			n++;
		}
		for (Bitmap b : covers) {
			c.drawBitmap(StationArt.draw(ctx, List.of(b), R.drawable.radio, 0, 400), null, new Rect(n % 7 * 310 + 5, n / 7 * 310 + 5, n % 7 * 310 + 305, n / 7 * 310 + 305), null);
			if (++n == 35) break;
		}
		try (var o = new FileOutputStream(new File(out, "stations.png"))) {
			sheet.compress(Bitmap.CompressFormat.PNG, 100, o);
		}
	}
}
