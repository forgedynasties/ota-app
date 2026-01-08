# UpdateService ADB Commands

## Start Update

### Start update (standard path: `/data/ota_package/update.zip`)
```bash
adb shell am startservice -a com.aioapp.otautil.START_UPDATE com.aioapp.otautil/.UpdateService
```

### Start foreground service (Android 8.0+, recommended)
```bash
adb shell am startforegroundservice -a com.aioapp.otautil.START_UPDATE com.aioapp.otautil/.UpdateService
```

---

## Reboot Device

### Reboot to recovery (default)
```bash
adb shell am startservice com.aioapp.otautil/.UpdateService --call rebootDevice
```

### Reboot with custom reason
```bash
adb shell am startservice com.aioapp.otautil/.UpdateService --call rebootDevice --es reason "bootloader"
```

### Simple reboot
```bash
adb reboot recovery
```

---

## Service Management

### Check service status
```bash
adb shell dumpsys activity services | grep UpdateService
```

### Stop the service
```bash
adb shell am stopservice com.aioapp.otautil/.UpdateService
```

### Force stop the app
```bash
adb shell am force-stop com.aioapp.otautil
```

---

## View Logs

### View all OTA-related logs
```bash
adb logcat | grep -E "UpdateService|UpdateManager|OTA"
```

### Clear and view fresh logs
```bash
adb logcat -c && adb logcat | grep -E "UpdateService|UpdateManager|OTA"
```

### View logs with timestamps
```bash
adb logcat -v time | grep -E "UpdateService|UpdateManager|OTA"
```

---

## Complete Workflow

### 1. Prepare update file on device
```bash
adb push update.zip /data/ota_package/update.zip
```

### 2. Start update service
```bash
adb shell am startforegroundservice -a com.aioapp.otautil.START_UPDATE com.aioapp.otautil/.UpdateService
```

### 3. Monitor progress
```bash
adb logcat -v time | grep UpdateService
```

### 4. Reboot (if needed after update)
```bash
adb reboot recovery
```

---

## Troubleshooting

### Check if service is running
```bash
adb shell ps | grep com.aioapp.otautil
```

### View detailed service info
```bash
adb shell dumpsys activity services com.aioapp.otautil
```

### Check update engine status
```bash
adb shell dumpsys update_engine
```

### Verify OTA package exists
```bash
adb shell ls -la /data/ota_package/
```

### Check file permissions
```bash
adb shell stat /data/ota_package/update.zip
```

---

## Notes

- **OTA path (fixed)**: `/data/ota_package/update.zip`
- Custom paths are not supported - UpdateEngine always reads from standard location
- UpdateEngine handles A/B OTA automatically
- No manual reboot needed in most cases (UpdateEngine manages it)
- Service requires system app privileges
- Update process cannot be cancelled once started
