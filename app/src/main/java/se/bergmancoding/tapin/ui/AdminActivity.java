package se.bergmancoding.tapin.ui;

import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import se.bergmancoding.tapin.R;
import se.bergmancoding.tapin.api.ServerSync;
import se.bergmancoding.tapin.db.DatabaseHelper;

public class AdminActivity extends AppCompatActivity {

    private static final String PREFS_NAME = "tapin_prefs";
    private static final String PREF_PASSCODE = "admin_passcode";
    private static final String PREF_COMPANY_NAME = "company_name";
    private static final String PREF_WELCOME_MESSAGE = "welcome_message";
    private static final String PREF_SERVER_URL = "server_url";
    private static final String PREF_API_KEY = "api_key";
    private static final String PREF_MSG_CHECKOUT = "msg_checkout";
    private static final String PREF_MSG_LATE = "msg_late";
    private static final String PREF_MSG_EARLY = "msg_early";
    private static final String PREF_MSG_NO_CHECKOUT = "msg_no_checkout";
    private static final String PREF_TAP_PROMPT = "tap_prompt";
    private static final String PREF_CHECKIN_TEXT = "checkin_text";
    private static final String PREF_CHECKOUT_TEXT = "checkout_text";
    private static final String PREF_LANGUAGE = "language";
    private static final String PREF_LOGO_PATH = "logo_path";
    private static final int PICK_LOGO_REQUEST = 1001;

    private static final String[] LANGUAGE_LABELS = {
            "English", "Swedish (Svenska)", "Danish (Dansk)",
            "Norwegian (Norsk)", "Icelandic (Islenska)", "German (Deutsch)"
    };
    private static final String[] LANGUAGE_CODES = {
            "en", "sv", "da", "nb", "is", "de"
    };

    private DatabaseHelper db;
    private ServerSync serverSync;
    private EditText companyNameInput;
    private EditText welcomeMessageInput;
    private EditText passcodeSettingInput;
    private EditText serverUrlInput;
    private EditText apiKeyInput;
    private TextView lastSyncText;
    private TextView syncStatus;
    private LinearLayout employeeList;
    private EditText tapPromptInput;
    private EditText checkinTextInput;
    private EditText checkoutTextInput;
    private EditText checkoutMsgInput;
    private EditText lateMsgInput;
    private EditText earlyMsgInput;
    private EditText noCheckoutMsgInput;
    private Spinner languageSpinner;
    private ImageView logoPreview;

