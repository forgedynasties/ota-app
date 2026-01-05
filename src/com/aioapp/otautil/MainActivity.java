package com.aioapp.otautil;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final String TAG = "MainActivity";
    
    private PreferencesManager preferencesManager;
    private Handler mainHandler;
    
    // UI Components
    private Button hamburgerButton;
    private Button refreshButton;
    private TextView buildIdText;
    private TextView updateStatusTitle;
    private TextView updateNotesLabel;
    private TextView updateNotesText;
    private TextView lastCheckedText;
    private TextView lastCheckedTime;
    private Button installButton;
    
    // State
    private OTAApiClient.UpdateResponse lastUpdateResponse;
    private boolean isCheckingForUpdates = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Log.i(TAG, "=== MainActivity Starting ===");
        
        setContentView(R.layout.activity_main);
        
        initializeComponents();
        setupClickListeners();
        displayCurrentBuildId();
        updateUI();
        
        Log.i(TAG, "=== MainActivity Created Successfully ===");
    }
    
    @Override
    protected void onResume() {
        super.onResume();
        Log.d(TAG, "MainActivity resumed - refreshing settings and UI");
        
        // Reload preferences in case settings changed
        if (preferencesManager != null) {
            preferencesManager.logCurrentSettings();
        }
        
        // Update the last checked time display
        updateLastCheckedDisplay();
    }

    private void initializeComponents() {
        mainHandler = new Handler(Looper.getMainLooper());
        preferencesManager = new PreferencesManager(this);
        
        // Initialize UI components
        hamburgerButton = findViewById(R.id.hamburger_button);
        refreshButton = findViewById(R.id.refresh_button);
        buildIdText = findViewById(R.id.build_id_text);
        updateStatusTitle = findViewById(R.id.update_status_title);
        updateNotesLabel = findViewById(R.id.update_notes_label);
        updateNotesText = findViewById(R.id.update_notes_text);
        lastCheckedText = findViewById(R.id.last_checked_text);
        lastCheckedTime = findViewById(R.id.last_checked_time);
        installButton = findViewById(R.id.install_button);
        
        Log.d(TAG, "Components initialized");
    }
    
    private void setupClickListeners() {
        // Hamburger button - open settings
        hamburgerButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Log.d(TAG, "Hamburger button clicked - opening settings");
                Intent intent = new Intent(MainActivity.this, SettingsActivity.class);
                startActivity(intent);
            }
        });
        
        // Refresh button - check for updates
        refreshButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Log.d(TAG, "Refresh button clicked - checking for updates");
                checkForUpdates();
            }
        });
        
        // Install button - launch update activity
        installButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Log.d(TAG, "Install button clicked - launching UpdateActivity");
                launchUpdateActivity();
            }
        });
    }

    private void displayCurrentBuildId() {
        try {
            String buildId = UpdateChecker.getCurrentBuildId();
            buildIdText.setText(buildId);
            Log.d(TAG, "Build ID displayed: " + buildId);
        } catch (Exception e) {
            Log.e(TAG, "Failed to get build ID: " + e.getMessage());
            buildIdText.setText("Unable to retrieve build ID");
        }
    }
    
    private void updateUI() {
        Log.d(TAG, "Updating UI based on current state");
        
        // Check if we have cached update response
        lastUpdateResponse = UpdateChecker.getLastUpdateResponse();
        
        if (lastUpdateResponse != null && lastUpdateResponse.isUpdateAvailable()) {
            Log.i(TAG, "Displaying cached update available status");
            showUpdateAvailable(lastUpdateResponse);
        } else {
            Log.d(TAG, "No cached update available - showing no updates status");
            showNoUpdatesAvailable();
        }
        
        updateLastCheckedDisplay();
    }
    
    private void showUpdateAvailable(OTAApiClient.UpdateResponse response) {
        Log.i(TAG, "=== Showing Update Available UI ===");
        Log.i(TAG, "Build ID: " + response.buildId);
        Log.i(TAG, "Patch Notes: " + response.patchNotes);
        
        updateStatusTitle.setText(getString(R.string.update_available));
        
        // Show update notes if available
        if (response.patchNotes != null && !response.patchNotes.trim().isEmpty()) {
            updateNotesLabel.setVisibility(View.VISIBLE);
            updateNotesText.setVisibility(View.VISIBLE);
            updateNotesText.setText(response.patchNotes);
        } else {
            updateNotesLabel.setVisibility(View.GONE);
            updateNotesText.setVisibility(View.GONE);
        }
        
        // Hide last checked info when update is available
        lastCheckedText.setVisibility(View.GONE);
        lastCheckedTime.setVisibility(View.GONE);
        
        // Show install button
        installButton.setVisibility(View.VISIBLE);
        installButton.setEnabled(true);
        
        Log.d(TAG, "Update available UI configured");
    }
    
    private void showNoUpdatesAvailable() {
        Log.d(TAG, "Configuring UI for no updates available");
        
        updateStatusTitle.setText(getString(R.string.no_updates_available));
        
        // Hide update-specific information
        updateNotesLabel.setVisibility(View.GONE);
        updateNotesText.setVisibility(View.GONE);
        
        // Show last checked information
        lastCheckedText.setVisibility(View.VISIBLE);
        lastCheckedTime.setVisibility(View.VISIBLE);
        
        // Hide install button
        installButton.setVisibility(View.GONE);
        
        Log.d(TAG, "No updates UI configured");
    }
    
    private void updateLastCheckedDisplay() {
        String lastChecked = preferencesManager.getLastCheckTimeFormatted();
        lastCheckedTime.setText(lastChecked);
        Log.d(TAG, "Last checked time updated: " + lastChecked);
    }

    private void checkForUpdates() {
        if (isCheckingForUpdates) {
            Log.w(TAG, "Update check already in progress, ignoring request");
            return;
        }
        
        Log.i(TAG, "=== Manual Update Check Initiated ===");
        Log.i(TAG, "Current Build ID: " + UpdateChecker.getCurrentBuildId());
        
        isCheckingForUpdates = true;
        
        // Update UI to show checking state
        refreshButton.setEnabled(false);
        updateStatusTitle.setText("Checking for updates...");
        Toast.makeText(this, "Checking for updates...", Toast.LENGTH_SHORT).show();
        
        new Thread(new Runnable() {
            @Override
            public void run() {
                Log.d(TAG, "Background thread started for manual update check");
                long startTime = System.currentTimeMillis();
                
                try {
                    Log.i(TAG, "Calling UpdateChecker.checkForUpdate()...");
                    final OTAApiClient.UpdateResponse response = UpdateChecker.checkForUpdate(MainActivity.this);
                    
                    long duration = System.currentTimeMillis() - startTime;
                    Log.i(TAG, "Manual update check completed in " + duration + "ms");
                    
                    // Update last check time
                    preferencesManager.setLastCheckTime(System.currentTimeMillis());
                    
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            Log.d(TAG, "Updating UI with manual check results");
                            
                            isCheckingForUpdates = false;
                            refreshButton.setEnabled(true);
                            
                            if (response != null) {
                                Log.i(TAG, "=== Manual Update Check Results ===");
                                Log.i(TAG, "Status: " + response.status);
                                Log.i(TAG, "Build ID: " + response.buildId);
                                Log.i(TAG, "Package URL: " + response.packageUrl);
                                Log.i(TAG, "Full Download URL: " + response.getFullPackageUrl());
                                Log.i(TAG, "Patch Notes: " + response.patchNotes);
                                Log.i(TAG, "Message: " + response.message);
                                
                                lastUpdateResponse = response;
                                
                                if (response.isUpdateAvailable()) {
                                    Log.i(TAG, "🎉 Update available - updating UI");
                                    showUpdateAvailable(response);
                                    Toast.makeText(MainActivity.this, "Update available!", Toast.LENGTH_SHORT).show();
                                } else if (response.isUpToDate()) {
                                    Log.i(TAG, "✅ System is up to date");
                                    showNoUpdatesAvailable();
                                    updateLastCheckedDisplay();
                                    Toast.makeText(MainActivity.this, "Your system is up to date", Toast.LENGTH_SHORT).show();
                                } else if (response.isError()) {
                                    Log.w(TAG, "❌ Server error: " + response.message);
                                    showNoUpdatesAvailable();
                                    updateLastCheckedDisplay();
                                    Toast.makeText(MainActivity.this, "Update check failed: " + response.message, Toast.LENGTH_LONG).show();
                                } else {
                                    Log.w(TAG, "⚠️ Unexpected status: " + response.status);
                                    showNoUpdatesAvailable();
                                    updateLastCheckedDisplay();
                                    Toast.makeText(MainActivity.this, "Unexpected response: " + response.status, Toast.LENGTH_LONG).show();
                                }
                                Log.i(TAG, "================================");
                            } else {
                                Log.e(TAG, "❌ Update check failed - API returned null");
                                showNoUpdatesAvailable();
                                updateLastCheckedDisplay();
                                Toast.makeText(MainActivity.this, "Update check failed. Please check your connection and try again.", Toast.LENGTH_LONG).show();
                            }
                        }
                    });
                } catch (Exception e) {
                    long duration = System.currentTimeMillis() - startTime;
                    Log.e(TAG, "Manual update check failed after " + duration + "ms: " + e.getMessage(), e);
                    
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            isCheckingForUpdates = false;
                            refreshButton.setEnabled(true);
                            showNoUpdatesAvailable();
                            updateLastCheckedDisplay();
                            Toast.makeText(MainActivity.this, "Update check failed due to an error. Please try again.", Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }
    
    private void launchUpdateActivity() {
        if (lastUpdateResponse != null && lastUpdateResponse.isUpdateAvailable()) {
            Log.i(TAG, "Launching UpdateActivity with update info");
            Log.i(TAG, "📦 Download URL: " + lastUpdateResponse.getFullPackageUrl());
            
            Intent intent = new Intent(MainActivity.this, UpdateActivity.class);
            intent.putExtra("update_available", true);
            intent.putExtra("download_url", lastUpdateResponse.getFullPackageUrl());
            intent.putExtra("build_id", lastUpdateResponse.buildId);
            intent.putExtra("patch_notes", lastUpdateResponse.patchNotes);
            
            Log.d(TAG, "Starting UpdateActivity with extras:");
            Log.d(TAG, "- download_url: " + lastUpdateResponse.getFullPackageUrl());
            Log.d(TAG, "- build_id: " + lastUpdateResponse.buildId);
            Log.d(TAG, "- patch_notes: " + lastUpdateResponse.patchNotes);
            
            startActivity(intent);
        } else {
            Log.w(TAG, "Install button clicked but no update available");
            Toast.makeText(this, "No update available to install", Toast.LENGTH_SHORT).show();
        }
    }
}