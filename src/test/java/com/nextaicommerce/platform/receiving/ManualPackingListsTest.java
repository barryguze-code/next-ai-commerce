package com.nextaicommerce.platform.receiving;
import java.util.*;import java.math.BigDecimal;import org.junit.jupiter.api.Test;import org.springframework.jdbc.core.*;import com.nextaicommerce.platform.catalog.CatalogRepository;import static org.junit.jupiter.api.Assertions.*;import static org.mockito.Mockito.*;
class ManualPackingListsTest {
 static class Db extends JdbcTemplate{UUID tenant=UUID.randomUUID(),item=UUID.randomUUID(),session=UUID.randomUUID(),doc=UUID.randomUUID();Map<String,Object> previous;int writes;boolean locked;
 @Override public <T>T queryForObject(String sql,Class<T>type,Object...a){return null;}
 @Override public void query(String sql,RowCallbackHandler cb,Object...a){if(sql.contains("pg_advisory_xact_lock"))locked=true;}
 @Override public List<Map<String,Object>> queryForList(String sql,Object...a){assertEquals(tenant,a[0]);return previous==null?List.of():List.of(previous);}
 @Override @SuppressWarnings("unchecked") public <T>List<T> queryForList(String sql,Class<T>type,Object...a){assertEquals(tenant,a[0]);return (List<T>)List.of(sql.contains("account_catalog_item_id")?item:doc);}
 @Override public int update(String sql,Object...a){assertFalse(sql.contains("inventory_ledger_entries"));writes++;if(sql.contains("receiving_commands"))previous=Map.of("operation","MANUAL_PACKING_LIST","target_id",a[2],"fingerprint",a[3]);return 1;}}
 static class Fixture {Db db=new Db();UUID vendor=UUID.randomUUID(),warehouse=UUID.randomUUID(),pack=UUID.randomUUID();ReceivingIntakeService intake=mock(ReceivingIntakeService.class);ReceivingWarehouses warehouses=mock(ReceivingWarehouses.class);ManualPackingLists service;Fixture(){when(warehouses.options(db.tenant)).thenReturn(List.of(new ReceivingWarehouses.Destination(warehouse,"CA",0)));when(intake.start(any(),anyString(),any(),anyString(),anyString(),anyString(),any(),any(),any(),any())).thenReturn(db.session);service=new ManualPackingLists(db,intake,warehouses,mock(CatalogRepository.class)){@Override List<Map<String,Object>> items(UUID t,List<UUID>ids,UUID v){if(ids.size()!=new HashSet<>(ids).size())throw new IllegalArgumentException("Duplicate items");return List.of(Map.of("id",db.item,"name","Product","sku","SKU","vendor_code","V-123","offer_id",UUID.randomUUID(),"unit_cost",BigDecimal.TEN,"currency","USD","case_size",new BigDecimal("12"),"packaging_id",pack));}};}ManualPackingLists.Command command(UUID request,String unit,BigDecimal factor,UUID proof,BigDecimal quantity){return new ManualPackingLists.Command(request,vendor,warehouse,"Delivery123",List.of(new ManualPackingLists.Line(db.item,quantity,unit,factor,proof)));}}
 @Test void retryReturnsOriginalDocumentAndChangedPayloadCannotReuseRequest(){var f=new Fixture();var cmd=f.command(UUID.randomUUID(),"EA",null,null,BigDecimal.ONE);var first=f.service.create(f.db.tenant,"operator",cmd);assertEquals(first,f.service.create(f.db.tenant,"operator",cmd));verify(f.intake,times(1)).start(any(),anyString(),any(),eq("PACKING_LIST"),anyString(),anyString(),any(),any(),any(),any());assertThrows(IllegalArgumentException.class,()->f.service.create(f.db.tenant,"operator",f.command(cmd.requestId(),"EA",null,null,BigDecimal.TEN)));assertEquals(2,f.db.writes);}
 @Test void caseNeedsExactCurrentFactorAndPackagingProofBeforeAnyDocumentWrite(){var f=new Fixture();for(var cmd:List.of(f.command(UUID.randomUUID(),"CASE",null,null,BigDecimal.ONE),f.command(UUID.randomUUID(),"CASE",new BigDecimal("6"),f.pack,BigDecimal.ONE),f.command(UUID.randomUUID(),"CASE",new BigDecimal("12"),UUID.randomUUID(),BigDecimal.ONE)))assertThrows(IllegalArgumentException.class,()->f.service.create(f.db.tenant,"operator",cmd));verifyNoInteractions(f.intake);assertEquals(0,f.db.writes);}
 @Test void caseWithCurrentProofCanCreateDocumentForEmptyWarehouseWithoutAddingStock(){var f=new Fixture();var r=f.service.create(f.db.tenant,"operator",f.command(UUID.randomUUID(),"CASE",new BigDecimal("12"),f.pack,new BigDecimal("2")));assertEquals(f.db.doc,r.documentId());assertTrue(r.redirectUrl().contains(f.db.doc.toString()));assertEquals(2,f.db.writes);}
 @Test void previewIdentityCheckRunsInsideCreateAfterLockAndBeforeAnyDocumentWrite(){
  var f=new Fixture();var validator=mock(ManualPackingPreview.class);org.springframework.test.util.ReflectionTestUtils.setField(f.service,"preview",validator);var cmd=f.command(UUID.randomUUID(),"EA",null,null,BigDecimal.ONE);var source=new ManualPackingLists.PreviewSource("a".repeat(64),List.of());
  doAnswer(call->{assertTrue(f.db.locked);assertEquals(0,f.db.writes);verifyNoInteractions(f.intake);throw new IllegalArgumentException("Identifier changed");}).when(validator).validateRows(eq(f.db.tenant),eq(f.vendor),any(),eq(cmd.lines()));
  assertThrows(IllegalArgumentException.class,()->f.service.create(f.db.tenant,"operator",cmd,source));verifyNoInteractions(f.intake);assertEquals(0,f.db.writes);
 }