    private NfcAdapter nfcAdapter;
    private PendingIntent nfcPendingIntent;
    private IntentFilter[] nfcIntentFilters;
    private boolean nfcScanning = false;
    private DatabaseHelper.Employee scanTargetEmployee = null;
    private AlertDialog scanDialog = null;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final OkHttpClient httpClient = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_admin);

        db = DatabaseHelper.getInstance(this);
        serverSync = new ServerSync(this);

        companyNameInput = findViewById(R.id.companyNameInput);
        welcomeMessageInput = findViewById(R.id.welcomeMessageInput);
        passcodeSettingInput = findViewById(R.id.passcodeSettingInput);
        serverUrlInput = findViewById(R.id.serverUrlInput);
        apiKeyInput = findViewById(R.id.apiKeyInput);
        lastSyncText = findViewById(R.id.lastSyncText);
        syncStatus = findViewById(R.id.syncStatus);
        employeeList = findViewById(R.id.employeeList);

        tapPromptInput = findViewById(R.id.tapPromptInput);
        checkinTextInput = findViewById(R.id.checkinTextInput);
        checkoutTextInput = findViewById(R.id.checkoutTextInput);
        checkoutMsgInput = findViewById(R.id.checkoutMsgInput);
        lateMsgInput = findViewById(R.id.lateMsgInput);
        earlyMsgInput = findViewById(R.id.earlyMsgInput);
        noCheckoutMsgInput = findViewById(R.id.noCheckoutMsgInput);

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        companyNameInput.setText(prefs.getString(PREF_COMPANY_NAME, "TapIn"));
        welcomeMessageInput.setText(prefs.getString(PREF_WELCOME_MESSAGE, "Welcome!"));
        passcodeSettingInput.setText(prefs.getString(PREF_PASSCODE, "1234"));
        serverUrlInput.setText(prefs.getString(PREF_SERVER_URL, "https://skylarkmedia.se/tapin/api"));
        apiKeyInput.setText(prefs.getString(PREF_API_KEY, "nfc-jktv-api-2024"));
        tapPromptInput.setText(prefs.getString(PREF_TAP_PROMPT, "Tap your NFC card"));
        checkinTextInput.setText(prefs.getString(PREF_CHECKIN_TEXT, "CHECKED IN"));
        checkoutTextInput.setText(prefs.getString(PREF_CHECKOUT_TEXT, "CHECKED OUT"));
        checkoutMsgInput.setText(prefs.getString(PREF_MSG_CHECKOUT, "See you tomorrow, {name}!"));
        lateMsgInput.setText(prefs.getString(PREF_MSG_LATE, "You are {minutes} min late. Scheduled: {time}"));
        earlyMsgInput.setText(prefs.getString(PREF_MSG_EARLY, "Early departure by {minutes} min"));
        noCheckoutMsgInput.setText(prefs.getString(PREF_MSG_NO_CHECKOUT, "Please remember to check out!"));
        lastSyncText.setText("Last sync: " + serverSync.getLastSyncTime());

        languageSpinner = findViewById(R.id.languageSpinner);
        ArrayAdapter<String> langAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, LANGUAGE_LABELS);
        langAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        languageSpinner.setAdapter(langAdapter);
        String savedLang = prefs.getString(PREF_LANGUAGE, "en");
        for (int i = 0; i < LANGUAGE_CODES.length; i++) {
            if (LANGUAGE_CODES[i].equals(savedLang)) {
                languageSpinner.setSelection(i);
                break;
            }
        }

        logoPreview = findViewById(R.id.logoPreview);
        loadLogoPreview(prefs);

        Button pickLogoBtn = findViewById(R.id.pickLogoBtn);
        pickLogoBtn.setOnClickListener(v -> {
            Intent pickIntent = new Intent(Intent.ACTION_GET_CONTENT);
            pickIntent.setType("image/*");
            startActivityForResult(pickIntent, PICK_LOGO_REQUEST);
        });

        Button removeLogoBtn = findViewById(R.id.removeLogoBtn);
        removeLogoBtn.setOnClickListener(v -> {
            prefs.edit().remove(PREF_LOGO_PATH).apply();
            String oldPath = prefs.getString(PREF_LOGO_PATH, null);
            if (oldPath != null) new File(oldPath).delete();
            logoPreview.setImageBitmap(null);
            Toast.makeText(this, "Logo removed", Toast.LENGTH_SHORT).show();
        });

        Button saveBtn = findViewById(R.id.saveSettingsBtn);
        saveBtn.setOnClickListener(v -> saveSettings());

        Button backBtn = findViewById(R.id.backToKioskBtn);
        backBtn.setOnClickListener(v -> finish());

        Button lockKioskBtn = findViewById(R.id.lockKioskBtn);
        lockKioskBtn.setOnClickListener(v -> {
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().putBoolean("kiosk_pin_on_return", true).apply();
            Toast.makeText(this, "Kiosk will be locked. Use Back+Recent Apps + your PIN to unlock.", Toast.LENGTH_LONG).show();
            finish();
        });

        Button exportBtn = findViewById(R.id.exportLogBtn);
        exportBtn.setOnClickListener(v -> exportLog());

        Button saveServerBtn = findViewById(R.id.saveServerBtn);
        saveServerBtn.setOnClickListener(v -> saveServerSettings());

        Button syncNowBtn = findViewById(R.id.syncNowBtn);
        syncNowBtn.setOnClickListener(v -> syncNow());

        Button saveMessagesBtn = findViewById(R.id.saveMessagesBtn);
        saveMessagesBtn.setOnClickListener(v -> saveMessages());

        // Add system buttons programmatically
        try {
            LinearLayout empList = findViewById(R.id.employeeList);
            if (empList != null && empList.getParent() instanceof LinearLayout) {
                LinearLayout parent = (LinearLayout) empList.getParent();

                // Sound settings
                TextView soundTitle = new TextView(this);
                soundTitle.setText("Sound Settings");
                soundTitle.setTextColor(Color.parseColor("#00D4FF"));
                soundTitle.setTextSize(16);
                soundTitle.setPadding(0, 32, 0, 12);
                parent.addView(soundTitle);

                SharedPreferences sp = getSharedPreferences("tapin_prefs", MODE_PRIVATE);
                android.widget.Switch soundSwitch = new android.widget.Switch(this);
                soundSwitch.setText("Check-in/out Sound");
                soundSwitch.setTextColor(Color.WHITE);
                soundSwitch.setChecked(sp.getBoolean("sound_enabled", true));
                soundSwitch.setOnCheckedChangeListener((btn, checked) ->
                    sp.edit().putBoolean("sound_enabled", checked).apply());
                parent.addView(soundSwitch);

                TextView timeLabel = new TextView(this);
                timeLabel.setText("Sound active hours (default 08:00 - 16:00)");
                timeLabel.setTextColor(Color.parseColor("#94a3b8"));
                timeLabel.setPadding(0, 8, 0, 4);
                parent.addView(timeLabel);

                LinearLayout timeRow = new LinearLayout(this);
                timeRow.setOrientation(LinearLayout.HORIZONTAL);
                timeRow.setGravity(android.view.Gravity.CENTER_VERTICAL);

                TextView fromLabel = new TextView(this);
                fromLabel.setText("From: ");
                fromLabel.setTextColor(Color.WHITE);
                timeRow.addView(fromLabel);

                android.widget.Spinner startSpinner = new android.widget.Spinner(this);
                String[] hours = new String[24];
                for (int i = 0; i < 24; i++) hours[i] = String.format("%02d:00", i);
                android.widget.ArrayAdapter<String> hourAdapter = new android.widget.ArrayAdapter<>(this, android.R.layout.simple_spinner_item, hours);
                hourAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                startSpinner.setAdapter(hourAdapter);
                startSpinner.setSelection(sp.getInt("sound_start_hour", 8));
                startSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
                    public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) { sp.edit().putInt("sound_start_hour", pos).apply(); }
                    public void onNothingSelected(android.widget.AdapterView<?> p) {}
                });
                timeRow.addView(startSpinner);

                TextView toLabel = new TextView(this);
                toLabel.setText("  To: ");
                toLabel.setTextColor(Color.WHITE);
                timeRow.addView(toLabel);

                android.widget.Spinner endSpinner = new android.widget.Spinner(this);
                endSpinner.setAdapter(hourAdapter);
                endSpinner.setSelection(sp.getInt("sound_end_hour", 16));
                endSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
                    public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) { sp.edit().putInt("sound_end_hour", pos).apply(); }
                    public void onNothingSelected(android.widget.AdapterView<?> p) {}
                });
                timeRow.addView(endSpinner);
                parent.addView(timeRow);

                Button settingsBtn = new Button(this);
                settingsBtn.setText("Open Android Settings");
                settingsBtn.setTextColor(Color.WHITE);
                settingsBtn.setBackgroundColor(Color.parseColor("#334155"));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.topMargin = 24;
                settingsBtn.setLayoutParams(lp);
                settingsBtn.setOnClickListener(v ->
                    startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)));
                parent.addView(settingsBtn);

                Button exitBtn = new Button(this);
                exitBtn.setText("Exit Kiosk Mode");
                exitBtn.setTextColor(Color.WHITE);
                exitBtn.setBackgroundColor(Color.parseColor("#B91C1C"));
                LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp2.topMargin = 16;
                lp2.bottomMargin = 48;
                exitBtn.setLayoutParams(lp2);
                exitBtn.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("Exit Kiosk Mode")
                    .setMessage("Close TapIn and return to Android home screen?")
                    .setPositiveButton("Exit", (d, w) -> finishAffinity())
                    .setNegativeButton("Cancel", null)
                    .show());
                parent.addView(exitBtn);
            }
        } catch (Exception ignored) {}

        setupNfc();
        loadEmployees();
    }

    private void setupNfc() {
        nfcAdapter = NfcAdapter.getDefaultAdapter(this);
        if (nfcAdapter == null) return;

        Intent nfcIntent = new Intent(this, getClass()).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = android.os.Build.VERSION.SDK_INT >= 31
                ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE
                : PendingIntent.FLAG_UPDATE_CURRENT;
        nfcPendingIntent = PendingIntent.getActivity(this, 0, nfcIntent, flags);

        nfcIntentFilters = new IntentFilter[]{
                new IntentFilter(NfcAdapter.ACTION_TAG_DISCOVERED),
                new IntentFilter(NfcAdapter.ACTION_NDEF_DISCOVERED),
                new IntentFilter(NfcAdapter.ACTION_TECH_DISCOVERED)
        };
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (nfcAdapter != null && nfcAdapter.isEnabled()) {
            nfcAdapter.enableForegroundDispatch(this, nfcPendingIntent, nfcIntentFilters, null);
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
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);

        String action = intent.getAction();
        if (!NfcAdapter.ACTION_TAG_DISCOVERED.equals(action)
                && !NfcAdapter.ACTION_NDEF_DISCOVERED.equals(action)
                && !NfcAdapter.ACTION_TECH_DISCOVERED.equals(action)) {
            return;
        }

        Tag tag;
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            tag = intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag.class);
        } else {
            tag = intent.getParcelableExtra(NfcAdapter.EXTRA_TAG);
        }
        if (tag == null) return;

        String uid = bytesToHex(tag.getId());

        if (nfcScanning && scanTargetEmployee != null) {
            DatabaseHelper.Employee target = scanTargetEmployee;
            stopNfcScan();
            assignCardToServer(target, uid);
        } else {
            Toast.makeText(this, "Card detected: " + uid + "\nTap NFC button on an employee first to assign.", Toast.LENGTH_LONG).show();
        }
    }

    private void startNfcScan(DatabaseHelper.Employee emp) {
        if (nfcAdapter == null) {
            Toast.makeText(this, "NFC not available on this device", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!nfcAdapter.isEnabled()) {
            Toast.makeText(this, "NFC is disabled. Enable it in Settings.", Toast.LENGTH_SHORT).show();
            return;
        }

        scanTargetEmployee = emp;
        nfcScanning = true;
        nfcAdapter.enableForegroundDispatch(this, nfcPendingIntent, nfcIntentFilters, null);

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Scan NFC Card");
        builder.setMessage("Tap the NFC card on the device to assign it to " + emp.name);
        builder.setCancelable(false);
        builder.setNegativeButton("Cancel", (d, w) -> stopNfcScan());
        scanDialog = builder.show();
    }

    private void stopNfcScan() {
        nfcScanning = false;
        scanTargetEmployee = null;
        if (scanDialog != null && scanDialog.isShowing()) {
            scanDialog.dismiss();
            scanDialog = null;
        }
    }

    private void showCardOptionsDialog(DatabaseHelper.Employee emp) {
        if (emp.serverId <= 0) {
            Toast.makeText(this, "Sync from server first to manage NFC cards", Toast.LENGTH_SHORT).show();
            return;
        }

        boolean hasCard = emp.cardId != null && !emp.cardId.isEmpty();
        String title = emp.name + (hasCard ? "\nCurrent card: " + emp.cardId : "\nNo card assigned");
        String[] options;

        if (hasCard) {
            options = new String[]{"Scan NFC Card (reassign)", "Enter UID Manually", "Remove Card"};
        } else {
            options = new String[]{"Scan NFC Card", "Enter UID Manually"};
        }

        new AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(options, (d, which) -> {
                    if (which == 0) {
                        startNfcScan(emp);
                    } else if (which == 1) {
                        showManualUidDialog(emp);
                    } else if (which == 2) {
                        confirmRemoveCard(emp);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showManualUidDialog(DatabaseHelper.Employee emp) {
        EditText input = new EditText(this);
        input.setHint("e.g. A1:B2:C3:D4");
        input.setTextColor(Color.BLACK);
        input.setPadding(40, 20, 40, 20);

        new AlertDialog.Builder(this)
                .setTitle("Enter NFC UID")
                .setMessage("Enter the card UID for " + emp.name)
                .setView(input)
                .setPositiveButton("Assign", (d, w) -> {
                    String uid = input.getText().toString().trim().toUpperCase(Locale.US);
                    if (uid.isEmpty()) {
                        Toast.makeText(this, "UID cannot be empty", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    assignCardToServer(emp, uid);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmRemoveCard(DatabaseHelper.Employee emp) {
        new AlertDialog.Builder(this)
                .setTitle("Remove NFC Card")
                .setMessage("Remove the NFC card from " + emp.name + "?\n\nCurrent UID: " + emp.cardId)
                .setPositiveButton("Remove", (d, w) -> removeCardFromServer(emp))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void assignCardToServer(DatabaseHelper.Employee emp, String uid) {
        Toast.makeText(this, "Assigning card " + uid + " ...", Toast.LENGTH_SHORT).show();

        executor.execute(() -> {
            try {
                SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
                String serverUrl = prefs.getString(PREF_SERVER_URL, "https://skylarkmedia.se/tapin/api");
                String apiKey = prefs.getString(PREF_API_KEY, "nfc-jktv-api-2024");

                JSONObject body = new JSONObject();
                body.put("nfc_uid", uid);

                Request request = new Request.Builder()
                        .url(serverUrl + "/employees/" + emp.serverId + "/card")
                        .addHeader("x-api-key", apiKey)
                        .addHeader("Accept", "application/json")
                        .post(RequestBody.create(body.toString(), MediaType.parse("application/json")))
                        .build();

                Response response = httpClient.newCall(request).execute();
                int code = response.code();
                String respBody = response.body() != null ? response.body().string() : "";
                response.close();

                runOnUiThread(() -> {
                    if (code >= 200 && code < 300) {
                        Toast.makeText(this, "Card assigned to " + emp.name, Toast.LENGTH_SHORT).show();
                        syncNow();
                    } else {
                        String errorMsg = "Server error (code " + code + ")";
                        try {
                            JSONObject json = new JSONObject(respBody);
                            if (json.has("error")) errorMsg = json.getString("error");
                            else if (json.has("message")) errorMsg = json.getString("message");
                        } catch (Exception ignored) {}
                        Toast.makeText(this, errorMsg, Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() ->
                        Toast.makeText(this, "Network error: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void removeCardFromServer(DatabaseHelper.Employee emp) {
        Toast.makeText(this, "Removing card...", Toast.LENGTH_SHORT).show();

        executor.execute(() -> {
            try {
                SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
                String serverUrl = prefs.getString(PREF_SERVER_URL, "https://skylarkmedia.se/tapin/api");
                String apiKey = prefs.getString(PREF_API_KEY, "nfc-jktv-api-2024");

                Request request = new Request.Builder()
                        .url(serverUrl + "/employees/" + emp.serverId + "/card")
                        .addHeader("x-api-key", apiKey)
                        .addHeader("Accept", "application/json")
                        .delete()
                        .build();

                Response response = httpClient.newCall(request).execute();
                int code = response.code();
                response.close();

                runOnUiThread(() -> {
                    if (code >= 200 && code < 300) {
                        Toast.makeText(this, "Card removed from " + emp.name, Toast.LENGTH_SHORT).show();
                        syncNow();
                    } else {
                        Toast.makeText(this, "Failed to remove card (code " + code + ")", Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() ->
                        Toast.makeText(this, "Network error: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    private String getAttendanceWarning(DatabaseHelper.Employee emp, boolean hasCard, boolean checkedIn, boolean checkedOut) {
        if (!hasCard) return null;
        try {
            String nowTime = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
            int nowMins = timeToMinutes(nowTime);

            String checkInTs = db.getFirstCheckInToday(emp.cardId);
            String checkOutTs = db.getLastCheckOutToday(emp.cardId);
            int schedInMins = emp.checkInTime != null ? timeToMinutes(emp.checkInTime) : -1;
            int schedOutMins = emp.checkOutTime != null ? timeToMinutes(emp.checkOutTime) : -1;

            StringBuilder warnings = new StringBuilder();

            if (checkInTs != null && schedInMins >= 0) {
                String actualIn = checkInTs.length() >= 16 ? checkInTs.substring(11, 16) : null;
                if (actualIn != null) {
                    int actualInMins = timeToMinutes(actualIn);
                    int lateBy = actualInMins - schedInMins - emp.graceMinutes;
                    if (lateBy > 0) {
                        warnings.append("Late check-in: ").append(actualIn)
                                .append(" (").append(lateBy).append(" min late)");
                    }
                }
            }

            if (checkOutTs != null && schedOutMins >= 0) {
                String actualOut = checkOutTs.length() >= 16 ? checkOutTs.substring(11, 16) : null;
                if (actualOut != null) {
                    int actualOutMins = timeToMinutes(actualOut);
                    int earlyBy = schedOutMins - actualOutMins;
                    if (earlyBy > 0) {
                        if (warnings.length() > 0) warnings.append(" | ");
                        warnings.append("Early check-out: ").append(actualOut)
                                .append(" (").append(earlyBy).append(" min early)");
                    }
                }
            }

            if (checkedIn && schedOutMins >= 0 && nowMins > schedOutMins + 30 && checkOutTs == null) {
                if (warnings.length() > 0) warnings.append(" | ");
                warnings.append("No check-out recorded");
            }

            return warnings.length() > 0 ? warnings.toString() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private int timeToMinutes(String time) {
        String[] parts = time.split(":");
        return Integer.parseInt(parts[0]) * 60 + Integer.parseInt(parts[1]);
    }

    private boolean isBirthdayToday(String dateOfBirth) {
        if (dateOfBirth == null || dateOfBirth.isEmpty()) return false;
        try {
            String today = new SimpleDateFormat("MM-dd", Locale.US).format(new Date());
            String dob = dateOfBirth.length() >= 10 ? dateOfBirth.substring(5, 10) : dateOfBirth;
            return today.equals(dob);
        } catch (Exception e) {
            return false;
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < bytes.length; i++) {
            if (i > 0) sb.append(':');
            sb.append(String.format(Locale.US, "%02X", bytes[i] & 0xFF));
        }
        return sb.toString();
    }

    private void saveSettings() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String name = companyNameInput.getText().toString().trim();
        String welcome = welcomeMessageInput.getText().toString().trim();
        String passcode = passcodeSettingInput.getText().toString().trim();

        if (name.isEmpty()) name = "TapIn";
        if (welcome.isEmpty()) welcome = "Welcome!";
        if (passcode.isEmpty() || passcode.length() < 4) {
            Toast.makeText(this, "Passcode must be at least 4 digits", Toast.LENGTH_SHORT).show();
            return;
        }

        int langIndex = languageSpinner.getSelectedItemPosition();
        String langCode = langIndex >= 0 && langIndex < LANGUAGE_CODES.length
                ? LANGUAGE_CODES[langIndex] : "en";

        prefs.edit()
                .putString(PREF_COMPANY_NAME, name)
                .putString(PREF_WELCOME_MESSAGE, welcome)
                .putString(PREF_PASSCODE, passcode)
                .putString(PREF_LANGUAGE, langCode)
                .apply();

        Toast.makeText(this, "Settings saved!", Toast.LENGTH_SHORT).show();
    }

    private void loadLogoPreview(SharedPreferences prefs) {
        String logoPath = prefs.getString(PREF_LOGO_PATH, null);
        if (logoPath != null) {
            File f = new File(logoPath);
            if (f.exists()) {
                Bitmap bm = BitmapFactory.decodeFile(logoPath);
                if (bm != null) {
                    logoPreview.setImageBitmap(bm);
                    return;
                }
            }
        }
        logoPreview.setImageResource(0);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_LOGO_REQUEST && resultCode == Activity.RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri == null) return;
            try {
                InputStream is = getContentResolver().openInputStream(uri);
                if (is == null) return;
                Bitmap bm = BitmapFactory.decodeStream(is);
                is.close();
                if (bm == null) return;

                File logoFile = new File(getFilesDir(), "company_logo.png");
                FileOutputStream fos = new FileOutputStream(logoFile);
                bm.compress(Bitmap.CompressFormat.PNG, 90, fos);
                fos.close();

                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                        .putString(PREF_LOGO_PATH, logoFile.getAbsolutePath())
                        .apply();

                logoPreview.setImageBitmap(bm);
                Toast.makeText(this, "Logo saved!", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "Failed to load logo: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }
    }

    private void saveMessages() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String tapPrompt = tapPromptInput.getText().toString().trim();
        String checkinText = checkinTextInput.getText().toString().trim();
        String checkoutText = checkoutTextInput.getText().toString().trim();
        if (tapPrompt.isEmpty()) tapPrompt = "Tap your NFC card";
        if (checkinText.isEmpty()) checkinText = "CHECKED IN";
        if (checkoutText.isEmpty()) checkoutText = "CHECKED OUT";

        prefs.edit()
                .putString(PREF_TAP_PROMPT, tapPrompt)
                .putString(PREF_CHECKIN_TEXT, checkinText)
                .putString(PREF_CHECKOUT_TEXT, checkoutText)
                .putString(PREF_MSG_CHECKOUT, checkoutMsgInput.getText().toString().trim())
                .putString(PREF_MSG_LATE, lateMsgInput.getText().toString().trim())
                .putString(PREF_MSG_EARLY, earlyMsgInput.getText().toString().trim())
                .putString(PREF_MSG_NO_CHECKOUT, noCheckoutMsgInput.getText().toString().trim())
                .apply();
        Toast.makeText(this, "Messages saved!", Toast.LENGTH_SHORT).show();
    }

    private void saveServerSettings() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String url = serverUrlInput.getText().toString().trim();
        String key = apiKeyInput.getText().toString().trim();

        if (url.isEmpty()) {
            Toast.makeText(this, "Server URL is required", Toast.LENGTH_SHORT).show();
            return;
        }

        prefs.edit()
                .putString(PREF_SERVER_URL, url)
                .putString(PREF_API_KEY, key)
                .apply();

        Toast.makeText(this, "Server settings saved!", Toast.LENGTH_SHORT).show();
    }

    private void syncNow() {
        syncStatus.setText("Syncing...");
        syncStatus.setTextColor(getColor(R.color.info));
        syncStatus.setVisibility(View.VISIBLE);

        serverSync.sync(new ServerSync.SyncCallback() {
            @Override
            public void onSuccess(int employeeCount) {
                runOnUiThread(() -> {
                    syncStatus.setText("Synced " + employeeCount + " employees successfully!");
                    syncStatus.setTextColor(getColor(R.color.success));
                    lastSyncText.setText("Last sync: " + serverSync.getLastSyncTime());
                    loadEmployees();
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    syncStatus.setText("Sync failed: " + message);
                    syncStatus.setTextColor(getColor(R.color.error));
                });
            }
        });
    }

    private void loadEmployees() {
        employeeList.removeAllViews();
        List<DatabaseHelper.Employee> employees = db.getAllEmployees();

        if (employees.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No employees registered yet.\nTap an NFC card on the kiosk to register,\nor sync from server.");
            empty.setTextColor(getColor(R.color.text_muted));
            empty.setPadding(0, 24, 0, 24);
            employeeList.addView(empty);
            return;
        }

        for (DatabaseHelper.Employee emp : employees) {
            addEmployeeRow(emp);
        }
    }

    private void addEmployeeRow(DatabaseHelper.Employee emp) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundColor(getColor(R.color.bg_surface));
        row.setPadding(16, 14, 16, 14);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowParams.bottomMargin = 8;
        row.setLayoutParams(rowParams);

        View statusDot = new View(this);
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(12, 12);
        dotParams.rightMargin = 12;
        statusDot.setLayoutParams(dotParams);
        boolean hasCard = emp.cardId != null && !emp.cardId.isEmpty();
        boolean checkedIn = hasCard && db.isCheckedIn(emp.cardId);
        String lastAction = hasCard ? db.getLastActionToday(emp.cardId) : null;
        boolean checkedOut = "CHECK_OUT".equals(lastAction);
        statusDot.setBackgroundColor(hasCard ? getColor(R.color.success) : getColor(R.color.text_muted));
        row.addView(statusDot);

        if (emp.photoPath != null && !emp.photoPath.isEmpty()) {
            File photoFile = new File(emp.photoPath);
            if (photoFile.exists()) {
                Bitmap bm = BitmapFactory.decodeFile(emp.photoPath);
                if (bm != null) {
                    ImageView photo = new ImageView(this);
                    LinearLayout.LayoutParams photoParams = new LinearLayout.LayoutParams(48, 48);
                    photoParams.rightMargin = 12;
                    photo.setLayoutParams(photoParams);
                    photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    photo.setImageBitmap(bm);
                    row.addView(photo);
                }
            }
        }

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams infoParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        info.setLayoutParams(infoParams);

        boolean isBirthday = isBirthdayToday(emp.dateOfBirth);

        TextView nameView = new TextView(this);
        nameView.setText(isBirthday ? emp.name + " 🎂" : emp.name);
        nameView.setTextColor(isBirthday ? getColor(R.color.birthday) : getColor(R.color.text_primary));
        nameView.setTextSize(14);
        info.addView(nameView);

        StringBuilder detailText = new StringBuilder();
        detailText.append("Card: ").append(hasCard ? emp.cardId : "No card assigned");
        if (checkedIn) detailText.append(" - Checked In");
        else if (checkedOut) detailText.append(" - Checked Out");
        if (emp.department != null && !emp.department.isEmpty()) {
            detailText.append(" | ").append(emp.department);
        }
        if (emp.checkInTime != null && !emp.checkInTime.isEmpty()) {
            detailText.append(" | Schedule: ").append(emp.checkInTime);
            if (emp.checkOutTime != null) detailText.append("-").append(emp.checkOutTime);
        }

        TextView cardView = new TextView(this);
        cardView.setText(detailText.toString());
        cardView.setTextColor(getColor(R.color.text_muted));
        cardView.setTextSize(11);
        info.addView(cardView);

        String warning = getAttendanceWarning(emp, hasCard, checkedIn, checkedOut);
        if (warning != null) {
            TextView warningView = new TextView(this);
            warningView.setText(warning);
            warningView.setTextColor(getColor(R.color.warning));
            warningView.setTextSize(11);
            warningView.setPadding(0, 4, 0, 0);
            info.addView(warningView);
        }

        row.addView(info);

        Button nfcBtn = new Button(this);
        nfcBtn.setText("NFC");
        nfcBtn.setTextSize(11);
        nfcBtn.setTextColor(getColor(R.color.accent));
        nfcBtn.setBackgroundColor(Color.TRANSPARENT);
        nfcBtn.setPadding(8, 0, 8, 0);
        nfcBtn.setOnClickListener(v -> showCardOptionsDialog(emp));
        row.addView(nfcBtn);

        Button editBtn = new Button(this);
        editBtn.setText("Edit");
        editBtn.setTextSize(11);
        editBtn.setTextColor(getColor(R.color.accent));
        editBtn.setBackgroundColor(Color.TRANSPARENT);
        editBtn.setPadding(8, 0, 8, 0);
        editBtn.setOnClickListener(v -> showEditDialog(emp));
        row.addView(editBtn);

        Button delBtn = new Button(this);
        delBtn.setText("Del");
        delBtn.setTextSize(11);
        delBtn.setTextColor(getColor(R.color.error));
        delBtn.setBackgroundColor(Color.TRANSPARENT);
        delBtn.setPadding(8, 0, 8, 0);
        delBtn.setOnClickListener(v -> {
            new AlertDialog.Builder(this)
                    .setTitle("Delete Employee")
                    .setMessage("Delete " + emp.name + " and all their attendance records?")
                    .setPositiveButton("Delete", (d, w) -> {
                        db.deleteEmployee(emp.cardId);
                        loadEmployees();
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        });
        row.addView(delBtn);

        employeeList.addView(row);
    }

    private void showEditDialog(DatabaseHelper.Employee emp) {
        EditText input = new EditText(this);
        input.setText(emp.name);
        input.setTextColor(Color.BLACK);
        input.setPadding(40, 20, 40, 20);

        new AlertDialog.Builder(this)
                .setTitle("Edit Employee Name")
                .setMessage("Card: " + emp.cardId)
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (!name.isEmpty()) {
                        db.updateEmployeeName(emp.cardId, name);
                        loadEmployees();
                        Toast.makeText(this, "Name updated", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void exportLog() {
        String csv = db.getExportCSV();
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("Attendance Log", csv));
            Toast.makeText(this, "Attendance log copied to clipboard!\n" +
                    "Paste it in a text file or spreadsheet.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdown();
    }
}
