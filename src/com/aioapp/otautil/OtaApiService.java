package com.aioapp.otautil;

import android.util.Log;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class OtaApiService {
    private static final String TAG = "OtaApiService";
    
    // Fallback values if discovery fails
    private String activeBaseUrl = "http://10.32.0.61:8000";
    private long pollInterval = 300000;
    private boolean forceReboot = false;
    private int windowStartHour = 2;
    private int windowEndHour = 5;

    public boolean shouldForceReboot() { return forceReboot; }
    public int getWindowStartHour() { return windowStartHour; }
    public int getWindowEndHour() { return windowEndHour; }

    public static class UpdateData {
        public String url;
        public boolean updateAvailable;
        // New metadata fields from API
        public long payloadOffset;
        public long payloadSize;
        public String[] payloadHeaders;
    }

    public long getPollInterval() { return pollInterval; }

    /**
     * Call this before any other API methods to sync with the dynamic config.
     */
    public void loadRemoteConfig(String discoveryUrl) {
        try {
            URL url = new URL(discoveryUrl);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(5000);

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) sb.append(line);
                
                JSONObject root = new JSONObject(sb.toString());
                JSONObject serverConfig = root.getJSONObject("server_config");
                this.activeBaseUrl = serverConfig.getString("api_base_url");
                
                JSONObject behavior = root.getJSONObject("app_behavior");
                this.pollInterval = behavior.getLong("poll_interval_ms");
            
                if (behavior.has("reboot_policy")) {
                JSONObject policy = behavior.getJSONObject("reboot_policy");
                this.forceReboot = policy.optBoolean("force_reboot", false);
                this.windowStartHour = policy.optInt("window_start_hour", 2);
                this.windowEndHour = policy.optInt("window_end_hour", 5);
                }
                
                Log.i(TAG, "Config Loaded - URL: " + activeBaseUrl + " | Interval: " + pollInterval + "ms | Force Reboot: " + forceReboot + " | Window: " + windowStartHour + "-" + windowEndHour);
            }
        } catch (Exception e) {
            Log.e(TAG, "Discovery failed, using defaults: " + e.getMessage());
        }
    }

    public UpdateData checkUpdateSync(String serial, String buildId) throws Exception {
        String response = checkUpdate(serial, buildId);
        JSONObject json = new JSONObject(response);
        UpdateData data = new UpdateData();
        
        data.updateAvailable = json.optBoolean("update_available", false);
        data.url = json.optString("update_url", null);
        
        if (data.updateAvailable) {
            data.payloadOffset = json.optLong("payload_offset", 0);
            data.payloadSize = json.optLong("payload_size", 0);
            
            // Parse headers array
            org.json.JSONArray headersJson = json.optJSONArray("payload_headers");
            if (headersJson != null) {
                data.payloadHeaders = new String[headersJson.length()];
                for (int i = 0; i < headersJson.length(); i++) {
                    data.payloadHeaders[i] = headersJson.getString(i);
                }
            } else {
                data.payloadHeaders = new String[0];
            }
        }
        return data;
    }
    public String pollDevice(String serial, String buildId) throws Exception {
        JSONObject json = new JSONObject();
        json.put("serial_number", serial);
        json.put("build_id", buildId);
        return makePostRequest("/device/poll", json.toString());
    }

    private String checkUpdate(String serial, String buildId) throws Exception {
        JSONObject json = new JSONObject();
        json.put("serial_number", serial);
        json.put("build_id", buildId);
        return makePostRequest("/device/check-update", json.toString());
    }

    private String makePostRequest(String endpoint, String jsonBody) throws Exception {
        URL url = new URL(this.activeBaseUrl + endpoint);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        conn.setDoOutput(true);
        conn.setConnectTimeout(5000);

        try (OutputStream os = conn.getOutputStream()) {
            byte[] input = jsonBody.getBytes(StandardCharsets.UTF_8);
            os.write(input, 0, input.length);
        }

        int responseCode = conn.getResponseCode();
        if (responseCode == HttpURLConnection.HTTP_OK) {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder response = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) response.append(line.trim());
                return response.toString();
            }
        } else {
            throw new Exception("HTTP Error: " + responseCode);
        }
    }

    public interface DownloadProgressListener {
        void onProgress(int percent);
    }

    public void downloadFile(String fileUrl, File targetFile) throws Exception {
        downloadFile(fileUrl, targetFile, null);
    }

    public void downloadFile(String fileUrl, File targetFile, DownloadProgressListener listener) throws Exception {
        long existingFileSize = (targetFile.exists()) ? targetFile.length() : 0;
        URL url = new URL(fileUrl);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();

        if (existingFileSize > 0) {
            conn.setRequestProperty("Range", "bytes=" + existingFileSize + "-");
        }

        int responseCode = conn.getResponseCode();
        boolean isResuming = (responseCode == HttpURLConnection.HTTP_PARTIAL);

        long contentLength = conn.getContentLengthLong();
        long totalBytes = (isResuming && contentLength > 0)
                ? existingFileSize + contentLength
                : contentLength;
        long downloadedBytes = existingFileSize;
        int lastPercent = -1;

        try (InputStream in = conn.getInputStream();
             OutputStream out = new FileOutputStream(targetFile, isResuming)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                downloadedBytes += read;
                if (listener != null && totalBytes > 0) {
                    int percent = (int) Math.min(99, (downloadedBytes * 100L) / totalBytes);
                    if (percent != lastPercent) {
                        lastPercent = percent;
                        listener.onProgress(percent);
                    }
                }
            }
        }
        if (listener != null) {
            listener.onProgress(100);
        }
    }

    public void reportUpdateStatus(String serial, String buildId, String phase, int progress) {
        try {
            JSONObject json = new JSONObject();
            json.put("serial_number", serial);
            json.put("build_id", buildId);
            json.put("phase", phase);
            json.put("progress", progress);
            makePostRequest("/device/update-status", json.toString());
        } catch (Exception e) {
            Log.w(TAG, "Status report failed: " + e.getMessage());
        }
    }
}