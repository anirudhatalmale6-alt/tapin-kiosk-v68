package se.bergmancoding.tapin.ui;

import android.app.PendingIntent;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.media.ImageReader;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import se.bergmancoding.tapin.admin.TapInDeviceAdmin;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Collections;

import com.google.android.material.imageview.ShapeableImageView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

import se.bergmancoding.tapin.R;
import se.bergmancoding.tapin.api.ServerSync;
import se.bergmancoding.tapin.db.DatabaseHelper;

public class KioskActivity extends AppCompatActivity {

    private static final String PREFS_NAME = "tapin_prefs";
    private static final String PREF_PASSCODE = "admin_passcode";
    private static final String PREF_COMPANY_NAME = "company_name";
    private static final String PREF_WELCOME_MESSAGE = "welcome_message";
    private static final String PREF_MSG_CHECKOUT = "msg_checkout";
    private static final String PREF_MSG_LATE = "msg_late";
    private static final String PREF_MSG_EARLY = "msg_early";
    private static final String PREF_MSG_NO_CHECKOUT = "msg_no_checkout";
    private static final String DEFAULT_PASSCODE = "1234";
    private static final String PREF_SOUND_ENABLED = "sound_enabled";
    private static final String PREF_SOUND_START = "sound_start_hour";
    private static final String PREF_SOUND_END = "sound_end_hour";
    private static final String PREF_CAMERA_ENABLED = "camera_enabled";
    private static final long FEEDBACK_DURATION = 5000;
    private static final long SYNC_INTERVAL = 15 * 60 * 1000;

    private NfcAdapter nfcAdapter;
    private PendingIntent nfcPendingIntent;
    private IntentFilter[] nfcIntentFilters;
    private String[][] nfcTechLists;

    private DatabaseHelper db;
    private ServerSync serverSync;
    private Handler handler;

    private LinearLayout mainScreen;
    private LinearLayout feedbackOverlay;
    private LinearLayout passcodeOverlay;
    private TextView companyName;
    private TextView tapPrompt;
    private TextView statusText;
    private TextView feedbackWelcome;
    private ShapeableImageView feedbackPhoto;
    private ImageView feedbackIcon;
    private TextView feedbackStatus;
    private TextView feedbackName;
    private TextView feedbackDept;
    private TextView feedbackTime;
    private TextView feedbackBirthday;
    private TextView feedbackWarning;
    private TextView feedbackCardId;
    private EditText passcodeInput;
    private TextView passcodeError;
    private TextView clockDisplay;
    private TextView dateDisplayView;
    private Button btnToggleCamera;
    private Button btnToggleSound;
    private boolean cameraEnabled = true;
    private boolean soundEnabled = true;
    private boolean cameraPermissionGranted = false;

    private final Runnable clockRunnable = new Runnable() {
        @Override
        public void run() {
            updateClock();
            handler.postDelayed(this, 1000);
        }
    };

