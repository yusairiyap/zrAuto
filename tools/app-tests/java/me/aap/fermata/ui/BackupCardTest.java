package me.aap.fermata.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import me.aap.fermata.FermataApplication;
import me.aap.fermata.R;
import me.aap.fermata.backup.BackupArchive;
import me.aap.fermata.backup.BackupFlow;
import me.aap.fermata.backup.BackupManager;
import me.aap.fermata.backup.BackupPart;
import me.aap.fermata.ui.view.BackupPartsCard;

/** Choosing what to back up and what to restore: every part can be reached and turned off, on any screen. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class BackupCardTest extends Pictures {
	private EnumSet<BackupPart> chosen;

	/** The pictures are only an extra here (with SHOTS set). */
	@Override
	@Before
	public void setUp() {
		if (System.getenv("SHOTS") != null) System.setProperty("robolectric.pixelCopyRenderMode", "hardware");
		me.aap.fermata.ui.activity.MainActivityPrefs.get().applyBooleanPref(me.aap.fermata.ui.welcome.WelcomeWizard.DONE, true);
	}

	private static View find(View v, Object tag) {
		if (tag.equals(v.getTag()) || ((v instanceof TextView t) && t.getText().toString().startsWith(tag.toString()) && t.isClickable())) return v;
		if (v instanceof ViewGroup g) {
			for (int i = g.getChildCount() - 1; i >= 0; i--) {
				View f = find(g.getChildAt(i), tag);
				if (f != null) return f;
			}
		}
		return null;
	}

	private View find(Object tag) {
		return find(a.findViewById(R.id.main_activity).getRootView(), tag);
	}

	private void texts(View v, List<TextView> to) {
		if (v instanceof TextView t) to.add(t);
		if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) texts(g.getChildAt(i), to);
	}

	private void card() {
		open();
		BackupArchive.Contents c = new BackupArchive.Contents();
		for (BackupPart p : BackupPart.values()) c.parts.put(p, new BackupArchive.Size());
		c.parts.get(BackupPart.DOWNLOADS).items = 132;
		c.parts.get(BackupPart.DOWNLOADS).bytes = 1_840_000_000L;
		c.parts.get(BackupPart.FILES).items = 4;
		c.parts.get(BackupPart.FILES).bytes = 61_000_000L;
		BackupPartsCard.show(a, R.drawable.save, R.string.backup_card_title, R.string.backup_card_sub_folder, R.string.backup_card_button, c,
				p -> chosen = p);
		run(600);
	}

	private void fits(String name) throws Exception {
		card();
		if (System.getenv("SHOTS") != null) draw(name);
		View last = find(BackupPart.FILES);
		View button = find("Back up");
		int[] at = new int[2];
		button.getLocationOnScreen(at);
		int h = a.findViewById(R.id.main_activity).getRootView().getHeight();
		assertTrue("the button is on the screen", at[1] + button.getHeight() <= h);
		for (BackupPart p : BackupPart.values()) {
			View row = find(p);
			assertNotNull(p.name(), row);
			List<TextView> l = new ArrayList<>();
			texts(row, l);
			for (TextView t : l) {
				if (t.getLayout() == null) continue;
				for (int i = 0; i < t.getLineCount(); i++) assertEquals(t.getText() + " is cut", 0, t.getLayout().getEllipsisCount(i));
				Rect r = new Rect(0, 0, t.getWidth(), t.getHeight());
				((ViewGroup) row).offsetDescendantRectToMyCoords(t, r);
				assertTrue(t.getText() + " " + r + " in " + row.getHeight(), (r.top >= 0) && (r.bottom <= row.getHeight()));
			}
		}
		last.requestRectangleOnScreen(new Rect(0, 0, last.getWidth(), last.getHeight()), true);
		run(100);
		last.getLocationOnScreen(at);
		int bottom = at[1] + last.getHeight();
		button.getLocationOnScreen(at);
		assertTrue("the last part can be scrolled to", bottom <= at[1]);
	}

	@Test
	@Config(qualifiers = "w384dp-h832dp-night-xhdpi")
	public void fitsAPhone() throws Exception {
		fits("backup-phone");
	}

	@Test
	@Config(qualifiers = "w320dp-h533dp-hdpi")
	public void fitsASmallPhone() throws Exception {
		fits("backup-small");
	}

	@Test
	@Config(qualifiers = "w764dp-h480dp-land-night-hdpi")
	public void fitsTheCar() throws Exception {
		fits("backup-car");
	}

	@Test
	@Config(qualifiers = "w384dp-h832dp-xhdpi")
	public void aPartCanBeLeftOut() {
		card();
		assertTrue(((TextView) find("Back up")).getText().toString().contains("1.9"));
		find(BackupPart.DOWNLOADS).performClick();
		assertFalse(((TextView) find("Back up")).getText().toString().contains("1.9"));
		find(BackupPart.FUEL).performClick();
		find("Back up").performClick();
		run(400);
		assertEquals(EnumSet.complementOf(EnumSet.of(BackupPart.DOWNLOADS, BackupPart.FUEL)), chosen);
		assertFalse("closed", BackupPartsCard.dismissOpen());
	}

	/** From the settings' button to the file, and from a file to the restore waiting for the restart. */
	@Test
	@Config(qualifiers = "w384dp-h832dp-xhdpi")
	public void backUpAndRestore() throws Exception {
		open();
		// (MainActivityPrefs#get may still be that of the test before.)
		assertTrue(FermataApplication.get().getSharedPreferences("fermata", 0).edit().putInt("HOME_COLUMNS", 5).commit());
		File file = new File(FermataApplication.get().getCacheDir(), "b.zip");
		try (var out = new java.io.FileOutputStream(file)) {
			assertTrue(BackupArchive.write(FermataApplication.get(), EnumSet.allOf(BackupPart.class), out, null));
		}
		// The test's own content resolver opens nothing by itself.
		org.robolectric.Shadows.shadowOf(FermataApplication.get().getContentResolver()).registerInputStreamSupplier(Uri.fromFile(file), () -> {
			try {
				return new java.io.FileInputStream(file);
			} catch (java.io.IOException ex) {
				throw new AssertionError(ex);
			}
		});
		boolean[] restored = new boolean[1];
		BackupFlow.restore(a, Uri.fromFile(file), () -> restored[0] = true);
		for (int i = 0; (i < 50) && (find(BackupPart.HOME) == null); i++) run(50);
		List<TextView> seen = new ArrayList<>();
		texts(a.findViewById(R.id.main_activity).getRootView(), seen);
		StringBuilder sb = new StringBuilder();
		for (TextView t : seen) sb.append(t.getText()).append(" | ");
		assertNotNull("asks what to restore, not " + sb, find(BackupPart.HOME));
		assertEquals("only what is in it", null, find(BackupPart.DOWNLOADS));
		find("Restore").performClick();
		for (int i = 0; (i < 50) && !restored[0]; i++) run(50);
		assertTrue(restored[0]);
		File stage = new File(FermataApplication.get().getFilesDir(), "restore");
		assertTrue(new File(stage, "ready.json").isFile());
		BackupArchive.applyPending(FermataApplication.get());
		assertFalse(stage.exists());

		// No folder can be written to in the test but the app's own; the card then leads to the folder picker first.
		BackupFlow.backup(a, null);
		for (int i = 0; (i < 50) && (find(BackupPart.HOME) == null); i++) run(50);
		assertNotNull("asks what to back up", find(BackupPart.HOME));
		assertEquals(null, BackupManager.pickedFolder(FermataApplication.get()));
		a.onBackPressed();
		run(400);
		assertEquals("back closes it", null, find(BackupPart.HOME));
	}
}
