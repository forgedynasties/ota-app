package com.aioapp.otautil;

import android.os.Handler;
import android.os.PowerManager;
import android.os.UpdateEngine;
import android.os.UpdateEngineCallback;
import android.util.Log;
import android.content.Context;

public class UpdateManager {
    private static final String TAG = "UpdateManager";
    private static final String OTA_PACKAGE_PATH = "/data/ota_package/update.zip";
    
    private Context context;
    private Handler mainHandler;
    private UpdateEngine updateEngine;
    private PowerManager powerManager;
    
    public UpdateManager(Context context, Handler mainHandler) {
        this.context = context;
        this.mainHandler = mainHandler;
        this.powerManager = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        this.updateEngine = new UpdateEngine();
    }
    
    public void startUpdate() {
        Log.i(TAG, "=== Starting OTA Update Process ===");
        Log.i(TAG, "OTA path: " + OTA_PACKAGE_PATH);
        applyUpdateEngine();
    }
    
    private void applyUpdateEngine() {
        Log.i(TAG, "Using UpdateEngine for update installation");
        
        UpdateEngineCallback callback = new UpdateEngineCallback() {
            @Override
            public void onStatusUpdate(int status, float percent) {
                Log.d(TAG, "Update progress: " + percent + "% - Status: " + status);
            }
            
            @Override
            public void onPayloadApplicationComplete(int errorCode) {
                Log.i(TAG, "Update application complete - Error code: " + errorCode);
                if (errorCode == UpdateEngine.ErrorCodeConstants.SUCCESS) {
                    Log.i(TAG, "✓ Update successful");
                } else {
                    Log.e(TAG, "✗ Update failed with error code: " + errorCode);
                }
            }
        };
        
        try {
            updateEngine.bind(callback);
            Log.i(TAG, "UpdateEngine bound, applying payload from: " + OTA_PACKAGE_PATH);
            updateEngine.applyPayload("file://" + OTA_PACKAGE_PATH, 0, 0, new String[]{});
        } catch (Exception e) {
            Log.e(TAG, "UpdateEngine failed: " + e.getMessage(), e);
        }
    }
    
    // Public method for rebooting device via service/ADB
    public void rebootDevice(String reason) {
        Log.i(TAG, "Rebooting device with reason: " + (reason != null ? reason : "recovery"));
        try {
            if (powerManager != null) {
                powerManager.reboot(reason != null ? reason : "recovery");
            } else {
                Log.e(TAG, "PowerManager is null");
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to reboot via PowerManager: " + e.getMessage(), e);
        }
    }
    
    // Reboot with default recovery reason
    public void rebootDevice() {
        rebootDevice("recovery");
    }
}
