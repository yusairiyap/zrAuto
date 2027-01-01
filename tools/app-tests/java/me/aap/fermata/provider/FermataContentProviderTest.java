package me.aap.fermata.provider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;

import me.aap.fermata.FermataApplication;

/** Any app may ask the provider for a file: it gives pictures, nothing else. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34)
public class FermataContentProviderTest {
	private FermataContentProvider p;

	@Before
	public void setUp() {
		p = Robolectric.setupContentProvider(FermataContentProvider.class);
	}

	private static Uri ask(File f) {
		return FermataContentProvider.toImgUri(Uri.parse("file://" + f.getAbsolutePath()));
	}

	@Test
	public void settingsAreNotGivenOut() throws IOException {
		File f = new File(FermataApplication.get().getDataDir(), "shared_prefs/spotify_auth.xml");
		f.getParentFile().mkdirs();
		Files.write(f.toPath(), "<map><string name=\"token\">secret</string></map>".getBytes());
		assertThrows(FileNotFoundException.class, () -> p.openFile(ask(f), "r"));
	}

	@Test
	public void aPictureIsWhole() throws IOException {
		File f = new File(FermataApplication.get().getFilesDir(), "cover.png");
		try (FileOutputStream o = new FileOutputStream(f)) {
			Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, o);
		}
		try (ParcelFileDescriptor fd = p.openFile(ask(f), "r");
				 ParcelFileDescriptor.AutoCloseInputStream in = new ParcelFileDescriptor.AutoCloseInputStream(fd)) {
			byte[] b = in.readAllBytes();
			assertEquals(f.length(), b.length);
			assertEquals(40, BitmapFactory.decodeByteArray(b, 0, b.length).getWidth());
		}
	}
}
