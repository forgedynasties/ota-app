package com.aioapp.otautil;

import android.app.*;
import android.content.*;
import android.os.*;
import android.util.Log;
import java.io.File;
import java.util.concurrent.CountDownLatch;

public class UpdateService extends Service {
    private static final String TAG = "OTAService";
    private static final String DISCOVERY_URL = "https://ota-update-packages.s3.us-west-2.amazonaws.com/ota_config.json";
    
    // Actions
    public static final String ACTION_POLL_DEVICE = "com.aioapp.otautil.POLL_DEVICE";
    public static final String ACTION_CHECK_UPDATE = "com.aioapp.otautil.CHECK_UPDATE";
    public static final String ACTION_REBOOT_DEVICE = "com.aioapp.otautil.REBOOT_DEVICE";
    public static final String EXTRA_REBOOT_REASON = "EXTRA_REBOOT_REASON";

    // Notification Constants
    private static final String CHANNEL_ID = "OTA_SERVICE_CHANNEL";
    private static final int FOREGROUND_NOTIFICATION_ID = 1001;
    private static final int UPDATE_NOTIFICATION_ID = 1002;

    private final IBinder binder = new LocalBinder();
    private Handler mainHandler;
    private UpdateManager updateManager;
    private OtaApiService apiService;
    private PowerManager.WakeLock wakeLock;
    private volatile boolean updateInProgress = false;

    @Override
    public void onCreate() {
        super.onCreate();
        Log.i(TAG, "Initializing Automated OTA Service...");
        mainHandler = new Handler(Looper.getMainLooper());
        updateManager = new UpdateManager(this, mainHandler);
        apiService = new OtaApiService();
        
        createNotificationChannel();
        showForegroundNotification();
        
        // Start the automated background lifecycle (Discovery -> Poll)
        startAutomatedLifecycle();
    }

    private void startAutomatedLifecycle() {
        new Thread(() -> {
            // 1. Fetch dynamic config (IP, Port, Poll Interval)
            apiService.loadRemoteConfig(DISCOVERY_URL);
            // 2. Schedule and run first check immediately
            mainHandler.post(pollRunnable);
        }).start();
    }

    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            if (!updateInProgress) {
                performPoll();
                checkAndTriggerUpdate();
            }
            // Re-queue based on interval fetched from JSON config
            mainHandler.postDelayed(this, apiService.getPollInterval());
        }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_REBOOT_DEVICE.equals(intent.getAction())) {
            String reason = intent.getStringExtra(EXTRA_REBOOT_REASON);
            updateManager.rebootDevice(reason != null ? reason : "recovery");
        }
        return START_STICKY;
    }

    private void checkAndTriggerUpdate() {
        if (updateInProgress) return;

        new Thread(() -> {
            try {
                // Prevent CPU from sleeping during discovery and download
                acquireWakeLock(30 * 60 * 1000L); // 30 min timeout

                String serial = Build.getSerial(); 
                String buildId = Build.DISPLAY;

                OtaApiService.UpdateData update = apiService.checkUpdateSync(serial, buildId);

                if (update != null && update.updateAvailable && update.url != null) {
                    Log.i(TAG, "Update available! Starting download: " + update.url);
                    
                    File targetFile = new File("/data/ota_package/update.zip");
                    if (targetFile.getParentFile() != null && !targetFile.getParentFile().exists()) {
                        targetFile.getParentFile().mkdirs();
                    }

                    mainHandler.post(() -> showUpdateNotification("OTA", "Downloading system update..."));
                    
                    // Resume-capable download
                    apiService.downloadFile(update.url, targetFile);

                    // Set permissions for UpdateEngine
                    Runtime.getRuntime().exec("chmod 644 " + targetFile.getAbsolutePath()).waitFor();

                    // Parse ZIP for payload metadata
                    ZipFileParser.OtaUpdateInfo info = ZipFileParser.parse(targetFile.getAbsolutePath());
                    if (info != null) {
                        runUpdateThread(info.payloadPath, info.offset, info.size, info.headers);
                    } else {
                        Log.e(TAG, "Failed to parse OTA zip.");
                        releaseWakeLock();
                    }
                } else {
                    Log.d(TAG, "No update available.");
                    releaseWakeLock();
                }
            } catch (Exception e) {
                Log.e(TAG, "Update check failed: " + e.getMessage());
                updateInProgress = false; 
                releaseWakeLock();
            }
        }).start();
    }

    private void runUpdateThread(String path, long offset, long size, String[] headers) {
        updateInProgress = true;
        new Thread(() -> {
            CountDownLatch latch = new CountDownLatch(1);
            updateManager.setUpdateStateListener((code) -> {
                updateInProgress = false;
                if (code == android.os.UpdateEngine.ErrorCodeConstants.SUCCESS) {
                    mainHandler.post(() -> showUpdateNotification("Success", "Applying update, rebooting..."));
                    SystemClock.sleep(3000);
                    updateManager.rebootDevice("recovery");
                } else {
                    mainHandler.post(() -> showUpdateNotification("Update Failed", "Error Code: " + code));
                    releaseWakeLock(); // Release lock on failure
                }
                latch.countDown();
            });

            Log.i(TAG, "Handing off to UpdateEngine...");
            updateManager.startUpdate(path, offset, size, headers);
            
            try { 
                latch.await(); 
            } catch (InterruptedException e) {
                updateInProgress = false;
                releaseWakeLock();
            }
        }).start();
    }

    private void performPoll() {
        new Thread(() -> {
            try {
                apiService.pollDevice(Build.getSerial(), Build.DISPLAY);
            } catch (Exception e) {
                Log.e(TAG, "Heartbeat poll failed: " + e.getMessage());
            }
        }).start();
    }

    private void acquireWakeLock(long timeout) {
        if (wakeLock == null) {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OTAUploader:WorkLock");
        }
        if (!wakeLock.isHeld()) {
            wakeLock.acquire(timeout);
            Log.d(TAG, "WakeLock acquired.");
        }
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
            Log.d(TAG, "WakeLock released.");
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "OTA Service", NotificationManager.IMPORTANCE_LOW);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    private void showForegroundNotification() {
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? 
                new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        
        startForeground(FOREGROUND_NOTIFICATION_ID, builder
                .setContentTitle("OTA Service Active")
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setOngoing(true)
                .build());
    }

    private void showUpdateNotification(String title, String msg) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? 
                new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        
        nm.notify(UPDATE_NOTIFICATION_ID, builder
                .setContentTitle(title)
                .setContentText(msg)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .build());
    }

    @Override
    public void onDestroy() {
        releaseWakeLock();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return binder; }
    public class LocalBinder extends Binder { public UpdateService getService() { return UpdateService.this; } }
}