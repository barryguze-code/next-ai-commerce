package com.nextaicommerce.platform.receiving;
import java.util.*;import java.math.BigDecimal;import org.junit.jupiter.api.Test;import org.springframework.jdbc.core.JdbcTemplate;import com.nextaicommerce.platform.catalog.*;import static org.junit.jupiter.api.Assertions.*;import static org.mockito.Mockito.*;
class ManualPackingPreviewTest {
 UUID tenant=UUID.randomUUID(),item=UUID.randomUUID();
 ManualPackingPreview service(){return new ManualPackingPreview(new CatalogImportService(null,null,null),mock(JdbcTemplate.class),null){@Override List<Choice> matches(UUID t,UUID vendor,String kind,String value){assertEquals(tenant,t);return value.equals("000123")?List.of(new Choice(item,"Actual name","SKU",null)):value.equals("AMB")?List.of(new Choice(item,"One","A",null),new Choice(UUID.randomUUID(),"Two","B",null)):List.of();}};}
 @Test void csvPreservesLeadingZerosAndNeutralQuantityAndDoesNotDropUnresolvedRows()throws Exception{
  var result=service().preview(tenant,null,"products.csv","UPC,Quantity\n000123,1.5\nUNKNOWN,2\nAMB,3\n".getBytes());assertEquals(3,result.rows().size());assertFalse(result.canCreate());assertEquals("000123",result.rows().getFirst().identifier());assertEquals(new BigDecimal("1.5"),result.rows().getFirst().importedQuantity());assertEquals(item,result.rows().getFirst().itemId());assertNull(result.rows().get(1).itemId());assertEquals(2,result.rows().get(2).matches().size());assertTrue(result.rows().getFirst().issues().stream().anyMatch(x->x.contains("Cases or Each")));
 }
 @Test void titleMatchingExtraColumnsInvalidFileAndDuplicateProductAreNotSilentlyAccepted()throws Exception{
  assertThrows(IllegalArgumentException.class,()->service().preview(tenant,null,"products.csv","Title,Quantity\nActual name,1".getBytes()));
  assertThrows(IllegalArgumentException.class,()->service().preview(tenant,null,"products.pdf",new byte[]{1}));
  var rows=service().preview(tenant,null,"products.csv","UPC,Quantity\n000123,1\n000123,-2".getBytes()).rows();assertTrue(rows.get(1).issues().stream().anyMatch(x->x.contains("more than once")));assertTrue(rows.get(1).issues().stream().anyMatch(x->x.contains("positive quantity")));
 }
 @Test void xlsxUsesExistingParserAndRetainsExactTextIdentifiers()throws Exception{
  byte[] bytes;try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook();var out=new java.io.ByteArrayOutputStream()){
   var sheet=book.createSheet();var h=sheet.createRow(0);h.createCell(0).setCellValue("Account SKU");h.createCell(1).setCellValue("Quantity");var row=sheet.createRow(1);row.createCell(0).setCellValue("000123");row.createCell(1).setCellValue(2);book.write(out);bytes=out.toByteArray();
  }
  var result=service().preview(tenant,null,"products.xlsx",bytes);assertEquals("000123",result.rows().getFirst().identifier());assertEquals(item,result.rows().getFirst().itemId());assertFalse(result.canCreate());
  assertThrows(IllegalArgumentException.class,()->service().preview(tenant,null,"products.csv",new byte[2*1024*1024+1]));
 }
 @Test void createRechecksEveryImportedRowAndCurrentExactIdentity()throws Exception{
  var s=service();var rows=s.preview(tenant,null,"products.csv","UPC,Quantity\n000123,1".getBytes()).rows();
  var line=new ManualPackingLists.Line(item,BigDecimal.ONE,"EA",null,null,null,null,2);s.validateRows(tenant,null,rows,List.of(line));
  assertThrows(IllegalArgumentException.class,()->s.validateRows(tenant,null,rows,List.of()));
  assertThrows(IllegalArgumentException.class,()->s.validateRows(tenant,null,rows,List.of(line,line)));
  assertThrows(IllegalArgumentException.class,()->s.validateRows(tenant,null,rows,List.of(new ManualPackingLists.Line(UUID.randomUUID(),BigDecimal.ONE,"EA",null,null,null,null,2))));
 }
 @Test void documentCaseInputIsAttributedAndFractionCasesConvertExactly(){
  var line=new ManualPackingLists.Line(item,new BigDecimal("1.5"),"CASE",null,null,12,new BigDecimal("6"),null);var data=new HashMap<String,Object>();data.put("name","Known");data.put("sku","SKU");data.put("account_case_size",new BigDecimal("6"));
  var source=ManualPackingLists.sourceRow(line,data,"MANUAL-test");assertEquals("18.0",source.get("ShipQuantity"));assertEquals("OWNER_INPUT_DOCUMENT",source.get("CaseSizeBasis"));assertEquals("1.5",source.get("EnteredQuantity"));
  var each=new ManualPackingLists.Line(item,new BigDecimal("5"),"EA",null,null,12,new BigDecimal("6"),null);var eaSource=ManualPackingLists.sourceRow(each,data,"ref");assertEquals("5",eaSource.get("ShipQuantity"));assertEquals("12",eaSource.get("UnitsPerCase"));assertEquals("OWNER_INPUT_DOCUMENT",eaSource.get("CaseSizeBasis"));
  data.put("account_case_size",new BigDecimal("24"));assertThrows(IllegalArgumentException.class,()->ManualPackingLists.sourceRow(line,data,"ref"));
 }
 @Test void eachLineCannotSilentlyDiscardConflictingOwnerFactorOrStaleVendorProof(){
  UUID proof=UUID.randomUUID();var data=Map.<String,Object>of("name","Known","sku","SKU","packaging_id",proof,"case_size",new BigDecimal("12"));
  var stale=new ManualPackingLists.Line(item,BigDecimal.ONE,"EA",new BigDecimal("6"),proof,null,null,null);assertThrows(IllegalArgumentException.class,()->ManualPackingLists.sourceRow(stale,data,"ref"));
  var conflict=new ManualPackingLists.Line(item,BigDecimal.ONE,"EA",new BigDecimal("12"),proof,6,null,null);assertThrows(IllegalArgumentException.class,()->ManualPackingLists.sourceRow(conflict,data,"ref"));
  var descriptive=new ManualPackingLists.Line(item,BigDecimal.ONE,"EA",null,null);assertEquals("12",ManualPackingLists.sourceRow(descriptive,data,"ref").get("UnitsPerCase"));
 }

}
