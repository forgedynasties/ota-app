package com.aioapp.otautil;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import android.util.Log;
import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;

/**
 * Optimized for Android 15 (SDK 35).
 * Handles automated OTA lifecycle including discovery, polling, and UpdateEngine hand-off.
 * Now includes user-interactive reboot prompting.
 */
public class UpdateService extends Service {
    private static final String TAG = "OTAService";
    private static final String DISCOVERY_URL = "https://ota-update-packages.s3.us-west-2.amazonaws.com/ota_config.json";
    
    public static final String ACTION_REBOOT_DEVICE = "com.aioapp.otautil.REBOOT_DEVICE";
    public static final String ACTION_START_AUTO_CHECK = "com.aioapp.otautil.START_AUTO_CHECK";
    public static final String ACTION_SHOW_PROMPT = "com.aioapp.otautil.SHOW_REBOOT_PROMPT";

    private static final String CHANNEL_ID = "OTA_SYSTEM_UPDATE";
    private static final int FOREGROUND_NOTIFICATION_ID = 1001;

    private final IBinder binder = new LocalBinder();
    private Handler mainHandler;
    private UpdateManager updateManager;
    private OtaApiService apiService;
    private PowerManager.WakeLock wakeLock;
    private ConnectivityManager connectivityManager;
    
    private volatile boolean updateInProgress = false;
    private boolean configLoaded = false;

    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(Network network) {
            Log.i(TAG, "Network available. Syncing...");
            if (!configLoaded) startAutomatedLifecycle();
            else {
                mainHandler.removeCallbacks(pollRunnable);
                mainHandler.post(pollRunnable);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        mainHandler = new Handler(Looper.getMainLooper());
        updateManager = new UpdateManager(this, mainHandler);
        apiService = new OtaApiService();
        connectivityManager = getSystemService(ConnectivityManager.class);
        
        createNotificationChannel();
        
        // SDK 35: Start foreground immediately with dataSync type
        startForeground(FOREGROUND_NOTIFICATION_ID, buildNotification("Monitoring system status", -1));
        
        registerNetworkWatcher();
    }

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "System Update", NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    private void registerNetworkWatcher() {
        NetworkRequest request = new NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                .build();
        connectivityManager.registerNetworkCallback(request, networkCallback);
    }

    private void startAutomatedLifecycle() {
        // Using a standard thread for compatibility; can be swapped for Virtual Threads if on specific JVMs
        new Thread(() -> {
            try {
                apiService.loadRemoteConfig(DISCOVERY_URL);
                configLoaded = true;
                mainHandler.post(pollRunnable);
            } catch (Exception e) {
                Log.e(TAG, "Config load failed: " + e.getMessage());
                mainHandler.postDelayed(this::startAutomatedLifecycle, 60000);
            }
        }).start();
    }

    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            if (!updateInProgress) {
                new Thread(() -> {
                    if (isNetworkAvailable()) {
                        apiService.loadRemoteConfig(DISCOVERY_URL);
                        performPoll();
                        checkAndTriggerUpdate();
                    }
                    mainHandler.postDelayed(pollRunnable, apiService.getPollInterval());
                }).start();
            } else {
                mainHandler.postDelayed(pollRunnable, 60000);
            }
        }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = (intent != null) ? intent.getAction() : "RESTART";
        Log.d(TAG, "Service onStartCommand: " + action);
        
        if (ACTION_REBOOT_DEVICE.equals(action)) {
            updateManager.rebootDevice(null);
        } else if (ACTION_SHOW_PROMPT.equals(action)) {
            launchRebootActivity();
        } else if (ACTION_START_AUTO_CHECK.equals(action) && isNetworkAvailable() && !configLoaded) {
            startAutomatedLifecycle();
        }

