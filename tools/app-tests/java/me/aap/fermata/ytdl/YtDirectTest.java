package me.aap.fermata.ytdl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Which of YouTube's apps a song's address is asked as, once an address of one was refused. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class YtDirectTest {
	private Object before;
	private final List<Integer> asked = new ArrayList<>();

	/** Answers as the apps {@code giving} (bits) only, with picture and sound in one from those of {@code both}. */
	public static YtDirect.Source source(int giving, int both, List<Integer> asked) {
		return (id, first, not) -> {
			for (int i = first; i < YtStreamResolver.CLIENT_COUNT; i++) {
				if ((not & (1 << i)) != 0) continue;
				asked.add(i);
				if ((giving & (1 << i)) == 0) continue;
				YtStreamResolver.Result r = new YtStreamResolver.Result();
				r.client = i;
				r.userAgent = "test";
				r.title = "Title of " + id;
				r.author = "Channel";
				r.audio = new YtStreamResolver.Stream("http://127.0.0.1:9/" + id + "/a" + i, 1000, 0, 128);
				if ((both & (1 << i)) != 0) r.combined = new YtStreamResolver.Stream("http://127.0.0.1:9/" + id + "/c" + i, 1000, 360, 128);
				return r;
			}
			throw new IOException("Not available");
		};
	}

	/** For the tests of other packages: every address is refused (nothing listens there). Returns what was there before. */
	public static Object use(Object source) {
		Object old = ReflectionHelpers.getStaticField(YtDirect.class, "source");
		ReflectionHelpers.setStaticField(YtDirect.class, "source", source);
		ReflectionHelpers.setStaticField(YtDirect.class, "good", 0);
		return old;
	}

	@Before
	public void setUp() {
		before = use(source(0b110010, 0b000010, asked));
	}

	@After
	public void tearDown() {
		use(before);
	}

	@Test
	public void aRefusedAppIsNotAskedAgain() throws IOException {
		YtDirect d = YtDirect.of("v", null);
		assertEquals(1, d.client);
		YtDirect c = YtDirect.of("v", d);
		assertTrue(c.uri.toString().endsWith("/c1"));
		YtDirect i = YtDirect.of("v", c);
		assertEquals(4, i.client);
		YtDirect a = YtDirect.of("v", i);
		assertEquals(5, a.client);
		asked.clear();
		assertThrows(IOException.class, () -> YtDirect.of("v", a));
		assertEquals("asked again: " + asked, List.of(0, 2, 3), asked);
	}

	@Test
	public void theOneThatPlayedIsAskedFirst() throws IOException {
		YtDirect i = YtDirect.of("v", YtDirect.of("v", YtDirect.of("v", null)));
		assertEquals(4, i.client);
		i.works();
		asked.clear();
		YtDirect n = YtDirect.of("w", null);
		assertEquals(4, n.client);
		assertEquals(List.of(4), asked);
		// Those before it come after those behind it, each once.
		YtDirect last = YtDirect.of("w", YtDirect.of("w", n));
		assertEquals(1, last.client);
	}

	@Test
	public void oneThatPlayedAndIsTooOldIsAskedForAnew() throws IOException {
		YtDirect d = YtDirect.of("v", null);
		d.works();
		YtDirect n = YtDirect.of("v", d);
		assertEquals(1, n.client);
		assertTrue(n.uri.toString().endsWith("/a1"));
	}
}
