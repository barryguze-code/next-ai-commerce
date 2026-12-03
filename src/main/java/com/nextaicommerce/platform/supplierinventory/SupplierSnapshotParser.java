package com.nextaicommerce.platform.supplierinventory;

import com.nextaicommerce.platform.catalog.CatalogIdentity;
import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipInputStream;
import org.apache.poi.ss.usermodel.*;

/** A supplier export is evidence, not a receipt or a catalogue/price import. */
public final class SupplierSnapshotParser {
    private static final int MAX_FILE = 10 * 1024 * 1024;
    private static final int MAX_ROWS = 100_000;
    public record Item(int row, String itemCode, String itemKey, String upc, String description,
                       String brand, String size, String storage, String orderUnit, long quantity) {}
    public record Parsed(String fileSha256, String contentSha256, String sheet,
                         List<Item> items, List<String> errors) {
        public boolean valid() { return errors.isEmpty() && !items.isEmpty(); }
    }
    public Parsed parse(byte[] bytes, String filename) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_FILE)
            throw new IllegalArgumentException("Choose a nonempty XLSX file up to 10 MB.");
        if (filename == null || !filename.toLowerCase(Locale.ROOT).endsWith(".xlsx"))
            throw new IllegalArgumentException("Choose the supplier XLSX export.");
        checkArchive(bytes);
        var items = new ArrayList<Item>();
        var errors = new ArrayList<String>();
        var keys = new HashSet<String>();
        var format = new DataFormatter(Locale.ROOT);
        try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
            Sheet sheet = workbook.getSheet("ProductsList");
            if (sheet == null && workbook.getNumberOfSheets() == 1) sheet = workbook.getSheetAt(0);
            if (sheet == null) throw new IllegalArgumentException("The ProductsList sheet is missing.");
            var headers = new HashMap<String,Integer>();
            Row header = sheet.getRow(0);
            if (header == null) throw new IllegalArgumentException("The supplier header row is missing.");
            for (Cell cell : header) {
                String name = headerName(format.formatCellValue(cell));
                if (!name.isEmpty() && headers.put(name, cell.getColumnIndex()) != null)
                    throw new IllegalArgumentException("The export contains duplicate column headings.");
            }
            for (String required : List.of("qty on hand"))
                if (!headers.containsKey(required)) throw new IllegalArgumentException("The export is missing " + required + ".");
            if (!headers.containsKey("item #") && !headers.containsKey("upc #")) throw new IllegalArgumentException("The export needs Item # or UPC #.");
            if (sheet.getLastRowNum() > MAX_ROWS) throw new IllegalArgumentException("The export exceeds 100,000 rows.");
            for (int index = 1; index <= sheet.getLastRowNum(); index++) {
                Row row = sheet.getRow(index);
                if (row == null) continue;
                try {
                    String code = text(row, headers, "item #", format);
                    String quantity = text(row, headers, "qty on hand", format);
                    String description = text(row, headers, "description", format);
                    if (code.isBlank() && quantity.isBlank() && description.isBlank()) continue;
                    String upc = text(row, headers, "upc #", format);
                    if (!upc.isBlank() && !upc.matches("[0-9]{8}|[0-9]{12,14}"))
                        throw new IllegalArgumentException("UPC must retain its original digits.");
                    String key = code.isBlank() ? (upc.isBlank() ? "" : "UPC:"+"0".repeat(14-upc.length())+upc) : CatalogIdentity.vendorCode(code);
                    if (key.isBlank() || code.length()>160) throw new IllegalArgumentException("Item # or UPC # is missing or invalid.");
                    if (!keys.add(key)) throw new IllegalArgumentException("Item identity occurs more than once in this source scope.");
                    if (!quantity.matches("[0-9]+|[0-9]{1,3}(,[0-9]{3})+"))
                        throw new IllegalArgumentException("Qty on Hand must be a nonnegative whole source quantity.");
                    long count;
                    try { count = new BigDecimal(quantity.replace(",", "")).longValueExact(); }
                    catch (ArithmeticException ex) { throw new IllegalArgumentException("Qty on Hand is outside the supported whole-number range."); }
                    items.add(new Item(index + 1, code, key, upc, description,
                        text(row, headers, "brand", format), text(row, headers, "size", format),
                        text(row, headers, "storage label", format), text(row, headers, "pack size", format), count));
                } catch (IllegalArgumentException ex) {
                    if (errors.size() < 100) errors.add("Row " + (index + 1) + ": " + ex.getMessage());
                }
            }
            if (items.isEmpty()) errors.add("The export contains no valid supplier item rows.");
            StringBuilder canonical = new StringBuilder();
            items.stream().sorted(Comparator.comparing(Item::itemKey)).forEach(i -> canonical
                .append(i.itemKey()).append('\t').append(i.upc()).append('\t').append(i.quantity()).append('\n'));
            return new Parsed(sha(bytes), sha(canonical.toString().getBytes(StandardCharsets.UTF_8)),
                sheet.getSheetName(), List.copyOf(items), List.copyOf(errors));
        } catch (IOException ex) {
            throw new IllegalArgumentException("The supplier workbook could not be read.", ex);
        }
    }
    static String headerName(String raw){
        String key=raw.strip().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]","");
        return switch(key){
            case "qty","quantity","qtyonhand","quantityonhand","qtyinhand","quantityinhand","inhand","onhand","stockquantity" -> "qty on hand";
            case "item","itemcode","itemnumber","vendoritem","vendoritemcode","supplieritem","supplieritemcode" -> "item #";
            case "upc","upccode","barcode","barcodecode","gtin","ean" -> "upc #";
            default -> raw.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+"," ");
        };
    }
    private static String text(Row row, Map<String,Integer> headers, String name, DataFormatter format) {
        Integer column = headers.get(name);
        Cell cell = column == null ? null : row.getCell(column);
        if (cell == null) return "";
        if (cell.getCellType() == CellType.FORMULA)
            throw new IllegalArgumentException("Source identity and quantities must be values, not formulas.");
        return format.formatCellValue(cell).strip();
    }
    private static void checkArchive(byte[] bytes) {
        long total = 0; int entries = 0;
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            java.util.zip.ZipEntry entry;
            byte[] buffer = new byte[8192];
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > 2000 || entry.getName().toLowerCase(Locale.ROOT).endsWith("vbaproject.bin"))
                    throw new IllegalArgumentException("Choose an ordinary supplier XLSX export without macros.");
                int size;
                while ((size = zip.read(buffer)) != -1) {
                    total += size;
                    if (total > 80L * 1024 * 1024) throw new IllegalArgumentException("The expanded export is too large.");
                }
            }
            if (entries == 0) throw new IllegalArgumentException("This is not an XLSX workbook.");
        } catch (IOException ex) { throw new IllegalArgumentException("The XLSX archive is invalid.", ex); }
    }
    static String sha(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
}
