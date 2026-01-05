package com.aioapp.otautil;

import android.os.Handler;
import android.os.PowerManager;
import android.os.UpdateEngine;
import android.os.UpdateEngineCallback;
import android.util.Log;

import java.io.File;

public class UpdateManager {
    private static final String TAG = "UpdateManager";
    private static final String DEST_PATH = "/data/ota_package/update.zip";
    private static final String TEMP_PATH = "/storage/emulated/0/update.zip";
    
    private Handler mainHandler;
    private PowerManager.WakeLock wakeLock;
    private UpdateEngine updateEngine;
    private ShellManager shellManager;
    
    public UpdateManager(Handler mainHandler, PowerManager.WakeLock wakeLock) {
        this.mainHandler = mainHandler;
        this.wakeLock = wakeLock;
        this.updateEngine = new UpdateEngine();
        this.shellManager = new ShellManager();
    }
    
    public void performUpdate(UpdateCallback callback) {
        // Run the entire update process in a background thread
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File updateFile = new File(DEST_PATH);
                    if (!updateFile.exists()) {
                        mainHandler.post(() -> callback.onError("Update file not found"));
                        return;
                    }
                    
                    // Step 1: Move file to temporary storage location
                    Log.i(TAG, "Step 1: Moving update file to temporary storage for permission fix");
                    mainHandler.post(() -> callback.onProgress(10));
                    
                    String moveCommand1 = "mv " + DEST_PATH + " " + TEMP_PATH;
                    String result1 = shellManager.executeCommand(moveCommand1);
                    Log.d(TAG, "Move to storage result: " + result1);
                    
                    // Verify the move was successful
                    File tempFile = new File(TEMP_PATH);
                    if (!tempFile.exists()) {
                        throw new RuntimeException("Failed to move update file to temporary location");
                    }
                    
                    // Step 2: Change permissions
                    Log.i(TAG, "Step 2: Setting file permissions (644)");
                    mainHandler.post(() -> callback.onProgress(25));
                    
                    String chmodCommand = "chmod 644 " + TEMP_PATH;
                    String result2 = shellManager.executeCommand(chmodCommand);
                    Log.d(TAG, "Chmod result: " + result2);
                    
                    // Step 3: Move back to installation directory
                    Log.i(TAG, "Step 3: Moving update file back to installation directory");
                    mainHandler.post(() -> callback.onProgress(40));
                    
                    String moveCommand2 = "mv " + TEMP_PATH + " " + DEST_PATH;
                    String result3 = shellManager.executeCommand(moveCommand2);
                    Log.d(TAG, "Move back result: " + result3);
                    
                    // Verify the file is back in place
                    updateFile = new File(DEST_PATH);
                    if (!updateFile.exists()) {
                        throw new RuntimeException("Failed to move update file back to installation directory");
                    }
                    
                    Log.i(TAG, "Permission fix completed successfully");
                    mainHandler.post(() -> callback.onProgress(50));
                    
                    // Step 4: Parse the update file
                    Log.d(TAG, "Step 4: Parsing update file");
                    mainHandler.post(() -> callback.onProgress(60));
                    
                    UpdateParser.ParsedUpdate result = UpdateParser.parse(updateFile);
                    
                    if (result == null || !result.isValid()) {
                        throw new RuntimeException("Update verification failed");
                    }
                    
                    Log.i(TAG, "Update parsed successfully: " + result.toString());
                    mainHandler.post(() -> callback.onProgress(70));
                    
                    // Step 5: Apply the update
                    applyUpdate(result, callback);
                    
                } catch (Exception e) {
                    Log.e(TAG, "Update failed", e);
                    mainHandler.post(() -> callback.onError(e.getMessage()));
                }
            }
        }).start();
    }
    
    private void applyUpdate(UpdateParser.ParsedUpdate result, UpdateCallback callback) {
        mainHandler.post(() -> {
            try {
                wakeLock.acquire();
                
                UpdateEngineCallback engineCallback = new UpdateEngineCallback() {
                    @Override
                    public void onStatusUpdate(int status, float percent) {
                        Log.d(TAG, "Update status: " + status + ", progress: " + percent);
                        if (status == UpdateEngine.UpdateStatusConstants.DOWNLOADING) {
                            // Map the remaining 0-100% to 70-100% progress
                            int adjustedProgress = 70 + (int) (percent * 30);
                            mainHandler.post(() -> callback.onProgress(adjustedProgress));
                        }
                    }
                    
                    @Override
                    public void onPayloadApplicationComplete(int errorCode) {
                        Log.i(TAG, "Update complete with error code: " + errorCode);
                        mainHandler.post(() -> {
                            if (errorCode == UpdateEngine.ErrorCodeConstants.SUCCESS) {
                                callback.onSuccess();
                            } else {
                                callback.onError("Update failed with error code: " + errorCode);
                            }
                        });
                        
                        if (wakeLock.isHeld()) {
                            wakeLock.release();
                        }
                    }
                };
                
                updateEngine.bind(engineCallback);
                updateEngine.applyPayload(result.mUrl, result.mOffset, result.mSize, result.mProps);
                
                Log.i(TAG, "Update payload applied");
                
            } catch (Exception e) {
                Log.e(TAG, "Failed to apply update", e);
                callback.onError("Failed to apply update: " + e.getMessage());
                if (wakeLock.isHeld()) {
                    wakeLock.release();
                }
            }
        });
    }
    
    public interface UpdateCallback {
        void onProgress(int progress);
        void onSuccess();
        void onError(String error);
    }
}