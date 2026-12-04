package com.nextaicommerce.platform.receiving;
import java.util.*;import java.math.BigDecimal;import org.junit.jupiter.api.Test;import org.springframework.jdbc.core.*;import com.nextaicommerce.platform.catalog.CatalogRepository;import static org.junit.jupiter.api.Assertions.*;import static org.mockito.Mockito.*;
class ManualPackingListIntakeTest {
 static class Db extends JdbcTemplate{UUID item=UUID.randomUUID(),document=UUID.randomUUID();List<Object[]> written;List<String> writes=new ArrayList<>();
 @Override public <T>T queryForObject(String sql,Class<T>type,Object...a){if(type==Boolean.class)return type.cast(!sql.contains("receiving_documents"));if(type==UUID.class)return type.cast(document);return null;}
 @Override @SuppressWarnings("unchecked") public <T>List<T> queryForList(String sql,Class<T>type,Object...a){if(type==UUID.class)return (List<T>)List.of(item);if(type==BigDecimal.class)return (List<T>)List.of(new BigDecimal("5"));throw new AssertionError(sql);}
 @Override @SuppressWarnings("unchecked") public <T>T query(String sql,ResultSetExtractor<T> reader,Object...a){return (T)(sql.contains("SELECT item.id FROM global_product_identifiers")?item:"MATCHING");}
 @Override public void query(String sql,RowCallbackHandler cb,Object...a){}
 @Override public void execute(String sql){}
 @Override public int update(String sql,Object...a){writes.add(sql);return 1;}
 @Override public int[] batchUpdate(String sql,List<Object[]>args){written=args;writes.add(sql);return new int[args.size()];}}
 @Test void manualCaseAndEachRowsPassRealPackingListParserWithoutReceivingStock(){for(String unit:List.of("EA","CASE")){var db=new Db();var catalog=mock(CatalogRepository.class);var repository=new ReceivingRepository(db,catalog);UUID packaging=UUID.randomUUID();var row=ManualPackingLists.sourceRow(new ManualPackingLists.Line(db.item,new BigDecimal("2"),unit,new BigDecimal("12"),packaging),Map.of("name","Existing product","sku","SKU-EXACT","vendor_code","V-123","case_size",new BigDecimal("12"),"packaging_id",packaging),"Delivery-123");UUID id=repository.addDocument(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),"PACKING_LIST","manual.csv","a".repeat(64),"USD",List.of(row),"operator@example.test");assertEquals(db.document,id);assertEquals(1,db.written.size());Object[] actual=db.written.getFirst();assertEquals(unit.equals("CASE")?new BigDecimal("24"):new BigDecimal("2"),actual[5]);assertEquals("EACH",actual[10]);assertEquals(db.item,actual[8]);assertTrue(db.writes.stream().noneMatch(sql->sql.contains("inventory_ledger_entries")||sql.contains("receiving_line_receipts")));verifyNoInteractions(catalog);}}
 @Test void existingCatalogueUpcOnlySourcePassesRealIntakeWithoutCreatingCatalogueOrStock(){
  var db=new Db();var catalog=mock(CatalogRepository.class);var row=ManualPackingLists.sourceRow(new ManualPackingLists.Line(db.item,BigDecimal.ONE,"EA",null,null),Map.of("name","Actual catalogue title","sku","","vendor_code","","identifier","012345678905"),"MANUAL-test");
  var repository=new ReceivingRepository(db,catalog);repository.addDocument(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),"PACKING_LIST","manual.csv","b".repeat(64),"USD",List.of(row),"operator");assertEquals("012345678905",row.get("UPC"));assertEquals(db.item,db.written.getFirst()[8]);verifyNoInteractions(catalog);assertTrue(db.writes.stream().noneMatch(x->x.contains("inventory_ledger_entries")));
 }

}
