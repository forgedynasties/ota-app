package com.aioapp.otautil;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.CountDownLatch;

public class UpdateService extends Service {
    private volatile boolean updateInProgress = false;
    private static final String TAG = "OTAService";
    private static final String CHANNEL_ID = "OTA_SERVICE_CHANNEL";
    private static final int FOREGROUND_NOTIFICATION_ID = 1001;
    private static final int UPDATE_NOTIFICATION_ID = 1002;

    public static final String ACTION_START_UPDATE = "com.aioapp.otautil.START_UPDATE";
    public static final String ACTION_COPY_UPDATE = "com.aioapp.otautil.COPY_UPDATE";

    private static final String update_path = "/data/ota_package/update.zip";
    private static final String update_dir = "/data/ota_package/";

    public static final String EXTRA_PAYLOAD_PATH = "EXTRA_PAYLOAD_PATH";
    public static final String EXTRA_OFFSET = "EXTRA_OFFSET";
    public static final String EXTRA_SIZE = "EXTRA_SIZE";
    public static final String EXTRA_HEADERS = "EXTRA_HEADERS";

    private Handler mainHandler;
    private UpdateManager updateManager;
    private final IBinder binder = new LocalBinder();

    public static final String ACTION_REBOOT_DEVICE = "com.aioapp.otautil.REBOOT_DEVICE";
    public static final String EXTRA_REBOOT_REASON = "EXTRA_REBOOT_REASON";


    @Override
    public void onCreate() {
        super.onCreate();
        Log.i(TAG, "=== OTA Service Creating ===");
        mainHandler = new Handler(Looper.getMainLooper());
        updateManager = new UpdateManager(this, mainHandler);
        createNotificationChannel();
        showForegroundNotification();
        Log.i(TAG, "=== OTA Service Created ===");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.i(TAG, "=== OTA Service StartCommand ===");
        if (intent == null) return START_STICKY;

        String action = intent.getAction();
        Log.i(TAG, "Intent action: " + action);

        if (ACTION_START_UPDATE.equals(action)) {
            if (updateInProgress) {
                Log.w(TAG, "Update already in progress, ignoring new update intent");
                showUpdateNotification("Update In Progress", "An update is already running. Please wait.");
                return START_STICKY;
            }
            updateInProgress = true;
            Log.i(TAG, "✓ Update action received - starting OTA update");

            String payloadPath = intent.getStringExtra(EXTRA_PAYLOAD_PATH);
            long offset = intent.getLongExtra(EXTRA_OFFSET, 0);
            long size = intent.getLongExtra(EXTRA_SIZE, 0);
            String[] headers = intent.getStringArrayExtra(EXTRA_HEADERS);

            new Thread(() -> {
                CountDownLatch latch = new CountDownLatch(1);
                updateManager.setUpdateStateListener((code) -> {
                    updateInProgress = false;
                    if (code == android.os.UpdateEngine.ErrorCodeConstants.SUCCESS) {
                        mainHandler.post(() -> showUpdateNotification("Update Finished", "Update completed."));
                    } else {
                        mainHandler.post(() -> showUpdateNotification("Update Failed", "Error code: " + code));
                    }
                    latch.countDown();
                });

                updateManager.startUpdate(payloadPath, offset, size, headers);

                try {
                    latch.await();
                } catch (InterruptedException e) {
                    Log.e(TAG, "Update interrupted", e);
                    updateInProgress = false;
                    mainHandler.post(() -> showUpdateNotification("Update Interrupted", e.getMessage()));
                }
            }).start();

        } else if (ACTION_COPY_UPDATE.equals(action)) {
            String srcPath = intent.getStringExtra("SRC_PATH");
            if (srcPath == null) {
                Log.e(TAG, "No source path provided for move");
                showUpdateNotification("Move Failed", "No source path provided");
            } else {
                copyFileToUpdateDir(srcPath);
            }
        }else {
            Log.w(TAG, "⚠ Unknown action or intent is null");
        }

        return START_STICKY;
    }

private void copyFileToUpdateDir(String srcPath) {
    File srcFile = new File(srcPath);
    File destDir = new File(update_dir);
    File destFile = new File(update_path);
    try {
        if (!destDir.exists()) destDir.mkdirs();

        // Copy file manually
        try (InputStream in = new FileInputStream(srcFile);
             OutputStream out = new FileOutputStream(destFile)) {
            byte[] buffer = new byte[4096];
            int bytesRead;
            while ((bytesRead = in.read(buffer)) != -1) {
                out.write(buffer, 0, bytesRead);
            }
        }

        // Set chmod 644 on the copied file
        try {
            Process chmodProc = Runtime.getRuntime().exec(new String[]{"chmod", "644", destFile.getAbsolutePath()});
            int result = chmodProc.waitFor();
            if (result != 0) {
                Log.w(TAG, "chmod 644 failed for " + destFile.getAbsolutePath());
            } else {
                Log.i(TAG, "chmod 644 applied to " + destFile.getAbsolutePath());
            }
        } catch (Exception ce) {
            Log.w(TAG, "Exception during chmod 644", ce);
        }

        showUpdateNotification("Move Success", "File copied to update.zip");
        Log.i(TAG, "File copied from " + srcPath + " to " + update_path);

    } catch (Exception e) {
        Log.e(TAG, "Failed to copy file", e);
        showUpdateNotification("Move Failed", e.getMessage());
    }
}


    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onDestroy() {
        Log.i(TAG, "=== OTA Service Destroying ===");
        super.onDestroy();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "OTA Update Service",
                    NotificationManager.IMPORTANCE_LOW
            );
            NotificationManager notificationManager = getSystemService(NotificationManager.class);
            if (notificationManager != null) notificationManager.createNotificationChannel(channel);
        }
    }

    private void showForegroundNotification() {
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        Notification notification = builder
                .setContentTitle("OTA Update Service")
                .setContentText("Service running and ready for updates")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setOngoing(true)
                .build();

        startForeground(FOREGROUND_NOTIFICATION_ID, notification);
    }

    private void showUpdateNotification(String title, String message) {
        NotificationManager notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (notificationManager == null) return;

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        notificationManager.notify(UPDATE_NOTIFICATION_ID,
                builder.setContentTitle(title)
                        .setContentText(message)
                        .setSmallIcon(android.R.drawable.ic_dialog_info)
                        .build());
    }

    public class LocalBinder extends Binder {
        public UpdateService getService() {
            return UpdateService.this;
        }
    }

    // Optional service binding methods
    public void startUpdate(String payloadPath, long offset, long size, String[] headers) {
        updateManager.startUpdate(payloadPath, offset, size, headers);
    }

    public void startUpdate() {
        updateManager.startUpdate(null, 0, 0, null);
    }

    public void rebootDevice(String reason) {
        updateManager.rebootDevice(reason);
    }

    public void rebootDevice() {
        updateManager.rebootDevice();
    }
}
