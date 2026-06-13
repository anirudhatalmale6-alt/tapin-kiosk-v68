package se.bergmancoding.tapin.db;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class DatabaseHelper extends SQLiteOpenHelper {

    private static final String DB_NAME = "tapin_kiosk.db";
    private static final int DB_VERSION = 3;

    private static DatabaseHelper instance;

    public static synchronized DatabaseHelper getInstance(Context context) {
        if (instance == null) {
            instance = new DatabaseHelper(context.getApplicationContext());
        }
        return instance;
    }

    private DatabaseHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE employees (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "card_id TEXT UNIQUE," +
                "name TEXT NOT NULL DEFAULT 'Unknown'," +
                "created_at TEXT NOT NULL," +
                "server_id INTEGER UNIQUE," +
                "department TEXT," +
                "date_of_birth TEXT," +
                "photo_path TEXT," +
                "check_in_time TEXT," +
                "check_out_time TEXT," +
                "grace_minutes INTEGER DEFAULT 15," +
                "schedule_days TEXT DEFAULT '1,2,3,4,5')");

        db.execSQL("CREATE TABLE attendance (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "card_id TEXT NOT NULL," +
                "type TEXT NOT NULL," +
                "timestamp TEXT NOT NULL)");

        db.execSQL("CREATE INDEX idx_attendance_card ON attendance(card_id)");
        db.execSQL("CREATE INDEX idx_attendance_time ON attendance(timestamp)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE employees ADD COLUMN server_id INTEGER");
            db.execSQL("ALTER TABLE employees ADD COLUMN department TEXT");
            db.execSQL("ALTER TABLE employees ADD COLUMN date_of_birth TEXT");
            db.execSQL("ALTER TABLE employees ADD COLUMN photo_path TEXT");
            db.execSQL("ALTER TABLE employees ADD COLUMN check_in_time TEXT");
            db.execSQL("ALTER TABLE employees ADD COLUMN check_out_time TEXT");
            db.execSQL("ALTER TABLE employees ADD COLUMN grace_minutes INTEGER DEFAULT 15");
            db.execSQL("ALTER TABLE employees ADD COLUMN schedule_days TEXT DEFAULT '1,2,3,4,5'");
        }
        if (oldVersion < 3) {
            db.execSQL("CREATE TABLE employees_new (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "card_id TEXT UNIQUE," +
                    "name TEXT NOT NULL DEFAULT 'Unknown'," +
                    "created_at TEXT NOT NULL," +
                    "server_id INTEGER UNIQUE," +
                    "department TEXT," +
                    "date_of_birth TEXT," +
                    "photo_path TEXT," +
                    "check_in_time TEXT," +
                    "check_out_time TEXT," +
                    "grace_minutes INTEGER DEFAULT 15," +
                    "schedule_days TEXT DEFAULT '1,2,3,4,5')");
            db.execSQL("INSERT INTO employees_new SELECT * FROM employees");
            db.execSQL("DROP TABLE employees");
            db.execSQL("ALTER TABLE employees_new RENAME TO employees");
        }
    }

    public Employee getOrCreateEmployee(String cardId) {
        SQLiteDatabase db = getWritableDatabase();
        Cursor c = db.rawQuery(
                "SELECT id, card_id, name, created_at, server_id, department, date_of_birth, " +
                "photo_path, check_in_time, check_out_time, grace_minutes, schedule_days " +
                "FROM employees WHERE card_id = ?",
                new String[]{cardId});
        if (c.moveToFirst()) {
            Employee emp = readEmployee(c);
            c.close();
            return emp;
        }
        c.close();

        ContentValues cv = new ContentValues();
        cv.put("card_id", cardId);
        cv.put("name", "Employee #" + cardId.substring(Math.max(0, cardId.length() - 4)));
        cv.put("created_at", now());
        long id = db.insert("employees", null, cv);
        return new Employee((int) id, cardId, cv.getAsString("name"), cv.getAsString("created_at"),
                0, null, null, null, null, null, 15, "1,2,3,4,5");
    }

    public void upsertServerEmployee(String cardId, int serverId, String name, String department,
                                      String dateOfBirth, String photoPath,
                                      String checkInTime, String checkOutTime,
                                      int graceMinutes, String scheduleDays) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        if (cardId != null) {
            cv.put("card_id", cardId);
        } else {
            cv.putNull("card_id");
        }
        cv.put("name", name);
        cv.put("server_id", serverId);
        cv.put("department", department);
        cv.put("date_of_birth", dateOfBirth);
        cv.put("photo_path", photoPath);
        cv.put("check_in_time", checkInTime);
        cv.put("check_out_time", checkOutTime);
        cv.put("grace_minutes", graceMinutes);
        cv.put("schedule_days", scheduleDays);

        Cursor c = db.rawQuery("SELECT id FROM employees WHERE server_id = ?",
                new String[]{String.valueOf(serverId)});
        if (c.moveToFirst()) {
            db.update("employees", cv, "server_id = ?", new String[]{String.valueOf(serverId)});
        } else if (cardId != null) {
            Cursor c2 = db.rawQuery("SELECT id FROM employees WHERE card_id = ?", new String[]{cardId});
            if (c2.moveToFirst()) {
                db.update("employees", cv, "card_id = ?", new String[]{cardId});
            } else {
                cv.put("created_at", now());
                db.insert("employees", null, cv);
            }
            c2.close();
        } else {
            cv.put("created_at", now());
            db.insert("employees", null, cv);
        }
        c.close();
    }

    public void updateEmployeeName(String cardId, String name) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("name", name);
        db.update("employees", cv, "card_id = ?", new String[]{cardId});
    }

    public List<Employee> getAllEmployees() {
        List<Employee> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT id, card_id, name, created_at, server_id, department, date_of_birth, " +
                "photo_path, check_in_time, check_out_time, grace_minutes, schedule_days " +
                "FROM employees ORDER BY name", null);
        while (c.moveToNext()) {
            list.add(readEmployee(c));
        }
        c.close();
        return list;
    }

    public void deleteEmployee(String cardId) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("employees", "card_id = ?", new String[]{cardId});
        db.delete("attendance", "card_id = ?", new String[]{cardId});
    }

    public String recordAttendance(String cardId) {
        String lastType = getLastActionToday(cardId);
        String type;
        if (lastType == null || lastType.equals("CHECK_OUT")) {
            type = "CHECK_IN";
        } else {
            type = "CHECK_OUT";
        }

        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("card_id", cardId);
        cv.put("type", type);
        cv.put("timestamp", now());
        db.insert("attendance", null, cv);

        return type;
    }

    public String getLastActionToday(String cardId) {
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date());
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT type FROM attendance WHERE card_id = ? AND timestamp LIKE ? ORDER BY timestamp DESC LIMIT 1",
                new String[]{cardId, today + "%"});
        String type = null;
        if (c.moveToFirst()) {
            type = c.getString(0);
        }
        c.close();
        return type;
    }

    public boolean isCheckedIn(String cardId) {
        String lastAction = getLastActionToday(cardId);
        return "CHECK_IN".equals(lastAction);
    }

    public String getFirstCheckInToday(String cardId) {
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date());
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT timestamp FROM attendance WHERE card_id = ? AND type = 'CHECK_IN' AND timestamp LIKE ? ORDER BY timestamp ASC LIMIT 1",
                new String[]{cardId, today + "%"});
        String ts = null;
        if (c.moveToFirst()) ts = c.getString(0);
        c.close();
        return ts;
    }

    public String getLastCheckOutToday(String cardId) {
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date());
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT timestamp FROM attendance WHERE card_id = ? AND type = 'CHECK_OUT' AND timestamp LIKE ? ORDER BY timestamp DESC LIMIT 1",
                new String[]{cardId, today + "%"});
        String ts = null;
        if (c.moveToFirst()) ts = c.getString(0);
        c.close();
        return ts;
    }

    public List<AttendanceRecord> getAttendanceLog(String cardId, int limit) {
        List<AttendanceRecord> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        String query;
        String[] args;
        if (cardId != null) {
            query = "SELECT a.id, a.card_id, e.name, a.type, a.timestamp FROM attendance a " +
                    "LEFT JOIN employees e ON a.card_id = e.card_id " +
                    "WHERE a.card_id = ? ORDER BY a.timestamp DESC LIMIT ?";
            args = new String[]{cardId, String.valueOf(limit)};
        } else {
            query = "SELECT a.id, a.card_id, e.name, a.type, a.timestamp FROM attendance a " +
                    "LEFT JOIN employees e ON a.card_id = e.card_id " +
                    "ORDER BY a.timestamp DESC LIMIT ?";
            args = new String[]{String.valueOf(limit)};
        }
        Cursor c = db.rawQuery(query, args);
        while (c.moveToNext()) {
            list.add(new AttendanceRecord(
                    c.getInt(0), c.getString(1), c.getString(2),
                    c.getString(3), c.getString(4)));
        }
        c.close();
        return list;
    }

    public String getExportCSV() {
        StringBuilder sb = new StringBuilder();
        sb.append("Date,Time,Employee,Card ID,Action\n");
        List<AttendanceRecord> records = getAttendanceLog(null, 10000);
        for (AttendanceRecord r : records) {
            String[] parts = r.timestamp.split(" ");
            sb.append(parts[0]).append(",")
                    .append(parts.length > 1 ? parts[1] : "").append(",")
                    .append(r.employeeName).append(",")
                    .append(r.cardId).append(",")
                    .append(r.type).append("\n");
        }
        return sb.toString();
    }

    private String now() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date());
    }

    private Employee readEmployee(Cursor c) {
        return new Employee(
                c.getInt(0), c.getString(1), c.getString(2), c.getString(3),
                c.isNull(4) ? 0 : c.getInt(4),
                c.getString(5), c.getString(6), c.getString(7),
                c.getString(8), c.getString(9),
                c.isNull(10) ? 15 : c.getInt(10),
                c.getString(11));
    }

    public static class Employee {
        public int id;
        public String cardId;
        public String name;
        public String createdAt;
        public int serverId;
        public String department;
        public String dateOfBirth;
        public String photoPath;
        public String checkInTime;
        public String checkOutTime;
        public int graceMinutes;
        public String scheduleDays;

        public Employee(int id, String cardId, String name, String createdAt,
                        int serverId, String department, String dateOfBirth, String photoPath,
                        String checkInTime, String checkOutTime, int graceMinutes, String scheduleDays) {
            this.id = id;
            this.cardId = cardId;
            this.name = name;
            this.createdAt = createdAt;
            this.serverId = serverId;
            this.department = department;
            this.dateOfBirth = dateOfBirth;
            this.photoPath = photoPath;
            this.checkInTime = checkInTime;
            this.checkOutTime = checkOutTime;
            this.graceMinutes = graceMinutes;
            this.scheduleDays = scheduleDays;
        }
    }

    public static class AttendanceRecord {
        public int id;
        public String cardId;
        public String employeeName;
        public String type;
        public String timestamp;

        public AttendanceRecord(int id, String cardId, String employeeName, String type, String timestamp) {
            this.id = id;
            this.cardId = cardId;
            this.employeeName = employeeName;
            this.type = type;
            this.timestamp = timestamp;
        }
    }
}
