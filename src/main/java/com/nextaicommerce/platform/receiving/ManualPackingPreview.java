package com.nextaicommerce.platform.receiving;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.nextaicommerce.platform.catalog.CatalogImportService;
import com.nextaicommerce.platform.catalog.CatalogRepository;

/** Bounded file interpretation only. It cannot create a source document or stock. */
@Service
public class ManualPackingPreview {
 private final CatalogImportService files;private final JdbcTemplate jdbc;private final CatalogRepository catalog;
 public ManualPackingPreview(CatalogImportService files,JdbcTemplate jdbc,CatalogRepository catalog){this.files=files;this.jdbc=jdbc;this.catalog=catalog;}
 public record Choice(UUID id,String name,String sku,String imageUrl){}
 public record Row(int rowNumber,String identifier,String identifierType,BigDecimal importedQuantity,UUID itemId,String name,String sku,String imageUrl,List<Choice> matches,List<String> issues){}
 public record Preview(List<Row> rows,boolean canCreate){}
 static String key(String s){return s==null?"":s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]","");}
 @Transactional(readOnly=true)
 public Preview preview(UUID tenant,UUID vendor,String filename,byte[] bytes)throws Exception{
  if(filename==null||!filename.toLowerCase(Locale.ROOT).matches(".*\\.(csv|tsv|xls|xlsx)$"))throw new IllegalArgumentException("Choose a CSV, TSV, XLS or XLSX product file.");
  if(bytes==null||bytes.length==0||bytes.length>2*1024*1024)throw new IllegalArgumentException("Choose a nonempty product file up to 2 MB.");
  var sheet=files.readFile(filename,bytes);return resolve(tenant,vendor,sheet);
 }
 Preview resolve(UUID tenant,UUID vendor,CatalogImportService.ParsedSheet sheet){
  if(sheet.rows().isEmpty()||sheet.rows().size()>100)throw new IllegalArgumentException("The file must contain between 1 and 100 product rows.");
  String identifierHeader=null,kind=null,quantityHeader=null;
  for(String header:sheet.headers()){
   String k=key(header),type=switch(k){case "accountsku","sku"->"ACCOUNT_SKU";case "upc","ean","barcode"->"UPC";case "itemcode","vendoritemcode","vendorcode"->"ITEM_CODE";default->null;};
   if(type!=null){if(identifierHeader!=null)throw new IllegalArgumentException("Use one identifier column: Account SKU, UPC or item code.");identifierHeader=header;kind=type;}
   else if(k.equals("quantity")||k.equals("qty")){if(quantityHeader!=null)throw new IllegalArgumentException("Use one Quantity column.");quantityHeader=header;}
   else throw new IllegalArgumentException("Use only an Account SKU, UPC or item code column and a Quantity column; product titles are not needed.");
  }
  if(identifierHeader==null||quantityHeader==null)throw new IllegalArgumentException("Include an Account SKU, UPC or item code column and a Quantity column.");
  jdbc.queryForObject("SELECT set_config('app.tenant_id',?,true)",String.class,tenant.toString());
  var rows=new ArrayList<Row>();var used=new HashSet<UUID>();int number=1;
  for(var source:sheet.rows()){
   number++;String identifier=Objects.toString(source.get(identifierHeader),"").trim();var issues=new ArrayList<String>();BigDecimal quantity=null;
   try{quantity=new BigDecimal(Objects.toString(source.get(quantityHeader),"").trim());if(quantity.signum()<=0||quantity.compareTo(new BigDecimal("100000000"))>0)throw new IllegalArgumentException();}catch(Exception e){issues.add("Enter a positive quantity.");}
   List<Choice> matches=identifier.isEmpty()?List.of():matches(tenant,vendor,kind,identifier);
   if(identifier.isEmpty())issues.add("Enter the catalogue identifier.");else if(matches.isEmpty())issues.add("No exact catalogue product matches this identifier.");else if(matches.size()>1)issues.add("Several products match. Use a unique account SKU and load the file again.");
   Choice item=matches.size()==1?matches.getFirst():null;
   if(item!=null&&!used.add(item.id()))issues.add("This catalogue product appears more than once. Review its quantities before adding it.");
   issues.add("Choose whether this quantity is Cases or Each before creating the packing list.");
   rows.add(new Row(number,identifier,kind,quantity,item==null?null:item.id(),item==null?null:item.name(),item==null?null:item.sku(),item==null?null:item.imageUrl(),matches,List.copyOf(issues)));
  }
  return new Preview(List.copyOf(rows),false);
 }
 @Transactional(readOnly=true) public void validateRows(UUID tenant,UUID vendor,List<Row> rows,List<ManualPackingLists.Line> lines){
  if(lines==null)throw new IllegalArgumentException("Resolve every file row before creating the packing list.");
  jdbc.queryForObject("SELECT set_config('app.tenant_id',?,true)",String.class,tenant.toString());
  var imported=lines.stream().filter(l->l.previewRowNumber()!=null).toList();
  if(imported.size()!=rows.size()||new HashSet<>(imported.stream().map(ManualPackingLists.Line::previewRowNumber).toList()).size()!=rows.size())throw new IllegalArgumentException("Every file row must appear exactly once. Reset or reload the file to change its rows.");
  for(Row row:rows){var line=imported.stream().filter(l->Objects.equals(l.previewRowNumber(),row.rowNumber())).findFirst().orElseThrow(()->new IllegalArgumentException("A file row is missing."));var current=matches(tenant,vendor,row.identifierType(),row.identifier());if(current.size()!=1||!current.getFirst().id().equals(line.itemId()))throw new IllegalArgumentException("A file identifier is unresolved or its catalogue match changed. Correct and reload the file.");}
 }
 List<Choice> matches(UUID tenant,UUID vendor,String kind,String identifier){
  var rows=jdbc.query("""
   SELECT DISTINCT a.id,coalesce(a.display_name,g.canonical_name),a.account_sku
   FROM account_catalog_items a JOIN global_catalog_products g ON g.id=a.global_product_id
   WHERE a.tenant_id=? AND a.status='ACTIVE' AND a.deleted_at IS NULL AND g.status='ACTIVE' AND g.deleted_at IS NULL AND
    ((?='ACCOUNT_SKU' AND upper(trim(a.account_sku))=upper(?)) OR
     (?='UPC' AND EXISTS(SELECT 1 FROM global_product_identifiers i WHERE i.global_product_id=g.id AND i.identifier_type IN ('UPC','EAN','GTIN') AND i.identifier_value=?)) OR
     (?='ITEM_CODE' AND EXISTS(SELECT 1 FROM vendor_catalog_offers o WHERE o.tenant_id=a.tenant_id AND o.account_catalog_item_id=a.id
       AND (?::uuid IS NULL OR o.vendor_id=?) AND o.effective_from<=current_date AND (o.effective_to IS NULL OR o.effective_to>current_date) AND upper(trim(o.vendor_item_code))=upper(?))))
   ORDER BY a.id LIMIT 21
   """,(rs,n)->new Choice(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),null),tenant,kind,identifier,kind,identifier,kind,vendor,vendor,identifier);
  var images=catalog.pickerImages(tenant,rows.stream().map(Choice::id).toList());return rows.stream().map(c->new Choice(c.id(),c.name(),c.sku(),images.get(c.id()))).toList();
 }
}
