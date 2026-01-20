package com.aioapp.otautil;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

public class UpdateService extends Service {
    private static final String TAG = "OTAService";
    private static final String CHANNEL_ID = "OTA_SERVICE_CHANNEL";
    private static final int FOREGROUND_NOTIFICATION_ID = 1001;
    private static final int UPDATE_NOTIFICATION_ID = 1002;
    private static final String ACTION_START_UPDATE = "com.aioapp.otautil.START_UPDATE";
    
    // Intent extras for update parameters
    public static final String EXTRA_PAYLOAD_PATH = "EXTRA_PAYLOAD_PATH";
    public static final String EXTRA_OFFSET = "EXTRA_OFFSET";
    public static final String EXTRA_SIZE = "EXTRA_SIZE";
    public static final String EXTRA_HEADERS = "EXTRA_HEADERS";
    
    private Handler mainHandler;
    private UpdateManager updateManager;
    private final IBinder binder = new LocalBinder();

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
        Log.i(TAG, "Intent action: " + (intent != null ? intent.getAction() : "null"));
        Log.i(TAG, "Expected action: " + ACTION_START_UPDATE);
        
        if (intent != null && ACTION_START_UPDATE.equals(intent.getAction())) {
            Log.i(TAG, "✓ Update action received - starting OTA update");
            
            // Extract parameters from intent extras
            String payloadPath = intent.getStringExtra(EXTRA_PAYLOAD_PATH);
            long offset = intent.getLongExtra(EXTRA_OFFSET, 0);
            long size = intent.getLongExtra(EXTRA_SIZE, 0);
            String[] headers = intent.getStringArrayExtra(EXTRA_HEADERS);
            
            // Log extracted parameters
            Log.i(TAG, "Payload path: " + (payloadPath != null ? payloadPath : "null (using default)"));
            Log.i(TAG, "Offset: " + offset);
            Log.i(TAG, "Size: " + size);
            Log.i(TAG, "Headers count: " + (headers != null ? headers.length : 0));
            if (headers != null && headers.length > 0) {
                for (int i = 0; i < headers.length; i++) {
                    Log.i(TAG, "  Header[" + i + "]: " + headers[i]);
                }
            }
            
            showUpdateNotification("Starting Update", "Installing OTA update");
            startUpdate(payloadPath, offset, size, headers);
        } else {
            Log.w(TAG, "⚠ Action mismatch or intent is null");
        }
        
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        Log.i(TAG, "Service bound");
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
            if (notificationManager != null) {
                notificationManager.createNotificationChannel(channel);
            }
        }
    }
    
    private void showForegroundNotification() {
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }
        
        Notification notification = builder
            .setContentTitle("OTA Update Service")
            .setContentText("Service is running and ready for updates")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setOngoing(true)
            .build();
        
        startForeground(FOREGROUND_NOTIFICATION_ID, notification);
        Log.i(TAG, "Foreground notification shown");
    }
    
    private void showUpdateNotification(String title, String message) {
        NotificationManager notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (notificationManager == null) return;
        
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }
        
        Notification notification = builder
            .setContentTitle(title)
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build();
        
        notificationManager.notify(UPDATE_NOTIFICATION_ID, notification);
        Log.i(TAG, "Update notification: " + title);
    }
    
    // Binder for local service binding
    public class LocalBinder extends Binder {
        UpdateService getService() {
            return UpdateService.this;
        }
    }
    
    // Public method for external apps/ADB to start update with optional parameters
    public void startUpdate(String payloadPath, long offset, long size, String[] headers) {
        Log.i(TAG, "startUpdate() called via service binding with parameters");
        showUpdateNotification("Starting Update", "Installing OTA update");
        updateManager.startUpdate(payloadPath, offset, size, headers);
    }
    
    // Backward compatibility: overload without parameters
    public void startUpdate() {
        Log.i(TAG, "startUpdate() called via service binding (no parameters)");
        showUpdateNotification("Starting Update", "Installing OTA update from /data/ota_package/update.zip");
        updateManager.startUpdate(null, 0, 0, null);
    }
    
    // Public method for external apps/ADB to reboot device
    public void rebootDevice(String reason) {
        Log.i(TAG, "rebootDevice() called via service binding with reason: " + reason);
        updateManager.rebootDevice(reason);
    }
    
    // Reboot with default reason
    public void rebootDevice() {
        Log.i(TAG, "rebootDevice() called via service binding");
        updateManager.rebootDevice();
    }
}