        return START_STICKY;
    }

    /**
     * Triggers the UI Activity to show the reboot dialog.
     * Uses Android 15 compliant Background Activity Start settings.
     */
    private void launchRebootActivity() {
        Intent intent = new Intent(this, RebootPromptActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        
        ActivityOptions options = ActivityOptions.makeBasic();
        // Required for Android 15 background launches
        options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
        
        try {
            startActivity(intent, options.toBundle());
        } catch (Exception e) {
            Log.e(TAG, "Failed to launch reboot activity: " + e.getMessage());
        }
    }

    private void checkAndTriggerUpdate() {
        if (updateInProgress) return;

        // 1. Prevent re-downloading if we are already sitting on a completed update
        // Status 6 = UPDATED_NEED_REBOOT
        if (updateManager.getCurrentStatus() == 6) {
            Log.i(TAG, "Device already has an update applied and is pending reboot. Skipping download.");
            mainHandler.post(() -> {
                updateStatus("Installation complete. Rebooting now...", -1);
                updateManager.rebootDevice();
            });
            return;
        }

        new Thread(() -> {
            File tempFile = new File(getCacheDir(), "update_temp.zip");
            boolean successHandover = false;

            try {
                updateInProgress = true;
                acquireWakeLock(7200000L); // 2 hours for download + install

                // Fetch update info from your FastAPI server
                OtaApiService.UpdateData update = apiService.checkUpdateSync(Build.getSerial(), getBuildId());

                if (update != null && update.updateAvailable && update.url != null) {
                    Log.i(TAG, "Update available: " + update.url);
                    mainHandler.post(() -> updateStatus("Downloading update...", 0));
                    
                    // Download the ZIP
                    apiService.downloadFile(update.url, tempFile);
                    
                    // Move to /data/ota_package and set permissions
                    finalizeOtaFile(tempFile);

                    File finalOtaFile = new File("/data/ota_package/update.zip");
                    if (!finalOtaFile.exists()) throw new IOException("OTA file missing after move");

                    successHandover = true; 
                    
                    // Hand off to the UpdateEngine thread
                    runUpdateThread("file://" + finalOtaFile.getAbsolutePath(),
                                update.payloadOffset, update.payloadSize, update.payloadHeaders);
                } else {
                    Log.i(TAG, "No update available or device up to date.");
                    updateInProgress = false;
                    mainHandler.post(() -> updateStatus("System is up to date", -1));
                }
            } catch (Exception e) {
                Log.e(TAG, "OTA Error during check/download: " + e.getMessage());
                updateInProgress = false;
                mainHandler.post(() -> updateStatus("Update failed", -1));
            } finally {
                // Only release wake lock if we aren't handing off to the install thread
                if (!successHandover) releaseWakeLock();
            }
        }).start();
    }

    private void runUpdateThread(String path, long offset, long size, String[] headers) {
        new Thread(() -> {
            CountDownLatch latch = new CountDownLatch(1);
            
            updateManager.setUpdateStateListener(new UpdateManager.UpdateStateListener() {
                @Override
                public void onStatusUpdate(int status, float percent) {
                    int progress = Math.round(percent * 100);
                    updateStatus("Installing system update...", progress);
                }

                @Override
                public void onUpdateComplete(int code) {
                    updateInProgress = false;
                    if (code == android.os.UpdateEngine.ErrorCodeConstants.SUCCESS) {
                        Log.i(TAG, "UpdateEngine SUCCESS. Triggering immediate reboot.");
                        mainHandler.post(() -> {
                            updateStatus("Update installed. Restarting...", -1);
                            // Force immediate reboot to switch slots
                            updateManager.rebootDevice(); 
                        });
                    } else {
                        Log.e(TAG, "UpdateEngine failed with code: " + code);
                        mainHandler.post(() -> updateStatus("Install error: " + code, -1));
                        releaseWakeLock();
                    }
                    latch.countDown();
                }
            });

            try {
                updateManager.startUpdate(path, offset, size, headers);
            } catch (Exception e) {
                Log.e(TAG, "Failed to start UpdateEngine: " + e.getMessage());
                updateInProgress = false;
                releaseWakeLock();
                latch.countDown();
            }
            
            try { 
                latch.await(); 
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }).start();
    }

    private Notification buildNotification(String text, int progress) {
        Notification.Builder builder = new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("System Update")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_SERVICE);

        if (progress >= 0) builder.setProgress(100, progress, false);
        return builder.build();
    }

    private void updateStatus(String text, int progress) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.notify(FOREGROUND_NOTIFICATION_ID, buildNotification(text, progress));
        }
    }

    private void performPoll() {
        try {
            apiService.pollDevice(Build.getSerial(), getBuildId());
        } catch (Exception e) {
            Log.e(TAG, "Heartbeat failed");
        }
    }

    private boolean isNetworkAvailable() {
        Network active = connectivityManager.getActiveNetwork();
        NetworkCapabilities caps = connectivityManager.getNetworkCapabilities(active);
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    private void acquireWakeLock(long timeout) {
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OTA:WorkLock");
        }
        if (!wakeLock.isHeld()) wakeLock.acquire(timeout);
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
    }

    private String getBuildId() {
        return SystemPropertiesProxy.get("ro.build.id", Build.ID);
    }

    public void finalizeOtaFile(File downloadedFile) {
        try {
            executeCommand("mkdir -p /data/ota_package");
            executeCommand("mv " + downloadedFile.getAbsolutePath() + " /data/ota_package/update.zip");
            executeCommand("chmod 644 /data/ota_package/update.zip");
            executeCommand("chown system:cache /data/ota_package/update.zip");
        } catch (Exception e) {
            Log.e(TAG, "Finalize failed: " + e.getMessage());
        }
    }

    private void executeCommand(String command) throws Exception {
        Runtime.getRuntime().exec(new String[]{"sh", "-c", command}).waitFor();
    }

    @Override
    public void onDestroy() {
        connectivityManager.unregisterNetworkCallback(networkCallback);
        releaseWakeLock();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return binder; }
    public class LocalBinder extends Binder { public UpdateService getService() { return UpdateService.this; } }
}