package com.nextaicommerce.platform.supplierinventory;
import static org.junit.jupiter.api.Assertions.*;
import java.io.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class SupplierSnapshotParserTest {
    private byte[] file(String[] codes, Object[] quantities, String[] units) throws Exception {
        try (var w = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            var sheet = w.createSheet("ProductsList");
            var header = sheet.createRow(0);
            String[] names = {"Description", "UPC #", "Item #", "Brand", "Size", "Storage label", "Good, better, or best", "Wholesale cost", "Pack size", "Qty on Hand"};
            for (int i=0; i<names.length; i++) header.createCell(i).setCellValue(names[i]);
            for (int i=0; i<codes.length; i++) {
                var r=sheet.createRow(i+1);r.createCell(0).setCellValue("Product");
                r.createCell(1).setCellValue("00863482000254");r.createCell(2).setCellValue(codes[i]);
                r.createCell(7).setCellValue("PRIVATE COST NOT AN AVAILABILITY INPUT");
                r.createCell(8).setCellValue(units[i]);
                var q=r.createCell(9);
                if(quantities[i] instanceof Number n) q.setCellValue(n.doubleValue());
                else q.setCellValue(quantities[i].toString());
            }
            w.write(out);return out.toByteArray();
        }
    }
    @Test void preservesRawCodesAndUpcsWithoutCaseMultiplication() throws Exception {
        var p=new SupplierSnapshotParser().parse(file(new String[]{"000123"},new Object[]{78},new String[]{"cs"}),"supplier.xlsx");
        assertTrue(p.valid());var r=p.items().getFirst();assertEquals("000123",r.itemCode());
        assertEquals("123",r.itemKey());assertEquals("00863482000254",r.upc());assertEquals(78,r.quantity());assertEquals("cs",r.orderUnit());
    }
    @Test void duplicateNormalizedItemCannotChooseFirstOrSum() throws Exception {
        var p=new SupplierSnapshotParser().parse(file(new String[]{"000123","123"},new Object[]{60,90},new String[]{"ea","cs"}),"supplier.xlsx");
        assertFalse(p.valid());assertTrue(p.errors().getFirst().contains("more than once"));
    }
    @Test void blankQuantityIsUnknownRatherThanZero() throws Exception {
        var p=new SupplierSnapshotParser().parse(file(new String[]{"123"},new Object[]{""},new String[]{"ea"}),"supplier.xlsx");assertFalse(p.valid());
    }
    @Test void negativeOrFractionalSourceQuantitiesCannotReplaceLastValidFile() throws Exception {
        for(Object q:new Object[]{-1,1.5,"unknown"}) assertFalse(new SupplierSnapshotParser().parse(file(new String[]{"123"},new Object[]{q},new String[]{"ea"}),"supplier.xlsx").valid());
    }
    @Test void sourceFormulaIsNotTreatedAsVerifiedCachedStock() throws Exception {
        byte[] data=file(new String[]{"123"},new Object[]{60},new String[]{"ea"});
        try(var w=new XSSFWorkbook(new ByteArrayInputStream(data));var out=new ByteArrayOutputStream()){
            w.getSheetAt(0).getRow(1).getCell(9).setCellFormula("30+30");w.write(out);
            var p=new SupplierSnapshotParser().parse(out.toByteArray(),"supplier.xlsx");assertFalse(p.valid());assertTrue(p.errors().getFirst().contains("formulas"));
        }
    }
    @Test void sourceRowOrderDoesNotCreateDifferentContentIdentity() throws Exception {
        var parser=new SupplierSnapshotParser();
        var a=parser.parse(file(new String[]{"123","456"},new Object[]{60,90},new String[]{"ea","cs"}),"one.xlsx");
        var b=parser.parse(file(new String[]{"456","123"},new Object[]{90,60},new String[]{"cs","ea"}),"two.xlsx");
        assertTrue(a.valid());assertEquals(a.contentSha256(),b.contentSha256());
    }
    @Test void rejectsUnsupportedOrEmptyFiles(){
        assertThrows(IllegalArgumentException.class,()->new SupplierSnapshotParser().parse(new byte[0],"a.xlsx"));
        assertThrows(IllegalArgumentException.class,()->new SupplierSnapshotParser().parse(new byte[]{1,2,3},"a.csv"));
    }
    @Test void itemCodeOrUpcCanIndependentlyIdentifyASourceRow()throws Exception{
        for(boolean itemOnly:new boolean[]{true,false}){
            byte[] original=file(new String[]{"000123"},new Object[]{60},new String[]{"cs"});
            try(var book=new XSSFWorkbook(new ByteArrayInputStream(original));var bytes=new ByteArrayOutputStream()){
                int removed=itemOnly?1:2;book.getSheetAt(0).getRow(0).removeCell(book.getSheetAt(0).getRow(0).getCell(removed));book.getSheetAt(0).getRow(1).removeCell(book.getSheetAt(0).getRow(1).getCell(removed));book.write(bytes);var parsed=new SupplierSnapshotParser().parse(bytes.toByteArray(),"identity.xlsx");assertTrue(parsed.valid(),parsed.errors().toString());assertEquals(60,parsed.items().getFirst().quantity());assertEquals(itemOnly?"123":"UPC:00863482000254",parsed.items().getFirst().itemKey());
            }
        }
    }

    @Test void explicitQuantityAndIdentityHeaderAliasesPreserveRawQuantity()throws Exception{
        for(String name:new String[]{"Qty","Qty on Hand","Qty In Hand","Quantity In Hand","InHand","In Hand","On Hand","Quantity"})try(var book=new XSSFWorkbook(new ByteArrayInputStream(file(new String[]{"000123"},new Object[]{78},new String[]{"cs"})));var bytes=new ByteArrayOutputStream()){
            book.getSheetAt(0).getRow(0).getCell(9).setCellValue(name);book.getSheetAt(0).getRow(0).getCell(2).setCellValue("Vendor Item Code");book.getSheetAt(0).getRow(0).getCell(1).setCellValue("Barcode");book.write(bytes);var parsed=new SupplierSnapshotParser().parse(bytes.toByteArray(),"aliases.xlsx");assertTrue(parsed.valid(),name+parsed.errors());assertEquals(78,parsed.items().getFirst().quantity());assertEquals("123",parsed.items().getFirst().itemKey());
        }
    }
    @Test void multipleQuantityAliasesAreRejectedRatherThanChoosingAColumn()throws Exception{
        try(var book=new XSSFWorkbook(new ByteArrayInputStream(file(new String[]{"123"},new Object[]{60},new String[]{"ea"})));var bytes=new ByteArrayOutputStream()){
            book.getSheetAt(0).getRow(0).createCell(10).setCellValue("In Hand");book.getSheetAt(0).getRow(1).createCell(10).setCellValue(90);book.write(bytes);assertThrows(IllegalArgumentException.class,()->new SupplierSnapshotParser().parse(bytes.toByteArray(),"ambiguous.xlsx"));
        }
    }

}
