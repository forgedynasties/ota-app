package com.aioapp.otautil;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

public class UpdateActivity extends Activity {
    private static final String TAG = "UpdateActivity";
    private static final String FALLBACK_UPDATE_URL = "http://10.32.1.11:8080/update.zip"; // Fallback URL if API doesn't provide one
    
    private TextView statusText;
    private TextView progressLabel;
    private ProgressBar progressBar;
    private TextView progressPercentage;
    private Button cancelButton;
    private Button backButton;
    
    private Handler mainHandler;
    private ShellManager shellManager;
    private UpdateManager updateManager;
    private PowerManager.WakeLock wakeLock;
    private boolean isUpdateAvailable = false;
    private boolean isInstallationStarted = false;
    
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Log.i(TAG, "=== UpdateActivity Starting ===");
        Log.d(TAG, "Setting content view to activity_update layout");
        
        try {
            // Remove default title/action bar so the custom in-layout header is the only top bar
            requestWindowFeature(Window.FEATURE_NO_TITLE);

            setContentView(R.layout.activity_update);
            Log.d(TAG, "Content view set successfully");
            
            mainHandler = new Handler(Looper.getMainLooper());
            shellManager = new ShellManager();
            
            // Initialize power management and update manager
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            wakeLock = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "OTA:UpdateActivity");
            updateManager = new UpdateManager(mainHandler, wakeLock);
            
            Log.d(TAG, "Handler, ShellManager, and UpdateManager initialized");
            
            initViews();
            Log.d(TAG, "Views initialized");
            
