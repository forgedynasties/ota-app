package com.aioapp.otautil;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.ResultReceiver;
import android.util.Log;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class DownloadService extends Service {
    private static final String TAG = "DownloadService";
    private static final String CHANNEL_ID = "DOWNLOAD_SERVICE_CHANNEL";
    private static final int FOREGROUND_NOTIFICATION_ID = 2001;
    private static final String OTA_PACKAGE_DIR = "/data/ota_package";
    private static final String OTA_PACKAGE_PATH = OTA_PACKAGE_DIR + "/update.zip";

    public static final String ACTION_START_DOWNLOAD = "com.aioapp.otautil.START_DOWNLOAD";
    public static final String EXTRA_URL = "EXTRA_URL";
    public static final String EXTRA_RESULT_RECEIVER = "EXTRA_RESULT_RECEIVER";

    public static final int RESULT_SUCCESS = 1;
    public static final int RESULT_FAILURE = 0;
    public static final String RESULT_MESSAGE = "RESULT_MESSAGE";

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_START_DOWNLOAD.equals(intent.getAction())) {
            String urlString = intent.getStringExtra(EXTRA_URL);
            ResultReceiver receiver = intent.getParcelableExtra(EXTRA_RESULT_RECEIVER);

            if (urlString == null) {
                Log.e(TAG, "No URL provided");
                stopSelf();
                return START_NOT_STICKY;
            }

            startForeground(FOREGROUND_NOTIFICATION_ID, createNotification("OTA Download", "Waiting to start download..."));

            new Thread(() -> {
                Log.i(TAG, "Waiting for lock to start download...");
                ServiceSyncManager.getInstance().getLock().lock();
                try {
                    Log.i(TAG, "Lock acquired. Starting download.");
                    updateNotification("OTA Download", "Downloading update package...");
                    boolean success = downloadFile(urlString);
                    
                    if (receiver != null) {
                        Bundle resultData = new Bundle();
                        resultData.putString(RESULT_MESSAGE, success ? "Download complete" : "Download failed");
                        receiver.send(success ? RESULT_SUCCESS : RESULT_FAILURE, resultData);
                    }
                } finally {
                    ServiceSyncManager.getInstance().getLock().unlock();
                    Log.i(TAG, "Download finished, lock released.");
                    stopForeground(true);
                    stopSelf();
                }
            }).start();
        }
        return START_NOT_STICKY;
    }

    private boolean downloadFile(String urlString) {
        HttpURLConnection connection = null;
        InputStream input = null;
        OutputStream output = null;
        try {
            URL url = new URL(urlString);
            connection = (HttpURLConnection) url.openConnection();
            connection.connect();

            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                Log.e(TAG, "Server returned HTTP " + connection.getResponseCode() + " " + connection.getResponseMessage());
                return false;
            }

            File dir = new File(OTA_PACKAGE_DIR);
            if (!dir.exists()) {
                dir.mkdirs();
            }
            
            File file = new File(OTA_PACKAGE_PATH);
            if (file.exists()) {
                file.delete();
            }

            input = new BufferedInputStream(url.openStream());
            output = new FileOutputStream(file);

            byte[] data = new byte[4096];
            int count;
            while ((count = input.read(data)) != -1) {
                output.write(data, 0, count);
            }

            output.flush();
            Log.i(TAG, "File downloaded to " + OTA_PACKAGE_PATH);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Download error: " + e.getMessage(), e);
            return false;
        } finally {
            try {
                if (output != null) output.close();
                if (input != null) input.close();
            } catch (Exception ignored) { }
            if (connection != null) connection.disconnect();
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "OTA Download Service",
                NotificationManager.IMPORTANCE_LOW
            );
            NotificationManager notificationManager = getSystemService(NotificationManager.class);
            if (notificationManager != null) {
                notificationManager.createNotificationChannel(channel);
            }
        }
    }

    private Notification createNotification(String title, String message) {
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }
        
        return builder
            .setContentTitle(title)
            .setContentText(message)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .build();
    }
    
    private void updateNotification(String title, String message) {
        NotificationManager notificationManager = getSystemService(NotificationManager.class);
        if (notificationManager != null) {
            notificationManager.notify(FOREGROUND_NOTIFICATION_ID, createNotification(title, message));
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}