 @Test void fractionalCasesMustProduceWholeEachesAndReferenceIsServerGenerated(){
  var f=new Fixture();var bad=f.command(UUID.randomUUID(),"CASE",new BigDecimal("12"),f.pack,new BigDecimal("0.1"));assertThrows(IllegalArgumentException.class,()->f.service.create(f.db.tenant,"operator",bad));verifyNoInteractions(f.intake);
  var good=f.command(UUID.randomUUID(),"CASE",new BigDecimal("12"),f.pack,new BigDecimal("0.5"));f.service.create(f.db.tenant,"operator",good);
  verify(f.intake).start(eq(f.db.tenant),eq("operator"),eq(f.vendor),eq("PACKING_LIST"),eq("USD"),eq("MANUAL-"+good.requestId()),any(),any(),any(),argThat(d->d.getFirst().rows().getFirst().get("ShipQuantity").equals("6.0")));
 }

 @Test void originalFileValuesSurviveReviewedQuantityChangesInDocumentSource(){
  var f=new Fixture();var validator=mock(ManualPackingPreview.class);org.springframework.test.util.ReflectionTestUtils.setField(f.service,"preview",validator);
  var line=new ManualPackingLists.Line(f.db.item,new BigDecimal("5"),"EA",null,null,null,null,2);var cmd=new ManualPackingLists.Command(UUID.randomUUID(),f.vendor,f.warehouse,null,List.of(line),"server-token");
  var original=new ManualPackingPreview.Row(2,"000123","UPC",new BigDecimal("2"),f.db.item,"Product","SKU",null,List.of(),List.of());f.service.create(f.db.tenant,"operator",cmd,new ManualPackingLists.PreviewSource("a".repeat(64),List.of(original)));
  verify(f.intake).start(any(),anyString(),any(),anyString(),anyString(),anyString(),any(),any(),any(),argThat(d->{var r=d.getFirst().rows().getFirst();return r.get("ImportedIdentifier").equals("000123")&&r.get("ImportedIdentifierType").equals("UPC")&&r.get("ImportedQuantity").equals("2")&&r.get("ShipQuantity").equals("5");}));
 }

 @Test void barcodeOnlyIdentityMustBeUniqueAndMatchSelectedAccountItem(){
  var db=mock(JdbcTemplate.class);UUID tenant=UUID.randomUUID(),item=UUID.randomUUID(),other=UUID.randomUUID();
  var service=new ManualPackingLists(db,null,null,null);when(db.queryForList(anyString(),eq(UUID.class),eq(tenant),eq("012345678905"))).thenReturn(List.of(item,other));assertThrows(IllegalArgumentException.class,()->service.requireUniqueIdentifier(tenant,item,"012345678905"));
  when(db.queryForList(anyString(),eq(UUID.class),eq(tenant),eq("012345678905"))).thenReturn(List.of(other));assertThrows(IllegalArgumentException.class,()->service.requireUniqueIdentifier(tenant,item,"012345678905"));
  when(db.queryForList(anyString(),eq(UUID.class),eq(tenant),eq("012345678905"))).thenReturn(List.of(item));service.requireUniqueIdentifier(tenant,item,"012345678905");verify(db,never()).update(anyString(),any(Object[].class));
 }

}
