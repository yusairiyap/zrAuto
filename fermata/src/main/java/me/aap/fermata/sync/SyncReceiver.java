package me.aap.fermata.sync;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** The Cancel button of the sync notification. */
public final class SyncReceiver extends BroadcastReceiver {
	@Override
	public void onReceive(Context ctx, Intent intent) {
		if (SyncJob.ACTION_CANCEL.equals(intent.getAction())) SyncJob.cancelCurrent();
	}
}