    private final Runnable syncRunnable = new Runnable() {
        @Override
        public void run() {
            performSync(false);
            handler.postDelayed(this, SYNC_INTERVAL);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_kiosk);

        db = DatabaseHelper.getInstance(this);
        serverSync = new ServerSync(this);
        handler = new Handler(Looper.getMainLooper());

        initViews();
        setupNfc();
        setupKioskMode();
        loadSettings();

        // Request camera permission
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            cameraPermissionGranted = true;
        } else {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.CAMERA}, 100);
        }

        // Disable "Pause app activity if unused" to prevent NFC default being reset
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (!getPackageManager().isAutoRevokeWhitelisted()) {
                    SharedPreferences sp = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
                    if (!sp.getBoolean("hibernation_prompted", false)) {
                        sp.edit().putBoolean("hibernation_prompted", true).apply();
                        new android.app.AlertDialog.Builder(this)
                            .setTitle("Important Setup")
                            .setMessage("Please disable 'Pause app activity if unused' to keep NFC working reliably.\n\nTap OK to open the setting, then turn OFF the toggle.")
                            .setPositiveButton("OK", (d, w) -> {
                                try {
                                    Intent intent = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                                    intent.setData(android.net.Uri.parse("package:" + getPackageName()));
                                    startActivity(intent);
                                } catch (Exception e) {}
                            })
                            .setNegativeButton("Later", null)
                            .show();
                    }
                }
            }
        } catch (Exception ignored) {}

        performSync(true);
        handler.postDelayed(syncRunnable, SYNC_INTERVAL);

        if (getIntent() != null) {
            handleIntent(getIntent());
        }

        // Start foreground service to keep NFC alive
        Intent serviceIntent = new Intent(this, NfcKeepAliveService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }

        // Request battery optimization exemption
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null && !pm.isIgnoringBatteryOptimizations(getPackageName())) {
                Intent batteryIntent = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                batteryIntent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(batteryIntent);
            }
        } catch (Exception ignored) {}
    }

    private void initViews() {
        mainScreen = findViewById(R.id.mainScreen);
        feedbackOverlay = findViewById(R.id.feedbackOverlay);
        passcodeOverlay = findViewById(R.id.passcodeOverlay);
        companyName = findViewById(R.id.companyName);
        tapPrompt = findViewById(R.id.tapPrompt);
        statusText = findViewById(R.id.statusText);

        clockDisplay = findViewById(R.id.clockDisplay);
        dateDisplayView = findViewById(R.id.dateDisplay);
        startClockUpdater();

        feedbackWelcome = findViewById(R.id.feedbackWelcome);
        feedbackPhoto = findViewById(R.id.feedbackPhoto);
        feedbackIcon = findViewById(R.id.feedbackIcon);
        feedbackStatus = findViewById(R.id.feedbackStatus);
        feedbackName = findViewById(R.id.feedbackName);
        feedbackDept = findViewById(R.id.feedbackDept);
        feedbackTime = findViewById(R.id.feedbackTime);
        feedbackBirthday = findViewById(R.id.feedbackBirthday);
        feedbackWarning = findViewById(R.id.feedbackWarning);
        feedbackCardId = findViewById(R.id.feedbackCardId);
        passcodeInput = findViewById(R.id.passcodeInput);
        passcodeError = findViewById(R.id.passcodeError);
        companyName.setOnLongClickListener(v -> {
            showPasscodeDialog();
            return true;
        });

        Button cancelBtn = findViewById(R.id.passcodeCancelBtn);
        cancelBtn.setOnClickListener(v -> hidePasscodeDialog());

        Button submitBtn = findViewById(R.id.passcodeSubmitBtn);
        submitBtn.setOnClickListener(v -> checkPasscode());

        passcodeInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                checkPasscode();
                return true;
            }
            return false;
        });

        // Camera/Sound toggle buttons
        btnToggleCamera = findViewById(R.id.btnToggleCamera);
        btnToggleSound = findViewById(R.id.btnToggleSound);

        SharedPreferences togglePrefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        cameraEnabled = togglePrefs.getBoolean(PREF_CAMERA_ENABLED, true);
        soundEnabled = togglePrefs.getBoolean(PREF_SOUND_ENABLED, true);
        updateToggleButtons();

        btnToggleCamera.setOnClickListener(v -> {
            cameraEnabled = !cameraEnabled;
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().putBoolean(PREF_CAMERA_ENABLED, cameraEnabled).apply();
            updateToggleButtons();
        });
        btnToggleSound.setOnClickListener(v -> {
            soundEnabled = !soundEnabled;
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().putBoolean(PREF_SOUND_ENABLED, soundEnabled).apply();
            updateToggleButtons();
        });
    }

    private void updateToggleButtons() {
        if (btnToggleCamera != null) {
            btnToggleCamera.setText(cameraEnabled ? "📷" : "❌📷");
            btnToggleCamera.setAlpha(cameraEnabled ? 1.0f : 0.4f);
        }
        if (btnToggleSound != null) {
            btnToggleSound.setText(soundEnabled ? "🔊" : "🔇");
            btnToggleSound.setAlpha(soundEnabled ? 1.0f : 0.4f);
        }
    }

    private void setupNfc() {
        nfcAdapter = NfcAdapter.getDefaultAdapter(this);
        if (nfcAdapter == null) {
            statusText.setText("NFC not available on this device");
            statusText.setTextColor(getColor(R.color.error));
            return;
        }

        Intent intent = new Intent(this, getClass()).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            flags |= PendingIntent.FLAG_MUTABLE;
        }
        nfcPendingIntent = PendingIntent.getActivity(this, 0, intent, flags);

        nfcIntentFilters = new IntentFilter[]{
                new IntentFilter(NfcAdapter.ACTION_TAG_DISCOVERED),
                new IntentFilter(NfcAdapter.ACTION_TECH_DISCOVERED)
        };

        nfcTechLists = new String[][]{
                new String[]{"android.nfc.tech.NfcA"},
                new String[]{"android.nfc.tech.NfcB"},
                new String[]{"android.nfc.tech.IsoDep"},
                new String[]{"android.nfc.tech.MifareClassic"},
                new String[]{"android.nfc.tech.MifareUltralight"},
                new String[]{"android.nfc.tech.Ndef"}
        };

        if (!nfcAdapter.isEnabled()) {
            statusText.setText("NFC is disabled. Please enable NFC in settings.");
            statusText.setTextColor(getColor(R.color.warning));
        }
    }

    private void setupKioskMode() {
        getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON |
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD |
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED |
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        );
        hideSystemUI();
        startLockTaskIfOwner();
    }

    private boolean isDeviceOwner() {
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
        return dpm != null && dpm.isDeviceOwnerApp(getPackageName());
    }

    private void startLockTaskIfOwner() {
        if (!isDeviceOwner()) return;
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
        ComponentName admin = new ComponentName(this, TapInDeviceAdmin.class);
        dpm.setLockTaskPackages(admin, new String[]{getPackageName()});
        if (!isInLockTaskMode()) {
            startLockTask();
        }
    }

    private boolean isInLockTaskMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            return dpm != null && dpm.isLockTaskPermitted(getPackageName());
        }
        return false;
    }

    void stopLockTaskIfRunning() {
        try {
            stopLockTask();
        } catch (Exception ignored) {
        }
    }

    private void hideSystemUI() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.systemBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN);
        }
    }

    private static final String PREF_LANGUAGE = "language";
    private static final String PREF_LOGO_PATH = "logo_path";
    private ImageView companyLogo;
    private ImageView nfcIcon2;
    private String currentLang = "en";

    private void loadSettings() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String name = prefs.getString(PREF_COMPANY_NAME, "TapIn");
        companyName.setText(name);

        if (companyLogo == null) companyLogo = findViewById(R.id.companyLogo);
        if (nfcIcon2 == null) nfcIcon2 = findViewById(R.id.nfcIcon);

        String logoPath = prefs.getString(PREF_LOGO_PATH, null);
        if (logoPath != null && new File(logoPath).exists()) {
            Bitmap bm = BitmapFactory.decodeFile(logoPath);
            if (bm != null) {
                companyLogo.setImageBitmap(bm);
                companyLogo.setVisibility(View.VISIBLE);
                if (nfcIcon2 != null) nfcIcon2.setVisibility(View.GONE);
            } else {
                companyLogo.setVisibility(View.GONE);
                if (nfcIcon2 != null) nfcIcon2.setVisibility(View.VISIBLE);
            }
        } else {
            companyLogo.setVisibility(View.GONE);
            if (nfcIcon2 != null) nfcIcon2.setVisibility(View.VISIBLE);
        }

        String prompt = prefs.getString(PREF_TAP_PROMPT, "Tap your NFC card");
        tapPrompt.setText(prompt);

        currentLang = prefs.getString(PREF_LANGUAGE, "en");
        applyLanguage(currentLang);
    }

    private static final String PREF_TAP_PROMPT = "tap_prompt";
    private static final String PREF_CHECKIN_TEXT = "checkin_text";
    private static final String PREF_CHECKOUT_TEXT = "checkout_text";

    private String getCheckedInText() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        return prefs.getString(PREF_CHECKIN_TEXT, "CHECKED IN");
    }

    private String getCheckedOutText() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        return prefs.getString(PREF_CHECKOUT_TEXT, "CHECKED OUT");
    }

    private void startClockUpdater() {
        handler.removeCallbacks(clockRunnable);
        updateClock();
        handler.postDelayed(clockRunnable, 1000);
    }

    private void updateClock() {
        Date now = new Date();
        if (clockDisplay != null) {
            clockDisplay.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(now));
        }
        if (dateDisplayView != null) {
            Locale locale = new Locale(currentLang);
            dateDisplayView.setText(new SimpleDateFormat("EEEE, d MMMM yyyy", locale).format(now));
        }
    }

    private void applyLanguage(String langCode) {
        updateClock();
    }

    private void performSync(boolean showStatus) {
        if (showStatus) {
            statusText.setText("Syncing with server...");
            statusText.setTextColor(getColor(R.color.info));
        }
        serverSync.sync(new ServerSync.SyncCallback() {
            @Override
            public void onSuccess(int employeeCount) {
                runOnUiThread(() -> {
                    statusText.setText("Synced: " + employeeCount + " employees");
                    statusText.setTextColor(getColor(R.color.success));
                    handler.postDelayed(() -> {
                        statusText.setText("");
                    }, 5000);
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    if (showStatus) {
                        statusText.setText("Sync failed: " + message);
                        statusText.setTextColor(getColor(R.color.warning));
                        handler.postDelayed(() -> statusText.setText(""), 8000);
                    }
                });
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemUI();
        startLockTaskIfOwner();
        checkPinOnReturn();
        if (nfcAdapter != null) {
            nfcAdapter.enableForegroundDispatch(this, nfcPendingIntent, nfcIntentFilters, nfcTechLists);
        }
        loadSettings();
    }

    private void checkPinOnReturn() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        if (prefs.getBoolean("kiosk_pin_on_return", false)) {
            prefs.edit().remove("kiosk_pin_on_return").apply();
            if (!isDeviceOwner()) {
                startLockTask();
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (nfcAdapter != null) {
            nfcAdapter.disableForegroundDispatch(this);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 100 && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            cameraPermissionGranted = true;
        }
    }

    interface PhotoCallback { void onResult(byte[] photoBytes); }

    private boolean cameraInUse = false;

    private void capturePhoto(PhotoCallback callback) {
        if (!cameraPermissionGranted || !cameraEnabled || cameraInUse) { callback.onResult(null); return; }
        cameraInUse = true;
        try {
            CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            String frontId = null;
            int sensorOrientation = 0;
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics chars = cm.getCameraCharacteristics(id);
                Integer facing = chars.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) {
                    frontId = id;
                    Integer orient = chars.get(CameraCharacteristics.SENSOR_ORIENTATION);
                    sensorOrientation = orient != null ? orient : 0;
                    break;
                }
            }
            if (frontId == null) { cameraInUse = false; callback.onResult(null); return; }

            final int rotation = sensorOrientation;
            ImageReader reader = ImageReader.newInstance(640, 480, ImageFormat.JPEG, 2);
            reader.setOnImageAvailableListener(r -> {
                try {
                    Image image = r.acquireLatestImage();
                    if (image != null) {
                        ByteBuffer buffer = image.getPlanes()[0].getBuffer();
                        byte[] bytes = new byte[buffer.remaining()];
                        buffer.get(bytes);
                        image.close();
                        byte[] rotated = rotateJpeg(bytes, rotation);
                        callback.onResult(rotated);
                    } else { callback.onResult(null); }
                } catch (Exception e) { callback.onResult(null); }
                try { r.close(); } catch (Exception ignored) {}
            }, handler);

            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                cameraInUse = false; callback.onResult(null); return;
            }
            String cameraId = frontId;
            cm.openCamera(cameraId, new CameraDevice.StateCallback() {
                @Override public void onOpened(@NonNull CameraDevice camera) {
                    try {
                        CaptureRequest.Builder previewBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        previewBuilder.addTarget(reader.getSurface());
                        previewBuilder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                        previewBuilder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
                        previewBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);

                        camera.createCaptureSession(Collections.singletonList(reader.getSurface()),
                            new CameraCaptureSession.StateCallback() {
                                @Override public void onConfigured(@NonNull CameraCaptureSession session) {
                                    try {
                                        // Start preview to let auto-exposure warm up
                                        session.setRepeatingRequest(previewBuilder.build(), null, handler);
                                        // After 800ms warmup, take the actual still capture
                                        handler.postDelayed(() -> {
                                            try {
                                                session.stopRepeating();
                                                CaptureRequest.Builder stillBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                                                stillBuilder.addTarget(reader.getSurface());
                                                stillBuilder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                                                stillBuilder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
                                                session.capture(stillBuilder.build(), new CameraCaptureSession.CaptureCallback() {
                                                    @Override public void onCaptureCompleted(@NonNull CameraCaptureSession s, @NonNull CaptureRequest req, @NonNull android.hardware.camera2.TotalCaptureResult result) {
                                                        camera.close();
                                                        cameraInUse = false;
                                                    }
                                                }, handler);
                                            } catch (Exception e) { camera.close(); cameraInUse = false; callback.onResult(null); }
                                        }, 800);
                                    } catch (Exception e) { camera.close(); cameraInUse = false; callback.onResult(null); }
                                }
                                @Override public void onConfigureFailed(@NonNull CameraCaptureSession session) { camera.close(); cameraInUse = false; callback.onResult(null); }
                            }, handler);
                    } catch (Exception e) { camera.close(); cameraInUse = false; callback.onResult(null); }
                }
                @Override public void onDisconnected(@NonNull CameraDevice camera) { camera.close(); cameraInUse = false; callback.onResult(null); }
                @Override public void onError(@NonNull CameraDevice camera, int error) { camera.close(); cameraInUse = false; callback.onResult(null); }
            }, handler);
        } catch (Exception e) { cameraInUse = false; callback.onResult(null); }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        String action = intent.getAction();
        if (NfcAdapter.ACTION_TAG_DISCOVERED.equals(action) ||
                NfcAdapter.ACTION_TECH_DISCOVERED.equals(action) ||
                NfcAdapter.ACTION_NDEF_DISCOVERED.equals(action)) {

            Tag tag = intent.getParcelableExtra(NfcAdapter.EXTRA_TAG);
            if (tag != null) {
                String cardId = bytesToHex(tag.getId());
                processNfcTap(cardId);
            }
        }
    }

    private void processNfcTap(String cardId) {
        vibrate();
        playTapSound();

        mainScreen.setVisibility(View.GONE);
        feedbackOverlay.setVisibility(View.VISIBLE);
        feedbackWelcome.setText("Processing...");
        feedbackStatus.setText("");
        feedbackName.setText("");
        feedbackDept.setVisibility(View.GONE);
        feedbackTime.setText("");
        feedbackBirthday.setVisibility(View.GONE);
        feedbackWarning.setVisibility(View.GONE);
        feedbackCardId.setText("");
        feedbackPhoto.setVisibility(View.GONE);
        feedbackIcon.setVisibility(View.VISIBLE);
        feedbackIcon.setImageResource(R.drawable.ic_nfc);
        feedbackOverlay.setBackgroundColor(getColor(R.color.bg_primary));

        // Send tap immediately (no camera delay)
        serverSync.tap(cardId, result -> runOnUiThread(() -> {
            if (result.success) {
                showServerFeedback(result, cardId);
            } else if ("cooldown".equals(result.error)) {
                hideFeedback();
            } else {
                showLocalFeedback(cardId);
            }
        }));

        // Capture photo in background and upload separately
        capturePhoto(photoBytes -> {
            if (photoBytes != null) {
                serverSync.uploadTapPhoto(cardId, photoBytes);
            }
        });
    }

    private void showServerFeedback(ServerSync.TapResult result, String cardId) {
        boolean isCheckIn = "check_in".equals(result.action);

        db.getOrCreateEmployee(cardId);
        db.recordAttendance(cardId);

        feedbackWelcome.setText(result.message);

        boolean hasPhoto = false;
        DatabaseHelper.Employee localEmp = db.getOrCreateEmployee(cardId);
        if (localEmp.photoPath != null && !localEmp.photoPath.isEmpty()) {
            File photoFile = new File(localEmp.photoPath);
            if (photoFile.exists()) {
                Bitmap bm = BitmapFactory.decodeFile(localEmp.photoPath);
                if (bm != null) {
                    feedbackPhoto.setImageBitmap(bm);
                    feedbackPhoto.setVisibility(View.VISIBLE);
                    feedbackIcon.setVisibility(View.GONE);
                    hasPhoto = true;
                }
            }
        }
        if (!hasPhoto && result.photoUrl != null && !result.photoUrl.isEmpty()) {
            feedbackPhoto.setVisibility(View.GONE);
            feedbackIcon.setVisibility(View.VISIBLE);
            new Thread(() -> {
                try {
                    String baseUrl = serverSync.getServerUrl().replaceAll("/api/?$", "");
                    String fullUrl = baseUrl + result.photoUrl;
                    java.net.URL url = new java.net.URL(fullUrl);
                    java.io.InputStream is = url.openStream();
                    Bitmap bm = BitmapFactory.decodeStream(is);
                    is.close();
                    if (bm != null) {
                        runOnUiThread(() -> {
                            feedbackPhoto.setImageBitmap(bm);
                            feedbackPhoto.setVisibility(View.VISIBLE);
                            feedbackIcon.setVisibility(View.GONE);
                        });
                    }
                } catch (Exception ignored) {}
            }).start();
        } else if (!hasPhoto) {
            feedbackPhoto.setVisibility(View.GONE);
            feedbackIcon.setVisibility(View.VISIBLE);
        }

        if (isCheckIn && (result.isLate || result.isEarly)) {
            feedbackOverlay.setBackgroundColor(getColor(R.color.late_bg));
            feedbackIcon.setImageResource(R.drawable.ic_check);
            feedbackStatus.setText(getCheckedInText());
            feedbackStatus.setTextColor(getColor(R.color.error));
        } else if (isCheckIn) {
            feedbackOverlay.setBackgroundColor(getColor(R.color.check_in_bg));
            feedbackIcon.setImageResource(R.drawable.ic_check);
            feedbackStatus.setText(getCheckedInText());
            feedbackStatus.setTextColor(getColor(R.color.success));
        } else {
            feedbackOverlay.setBackgroundColor(getColor(R.color.check_out_bg));
            feedbackIcon.setImageResource(R.drawable.ic_checkout);
            feedbackStatus.setText(getCheckedOutText());
            feedbackStatus.setTextColor(getColor(R.color.info));
        }

        feedbackName.setText(result.employeeName != null ? result.employeeName : "");

        if (result.department != null && !result.department.isEmpty()) {
            feedbackDept.setText(result.department);
            feedbackDept.setVisibility(View.VISIBLE);
        } else {
            feedbackDept.setVisibility(View.GONE);
        }

        feedbackTime.setText(new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date()));
        feedbackCardId.setText("Card: " + cardId);

        if (result.isBirthday && result.birthdayMessage != null) {
            feedbackBirthday.setText(result.birthdayMessage);
            feedbackBirthday.setVisibility(View.VISIBLE);
        } else {
            feedbackBirthday.setVisibility(View.GONE);
        }

        if (result.forgotCheckout && result.forgotCheckoutMessage != null) {
            feedbackWarning.setText(result.forgotCheckoutMessage);
            feedbackWarning.setTextColor(getColor(R.color.warning));
            feedbackWarning.setVisibility(View.VISIBLE);
        } else if (result.isLate && result.lateMessage != null) {
            feedbackWarning.setText(result.lateMessage);
            feedbackWarning.setTextColor(getColor(R.color.error));
            feedbackWarning.setVisibility(View.VISIBLE);
        } else if (result.isEarly && result.earlyMessage != null) {
            feedbackWarning.setText(result.earlyMessage);
            feedbackWarning.setTextColor(getColor(R.color.error));
            feedbackWarning.setVisibility(View.VISIBLE);
        } else {
            feedbackWarning.setVisibility(View.GONE);
        }

        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(this::hideFeedback, FEEDBACK_DURATION);
        handler.postDelayed(syncRunnable, SYNC_INTERVAL);
    }

    private void showLocalFeedback(String cardId) {
        DatabaseHelper.Employee employee = db.getOrCreateEmployee(cardId);
        String type = db.recordAttendance(cardId);
        boolean isCheckIn = "CHECK_IN".equals(type);

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String firstName = employee.name.contains(" ")
                ? employee.name.substring(0, employee.name.indexOf(" "))
                : employee.name;

        if (isCheckIn) {
            String welcomeMsg = prefs.getString(PREF_WELCOME_MESSAGE, "Welcome!");
            feedbackWelcome.setText(welcomeMsg.replace("{name}", firstName));
        } else {
            String checkoutMsg = prefs.getString(PREF_MSG_CHECKOUT, "See you tomorrow, {name}!");
            feedbackWelcome.setText(checkoutMsg.replace("{name}", firstName));
        }

        boolean hasPhoto = false;
        if (employee.photoPath != null && !employee.photoPath.isEmpty()) {
            File photoFile = new File(employee.photoPath);
            if (photoFile.exists()) {
                Bitmap bm = BitmapFactory.decodeFile(employee.photoPath);
                if (bm != null) {
                    feedbackPhoto.setImageBitmap(bm);
                    feedbackPhoto.setVisibility(View.VISIBLE);
                    feedbackIcon.setVisibility(View.GONE);
                    hasPhoto = true;
                }
            }
        }
        if (!hasPhoto) {
            feedbackPhoto.setVisibility(View.GONE);
            feedbackIcon.setVisibility(View.VISIBLE);
        }

        if (isCheckIn) {
            feedbackOverlay.setBackgroundColor(getColor(R.color.check_in_bg));
            feedbackIcon.setImageResource(R.drawable.ic_check);
            feedbackStatus.setText(getCheckedInText());
            feedbackStatus.setTextColor(getColor(R.color.success));
        } else {
            feedbackOverlay.setBackgroundColor(getColor(R.color.check_out_bg));
            feedbackIcon.setImageResource(R.drawable.ic_checkout);
            feedbackStatus.setText(getCheckedOutText());
            feedbackStatus.setTextColor(getColor(R.color.warning));
        }

        feedbackName.setText(employee.name);

        if (employee.department != null && !employee.department.isEmpty()) {
            feedbackDept.setText(employee.department);
            feedbackDept.setVisibility(View.VISIBLE);
        } else {
            feedbackDept.setVisibility(View.GONE);
        }

        feedbackTime.setText(new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date()));
        feedbackCardId.setText("Card: " + employee.cardId);

        if (isBirthday(employee.dateOfBirth)) {
            feedbackBirthday.setText("Happy Birthday, " + firstName + "!");
            feedbackBirthday.setVisibility(View.VISIBLE);
        } else {
            feedbackBirthday.setVisibility(View.GONE);
        }

        if (isCheckIn && employee.checkInTime != null && !employee.checkInTime.isEmpty()) {
            String[] warningResult = getScheduleWarning(employee);
            if (warningResult != null) {
                feedbackWarning.setText(warningResult[0]);
                feedbackWarning.setVisibility(View.VISIBLE);
                if ("late".equals(warningResult[1])) {
                    feedbackWarning.setTextColor(getColor(R.color.error));
                } else if ("early".equals(warningResult[1])) {
                    feedbackWarning.setTextColor(getColor(R.color.info));
                } else {
                    feedbackWarning.setTextColor(getColor(R.color.warning));
                }
            } else {
                feedbackWarning.setVisibility(View.GONE);
            }
        } else {
            feedbackWarning.setVisibility(View.GONE);
        }

        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(this::hideFeedback, FEEDBACK_DURATION);
        handler.postDelayed(syncRunnable, SYNC_INTERVAL);
    }

    private boolean isBirthday(String dob) {
        if (dob == null || dob.isEmpty()) return false;
        try {
            String[] parts = dob.split("-");
            if (parts.length < 3) return false;
            int month = Integer.parseInt(parts[1]);
            int day = Integer.parseInt(parts[2]);
            Calendar today = Calendar.getInstance();
            return today.get(Calendar.MONTH) + 1 == month
                    && today.get(Calendar.DAY_OF_MONTH) == day;
        } catch (Exception e) {
            return false;
        }
    }

    private String[] getScheduleWarning(DatabaseHelper.Employee employee) {
        try {
            SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            Calendar today = Calendar.getInstance();
            int dayOfWeek = today.get(Calendar.DAY_OF_WEEK);
            int serverDay = dayOfWeek - 1;

            if (employee.scheduleDays != null && !employee.scheduleDays.isEmpty()) {
                String[] days = employee.scheduleDays.split(",");
                boolean isWorkDay = false;
                for (String d : days) {
                    try {
                        if (Integer.parseInt(d.trim()) == serverDay) {
                            isWorkDay = true;
                            break;
                        }
                    } catch (NumberFormatException ignored) {}
                }
                if (!isWorkDay) return new String[]{"Not a scheduled work day", "warning"};
            }

            String[] timeParts = employee.checkInTime.split(":");
            int schedHour = Integer.parseInt(timeParts[0]);
            int schedMin = Integer.parseInt(timeParts[1]);

            int currentHour = today.get(Calendar.HOUR_OF_DAY);
            int currentMin = today.get(Calendar.MINUTE);

            int schedMinutes = schedHour * 60 + schedMin;
            int currentMinutes = currentHour * 60 + currentMin;
            int diff = currentMinutes - schedMinutes;

            String firstName = employee.name.contains(" ")
                    ? employee.name.substring(0, employee.name.indexOf(" "))
                    : employee.name;

            if (diff > employee.graceMinutes) {
                String template = prefs.getString(PREF_MSG_LATE, "You are {minutes} min late. Scheduled: {time}");
                String msg = template.replace("{minutes}", String.valueOf(diff))
                        .replace("{time}", employee.checkInTime)
                        .replace("{name}", firstName);
                return new String[]{msg, "late"};
            } else if (diff < -30) {
                String template = prefs.getString(PREF_MSG_EARLY, "Early departure by {minutes} min");
                String msg = template.replace("{minutes}", String.valueOf(-diff))
                        .replace("{time}", employee.checkInTime)
                        .replace("{name}", firstName);
                return new String[]{msg, "early"};
            }

            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private void hideFeedback() {
        feedbackOverlay.setVisibility(View.GONE);
        mainScreen.setVisibility(View.VISIBLE);
        hideSystemUI();
        startClockUpdater();
    }

    private void showPasscodeDialog() {
        passcodeOverlay.setVisibility(View.VISIBLE);
        mainScreen.setVisibility(View.GONE);
        passcodeInput.setText("");
        passcodeError.setVisibility(View.GONE);
        passcodeInput.requestFocus();

        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(passcodeInput, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void hidePasscodeDialog() {
        passcodeOverlay.setVisibility(View.GONE);
        mainScreen.setVisibility(View.VISIBLE);
        passcodeInput.setText("");

        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(passcodeInput.getWindowToken(), 0);
        }
        hideSystemUI();
    }

    private void checkPasscode() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String savedPasscode = prefs.getString(PREF_PASSCODE, DEFAULT_PASSCODE);
        String entered = passcodeInput.getText().toString().trim();

        if (entered.equals(savedPasscode)) {
            hidePasscodeDialog();
            stopLockTaskIfRunning();
            Intent intent = new Intent(this, AdminActivity.class);
            startActivity(intent);
        } else {
            passcodeError.setText("Wrong passcode");
            passcodeError.setVisibility(View.VISIBLE);
            passcodeInput.setText("");
            vibrate();
        }
    }

    private void vibrate() {
        Vibrator vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        if (vibrator != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(150, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                vibrator.vibrate(150);
            }
        }
    }

    private byte[] rotateJpeg(byte[] jpegData, int sensorRotation) {
        try {
            Bitmap bm = BitmapFactory.decodeByteArray(jpegData, 0, jpegData.length);
            if (bm == null) return jpegData;
            int w = bm.getWidth();
            int h = bm.getHeight();
            Matrix matrix = new Matrix();
            // If landscape (width > height), rotate to portrait
            if (w > h) {
                matrix.postRotate(90);
            } else if (sensorRotation != 0) {
                matrix.postRotate(sensorRotation);
            }
            Bitmap rotated = Bitmap.createBitmap(bm, 0, 0, w, h, matrix, true);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            rotated.compress(Bitmap.CompressFormat.JPEG, 85, baos);
            bm.recycle();
            rotated.recycle();
            return baos.toByteArray();
        } catch (Exception e) {
            return jpegData;
        }
    }

    private void playTapSound() {
        if (!soundEnabled) return;
        try {
            SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);

            int startHour = prefs.getInt(PREF_SOUND_START, 8);
            int endHour = prefs.getInt(PREF_SOUND_END, 16);
            int currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);

            if (currentHour < startHour || currentHour >= endHour) return;

            ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_ALARM, 100);
            tg.startTone(ToneGenerator.TONE_CDMA_CONFIRM, 300);
            handler.postDelayed(() -> { try { tg.release(); } catch (Exception e) {} }, 600);
        } catch (Exception ignored) {}
    }

    @Override
    public void onBackPressed() {
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
                keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
                keyCode == KeyEvent.KEYCODE_HOME ||
                keyCode == KeyEvent.KEYCODE_POWER) {
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_POWER) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemUI();
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < bytes.length; i++) {
            if (i > 0) sb.append(":");
            sb.append(String.format("%02X", bytes[i]));
        }
        return sb.toString();
    }
}
