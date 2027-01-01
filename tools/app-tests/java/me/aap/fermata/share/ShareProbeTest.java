package me.aap.fermata.share;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.net.InetAddress;
import java.net.ServerSocket;

/** Phones finding each other over a hotspot: the hello and its answer, over real sockets. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ShareProbeTest {
	private static final InetAddress HERE = InetAddress.getLoopbackAddress();

	@Test
	public void aPhoneWithTheAppOpenAnswers() throws Exception {
		ShareManager m = ShareManager.get();
		m.onUiCreated();
		try {
			ShareManager.Probe p = ShareManager.probe(HERE, ShareManager.SHARE_PORT, "someone else");
			if (p.peer == null) p = ShareManager.probe(HERE, ShareManager.SHARE_PORT_2, "someone else");
			assertNotNull("the app did not answer", p.peer);
			assertEquals(SharePrefs.getDeviceName(), p.peer.name);
			// Itself is not a phone to send to.
			assertNull(ShareManager.probe(HERE, p.peer.port, p.peer.id).peer);
		} finally {
			m.onUiDestroyed();
		}
	}

	@Test
	public void aSecondCopyIsFoundToo() throws Exception {
		try (ServerSocket first = new ServerSocket(ShareManager.SHARE_PORT)) {
			ShareManager m = ShareManager.get();
			m.onUiCreated();
			try {
				assertNotNull(ShareManager.probe(HERE, ShareManager.SHARE_PORT_2, "someone else").peer);
			} finally {
				m.onUiDestroyed();
			}
		}
	}

	@Test
	public void aDeviceWithoutTheAppIsThereButNoPhoneToSendTo() throws Exception {
		int port;
		try (ServerSocket s = new ServerSocket(0)) {
			port = s.getLocalPort();
			// Accepts, says nothing: the app is there but asleep.
			ShareManager.Probe p = ShareManager.probe(HERE, port, "x");
			assertTrue(p.there);
			assertNull(p.peer);
		}
		ShareManager.Probe p = ShareManager.probe(HERE, port, "x");
		assertTrue(p.there);
		assertNull(p.peer);
	}

	@Test
	public void hotspotsAreSearchedAndTheMobileNetworkIsNot() {
		for (String n : new String[]{"wlan0", "wlan2", "ap0", "swlan0", "softap0", "ap_br_wlan2", "br0", "rndis0"}) {
			assertTrue(n, ShareManager.isLocalNetwork(n));
		}
		for (String n : new String[]{"rmnet_data0", "ccmni1", "v4-rmnet_data0", "tun0", "lo"}) {
			assertFalse(n, ShareManager.isLocalNetwork(n));
		}
	}
}
