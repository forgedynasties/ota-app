package com.aioapp.otautil;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import android.util.Log;
import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.io.IOException;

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
    private ConnectivityManager connectivityManager;
    private volatile boolean updateInProgress = false;
    private boolean configLoaded = false;

    // The Network Callback listener
    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(Network network) {
            Log.i(TAG, "Network connection detected. Initializing OTA lifecycle...");
            if (!configLoaded) {
                startAutomatedLifecycle();
            } else {
                // If already loaded, just trigger an immediate poll
                mainHandler.removeCallbacks(pollRunnable);
                mainHandler.post(pollRunnable);
            }
        }

        @Override
        public void onLost(Network network) {
            Log.w(TAG, "Network connection lost.");
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        Log.i(TAG, "Initializing Automated OTA Service...");
        mainHandler = new Handler(Looper.getMainLooper());
        updateManager = new UpdateManager(this, mainHandler);
        apiService = new OtaApiService();
        connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        
        createNotificationChannel();
        showForegroundNotification();
        
        // Register the "Pro" method: Listen for internet availability
        registerNetworkWatcher();
    }

    private void registerNetworkWatcher() {
        NetworkRequest request = new NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                .build();
        connectivityManager.registerNetworkCallback(request, networkCallback);
    }

    private void startAutomatedLifecycle() {
        new Thread(() -> {
            try {
                Log.d(TAG, "Fetching remote config from S3...");
                apiService.loadRemoteConfig(DISCOVERY_URL);
                configLoaded = true;
                // Schedule and run first check immediately
                mainHandler.post(pollRunnable);
            } catch (Exception e) {
                Log.e(TAG, "Failed to load discovery config: " + e.getMessage());
                // Retry config load in 1 minute if it failed
                mainHandler.postDelayed(this::startAutomatedLifecycle, 60000);
            }
        }).start();
    }

    private final Runnable pollRunnable = new Runnable() {
            @Override
            public void run() {
                // Re-sync config from S3 on every poll to pick up server IP changes
                new Thread(() -> {
                    if (!updateInProgress && isNetworkAvailable()) {
                        Log.d(TAG, "Syncing remote config before poll...");
                        apiService.loadRemoteConfig(DISCOVERY_URL);
                        
                        performPoll();
                        checkAndTriggerUpdate();
                    }
                    
                    // Use the potentially updated interval from the new config
                    mainHandler.postDelayed(pollRunnable, apiService.getPollInterval());
                }).start();
            }
        };

    @Override
        public int onStartCommand(Intent intent, int flags, int startId) {
            // Log what we received
            String action = (intent != null) ? intent.getAction() : "SERVICE_RESTARTED_BY_SYSTEM";
            Log.i(TAG, "=== OTA Service StartCommand === Action: " + action);

            // If intent is null (system restart) or specifically our boot start, 
            // check if network is already up so we don't wait for a callback that may never come.
            if (intent == null || action == null || action.equals("com.aioapp.otautil.START_AUTO_CHECK")) {
                if (isNetworkAvailable() && !configLoaded) {
                    Log.i(TAG, "Network already available. Manually triggering lifecycle.");
                    startAutomatedLifecycle();
                }
            } else if (ACTION_REBOOT_DEVICE.equals(action)) {
                String reason = intent.getStringExtra(EXTRA_REBOOT_REASON);
                updateManager.rebootDevice(reason != null ? reason : "recovery");
            }

            return START_STICKY;
        }

