package se.bergmancoding.tapin.api;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import se.bergmancoding.tapin.db.DatabaseHelper;

public class ServerSync {

    private static final String PREFS_NAME = "tapin_prefs";
    private static final String PREF_SERVER_URL = "server_url";
    private static final String PREF_API_KEY = "api_key";
    private static final String PREF_LAST_SYNC = "last_sync";

    private final Context context;
    private final OkHttpClient client;
    private final DatabaseHelper db;

    public interface SyncCallback {
        void onSuccess(int employeeCount);
        void onError(String message);
    }

    public ServerSync(Context context) {
        this.context = context.getApplicationContext();
        this.db = DatabaseHelper.getInstance(context);
        this.client = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build();
    }

    public String getServerUrl() {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(PREF_SERVER_URL, "https://skylarkmedia.se/tapin/api");
    }

    public String getApiKey() {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(PREF_API_KEY, "nfc-jktv-api-2024");
    }

    public void sync(SyncCallback callback) {
        new Thread(() -> {
            try {
                String serverUrl = getServerUrl();
                String apiKey = getApiKey();

                Request request = new Request.Builder()
                        .url(serverUrl + "/employees?category=Employees")
                        .addHeader("x-api-key", apiKey)
                        .build();

                Response response = client.newCall(request).execute();
                if (!response.isSuccessful()) {
                    String msg = "Server returned " + response.code();
                    response.close();
                    callback.onError(msg);
                    return;
                }

                String body = response.body() != null ? response.body().string() : "";
                response.close();

                JSONObject json = new JSONObject(body);
                JSONArray employees = json.getJSONArray("employees");

                int count = 0;
                for (int i = 0; i < employees.length(); i++) {
                    JSONObject emp = employees.getJSONObject(i);
                    int serverId = emp.getInt("id");
                    String nfcUid = emp.optString("nfc_uid", null);
                    if (nfcUid == null || nfcUid.isEmpty() || "null".equals(nfcUid)) {
                        nfcUid = null;
                    }

                    String firstName = emp.optString("first_name", "");
                    String lastName = emp.optString("last_name", "");
                    String name = (firstName + " " + lastName).trim();
                    if (name.isEmpty()) name = "Unknown";
                    String department = emp.optString("department_name", "");
                    String dob = emp.optString("date_of_birth", null);
                    if ("null".equals(dob) || (dob != null && dob.isEmpty())) dob = null;
                    String photoPath = emp.optString("photo_path", null);
                    if ("null".equals(photoPath) || (photoPath != null && photoPath.isEmpty())) photoPath = null;

                    String checkIn = null, checkOut = null;
                    int graceMins = 15;
                    String scheduleDays = "1,2,3,4,5";

                    try {
                        Request schedReq = new Request.Builder()
                                .url(serverUrl + "/employees/" + serverId + "/schedules")
                                .addHeader("x-api-key", apiKey)
                                .build();
                        Response schedResp = client.newCall(schedReq).execute();
                        if (schedResp.isSuccessful() && schedResp.body() != null) {
                            JSONObject schedJson = new JSONObject(schedResp.body().string());
                            JSONArray schedules = schedJson.getJSONArray("schedules");
                            if (schedules.length() > 0) {
                                JSONObject sched = schedules.getJSONObject(0);
                                checkIn = sched.optString("check_in_time", null);
                                checkOut = sched.optString("check_out_time", null);
                                graceMins = sched.optInt("grace_minutes", 15);
                                scheduleDays = sched.optString("days", "1,2,3,4,5");
                            }
                        }
                        schedResp.close();
                    } catch (Exception ignored) {}

                    String localPhotoPath = null;
                    if (photoPath != null) {
                        localPhotoPath = downloadPhoto(serverUrl, apiKey, photoPath);
                    }

                    db.upsertServerEmployee(nfcUid, serverId, name, department, dob,
                            localPhotoPath, checkIn, checkOut, graceMins, scheduleDays);
                    count++;
                }

                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putLong(PREF_LAST_SYNC, System.currentTimeMillis())
                        .apply();

                callback.onSuccess(count);

            } catch (Exception e) {
                callback.onError(e.getMessage() != null ? e.getMessage() : "Unknown error");
            }
        }).start();
    }

    private String downloadPhoto(String serverUrl, String apiKey, String photoPath) {
        try {
            File photosDir = new File(context.getFilesDir(), "photos");
            if (!photosDir.exists()) photosDir.mkdirs();
            File photoFile = new File(photosDir, photoPath);

            if (photoFile.exists() && photoFile.length() > 0) {
                return photoFile.getAbsolutePath();
            }

            String baseUrl = serverUrl.replaceAll("/api/?$", "");
            String photoUrl = baseUrl + "/uploads/photos/" + photoPath;

            Request request = new Request.Builder()
                    .url(photoUrl)
                    .addHeader("x-api-key", apiKey)
                    .build();

            Response response = client.newCall(request).execute();
            if (!response.isSuccessful() || response.body() == null) {
                response.close();
                return null;
            }

            try (InputStream is = response.body().byteStream();
                 FileOutputStream fos = new FileOutputStream(photoFile)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = is.read(buffer)) != -1) {
                    fos.write(buffer, 0, read);
                }
            }
            response.close();

