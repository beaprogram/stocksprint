package dev.beaprogram.stocksprint;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;

final class Inventory extends SQLiteOpenHelper {
    record Cycle(long id, String name, boolean closed) {}
    record Item(String sku, String product, int expected, String state, String observer, Integer quantity) {}

    Inventory(Context context) { super(context, "cycle-count.db", null, 2); }

    @Override public void onConfigure(SQLiteDatabase db) { db.setForeignKeyConstraintsEnabled(true); }

    private void createTables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE cycle(id INTEGER PRIMARY KEY, name TEXT NOT NULL, closed INTEGER NOT NULL DEFAULT 0 CHECK(closed IN (0,1)))");
        db.execSQL("CREATE TABLE cycle_item(cycle_id INTEGER NOT NULL REFERENCES cycle(id), sku TEXT NOT NULL, product TEXT NOT NULL, expected INTEGER NOT NULL CHECK(expected>=0), state TEXT NOT NULL DEFAULT 'Not counted', observer TEXT, quantity INTEGER, PRIMARY KEY(cycle_id,sku))");
        db.execSQL("CREATE TABLE cycle_audit(id INTEGER PRIMARY KEY, cycle_id INTEGER NOT NULL, sku TEXT NOT NULL, observer TEXT NOT NULL, quantity INTEGER NOT NULL CHECK(quantity>=0), result TEXT NOT NULL, ts TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY(cycle_id,sku) REFERENCES cycle_item(cycle_id,sku))");
        db.execSQL("CREATE INDEX cycle_audit_by_item ON cycle_audit(cycle_id,sku,id)");
    }

    @Override public void onCreate(SQLiteDatabase db) {
        createTables(db);
        db.execSQL("INSERT INTO cycle(id,name) VALUES(1,'Sample inventory')");
        db.execSQL("INSERT INTO cycle_item(cycle_id,sku,product,expected) VALUES(1,'EL-104','Safety light',12),(1,'LK-210','Locker key',8),(1,'ST-305','Storage bin',5)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion != 1 || newVersion != 2) throw new IllegalStateException("Unsupported upgrade.");
        createTables(db);
        db.execSQL("INSERT INTO cycle(id,name,closed) SELECT id,'Sample inventory',closed FROM round");
        db.execSQL("INSERT INTO cycle_item(cycle_id,sku,product,expected,state,observer,quantity) SELECT 1,sku,product,expected,state,observer,quantity FROM item");
        db.execSQL("INSERT INTO cycle_audit(id,cycle_id,sku,observer,quantity,result,ts) SELECT id,1,sku,observer,quantity,result,ts FROM audit");
        db.execSQL("DROP TABLE audit");
        db.execSQL("DROP TABLE item");
        db.execSQL("DROP TABLE round");
    }

    List<Cycle> cycles() {
        ArrayList<Cycle> rounds = new ArrayList<>();
        try (Cursor result = getReadableDatabase().rawQuery("SELECT id,name,closed FROM cycle ORDER BY id DESC", null)) {
            while (result.moveToNext()) rounds.add(new Cycle(result.getLong(0), result.getString(1), result.getInt(2) == 1));
        }
        return rounds;
    }

    Cycle cycle(long cycleId) {
        try (Cursor result = getReadableDatabase().rawQuery("SELECT id,name,closed FROM cycle WHERE id=?", new String[]{Long.toString(cycleId)})) {
            if (!result.moveToFirst()) throw new IllegalArgumentException("Unknown cycle.");
            return new Cycle(result.getLong(0), result.getString(1), result.getInt(2) == 1);
        }
    }

    long importCycle(String name, List<InventoryCsv.Stock> stock) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues cycle = new ContentValues();
            cycle.put("name", name);
            long cycleId = db.insertOrThrow("cycle", null, cycle);
            for (InventoryCsv.Stock incoming : stock) {
                ContentValues item = new ContentValues();
                item.put("cycle_id", cycleId);
                item.put("sku", incoming.sku());
                item.put("product", incoming.product());
                item.put("expected", incoming.expected());
                db.insertOrThrow("cycle_item", null, item);
            }
            db.setTransactionSuccessful();
            return cycleId;
        } finally { db.endTransaction(); }
    }

    private Item item(Cursor cursor) {
        return new Item(cursor.getString(0), cursor.getString(1), cursor.getInt(2), cursor.getString(3),
            cursor.getString(4), cursor.isNull(5) ? null : cursor.getInt(5));
    }

    List<Item> items(long cycleId) {
        ArrayList<Item> items = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().rawQuery("SELECT sku,product,expected,state,observer,quantity FROM cycle_item WHERE cycle_id=? ORDER BY sku", new String[]{Long.toString(cycleId)})) {
            while (cursor.moveToNext()) items.add(item(cursor));
        }
        return items;
    }

    private String[] skuInCycle(long cycleId, String sku) { return new String[]{Long.toString(cycleId), sku}; }

    Item find(long cycleId, String sku) {
        try (Cursor cursor = getReadableDatabase().rawQuery("SELECT sku,product,expected,state,observer,quantity FROM cycle_item WHERE cycle_id=? AND sku=?", skuInCycle(cycleId, sku))) {
            if (!cursor.moveToFirst()) throw new IllegalArgumentException("Unknown stock item.");
            return item(cursor);
        }
    }

    String record(long cycleId, String sku, String observer, int quantity) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (cycle(cycleId).closed()) throw new IllegalStateException("This cycle count is closed.");
            Item item = find(cycleId, sku);
            CountRules.Observation previous = item.quantity() == null ? null :
                new CountRules.Observation(item.observer(), item.quantity());
            CountRules.Decision choice = CountRules.record(item.expected(), previous, item.state().equals("Reconciled"), observer, quantity);
            ContentValues history = new ContentValues();
            history.put("cycle_id", cycleId);
            history.put("sku", sku);
            history.put("observer", choice.actor());
            history.put("quantity", choice.quantity());
            history.put("result", choice.state());
            db.insertOrThrow("cycle_audit", null, history);
            ContentValues update = new ContentValues();
            update.put("observer", choice.actor());
            update.put("quantity", choice.quantity());
            update.put("state", choice.state());
            db.update("cycle_item", update, "cycle_id=? AND sku=?", skuInCycle(cycleId, sku));
            db.setTransactionSuccessful();
            return choice.state();
        } finally { db.endTransaction(); }
    }

    void closeRound(long cycleId) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            try (Cursor cursor = db.rawQuery("SELECT count(*) FROM cycle_item WHERE cycle_id=? AND state <> 'Reconciled'", new String[]{Long.toString(cycleId)})) {
                cursor.moveToFirst();
                if (cursor.getInt(0) > 0) throw new IllegalStateException("Reconcile every item before closing the cycle.");
            }
            db.execSQL("UPDATE cycle SET closed=1 WHERE id=?", new Object[]{cycleId});
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    List<String> history(long cycleId, String sku) {
        ArrayList<String> values = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().rawQuery("SELECT observer,quantity,result FROM cycle_audit WHERE cycle_id=? AND sku=? ORDER BY id", skuInCycle(cycleId, sku))) {
            while (cursor.moveToNext()) values.add(cursor.getString(0) + " · " + cursor.getInt(1) + " · " + cursor.getString(2));
        }
        return values;
    }

    String report(long cycleId) {
        Cycle round = cycle(cycleId);
        if (!round.closed()) throw new IllegalStateException("Close the cycle before exporting.");
        StringBuilder csv = new StringBuilder("sku,product,expected,observed,variance,observer,decision,recorded_utc\r\n");
        try (Cursor cursor = getReadableDatabase().rawQuery(
            "SELECT a.sku,i.product,i.expected,a.quantity,a.quantity-i.expected,a.observer,a.result,a.ts FROM cycle_audit a JOIN cycle_item i USING(cycle_id,sku) WHERE a.cycle_id=? ORDER BY a.id", new String[]{Long.toString(cycleId)})) {
            while (cursor.moveToNext()) {
                for (int i=0; i<cursor.getColumnCount(); i++) {
                    if (i>0) csv.append(',');
                    String value = cursor.getString(i);
                    if (i == 1) value = InventoryCsv.reportText(value);
                    csv.append('"').append(value.replace("\"", "\"\"")).append('"');
                }
                csv.append("\r\n");
            }
        }
        return csv.toString();
    }
}
