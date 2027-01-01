package me.aap.fermata.addon.web.yt;

import android.webkit.ServiceWorkerClient;
import android.webkit.ServiceWorkerController;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import androidx.annotation.Nullable;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.Map;

import me.aap.fermata.discover.PrivateListening;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.utils.log.Log;

/**
 * What YouTube's page tells YouTube of the video that plays, which is what its watch history and recommendations come from. While
 * {@link PrivateListening} is on those requests are answered here with "all right, nothing to say" and never leave the phone, so the
 * page carries on as always. The user stays signed in.
 */
final class WatchReports {
	private static boolean watching;

	private WatchReports() {
	}

	/** The answer to a request that is not to be let out, null for all others. Called off the main thread. */
	@Nullable
	static WebResourceResponse answer(WebResourceRequest q) {
		if (!PrivateListening.isWatchReport(q.getUrl()) || !PrivateListening.isSwitchedOn()) return null;
		DiagnosticLog.d(LogCat.YT, "watch report held back", "path=" + q.getUrl().getPath());
		Map<String, String> h = new HashMap<>();
		Map<String, String> asked = q.getRequestHeaders();
		String origin = (asked == null) ? null : asked.get("Origin");
		if (origin != null) {
			h.put("Access-Control-Allow-Origin", origin);
			h.put("Access-Control-Allow-Credentials", "true");
		}
		return new WebResourceResponse("text/plain", "UTF-8", 204, "No Content", h, new ByteArrayInputStream(new byte[0]));
	}

	/** The page's service worker sends requests of its own, which the page's client never sees. Main thread, once there is a WebView. */
	static void watchServiceWorker() {
		if (watching) return;
		watching = true;
		try {
			ServiceWorkerController.getInstance().setServiceWorkerClient(new ServiceWorkerClient() {
				@Override
				public WebResourceResponse shouldInterceptRequest(WebResourceRequest request) {
					return answer(request);
				}
			});
		} catch (Throwable ex) {
			Log.e(ex, "No service worker to watch");
		}
	}
}