private void checkAndTriggerUpdate() {
    if (updateInProgress) {
        Log.d(TAG, "Update check skipped: update already in progress.");
        return;
    }

    new Thread(() -> {
        try {
            acquireWakeLock(60 * 60 * 1000L);

            String serial = Build.getSerial(); 
            String buildId = getBuildId();

            OtaApiService.UpdateData update = apiService.checkUpdateSync(serial, buildId);

            if (update != null && update.updateAvailable && update.url != null) {
                // CRITICAL FIX: Lock the service here before the download starts
                updateInProgress = true; 
                Log.i(TAG, "Update found. Locking service and starting download: " + update.url);
                
                File tempFile = new File(getCacheDir(), "update_temp.zip");
                mainHandler.post(() -> showUpdateNotification("System Update", "Downloading..."));
                
                // This call is synchronous and takes time
                apiService.downloadFile(update.url, tempFile);

                finalizeOtaFile(tempFile);

                File finalOtaFile = new File("/data/ota_package/update.zip");
                if (!finalOtaFile.exists()) {
                    throw new IOException("Final OTA file missing after move operation");
                }

                ZipFileParser.OtaUpdateInfo info = ZipFileParser.parse(finalOtaFile.getAbsolutePath());
                if (info != null) {
                    // runUpdateThread will eventually set updateInProgress back to false
                    runUpdateThread(info.payloadPath, info.offset, info.size, info.headers);
                } else {
                    Log.e(TAG, "Failed to parse OTA zip.");
                    updateInProgress = false; // Unlock if parsing fails
                    releaseWakeLock();
                }
            } else {
                Log.d(TAG, "Device is up to date.");
                // Ensure flag remains false (already false, but for clarity)
                updateInProgress = false; 
                releaseWakeLock();
            }
        } catch (Exception e) {
            Log.e(TAG, "Update cycle error: " + e.getMessage());
            updateInProgress = false; // CRITICAL: Unlock so it can retry later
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
                    mainHandler.post(() -> showUpdateNotification("Apply Complete", "Rebooting to finish update..."));
                    SystemClock.sleep(3000);
                    updateManager.rebootDevice("recovery");
                } else {
                    mainHandler.post(() -> showUpdateNotification("Update Failed", "Code: " + code));
                    releaseWakeLock();
                }
                latch.countDown();
            });

            Log.i(TAG, "Handing off to UpdateEngine...");
            updateManager.startUpdate(path, offset, size, headers);
            
            try { latch.await(); } catch (InterruptedException ignored) {}
        }).start();
    }

    private void performPoll() {
            try {
                // Build.getSerial() requires READ_PRIVILEGED_PHONE_STATE or being a system app
                String serial = Build.getSerial();
                String buildId = getBuildId(); // Calls your reflection method below
                
                Log.d(TAG, "Sending heartbeat for " + serial + " (" + buildId + ")");
                apiService.pollDevice(serial, buildId);
            } catch (Exception e) {
                Log.e(TAG, "Heartbeat failed: " + e.getMessage());
            }
        }

    private boolean isNetworkAvailable() {
        Network activeNetwork = connectivityManager.getActiveNetwork();
        if (activeNetwork == null) return false;
        NetworkCapabilities caps = connectivityManager.getNetworkCapabilities(activeNetwork);
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    private void acquireWakeLock(long timeout) {
        if (wakeLock == null) {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OTAUploader:WorkLock");
        }
        if (!wakeLock.isHeld()) wakeLock.acquire(timeout);
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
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
                .setContentTitle("Automated OTA Active")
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

    private String getBuildId() {
        try {
            Class<?> systemProperties = Class.forName("android.os.SystemProperties");
            java.lang.reflect.Method get = systemProperties.getMethod("get", String.class);
            return (String) get.invoke(null, "ro.build.id");
        } catch (Exception e) {
            // Fallback if the property can't be read
            return Build.ID; 
        }
    }

    public void finalizeOtaFile(File downloadedFile) {
        try {
            File otaDirectory = new File("/data/ota_package");
            if (!otaDirectory.exists()) {
                // As a system app, you can try to create this
                executeCommand("mkdir -p /data/ota_package");
            }

            // Move the file
            executeCommand("mv " + downloadedFile.getAbsolutePath() + " /data/ota_package/update.zip");
            
            // Fix permissions so UpdateEngine can read it
            executeCommand("chmod 644 /data/ota_package/update.zip");
            executeCommand("chown system:cache /data/ota_package/update.zip");

            Log.d("OTAService", "File moved and permissions set successfully.");
        } catch (Exception e) {
            Log.e("OTAService", "Failed to finalize file: " + e.getMessage());
        }
    }

    private void executeCommand(String command) throws Exception {
        // Use "sh" instead of "su" for system-signed apps
        java.lang.Process process = Runtime.getRuntime().exec(new String[]{"sh", "-c", command});
        process.waitFor();
    }

    @Override
    public void onDestroy() {
        if (connectivityManager != null) connectivityManager.unregisterNetworkCallback(networkCallback);
        releaseWakeLock();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return binder; }
    public class LocalBinder extends Binder { public UpdateService getService() { return UpdateService.this; } }
}