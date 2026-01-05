package com.aioapp.otautil;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

public class MyService extends Service {
    private static final String TAG = "MyService";
    private static final String CHANNEL_ID = "OTA_SERVICE_CHANNEL";
    private static final int NOTIFICATION_ID = 1001;
    
    private PreferencesManager preferencesManager;
    private Handler handler;
    private Runnable updateCheckRunnable;

    @Override
    public void onCreate() {
        super.onCreate();
        Log.i(TAG, "=== OTA Service Creation Started ===");
        Log.d(TAG, "Service process ID: " + android.os.Process.myPid());
        Log.d(TAG, "Service thread ID: " + Thread.currentThread().getId());
        try {
            preferencesManager = new PreferencesManager(this);
            handler = new Handler(Looper.getMainLooper());
            createNotificationChannel();
            Log.d(TAG, "Notification channel created successfully");
            setupPeriodicUpdateChecker();
            Log.d(TAG, "Periodic update checker initialized");
            showServiceStartedNotification();
        } catch (Exception e) {
            Log.e(TAG, "Failed to create service components: " + e.getMessage(), e);
        }
        Log.i(TAG, "=== OTA Service Created Successfully ===");
    }
    /**
     * Show a persistent notification when the service starts (e.g., on boot)
     */
    private void showServiceStartedNotification() {
        NotificationManager notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (notificationManager != null) {
            try {
                Intent intent = new Intent(this, MainActivity.class);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    flags |= PendingIntent.FLAG_IMMUTABLE;
                }
                PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, intent, flags);
                Notification.Builder builder;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    builder = new Notification.Builder(this, CHANNEL_ID);
                } else {
                    builder = new Notification.Builder(this);
                }
                builder.setContentTitle("OTA Service Running")
                        .setContentText("The OTA update service is active.")
                        .setSmallIcon(R.drawable.easyftptest)
                        .setContentIntent(pendingIntent)
                        .setOngoing(true);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
                    builder.setPriority(Notification.PRIORITY_LOW);
                }
                startForeground(NOTIFICATION_ID, builder.build());
                Log.i(TAG, "Service started notification displayed (ID: " + NOTIFICATION_ID + ")");
            } catch (Exception e) {
                Log.e(TAG, "Failed to create service started notification: " + e.getMessage(), e);
            }
        } else {
            Log.e(TAG, "NotificationManager is null - cannot show service started notification");
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.i(TAG, "=== OTA Service Start Command ===");
        Log.d(TAG, "Intent: " + (intent != null ? intent.toString() : "null"));
        Log.d(TAG, "Flags: " + flags + ", StartId: " + startId);
        
        try {
            Log.d(TAG, "Starting background update check service");
            
            // Log current settings
            if (preferencesManager != null) {
                preferencesManager.logCurrentSettings();
            }
            
            // Start periodic checking
            startPeriodicUpdateChecks();
            
        } catch (Exception e) {
            Log.e(TAG, "Error in onStartCommand: " + e.getMessage(), e);
        }
        
        Log.d(TAG, "Returning START_STICKY for service restart capability");
        Log.i(TAG, "=== OTA Service Started Successfully ===");
        // Return START_STICKY so the service is restarted if it gets killed
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        // This service doesn't support binding
        return null;
    }

    @Override
    public void onDestroy() {
        Log.i(TAG, "=== OTA Service Destruction Started ===");
        
        try {
            // Stop periodic update checks
            if (handler != null && updateCheckRunnable != null) {
                handler.removeCallbacks(updateCheckRunnable);
                Log.d(TAG, "Periodic update checks stopped");
            }
            
            super.onDestroy();
            Log.d(TAG, "Parent onDestroy() called successfully");
        } catch (Exception e) {
            Log.e(TAG, "Error in onDestroy: " + e.getMessage(), e);
        }
        
        Log.i(TAG, "=== OTA Service Destroyed ===");
    }

    /**
     * Create notification channel for Android O and above
     */
    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            CharSequence name = "OTA Update Channel";
            String description = "Notifications for available OTA updates";
            int importance = NotificationManager.IMPORTANCE_HIGH;
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, name, importance);
            channel.setDescription(description);
            
            NotificationManager notificationManager = getSystemService(NotificationManager.class);
            if (notificationManager != null) {
                notificationManager.createNotificationChannel(channel);
            }
        }
    }





    /**
     * Setup the periodic update checker runnable
     */
    private void setupPeriodicUpdateChecker() {
        updateCheckRunnable = new Runnable() {
            @Override
            public void run() {
                Log.d(TAG, "Periodic update check triggered");
                checkForUpdates();
                
                // Schedule next check based on current preferences
                scheduleNextUpdateCheck();
            }
        };
        
        Log.d(TAG, "Periodic update checker runnable created");
    }
    
    /**
     * Start periodic update checks
     */
    private void startPeriodicUpdateChecks() {
        if (handler == null || updateCheckRunnable == null) {
            Log.e(TAG, "Cannot start periodic checks - handler or runnable is null");
            return;
        }
        
        // Remove any existing callbacks
        handler.removeCallbacks(updateCheckRunnable);
        
        // Schedule first check immediately
        Log.i(TAG, "Starting periodic update checks");
        handler.post(updateCheckRunnable);
    }
    
    /**
     * Schedule the next update check based on user preferences
     */
    private void scheduleNextUpdateCheck() {
        if (handler == null || updateCheckRunnable == null || preferencesManager == null) {
            Log.e(TAG, "Cannot schedule next check - components are null");
            return;
        }
        
        long intervalMillis = preferencesManager.getCheckIntervalMillis();
        Log.i(TAG, "Scheduling next update check in " + (intervalMillis / 60000) + " minutes");
        
        handler.postDelayed(updateCheckRunnable, intervalMillis);
    }

    /**
     * Check for updates in background thread
     */
    private void checkForUpdates() {
        Log.i(TAG, "=== Starting Update Check Process ===");
        Log.d(TAG, "Creating background thread for update check...");
        Log.i(TAG, "Current Build ID: " + UpdateChecker.getCurrentBuildId());
        
        new Thread(new Runnable() {
            @Override
            public void run() {
                Log.d(TAG, "Update check thread started (ID: " + Thread.currentThread().getId() + ")");
                long checkStartTime = System.currentTimeMillis();
                
                try {
                    Log.i(TAG, "Initiating API-based update check...");
                    OTAApiClient.UpdateResponse response = UpdateChecker.checkForUpdate(MyService.this);
                    
                    long checkDuration = System.currentTimeMillis() - checkStartTime;
                    Log.i(TAG, "Update check completed in " + checkDuration + "ms");
                    
                    // Update last check time in preferences
                    if (preferencesManager != null) {
                        preferencesManager.setLastCheckTime(System.currentTimeMillis());
                    }
                    
                    if (response != null) {
                        Log.i(TAG, "=== Service Update Check Results ===");
                        Log.i(TAG, "API Status: " + response.status);
                        Log.i(TAG, "Build ID: " + response.buildId);
                        Log.i(TAG, "Package URL: " + response.packageUrl);
                        
                        if (response.isUpdateAvailable()) {
                            Log.i(TAG, "✓ UPDATE AVAILABLE - Preparing user notification");
                            Log.i(TAG, "📦 Download URL will be: " + response.getFullPackageUrl());
                            Log.i(TAG, "🔄 New Build: " + response.buildId);
                            Log.i(TAG, "📝 Patch Notes: " + response.patchNotes);
                            showUpdateAvailableNotification(response);
                        } else if (response.isUpToDate()) {
                            Log.i(TAG, "✅ System is up to date - No update needed");
                            // No notification shown for up-to-date status
                        } else if (response.isError()) {
                            Log.w(TAG, "❌ Server returned error: " + response.message);
                            // No notification shown for errors
                        } else {
                            Log.w(TAG, "⚠️ Unexpected status: " + response.status);
                            // No notification shown for unexpected status
                        }
                        Log.i(TAG, "=================================");
                    } else {
                        Log.e(TAG, "❌ Update check failed - API returned null response");
                        // No notification shown for API failures
                    }
                } catch (Exception e) {
                    long checkDuration = System.currentTimeMillis() - checkStartTime;
                    Log.e(TAG, "Update check failed after " + checkDuration + "ms: " + e.getMessage(), e);
                    Log.e(TAG, "Exception class: " + e.getClass().getName());
                    Log.e(TAG, "Stack trace:", e);
                    // No notification shown for exceptions
                }
                
                Log.d(TAG, "Update check thread completed");
            }
        }).start();
        
        Log.d(TAG, "Background update check thread launched successfully");
    }

    /**
     * Show notification when update is available
     */
    private void showUpdateAvailableNotification(OTAApiClient.UpdateResponse response) {
        Log.i(TAG, "=== Creating Update Available Notification ===");
        Log.i(TAG, "📦 Update Package URL: " + response.getFullPackageUrl());
        Log.i(TAG, "🔄 New Build ID: " + response.buildId);
        Log.i(TAG, "📝 Patch Notes: " + response.patchNotes);
        
        NotificationManager notificationManager = 
            (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        
        if (notificationManager != null) {
            Log.d(TAG, "NotificationManager obtained successfully");
            
            try {
                Intent updateIntent = new Intent(this, UpdateActivity.class);
                updateIntent.putExtra("update_available", true);
                updateIntent.putExtra("download_url", response.getFullPackageUrl());
                updateIntent.putExtra("build_id", response.buildId);
                updateIntent.putExtra("patch_notes", response.patchNotes);
                Log.d(TAG, "Created intent for UpdateActivity with update info");
                Log.d(TAG, "Intent extras - download_url: " + response.getFullPackageUrl());
                Log.d(TAG, "Intent extras - build_id: " + response.buildId);
                
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    flags |= PendingIntent.FLAG_IMMUTABLE;
                }
                PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, updateIntent, flags);
                Log.d(TAG, "PendingIntent created with flags: " + flags);

                Notification.Builder builder;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    builder = new Notification.Builder(this, CHANNEL_ID);
                    Log.d(TAG, "Using notification builder with channel ID: " + CHANNEL_ID);
                } else {
                    builder = new Notification.Builder(this);
                    Log.d(TAG, "Using legacy notification builder (pre-O)");
                }

                builder.setContentTitle("Update Available!")
                        .setContentText("New OTA update is available. Tap to install.")
                        .setSmallIcon(R.drawable.easyftptest)
                        .setContentIntent(pendingIntent)
                        .setAutoCancel(true);
                        
                Log.d(TAG, "Notification content configured");

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
                    builder.setPriority(Notification.PRIORITY_HIGH);
                    Log.d(TAG, "Set notification priority to HIGH");
                }

                int notificationId = NOTIFICATION_ID + 2;
                notificationManager.notify(notificationId, builder.build());
                Log.i(TAG, "✓ Update available notification displayed (ID: " + notificationId + ")");
                
            } catch (Exception e) {
                Log.e(TAG, "Failed to create update available notification: " + e.getMessage(), e);
            }
        } else {
            Log.e(TAG, "NotificationManager is null - cannot show update notification");
        }
    }




}