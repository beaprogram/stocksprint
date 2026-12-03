package dev.beaprogram.stocksprint;

import java.io.IOException;
import java.io.PushbackReader;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

final class InventoryCsv {
    static final int MAX_BYTES = 160_000;
    static final int MAX_ITEMS = 200;
    record Stock(String sku, String product, int expected) {}

    private InventoryCsv() {}

    static List<Stock> parse(Reader input) throws IOException {
        PushbackReader reader = new PushbackReader(input, 1);
        ArrayList<Stock> stock = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        ArrayList<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false, quoteClosed = false, firstChar = true, header = false;
        int value;
        while ((value = reader.read()) != -1) {
            char ch = (char) value;
            if (firstChar && ch == '\ufeff') { firstChar = false; continue; }
            firstChar = false;
            if (quoted) {
                if (ch == '"') { quoted = false; quoteClosed = true; }
                else append(field, ch);
                continue;
            }
            if (quoteClosed && ch == '"') {
                append(field, '"');
                quoted = true;
                quoteClosed = false;
                continue;
            }
            if (ch == ',' || ch == '\r' || ch == '\n') {
                fields.add(field.toString().trim());
                if (fields.size() > 3) throw new IllegalArgumentException("Each row needs three columns.");
                field.setLength(0);
                quoteClosed = false;
                if (ch == ',') continue;
                if (ch == '\r') {
                    int next = reader.read();
                    if (next != -1 && next != '\n') reader.unread(next);
                }
                if (!header) { verifyHeader(fields); header = true; }
                else if (fields.size() != 1 || !fields.get(0).isEmpty()) addStock(stock, seen, fields);
                fields.clear();
            } else if (ch == '"' && field.length() == 0 && !quoteClosed) {
                quoted = true;
            } else if (!quoteClosed && ch != '"') {
                append(field, ch);
            } else {
                throw new IllegalArgumentException("Check the quotation marks in the CSV.");
            }
        }
        if (quoted) throw new IllegalArgumentException("A quoted field was left open.");
        if (quoteClosed || field.length() > 0 || !fields.isEmpty()) {
            fields.add(field.toString().trim());
            if (!header) verifyHeader(fields);
            else addStock(stock, seen, fields);
        }
        if (stock.isEmpty()) throw new IllegalArgumentException("Include at least one stock item.");
        return stock;
    }

    private static void append(StringBuilder field, char ch) {
        if (field.length() >= 120 || ch == 0) {
            throw new IllegalArgumentException("CSV fields can contain at most 120 readable characters.");
        }
        field.append(ch);
    }

    private static void verifyHeader(List<String> fields) {
        if (fields.size() != 3 || !fields.get(0).equalsIgnoreCase("sku") ||
            !fields.get(1).equalsIgnoreCase("product") || !fields.get(2).equalsIgnoreCase("expected")) {
            throw new IllegalArgumentException("Use the header sku,product,expected.");
        }
    }

    private static void addStock(List<Stock> rows, HashSet<String> seen, List<String> fields) {
        if (rows.size() >= MAX_ITEMS) throw new IllegalArgumentException("Include at most 200 stock items per cycle.");
        if (fields.size() != 3) throw new IllegalArgumentException("Each row needs three columns.");
        String sku = fields.get(0).toUpperCase(Locale.ROOT);
        String product = fields.get(1);
        String quantity = fields.get(2);
        if (!sku.matches("[A-Z0-9][A-Z0-9_.-]{0,39}") || product.isEmpty() || !quantity.matches("[0-9]{1,5}")) {
            throw new IllegalArgumentException("Each item needs a SKU, a product name, and an expected quantity from 0 to 99999.");
        }
        if (!seen.add(sku)) throw new IllegalArgumentException("Duplicate SKU: " + sku);
        rows.add(new Stock(sku, product, Integer.parseInt(quantity)));
    }

    static String reportText(String text) {
        String leading = text.trim();
        if (!leading.isEmpty() && "=+-@".indexOf(leading.charAt(0)) >= 0) return "'" + text;
        return text;
    }
}
