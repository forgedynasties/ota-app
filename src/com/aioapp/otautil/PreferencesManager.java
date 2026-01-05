package com.aioapp.otautil;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

public class PreferencesManager {
    private static final String TAG = "PreferencesManager";
    private static final String PREFS_NAME = "ota_settings";
    
    // Keys for shared preferences
    private static final String KEY_API_URL = "api_url";
    private static final String KEY_CHECK_INTERVAL = "check_interval";
    private static final String KEY_LAST_CHECK_TIME = "last_check_time";
    
    // Default values
    public static final String DEFAULT_API_URL = "http://10.32.1.11:5000";
    public static final int DEFAULT_CHECK_INTERVAL = 30; // 30 minutes
    
    private SharedPreferences preferences;
    private Context context;
    
    public PreferencesManager(Context context) {
        this.context = context;
        this.preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        Log.d(TAG, "PreferencesManager initialized");
    }
    
    /**
     * Get the API URL setting
     * @return The configured API URL, or default if not set
     */
    public String getApiUrl() {
        String url = preferences.getString(KEY_API_URL, DEFAULT_API_URL);
        Log.d(TAG, "Retrieved API URL: " + url);
        return url;
    }
    
    /**
     * Set the API URL setting
     * @param apiUrl The API URL to store
     */
    public void setApiUrl(String apiUrl) {
        Log.i(TAG, "Setting API URL: " + apiUrl);
        preferences.edit().putString(KEY_API_URL, apiUrl).apply();
    }
    
    /**
     * Get the check interval setting in minutes
     * @return The configured check interval in minutes, or default if not set
     */
    public int getCheckInterval() {
        int interval = preferences.getInt(KEY_CHECK_INTERVAL, DEFAULT_CHECK_INTERVAL);
        Log.d(TAG, "Retrieved check interval: " + interval + " minutes");
        return interval;
    }
    
    /**
     * Set the check interval setting in minutes
     * @param minutes The check interval in minutes to store
     */
    public void setCheckInterval(int minutes) {
        Log.i(TAG, "Setting check interval: " + minutes + " minutes");
        preferences.edit().putInt(KEY_CHECK_INTERVAL, minutes).apply();
    }
    
    /**
     * Get the last update check time
     * @return The timestamp of the last check, or 0 if never checked
     */
    public long getLastCheckTime() {
        return preferences.getLong(KEY_LAST_CHECK_TIME, 0);
    }
    
    /**
     * Set the last update check time
     * @param timestamp The timestamp to store
     */
    public void setLastCheckTime(long timestamp) {
        Log.d(TAG, "Setting last check time: " + timestamp);
        preferences.edit().putLong(KEY_LAST_CHECK_TIME, timestamp).apply();
    }
    
    /**
     * Get a formatted string of the last check time
     * @return Human readable last check time, or "Never" if not checked
     */
    public String getLastCheckTimeFormatted() {
        long lastCheck = getLastCheckTime();
        if (lastCheck == 0) {
            return "Never";
        }
        
        java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("MMM dd, yyyy 'at' HH:mm", java.util.Locale.getDefault());
        return sdf.format(new java.util.Date(lastCheck));
    }
    
    /**
     * Get check interval in milliseconds for scheduling
     * @return Check interval converted to milliseconds
     */
    public long getCheckIntervalMillis() {
        return getCheckInterval() * 60 * 1000L; // Convert minutes to milliseconds
    }
    
    /**
     * Clear all stored preferences (for debugging/reset)
     */
    public void clearAll() {
        Log.i(TAG, "Clearing all preferences");
        preferences.edit().clear().apply();
    }
    
    /**
     * Log all current settings for debugging
     */
    public void logCurrentSettings() {
        Log.i(TAG, "=== Current Settings ===");
        Log.i(TAG, "API URL: " + getApiUrl());
        Log.i(TAG, "Check Interval: " + getCheckInterval() + " minutes");
        Log.i(TAG, "Last Check: " + getLastCheckTimeFormatted());
        Log.i(TAG, "=======================");
    }
}