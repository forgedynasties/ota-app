package com.aioapp.otautil;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Toast;

public class SettingsActivity extends Activity {
    private static final String TAG = "SettingsActivity";
    
    private PreferencesManager preferencesManager;
    private EditText apiUrlInput;
    private RadioGroup intervalRadioGroup;
    private RadioButton interval1Min;
    private RadioButton interval5Min;
    private RadioButton interval30Min;
    private RadioButton intervalCustom;
    private LinearLayout customIntervalLayout;
    private EditText customIntervalInput;
    private Button saveButton;
    private Button backButton;
    
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Log.i(TAG, "=== SettingsActivity Starting ===");
        
        setContentView(R.layout.activity_settings);
        
        preferencesManager = new PreferencesManager(this);
        
        initializeViews();
        loadCurrentSettings();
        setupListeners();
        
        Log.i(TAG, "=== SettingsActivity Created Successfully ===");
    }
    
    private void initializeViews() {
        apiUrlInput = findViewById(R.id.api_url_input);
        intervalRadioGroup = findViewById(R.id.interval_radio_group);
        interval1Min = findViewById(R.id.interval_1min);
        interval5Min = findViewById(R.id.interval_5min);
        interval30Min = findViewById(R.id.interval_30min);
        intervalCustom = findViewById(R.id.interval_custom);
        customIntervalLayout = findViewById(R.id.custom_interval_layout);
        customIntervalInput = findViewById(R.id.custom_interval_input);
        saveButton = findViewById(R.id.save_button);
        backButton = findViewById(R.id.back_button);
        
        Log.d(TAG, "All views initialized");
    }
    
    private void loadCurrentSettings() {
        Log.i(TAG, "Loading current settings from preferences");
        
        // Load API URL
        String currentApiUrl = preferencesManager.getApiUrl();
        apiUrlInput.setText(currentApiUrl);
        Log.d(TAG, "Loaded API URL: " + currentApiUrl);
        
        // Load check interval
        int currentInterval = preferencesManager.getCheckInterval();
        Log.d(TAG, "Loaded check interval: " + currentInterval + " minutes");
        
        // Set appropriate radio button
        switch (currentInterval) {
            case 1:
                interval1Min.setChecked(true);
                break;
            case 5:
                interval5Min.setChecked(true);
                break;
            case 30:
                interval30Min.setChecked(true);
                break;
            default:
                intervalCustom.setChecked(true);
                customIntervalInput.setText(String.valueOf(currentInterval));
                customIntervalLayout.setVisibility(View.VISIBLE);
                break;
        }
        
        preferencesManager.logCurrentSettings();
    }
    
    private void setupListeners() {
        // Back button
        backButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Log.d(TAG, "Back button clicked");
                finish();
            }
        });
        
        // Radio group listener to show/hide custom interval input
        intervalRadioGroup.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                if (checkedId == R.id.interval_custom) {
                    Log.d(TAG, "Custom interval selected - showing input");
                    customIntervalLayout.setVisibility(View.VISIBLE);
                } else {
                    Log.d(TAG, "Predefined interval selected - hiding custom input");
                    customIntervalLayout.setVisibility(View.GONE);
                }
            }
        });
        
        // Save button
        saveButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveSettings();
            }
        });
    }
    
    private void saveSettings() {
        Log.i(TAG, "=== Saving Settings ===");
        
        try {
            // Validate and save API URL
            String apiUrl = apiUrlInput.getText().toString().trim();
            if (apiUrl.isEmpty()) {
                apiUrl = PreferencesManager.DEFAULT_API_URL;
                Log.w(TAG, "Empty API URL, using default: " + apiUrl);
            }
            
            // Basic URL validation
            if (!apiUrl.startsWith("http://") && !apiUrl.startsWith("https://")) {
                Log.w(TAG, "Invalid API URL format, showing error to user");
                Toast.makeText(this, "Please enter a valid URL starting with http:// or https://", Toast.LENGTH_LONG).show();
                return;
            }
            
            preferencesManager.setApiUrl(apiUrl);
            Log.i(TAG, "Saved API URL: " + apiUrl);
            
            // Save check interval
            int interval = getSelectedInterval();
            if (interval <= 0) {
                Log.w(TAG, "Invalid interval, showing error to user");
                Toast.makeText(this, "Please enter a valid check interval (minimum 1 minute)", Toast.LENGTH_LONG).show();
                return;
            }
            
            preferencesManager.setCheckInterval(interval);
            Log.i(TAG, "Saved check interval: " + interval + " minutes");
            
            // Show success message
            Toast.makeText(this, "Settings saved successfully", Toast.LENGTH_SHORT).show();
            
            // Log final settings
            preferencesManager.logCurrentSettings();
            
            // Return to main activity
            Log.i(TAG, "Settings saved successfully, returning to main activity");
            finish();
            
        } catch (Exception e) {
            Log.e(TAG, "Error saving settings: " + e.getMessage(), e);
            Toast.makeText(this, "Error saving settings: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
        
        Log.i(TAG, "=== Settings Save Complete ===");
    }
    
    private int getSelectedInterval() {
        int checkedId = intervalRadioGroup.getCheckedRadioButtonId();
        
        if (checkedId == R.id.interval_1min) {
            return 1;
        } else if (checkedId == R.id.interval_5min) {
            return 5;
        } else if (checkedId == R.id.interval_30min) {
            return 30;
        } else if (checkedId == R.id.interval_custom) {
            try {
                String customText = customIntervalInput.getText().toString().trim();
                if (customText.isEmpty()) {
                    Log.w(TAG, "Custom interval is empty");
                    return -1;
                }
                int customInterval = Integer.parseInt(customText);
                if (customInterval < 1) {
                    Log.w(TAG, "Custom interval is less than 1 minute: " + customInterval);
                    return -1;
                }
                return customInterval;
            } catch (NumberFormatException e) {
                Log.w(TAG, "Invalid custom interval format: " + e.getMessage());
                return -1;
            }
        }
        
        Log.w(TAG, "No interval selected");
        return -1;
    }
}