            return photoFile.getAbsolutePath();
        } catch (Exception e) {
            return null;
        }
    }

    public static class TapResult {
        public boolean success;
        public String action;
        public String message;
        public boolean isBirthday;
        public String birthdayMessage;
        public String employeeName;
        public String department;
        public String photoUrl;
        public String timestamp;
        public boolean isLate;
        public int lateMinutes;
        public String lateMessage;
        public boolean isEarly;
        public int earlyMinutes;
        public String earlyMessage;
        public String scheduleStart;
        public boolean forgotCheckout;
        public String forgotCheckoutMessage;
        public String error;
    }

    public interface TapCallback {
        void onResult(TapResult result);
    }

    public void tap(String nfcUid, TapCallback callback) { tap(nfcUid, null, callback); }

    public void tap(String nfcUid, byte[] photoBytes, TapCallback callback) {
        new Thread(() -> {
            try {
                String serverUrl = getServerUrl();
                String apiKey = getApiKey();

                RequestBody requestBody;
                if (photoBytes != null && photoBytes.length > 0) {
                    requestBody = new okhttp3.MultipartBody.Builder()
                            .setType(okhttp3.MultipartBody.FORM)
                            .addFormDataPart("nfc_uid", nfcUid)
                            .addFormDataPart("device_id", "kiosk-android")
                            .addFormDataPart("photo", "tap.jpg", RequestBody.create(photoBytes, MediaType.parse("image/jpeg")))
                            .build();
                } else {
                    JSONObject body = new JSONObject();
                    body.put("nfc_uid", nfcUid);
                    body.put("device_id", "kiosk-android");
                    requestBody = RequestBody.create(body.toString(), MediaType.parse("application/json"));
                }

                Request request = new Request.Builder()
                        .url(serverUrl + "/attendance/tap")
                        .addHeader("x-api-key", apiKey)
                        .post(requestBody)
                        .build();

                Response response = client.newCall(request).execute();
                String respBody = response.body() != null ? response.body().string() : "";
                int code = response.code();
                response.close();

                TapResult result = new TapResult();

                if (code == 404) {
                    result.success = false;
                    result.error = "Card not registered on server";
                    callback.onResult(result);
                    return;
                }
                if (code == 429) {
                    result.success = false;
                    result.error = "cooldown";
                    callback.onResult(result);
                    return;
                }

                JSONObject json = new JSONObject(respBody);
                result.success = json.optBoolean("success", false);

                if (result.success) {
                    result.action = json.optString("action", "check_in");
                    result.message = json.optString("message", "");
                    result.isBirthday = json.optBoolean("is_birthday", false);
                    result.birthdayMessage = json.optString("birthday_message", null);
                    result.isLate = json.optBoolean("is_late", false);
                    result.lateMinutes = json.optInt("late_minutes", 0);
                    result.lateMessage = json.optString("late_message", null);
                    result.isEarly = json.optBoolean("is_early", false);
                    result.earlyMinutes = json.optInt("early_minutes", 0);
                    result.earlyMessage = json.optString("early_message", null);
                    result.scheduleStart = json.optString("schedule_start", null);
                    result.forgotCheckout = json.optBoolean("forgot_checkout", false);
                    result.forgotCheckoutMessage = json.optString("forgot_checkout_message", null);
                    result.timestamp = json.optString("timestamp", "");

                    JSONObject emp = json.optJSONObject("employee");
                    if (emp != null) {
                        String fn = emp.optString("first_name", "");
                        String ln = emp.optString("last_name", "");
                        result.employeeName = (fn + " " + ln).trim();
                        result.department = emp.optString("department", "");
                        result.photoUrl = emp.optString("photo_url", null);
                        if ("null".equals(result.photoUrl)) result.photoUrl = null;
                    }
                } else {
                    result.error = json.optString("error", "Unknown error");
                }

                callback.onResult(result);

            } catch (Exception e) {
                TapResult result = new TapResult();
                result.success = false;
                result.error = e.getMessage() != null ? e.getMessage() : "Network error";
                callback.onResult(result);
            }
        }).start();
    }

    public void uploadTapPhoto(String nfcUid, byte[] photoBytes) {
        new Thread(() -> {
            try {
                String serverUrl = getServerUrl();
                String apiKey = getApiKey();
                RequestBody body = new okhttp3.MultipartBody.Builder()
                        .setType(okhttp3.MultipartBody.FORM)
                        .addFormDataPart("nfc_uid", nfcUid)
                        .addFormDataPart("device_id", "kiosk-android")
                        .addFormDataPart("photo", "tap.jpg", RequestBody.create(photoBytes, MediaType.parse("image/jpeg")))
                        .build();
                Request request = new Request.Builder()
                        .url(serverUrl + "/attendance/tap-photo")
                        .addHeader("x-api-key", apiKey)
                        .post(body)
                        .build();
                client.newCall(request).execute().close();
            } catch (Exception ignored) {}
        }).start();
    }

    public String getLastSyncTime() {
        long ts = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getLong(PREF_LAST_SYNC, 0);
        if (ts == 0) return "Never";
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());
        return sdf.format(new Date(ts));
    }
}
