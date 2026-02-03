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
    
    // Parameters for current update
    private String payloadPath;
    private long offset;
    private long size;
    private String[] headers;
    
    public interface UpdateStateListener {
        void onUpdateComplete(int errorCode);
    }
    private UpdateStateListener listener;

    public UpdateManager(Context context, Handler mainHandler) {
        this.context = context;
        this.mainHandler = mainHandler;
        this.powerManager = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        this.updateEngine = new UpdateEngine();
    }
    
    public void setUpdateStateListener(UpdateStateListener listener) {
        this.listener = listener;
    }

    // Inside UpdateManager.java
    public void startUpdate(String payloadPath, long offset, long size, String[] headers) {
        Log.i(TAG, "=== Starting OTA Update Process ===");
        
        // Default to the known local path if null is provided
        if (payloadPath == null) {
            this.payloadPath = "file://" + OTA_PACKAGE_PATH;
        } else {
            this.payloadPath = payloadPath.startsWith("file://") ? payloadPath : "file://" + payloadPath;
        }
        
        this.offset = offset;
        this.size = size;
        this.headers = (headers != null) ? headers : new String[]{};

        applyUpdateEngine();
    }
    
    public void startUpdate() {
        Log.i(TAG, "=== Starting OTA Update Process (backward compatibility) ===");
        Log.i(TAG, "OTA path: " + OTA_PACKAGE_PATH);
        startUpdate(null, 0, 0, null);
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
                if (listener != null) {
                    listener.onUpdateComplete(errorCode);
                }
            }
        };
        
        try {
            updateEngine.bind(callback);
            Log.i(TAG, "UpdateEngine bound, applying payload from: " + payloadPath);
            Log.i(TAG, "Parameters - Offset: " + offset + ", Size: " + size + ", Headers: " + headers.length);
            updateEngine.applyPayload(payloadPath, offset, size, headers);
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
