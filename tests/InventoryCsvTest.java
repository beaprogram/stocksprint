package dev.beaprogram.stocksprint;

import java.io.StringReader;

final class InventoryCsvTest {
    public static void main(String[] arguments) throws Exception {
        var rows = InventoryCsv.parse(new StringReader("\ufeffsku,product,expected\r\ncab-11,\"Cable, \"\"USB-C\"\"\",9\r\nlmp-32,=1+2,0"));
        assert rows.size() == 2;
        assert rows.get(0).sku().equals("CAB-11");
        assert rows.get(0).product().equals("Cable, \"USB-C\"");
        assert rows.get(1).expected() == 0;
        assert InventoryCsv.reportText(rows.get(1).product()).equals("'=1+2");
        try {
            InventoryCsv.parse(new StringReader("sku,product,expected\nA9,Bolt,5\na9,Washers,6\n"));
            throw new AssertionError("duplicate accepted");
        } catch (IllegalArgumentException error) {
            assert error.getMessage().contains("Duplicate");
        }
        try {
            InventoryCsv.parse(new StringReader("sku,product,expected\nA9,\"bad,5"));
            throw new AssertionError("unterminated quote accepted");
        } catch (IllegalArgumentException error) {
            assert error.getMessage().contains("quoted field");
        }
        System.out.println("StockSprint CSV imports and report safety passed");
    }
}
