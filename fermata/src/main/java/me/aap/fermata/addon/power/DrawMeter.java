package me.aap.fermata.addon.power;

import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.view.Display;
import android.view.FrameMetrics;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import me.aap.fermata.ui.activity.MainActivityDelegate;
import me.aap.fermata.util.DiagnosticLog;
import me.aap.fermata.util.LogCat;
import me.aap.utils.ui.fragment.ActivityFragment;

/**
 * For the Diagnostic log: what the phone's screen costs to draw, looked at for {@link #WATCH_MS} of every {@link #EVERY_MS}
 * while the app is in front. The battery gauge tells only the whole device's current; this says how many frames there were, the
 * processor's and the graphics chip's time they took, and which views asked for them. Nothing runs while the log is off.
 */
public final class DrawMeter {
	private static final long EVERY_MS = 15_000;
	private static final long WATCH_MS = 4000;
	private static final DrawMeter instance = new DrawMeter();
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final Runnable tick = this::tick;
	private final Map<String, Integer> views = new HashMap<>();
	@Nullable
	private MainActivityDelegate activity;
	@Nullable
	private Window window;
	private long since;
	private long cpu;
	private int frames;
	private int passes;
	private int layouts;
	private long gpuNs;
	private long uiNs;

	private final Window.OnFrameMetricsAvailableListener metrics = (w, m, dropped) -> {
		frames += 1 + dropped;
		uiNs += m.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) + m.getMetric(FrameMetrics.DRAW_DURATION) +
				m.getMetric(FrameMetrics.SYNC_DURATION) + m.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION);
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) gpuNs += m.getMetric(FrameMetrics.GPU_DURATION);
	};
	private final ViewTreeObserver.OnDrawListener drawn = () -> {
		passes++;
		if (window != null) count(window.getDecorView(), null);
	};
	private final ViewTreeObserver.OnGlobalLayoutListener laidOut = () -> layouts++;

	private DrawMeter() {
	}

	/** Main thread. The phone's screen {@code a} is in front, or no longer. */
	public static void onVisible(MainActivityDelegate a, boolean visible) {
		if (a.isCarActivity()) return;
		if (!visible && (instance.activity != a)) return;
		instance.stopWatching();
		instance.handler.removeCallbacks(instance.tick);
		instance.activity = visible ? a : null;
		if (visible) instance.handler.postDelayed(instance.tick, EVERY_MS - WATCH_MS);
	}

	private void tick() {
		MainActivityDelegate a = activity;
		if (a == null) return;
		if (window != null) {
			tell(a);
			stopWatching();
			handler.postDelayed(tick, EVERY_MS - WATCH_MS);
		} else if (!DiagnosticLog.isEnabled()) {
			handler.postDelayed(tick, EVERY_MS);
		} else {
			watch(a);
			handler.postDelayed(tick, WATCH_MS);
		}
	}

	private void watch(MainActivityDelegate a) {
		window = a.getAppActivity().getWindow();
		views.clear();
		frames = passes = layouts = 0;
		gpuNs = uiNs = 0;
		since = SystemClock.elapsedRealtime();
		cpu = Process.getElapsedCpuTime();
		window.addOnFrameMetricsAvailableListener(metrics, handler);
		ViewTreeObserver o = window.getDecorView().getViewTreeObserver();
		o.addOnDrawListener(drawn);
		o.addOnGlobalLayoutListener(laidOut);
	}

	private void stopWatching() {
		Window w = window;
		if (w == null) return;
		window = null;
		try {
			w.removeOnFrameMetricsAvailableListener(metrics);
		} catch (IllegalArgumentException ignore) {
			// It never came to a frame.
		}
		ViewTreeObserver o = w.getDecorView().getViewTreeObserver();
		o.removeOnDrawListener(drawn);
		o.removeOnGlobalLayoutListener(laidOut);
	}

	private void tell(MainActivityDelegate a) {
		float sec = Math.max(1, SystemClock.elapsedRealtime() - since) / 1000f;
		List<Map.Entry<String, Integer>> top = new ArrayList<>(views.entrySet());
		top.sort((x, y) -> y.getValue() - x.getValue());
		StringBuilder who = new StringBuilder();
		for (int i = 0; (i < top.size()) && (i < 6); i++) {
			if (i > 0) who.append(' ');
			who.append(top.get(i).getKey()).append('=').append(top.get(i).getValue());
		}
		ActivityFragment f = a.getActiveFragment();
		PowerUsageTracker p = PowerUsageTracker.get();
		Display d = a.getAppActivity().getWindow().getDecorView().getDisplay();
		DiagnosticLog.log(LogCat.POWER, "screen drawing", "tab=" + ((f == null) ? null : f.getClass().getSimpleName()),
				"playing=" + a.getMediaSessionCallback().isPlaying(), "framesPerSec=" + Math.round(frames / sec),
				"passesPerSec=" + Math.round(passes / sec), "layoutsPerSec=" + Math.round(layouts / sec),
				"gpuMsPerSec=" + Math.round(gpuNs / 1e6f / sec), "uiMsPerSec=" + Math.round(uiNs / 1e6f / sec),
				"cpuMsPerSec=" + Math.round((Process.getElapsedCpuTime() - cpu) / sec),
				"hz=" + ((d == null) ? 0 : Math.round(d.getRefreshRate())),
				"mA=" + (p.hasCurrent() ? Math.round(p.getCurrent()) : 0), "views=" + who);
	}

	/** Counts the innermost views about to be drawn again, each with the card or screen part it is in. */
	private boolean count(View v, @Nullable String in) {
		if ((v.getVisibility() != View.VISIBLE) || !v.isDirty()) return false;
		String name = v.getClass().getSimpleName();
		String part = name.endsWith("Widget") ? name : in;
		boolean inside = false;
		if (v instanceof ViewGroup g) {
			for (int i = 0, n = g.getChildCount(); i < n; i++) inside |= count(g.getChildAt(i), part);
		}
		if (!inside) views.merge(((part == null) || part.equals(name)) ? name : (part + '/' + name), 1, Integer::sum);
		return true;
	}
}
