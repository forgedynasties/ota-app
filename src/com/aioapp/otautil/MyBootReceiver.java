package com.aioapp.otautil;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class MyBootReceiver extends BroadcastReceiver {
    private static final String TAG = "MyBootReceiver";
    
    @Override
    public void onReceive(Context context, Intent intent) {
        Log.d(TAG, "onReceive called with action: " + (intent != null ? intent.getAction() : "null"));

        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            Log.i(TAG, "Boot completed event received - starting OTA services -  11223344-lmao");
            try {
                // Start UpdateService
                Intent otaServiceIntent = new Intent(context, UpdateService.class);
                Log.d(TAG, "Starting UpdateService foreground service...");
                context.startForegroundService(otaServiceIntent);
                Log.i(TAG, "UpdateService started successfully after boot");
            } catch (Exception e) {
                Log.e(TAG, "Failed to start services after boot: " + e.getMessage(), e);
            }
        } else {
            Log.w(TAG, "Received non-boot intent: " + intent.getAction());
        }
    }
}