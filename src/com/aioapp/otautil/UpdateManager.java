package com.aioapp.otautil;

import android.content.Context;
import android.os.Handler;
import android.os.PowerManager;
import android.os.UpdateEngine;
import android.os.UpdateEngineCallback;
import android.util.Log;
import java.util.concurrent.CountDownLatch;

/**
 * UpdateManager interfaces directly with the Android UpdateEngine.
 * Designed for A/B (Seamless) System Updates on Android 15.
 */
public class UpdateManager {
    private static final String TAG = "UpdateManager";
    private static final String DEFAULT_OTA_PATH = "/data/ota_package/update.zip";
    
    private final Context context;
    private final Handler mainHandler;
    private final UpdateEngine updateEngine;
    private final PowerManager powerManager;
    
    // Callback Interface for Service Communication
    public interface UpdateStateListener {
        void onUpdateComplete(int errorCode);
        void onStatusUpdate(int status, float percent);
    }
    
    private UpdateStateListener listener;

    public UpdateManager(Context context, Handler mainHandler) {
        this.context = context;
        this.mainHandler = mainHandler;
        this.powerManager = context.getSystemService(PowerManager.class);
        this.updateEngine = new UpdateEngine();
    }
    
    public void setUpdateStateListener(UpdateStateListener listener) {
        this.listener = listener;
    }

    /**
     * Triggers the UpdateEngine to apply a payload.
     * @param payloadPath The file:// URI to the update.zip
     * @param offset The byte offset where the payload starts
     * @param size The size of the payload
     * @param headers Array of headers (metadata-signature, etc.)
     */
    public void startUpdate(String payloadPath, long offset, long size, String[] headers) {
        Log.i(TAG, "=== Initiating UpdateEngine Application ===");
        
        final String finalPath = (payloadPath == null) ? "file://" + DEFAULT_OTA_PATH : 
                                 (payloadPath.startsWith("file://") ? payloadPath : "file://" + payloadPath);

        applyUpdateEngine(finalPath, offset, size, headers != null ? headers : new String[]{});
    }

    private void applyUpdateEngine(String path, long offset, long size, String[] headers) {
        UpdateEngineCallback callback = new UpdateEngineCallback() {
            @Override
            public void onStatusUpdate(int status, float percent) {
                // percent is a value from 0.0 to 1.0
                int progressInt = Math.round(percent * 100);
                Log.d(TAG, "Update Status: " + status + " | Progress: " + progressInt + "%");
                
                if (listener != null) {
                    mainHandler.post(() -> listener.onStatusUpdate(status, percent));
                }
            }
            
            @Override
            public void onPayloadApplicationComplete(int errorCode) {
                Log.i(TAG, "UpdateEngine finished. ErrorCode: " + errorCode);
                
                if (errorCode == UpdateEngine.ErrorCodeConstants.SUCCESS) {
                    Log.i(TAG, "Update Applied Successfully (Slot Switch Pending Reboot)");
                } else {
                    Log.e(TAG, "Update Application Failed: " + errorCode);
                }

                if (listener != null) {
                    mainHandler.post(() -> listener.onUpdateComplete(errorCode));
                }
            }
        };
        
        try {
            // Note: UpdateEngine requires the process to be a system app or have 
            // the android.permission.UPDATE_DEVICE_STATS permission.
            updateEngine.bind(callback);
            Log.i(TAG, "Applying: " + path + " [Offset: " + offset + " Size: " + size + "]");
            updateEngine.applyPayload(path, offset, size, headers);
        } catch (Exception e) {
            Log.e(TAG, "UpdateEngine Binding/Application Error: " + e.getMessage(), e);
            if (listener != null) {
                listener.onUpdateComplete(UpdateEngine.ErrorCodeConstants.ERROR);
            }
        }
    }
    
    /**
     * Reboots the device.
     * For OTA updates, the reason is typically null or "recovery".
     */
    public void rebootDevice(String reason) {
        Log.i(TAG, "Reboot triggered. Reason: " + (reason == null ? "Default" : reason));
        try {
            if (powerManager != null) {
                powerManager.reboot(reason); 
            }
        } catch (Exception e) {
            Log.e(TAG, "Critical: Reboot failed! " + e.getMessage());
        }
    }

    public void rebootDevice() {
        rebootDevice(null);
    }

    public int getCurrentStatus() {
        // We create a temporary callback just to snag the current status
        final int[] currentStatus = {0}; // default to IDLE
        final CountDownLatch latch = new CountDownLatch(1);
        
        UpdateEngineCallback statusCheckCallback = new UpdateEngineCallback() {
            @Override
            public void onStatusUpdate(int status, float percent) {
                currentStatus[0] = status;
                latch.countDown();
            }
            @Override
            public void onPayloadApplicationComplete(int errorCode) {}
        };

        updateEngine.bind(statusCheckCallback);
        try {
            latch.await(100, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {}
        
        // Unbind immediately after check to keep it clean
        updateEngine.unbind(); 
        return currentStatus[0];
    }
}