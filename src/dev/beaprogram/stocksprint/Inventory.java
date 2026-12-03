package dev.beaprogram.stocksprint;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;

final class Inventory extends SQLiteOpenHelper {
    record Item(String sku, String product, int expected, String state, String observer, Integer quantity) {}
    Inventory(Context context) { super(context, "cycle-count.db", null, 1); }

    @Override public void onConfigure(SQLiteDatabase db) { db.setForeignKeyConstraintsEnabled(true); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE item(sku TEXT PRIMARY KEY, product TEXT NOT NULL, expected INTEGER NOT NULL CHECK(expected>=0), state TEXT NOT NULL DEFAULT 'Not counted', observer TEXT, quantity INTEGER)");
        db.execSQL("CREATE TABLE audit(id INTEGER PRIMARY KEY, sku TEXT NOT NULL REFERENCES item(sku), observer TEXT NOT NULL, quantity INTEGER NOT NULL CHECK(quantity>=0), result TEXT NOT NULL, ts TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)");
        db.execSQL("CREATE TABLE round(id INTEGER PRIMARY KEY CHECK(id=1), closed INTEGER NOT NULL DEFAULT 0 CHECK(closed IN (0,1)))");
        db.execSQL("INSERT INTO round(id) VALUES(1)");
        db.execSQL("INSERT INTO item(sku,product,expected) VALUES('EL-104','Safety light',12),('LK-210','Locker key',8),('ST-305','Storage bin',5)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("No database migration is defined.");
    }

    boolean closed() {
        try (Cursor cursor = getReadableDatabase().rawQuery("SELECT closed FROM round WHERE id=1", null)) {
            cursor.moveToFirst();
            return cursor.getInt(0) == 1;
        }
    }

    private Item item(Cursor cursor) {
        return new Item(cursor.getString(0), cursor.getString(1), cursor.getInt(2), cursor.getString(3),
            cursor.getString(4), cursor.isNull(5) ? null : cursor.getInt(5));
    }

    List<Item> items() {
        ArrayList<Item> items = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().rawQuery("SELECT sku,product,expected,state,observer,quantity FROM item ORDER BY sku", null)) {
            while (cursor.moveToNext()) items.add(item(cursor));
        }
        return items;
    }

    Item find(String sku) {
        try (Cursor cursor = getReadableDatabase().rawQuery("SELECT sku,product,expected,state,observer,quantity FROM item WHERE sku=?", new String[]{sku})) {
            if (!cursor.moveToFirst()) throw new IllegalArgumentException("Unknown stock item.");
            return item(cursor);
        }
    }

    String record(String sku, String observer, int quantity) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (closed()) throw new IllegalStateException("This cycle count is closed.");
            Item item = find(sku);
            CountRules.Observation previous = item.quantity() == null ? null :
                new CountRules.Observation(item.observer(), item.quantity());
            CountRules.Decision choice = CountRules.record(item.expected(), previous, item.state().equals("Reconciled"), observer, quantity);
            ContentValues history = new ContentValues();
            history.put("sku", sku);
            history.put("observer", choice.actor());
            history.put("quantity", choice.quantity());
            history.put("result", choice.state());
            db.insertOrThrow("audit", null, history);
            ContentValues update = new ContentValues();
            update.put("observer", choice.actor());
            update.put("quantity", choice.quantity());
            update.put("state", choice.state());
            db.update("item", update, "sku=?", new String[]{sku});
            db.setTransactionSuccessful();
            return choice.state();
        } finally { db.endTransaction(); }
    }

    void closeRound() {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            try (Cursor cursor = db.rawQuery("SELECT count(*) FROM item WHERE state <> 'Reconciled'", null)) {
                cursor.moveToFirst();
                if (cursor.getInt(0) > 0) throw new IllegalStateException("Reconcile every item before closing the cycle.");
            }
            db.execSQL("UPDATE round SET closed=1 WHERE id=1");
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    List<String> history(String sku) {
        ArrayList<String> values = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().rawQuery("SELECT observer,quantity,result FROM audit WHERE sku=? ORDER BY id", new String[]{sku})) {
            while (cursor.moveToNext()) values.add(cursor.getString(0) + " · " + cursor.getInt(1) + " · " + cursor.getString(2));
        }
        return values;
    }

    String report() {
        if (!closed()) throw new IllegalStateException("Close the cycle before exporting.");
        StringBuilder csv = new StringBuilder("sku,product,expected,observed,variance,observer,decision,recorded_utc\r\n");
        try (Cursor cursor = getReadableDatabase().rawQuery(
            "SELECT a.sku,i.product,i.expected,a.quantity,a.quantity-i.expected,a.observer,a.result,a.ts FROM audit a JOIN item i USING(sku) ORDER BY a.id", null)) {
            while (cursor.moveToNext()) {
                for (int i=0; i<cursor.getColumnCount(); i++) {
                    if (i>0) csv.append(',');
                    csv.append('"').append(cursor.getString(i).replace("\"", "\"\"")).append('"');
                }
                csv.append("\r\n");
            }
        }
        return csv.toString();
    }
}
