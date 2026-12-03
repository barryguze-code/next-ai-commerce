package com.nextaicommerce.platform.skuhunter;
import java.util.*;import java.time.*;import org.junit.jupiter.api.Test;import org.springframework.jdbc.core.JdbcTemplate;import static org.junit.jupiter.api.Assertions.*;import static org.mockito.Mockito.*;
class SkuHunterSummaryReadTest {
 @Test void summaryPreservesStrictExistingParentDownloadWithoutLoadingWorkbookDetails(){
  UUID tenant=UUID.randomUUID(),store=UUID.randomUUID(),batch=UUID.randomUUID(),id=UUID.randomUUID();var jdbc=mock(JdbcTemplate.class);var hunter=mock(SkuHunterRepository.class);var files=mock(SkuHunterFiles.class);
  var parent=new SkuHunterFiles.Member("parent","PARENT",null,null,"PARENT",8);var child=new SkuHunterFiles.Member("child","CHILD",null,null,"NEW5LB",9);
  var file=new SkuHunterFiles.File(id,batch,"Brand","Cheese","REFRIGERATED","FBM","NEW_CATALOG","DAIRY_BASED_CHEESE","review","5lb.xlsm","DRAFT","Photo review",Instant.now(),"Draft",null,null,List.of(parent,child),false);when(files.list(tenant,store)).thenReturn(List.of(file));
  when(jdbc.queryForList(argThat(q->q.startsWith("SELECT seller_sku,listing_status")),eq(tenant),eq(store),eq("ATVPDKIKX0DER"),any())).thenReturn(List.of(Map.of("seller_sku","PARENT","last_seen_at",Instant.now().minusSeconds(60))));
  var service=spy(new SkuHunterWorkspace(jdbc,hunter,files));doReturn(true).when(service).existingParentVerified(tenant,store,id);
  var view=service.summary(tenant,store,"ATVPDKIKX0DER","FBM");assertTrue(view.files().getFirst().existingParentVerified());assertFalse(view.downloadBlocked(view.files().getFirst()));assertSame(view.workGroups(),view.workGroups());verify(hunter).summaryGroups(tenant,store,"ATVPDKIKX0DER");verify(hunter,never()).groups(any(),any(),any());
  doReturn(false).when(service).existingParentVerified(tenant,store,id);var denied=service.summary(tenant,store,"ATVPDKIKX0DER","FBM");assertTrue(denied.downloadBlocked(denied.files().getFirst()));
 }
}
