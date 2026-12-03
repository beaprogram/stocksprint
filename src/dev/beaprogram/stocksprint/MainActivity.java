package dev.beaprogram.stocksprint;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.provider.OpenableColumns;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.util.List;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public final class MainActivity extends Activity {
    static final int EXPORT = 1;
    static final int IMPORT = 2;
    static final int INK = Color.rgb(30, 49, 55);
    static final int TEAL = Color.rgb(25, 90, 88);
    Inventory inventory;
    LinearLayout content;
    TextView liveStatus;
    String sku;
    long cycleId;
    boolean choosingCycle;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(TEAL);
        getWindow().setNavigationBarColor(TEAL);
        inventory = new Inventory(this);
        cycleId = saved == null ? inventory.cycles().get(0).id() : saved.getLong("cycle");
        if (saved != null) sku = saved.getString("sku");
        if (sku == null) dashboard(""); else detail(sku, "");
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("sku", sku);
        state.putLong("cycle", cycleId);
    }

    @Override public void onBackPressed() {
        if (!choosingCycle && sku == null) super.onBackPressed(); else dashboard("");
    }

    @Override protected void onDestroy() {
        inventory.close();
        super.onDestroy();
    }

    int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private TextView line(String value, int size, boolean bold) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(INK);
        if (bold) label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        label.setPadding(0, dp(5), 0, dp(5));
        content.addView(label);
        return label;
    }

    private void heading(String value, int size) {
        TextView heading = line(value, size, true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) heading.setAccessibilityHeading(true);
    }

    private void button(String title, Runnable action) {
        Button button = new Button(this);
        button.setText(title);
        button.setAllCaps(false);
        button.setMinHeight(dp(48));
        if (title.equals("Import inventory CSV") || title.equals("Record count") || title.equals("Export CSV")) {
            button.setBackgroundTintList(ColorStateList.valueOf(TEAL));
            button.setTextColor(Color.WHITE);
        }
        button.setOnClickListener(view -> action.run());
        content.addView(button, new LinearLayout.LayoutParams(-1, -2));
    }

    private void base(String heading, String message) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(22), dp(20), dp(22), dp(22));
        content.setBackgroundColor(Color.rgb(239, 246, 246));
        scroll.addView(content);
        setContentView(scroll);
        line("STOCKSPRINT  /  INVENTORY", 13, true);
        heading(heading, 30);
        liveStatus = line(message, 16, false);
        liveStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    }

    private void dashboard(String message) {
        sku = null;
        choosingCycle = false;
        Inventory.Cycle cycle = inventory.cycle(cycleId);
        boolean closed = cycle.closed();
        base(closed ? "Cycle count closed" : "Cycle count", message);
        line(cycle.name(), 16, true);
        for (Inventory.Item item : inventory.items(cycleId)) {
            button(item.product() + " · " + item.state(), () -> detail(item.sku(), ""));
        }
        if (closed) {
            button("Export CSV", () -> {
                Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("text/csv");
                intent.putExtra(Intent.EXTRA_TITLE, "stocksprint.csv");
                startActivityForResult(intent, EXPORT);
            });
        } else {
            button("Close cycle", () -> new AlertDialog.Builder(this)
                .setTitle("Close this cycle?").setMessage("The audit will be locked and available to export.")
                .setNegativeButton("Keep open", null).setPositiveButton("Close cycle", (dialog, which) -> {
                    try { inventory.closeRound(cycleId); dashboard("All items are reconciled."); }
                    catch (IllegalStateException error) { liveStatus.setText(error.getMessage()); }
                }).show());
        }
        button("Import inventory CSV", () -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            startActivityForResult(intent, IMPORT);
        });
        button("Inventory cycles", this::showCycles);
    }

    private void showCycles() {
        choosingCycle = true;
        base("Inventory cycles", "Choose a cycle to continue counting or export a closed cycle.");
        for (Inventory.Cycle cycle : inventory.cycles()) {
            button(cycle.name() + (cycle.closed() ? " · Closed" : " · Open"), () -> {
                cycleId = cycle.id();
                dashboard("");
            });
        }
        button("Back to cycle", () -> dashboard(""));
    }

    private EditText field(String label, int type) {
        EditText input = new EditText(this);
        input.setId(View.generateViewId());
        input.setSingleLine();
        input.setInputType(type);
        input.setHint(label);
        line(label, 16, true).setLabelFor(input.getId());
        input.setContentDescription(label);
        content.addView(input, new LinearLayout.LayoutParams(-1, -2));
        return input;
    }

    private void detail(String selected, String message) {
        sku = selected;
        Inventory.Item item = inventory.find(cycleId, selected);
        base(item.product(), message);
        line(item.sku() + " · " + item.state(), 18, true);
        line("Expected quantity: " + item.expected(), 17, false);
        if (!inventory.cycle(cycleId).closed() && !item.state().equals("Reconciled")) {
            EditText observer = field("Observer initials", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
            EditText amount = field("Observed quantity", InputType.TYPE_CLASS_NUMBER);
            button("Record count", () -> {
                try {
                    int quantity = Integer.parseInt(amount.getText().toString());
                    String state = inventory.record(cycleId, selected, observer.getText().toString(), quantity);
                    dashboard("Count saved · " + state);
                } catch (NumberFormatException error) {
                    liveStatus.setText("Enter a whole quantity from 0 to 99999.");
                } catch (IllegalArgumentException | IllegalStateException error) { liveStatus.setText(error.getMessage()); }
            });
        }
        heading("Count history", 18);
        for (String observation : inventory.history(cycleId, selected)) line(observation, 15, false);
        button("Back to cycle", () -> dashboard(""));
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (request == IMPORT) {
            importInventory(data);
            return;
        }
        if (request != EXPORT) return;
        try (OutputStream output = getContentResolver().openOutputStream(data.getData(), "w")) {
            if (output == null) throw new IOException("No output stream");
            output.write(inventory.report(cycleId).getBytes(StandardCharsets.UTF_8));
            dashboard("Exported audit CSV.");
        } catch (IOException | IllegalStateException error) {
            dashboard("The report could not be exported. Try a different destination.");
        }
    }

    private void importInventory(Intent data) {
        try (InputStream input = getContentResolver().openInputStream(data.getData())) {
            if (input == null) throw new IOException("No input stream");
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] bytes = new byte[4096];
            int length;
            while ((length = input.read(bytes)) != -1) {
                if (buffer.size() + length > InventoryCsv.MAX_BYTES) {
                    throw new IllegalArgumentException("Choose an inventory CSV under 160 KB.");
                }
                buffer.write(bytes, 0, length);
            }
            String text = new String(buffer.toByteArray(), StandardCharsets.UTF_8);
            List<InventoryCsv.Stock> stock = InventoryCsv.parse(new StringReader(text));
            String title = "Imported inventory";
            try (Cursor names = getContentResolver().query(data.getData(), new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (names != null && names.moveToFirst() && !names.isNull(0)) {
                    String displayName = names.getString(0).replaceAll("(?i)\\.csv$", "");
                    String clean = displayName.replaceAll("[\\p{Cntrl}]", "").trim();
                    if (!clean.isEmpty()) title = clean.substring(0, Math.min(clean.length(), 70));
                }
            }
            cycleId = inventory.importCycle(title, stock);
            dashboard("Imported " + stock.size() + " stock items.");
        } catch (IllegalArgumentException error) {
            dashboard(error.getMessage());
        } catch (IOException | SecurityException error) {
            dashboard("The inventory could not be read. Choose a CSV file you can open.");
        }
    }
}