            checkUpdateStatus();
            Log.d(TAG, "Update status check initiated");
            
        } catch (Exception e) {
            Log.e(TAG, "Error in onCreate: " + e.getMessage(), e);
        }
        
        Log.i(TAG, "=== UpdateActivity Created Successfully ===");
    }
    
    private void initViews() {
        statusText = findViewById(R.id.status_text);
        progressLabel = findViewById(R.id.progress_label);
        progressBar = findViewById(R.id.progress_bar);
        progressPercentage = findViewById(R.id.progress_percentage);
        cancelButton = findViewById(R.id.cancel_button);
        backButton = findViewById(R.id.back_button);
        
        cancelButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!isInstallationStarted) {
                    Log.d(TAG, "Cancel button clicked - finishing activity");
                    finish();
                } else {
                    Log.d(TAG, "Cancel button clicked during installation - ignoring");
                    Toast.makeText(UpdateActivity.this, "Cannot cancel during installation", Toast.LENGTH_SHORT).show();
                }
            }
        });
        
        backButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!isInstallationStarted) {
                    Log.d(TAG, "Back button clicked - finishing activity");
                    finish();
                } else {
                    Log.d(TAG, "Back button clicked during installation - ignoring");
                    Toast.makeText(UpdateActivity.this, "Cannot go back during installation", Toast.LENGTH_SHORT).show();
                }
            }
        });
    }
    
    private void checkUpdateStatus() {
        Log.i(TAG, "=== Checking Update Status ===");
        
        isUpdateAvailable = getIntent().getBooleanExtra("update_available", false);
        Log.d(TAG, "Intent extra 'update_available': " + isUpdateAvailable);
        
        // Check for update details passed from other activities
        String downloadUrl = getIntent().getStringExtra("download_url");
        String buildId = getIntent().getStringExtra("build_id");
        String patchNotes = getIntent().getStringExtra("patch_notes");
        
        Log.d(TAG, "Intent extras received:");
        Log.d(TAG, "- download_url: " + downloadUrl);
        Log.d(TAG, "- build_id: " + buildId);
        Log.d(TAG, "- patch_notes: " + patchNotes);
        
        if (isUpdateAvailable && downloadUrl != null) {
            Log.i(TAG, "Update available from intent - starting installation immediately");
            statusText.setText("Starting update installation...");
            progressLabel.setText("Preparing download...");
            
            // Start the installation process immediately
            startUpdateProcess();
            
        } else {
            Log.i(TAG, "No update info provided - checking with server first");
            statusText.setText("Checking for updates...");
            progressLabel.setText("Connecting to server...");
            progressBar.setVisibility(View.GONE);
            progressPercentage.setVisibility(View.GONE);
            
            checkForUpdateFromServer();
        }
    }
    
    private void checkForUpdateFromServer() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                Log.d(TAG, "Background thread started for API update check");
                Log.i(TAG, "Current Build ID: " + UpdateChecker.getCurrentBuildId());
                
                final OTAApiClient.UpdateResponse response = UpdateChecker.checkForUpdate(UpdateActivity.this);
                Log.d(TAG, "API update check completed");
                
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        Log.d(TAG, "Updating UI with API check results");
                        
                        if (response != null && response.isUpdateAvailable()) {
                            Log.i(TAG, "🎉 API confirms update available - starting installation");
                            
                            // Store update info for download process
                            getIntent().putExtra("update_available", true);
                            getIntent().putExtra("download_url", response.getFullPackageUrl());
                            getIntent().putExtra("build_id", response.buildId);
                            getIntent().putExtra("patch_notes", response.patchNotes);
                            
                            isUpdateAvailable = true;
                            startUpdateProcess();
                            
                        } else {
                            Log.i(TAG, "No update available or API error");
                            statusText.setText("No update available or connection failed");
                            progressLabel.setText("Check complete");
                            
                            // Auto-close after 2 seconds
                            mainHandler.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    finish();
                                }
                            }, 2000);
                        }
                    }
                });
            }
        }).start();
    }
    
    private void startUpdateProcess() {
        if (!isUpdateAvailable) {
            checkForUpdateFromServer();
            return;
        }
        
        Log.i(TAG, "=== Starting Update Installation Process ===");
        
        isInstallationStarted = true;
        
        // Update UI for installation mode
        statusText.setText("Installing update - do not turn off the device");
        progressLabel.setText("Downloading update...");
        progressBar.setVisibility(View.VISIBLE);
        progressPercentage.setVisibility(View.VISIBLE);
        progressBar.setProgress(0);
        progressPercentage.setText("0%");
        
        // Disable cancel and back buttons during installation
        cancelButton.setVisibility(View.GONE);
        backButton.setEnabled(false);
        
        // Start download process
        downloadUpdate();
    }
    
    private void downloadUpdate() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Log.i(TAG, "=== Starting Update Download Process ===");
                    
                    // Get download URL from intent or use fallback
                    String downloadUrl = getIntent().getStringExtra("download_url");
                    if (downloadUrl == null || downloadUrl.isEmpty()) {
                        Log.w(TAG, "No download URL in intent, using fallback URL");
                        downloadUrl = FALLBACK_UPDATE_URL; // Fallback to old URL
                    }
                    
                    Log.i(TAG, "📦 Download URL: " + downloadUrl);
                    Log.i(TAG, "📂 Target file: /data/ota_package/update.zip");
                    Log.i(TAG, "🔄 Build ID: " + getIntent().getStringExtra("build_id"));
                    
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            progressLabel.setText("Downloading update...");
                            progressBar.setProgress(0);
                            progressPercentage.setText("0%");
                        }
                    });
                    
                    // Create DownloadManager instance and start download
                    Log.d(TAG, "Creating DownloadManager instance...");
                    DownloadManager downloadManager = new DownloadManager();
                    
                    Log.i(TAG, "Starting download from: " + downloadUrl);
                    final String finalDownloadUrl = downloadUrl;
                    boolean downloadSuccess = downloadManager.downloadFile(downloadUrl, "/data/ota_package/update.zip", 
                        new DownloadManager.DownloadCallback() {
                            @Override
                            public void onProgress(final int progress) {
                                mainHandler.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        progressBar.setProgress(progress);
                                        progressPercentage.setText(progress + "%");
                                    }
                                });
                            }
                            
                            @Override
                            public void onSuccess() {
                                Log.i(TAG, "✅ Download completed successfully!");
                                
                                mainHandler.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        progressBar.setProgress(100);
                                        progressPercentage.setText("100%");
                                        progressLabel.setText("Download complete");
                                    }
                                });
                                
                                // Start installation after brief delay
                                mainHandler.postDelayed(new Runnable() {
                                    @Override
                                    public void run() {
                                        startInstallation();
                                    }
                                }, 1000);
                            }
                            
                            @Override
                            public void onError(final String error) {
                                Log.e(TAG, "❌ Download failed: " + error);
                                mainHandler.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        showError("Download failed: " + error);
                                    }
                                });
                            }
                        }
                    );
                    
                } catch (Exception e) {
                    Log.e(TAG, "Download error: " + e.getMessage());
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            showError("Download error: " + e.getMessage());
                        }
                    });
                }
            }
        }).start();
    }
    
    private void startInstallation() {
        Log.i(TAG, "=== Starting System Installation ===");
        
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                progressLabel.setText("Installing system update...");
                progressBar.setProgress(0);
                progressPercentage.setText("0%");
                statusText.setText("Installing system update - device will reboot when complete");
            }
        });
        
        // Start the system update process
        startSystemUpdate();
    }
    
    private void startSystemUpdate() {
        Log.i(TAG, "Starting actual system update with UpdateManager");
        
        // Use UpdateManager to perform the actual system update
        updateManager.performUpdate(new UpdateManager.UpdateCallback() {
            @Override
            public void onProgress(int progress) {
                Log.d(TAG, "System update progress: " + progress + "%");
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        progressBar.setProgress(progress);
                        progressPercentage.setText(progress + "%");
                    }
                });
            }
            
            @Override
            public void onSuccess() {
                Log.i(TAG, "System update completed successfully");
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        showRebootPrompt();
                    }
                });
            }
            
            @Override
            public void onError(String error) {
                Log.e(TAG, "System update failed: " + error);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        showError("System update failed: " + error);
                    }
                });
            }
        });
    }
    
    /**
     * Show reboot prompt after successful update installation
     */
    private void showRebootPrompt() {
        Log.i(TAG, "=== Update Installation Completed Successfully ===");
        
        statusText.setText("Update installation complete - device will reboot automatically");
        progressLabel.setText("Installation complete");
        progressBar.setProgress(100);
        progressPercentage.setText("100%");
        
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Update Complete");
        builder.setMessage("The system update has been installed successfully!\n\nYour device needs to reboot now to complete the installation.\n\nWould you like to reboot now?");
        
        // Reboot Now button
        builder.setPositiveButton("Reboot Now", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                Log.i(TAG, "User confirmed reboot - initiating device reboot");
                dialog.dismiss();
                performReboot();
            }
        });
        
        // Reboot Later button
        builder.setNegativeButton("Reboot Later", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                Log.i(TAG, "User chose to reboot later");
                dialog.dismiss();
                showRebootLaterMessage();
            }
        });
        
        builder.setCancelable(false);
        
        AlertDialog dialog = builder.create();
        dialog.show();
        
        Log.d(TAG, "Reboot confirmation dialog displayed");
    }
    
    /**
     * Perform device reboot using multiple methods with visible countdown
     */
    private void performReboot() {
        Log.i(TAG, "=== Initiating Device Reboot ===");
        
        statusText.setText("Preparing to reboot device...");
        progressLabel.setText("Reboot countdown");
        
        // Visible countdown before reboot
        final Handler countdownHandler = new Handler(Looper.getMainLooper());
        final int[] countdown = {5}; // Start with 5 seconds
        
        final Runnable countdownRunnable = new Runnable() {
            @Override
            public void run() {
                if (countdown[0] > 0) {
                    Log.d(TAG, "Reboot countdown: " + countdown[0] + " seconds");
                    statusText.setText("Rebooting in " + countdown[0] + " seconds...");
                    progressPercentage.setText(countdown[0] + "s");
                    progressBar.setProgress((5 - countdown[0]) * 20); // Progress from 0 to 100
                    
                    countdown[0]--;
                    countdownHandler.postDelayed(this, 1000);
                } else {
                    // Countdown finished, attempt reboot
                    Log.i(TAG, "Countdown complete - attempting reboot");
                    statusText.setText("Rebooting now...");
                    progressLabel.setText("Restarting system");
                    progressBar.setProgress(100);
                    progressPercentage.setText("NOW");
                    
                    // Try multiple reboot methods
                    attemptReboot();
                }
            }
        };
        
        // Start countdown
        countdownRunnable.run();
    }
    
    /**
     * Try multiple reboot methods
     */
    private void attemptReboot() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean rebootSuccessful = false;
                
                // Method 1: Try PowerManager reboot
                try {
                    Log.d(TAG, "Attempting PowerManager.reboot()");
                    PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                    if (pm != null) {
                        pm.reboot("OTA Update Complete");
                        rebootSuccessful = true;
                        Log.i(TAG, "PowerManager reboot initiated");
                        
                        // Wait a bit to see if reboot actually happens
                        Thread.sleep(2000);
                    } else {
                        Log.w(TAG, "PowerManager is null");
                    }
                } catch (Exception e) {
                    Log.e(TAG, "PowerManager reboot failed: " + e.getMessage(), e);
                }
                
                // Method 2: Try shell command reboot (fallback)
                if (!rebootSuccessful) {
                    try {
                        Log.d(TAG, "Attempting shell command reboot");
                        Process proc = Runtime.getRuntime().exec("su -c reboot");
                        int exitCode = proc.waitFor();
                        Log.i(TAG, "Shell reboot command executed with exit code: " + exitCode);
                        rebootSuccessful = (exitCode == 0);
                        
                        if (rebootSuccessful) {
                            Thread.sleep(2000);
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Shell reboot failed: " + e.getMessage(), e);
                    }
                }
                
                // Method 3: Try direct reboot command (fallback)
                if (!rebootSuccessful) {
                    try {
                        Log.d(TAG, "Attempting direct reboot command");
                        Process proc = Runtime.getRuntime().exec("reboot");
                        int exitCode = proc.waitFor();
                        Log.i(TAG, "Direct reboot command executed with exit code: " + exitCode);
                        rebootSuccessful = (exitCode == 0);
                        
                        if (rebootSuccessful) {
                            Thread.sleep(2000);
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Direct reboot failed: " + e.getMessage(), e);
                    }
                }
                
                // Method 4: Try system property reboot (fallback)
                if (!rebootSuccessful) {
                    try {
                        Log.d(TAG, "Attempting system property reboot");
                        Runtime.getRuntime().exec("setprop sys.powerctl reboot");
                        Log.i(TAG, "System property reboot command executed");
                        rebootSuccessful = true;
                        Thread.sleep(3000);
                    } catch (Exception e) {
                        Log.e(TAG, "System property reboot failed: " + e.getMessage(), e);
                    }
                }
                
                // If all methods fail, show manual reboot message
                if (!rebootSuccessful) {
                    Log.e(TAG, "All reboot methods failed - showing manual reboot message");
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            statusText.setText("Automatic reboot failed - please reboot manually");
                            progressLabel.setText("Manual reboot required");
                            progressPercentage.setText("MANUAL");
                            Toast.makeText(UpdateActivity.this, "Please hold the power button to reboot and complete the update", Toast.LENGTH_LONG).show();
                        }
                    });
                } else {
                    Log.i(TAG, "Reboot command executed - device should restart shortly");
                }
            }
        }).start();
    }
    
    /**
     * Show message when user chooses to reboot later
     */
    private void showRebootLaterMessage() {
        Log.i(TAG, "Displaying reboot later message");
        
        statusText.setText("Update complete - please reboot manually to finish installation");
        progressLabel.setText("Reboot required");
        
        // Show close button
        cancelButton.setVisibility(View.VISIBLE);
        cancelButton.setText("Close");
        backButton.setEnabled(true);
        
        Toast.makeText(this, "Please reboot your device to complete the update installation.", Toast.LENGTH_LONG).show();
    }
    
    private void showError(String error) {
        Log.e(TAG, "Showing error to user: " + error);
        
        statusText.setText("Update failed: " + error);
        progressLabel.setText("Installation failed");
        progressBar.setVisibility(View.GONE);
        progressPercentage.setVisibility(View.GONE);
        
        // Re-enable back button
        backButton.setEnabled(true);
        
        // Show cancel button as "Close"
        cancelButton.setVisibility(View.VISIBLE);
        cancelButton.setText("Close");
        
        Toast.makeText(this, "Update failed: " + error, Toast.LENGTH_LONG).show();
    }
    
    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
    }
}