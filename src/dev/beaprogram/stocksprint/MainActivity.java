package dev.beaprogram.stocksprint;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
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
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public final class MainActivity extends Activity {
    static final int EXPORT = 1;
    static final int INK = Color.rgb(30, 49, 55);
    static final int TEAL = Color.rgb(25, 90, 88);
    Inventory inventory;
    LinearLayout content;
    TextView liveStatus;
    String sku;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(TEAL);
        getWindow().setNavigationBarColor(TEAL);
        inventory = new Inventory(this);
        if (saved != null) sku = saved.getString("sku");
        if (sku == null) dashboard(""); else detail(sku, "");
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("sku", sku);
    }

    @Override public void onBackPressed() {
        if (sku == null) super.onBackPressed(); else dashboard("");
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
        boolean closed = inventory.closed();
        base(closed ? "Cycle count closed" : "Cycle count", message);
        for (Inventory.Item item : inventory.items()) {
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
                    try { inventory.closeRound(); dashboard("All items are reconciled."); }
                    catch (IllegalStateException error) { liveStatus.setText(error.getMessage()); }
                }).show());
        }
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
        Inventory.Item item = inventory.find(selected);
        base(item.product(), message);
        line(item.sku() + " · " + item.state(), 18, true);
        line("Expected quantity: " + item.expected(), 17, false);
        if (!inventory.closed() && !item.state().equals("Reconciled")) {
            EditText observer = field("Observer initials", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
            EditText amount = field("Observed quantity", InputType.TYPE_CLASS_NUMBER);
            button("Record count", () -> {
                try {
                    int quantity = Integer.parseInt(amount.getText().toString());
                    String state = inventory.record(selected, observer.getText().toString(), quantity);
                    dashboard("Count saved · " + state);
                } catch (NumberFormatException error) {
                    liveStatus.setText("Enter a whole quantity from 0 to 99999.");
                } catch (IllegalArgumentException | IllegalStateException error) { liveStatus.setText(error.getMessage()); }
            });
        }
        heading("Count history", 18);
        for (String observation : inventory.history(selected)) line(observation, 15, false);
        button("Back to cycle", () -> dashboard(""));
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != EXPORT || result != RESULT_OK || data == null || data.getData() == null) return;
        try (OutputStream output = getContentResolver().openOutputStream(data.getData(), "w")) {
            if (output == null) throw new IOException("No output stream");
            output.write(inventory.report().getBytes(StandardCharsets.UTF_8));
            dashboard("Exported audit CSV.");
        } catch (IOException | IllegalStateException error) {
            dashboard("The report could not be exported. Try a different destination.");
        }
    }
}
