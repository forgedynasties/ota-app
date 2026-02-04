package com.aioapp.otautil;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

public class RebootPromptActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        showRebootDialog();
    }

    private void showRebootDialog() {
        new AlertDialog.Builder(this)
                .setTitle("System Update Ready")
                .setMessage("The update has been installed. Your device needs to restart to apply the changes. Restart now?")
                .setCancelable(false)
                .setPositiveButton("Restart Now", (dialog, which) -> {
                    Intent intent = new Intent(this, UpdateService.class);
                    intent.setAction(UpdateService.ACTION_REBOOT_DEVICE);
                    startService(intent);
                    finish();
                })
                .setNegativeButton("Later", (dialog, which) -> {
                    scheduleNextPrompt();
                    finish();
                })
                .show();
    }

    private void scheduleNextPrompt() {
        // We use a Handler to post a message back to the Service in 60 seconds
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            Intent intent = new Intent(this, UpdateService.class);
            intent.setAction(UpdateService.ACTION_SHOW_PROMPT);
            startService(intent);
        }, 60000); 
    }
}