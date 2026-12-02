package com.nextaicommerce.platform.collaboration;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class CollaborationCloseReasonTest {
 @Test void oldAuthorizedCallsDefaultToCompleted(){assertEquals("COMPLETED",CollaborationCloseReason.normalize(null,false));assertEquals("COMPLETED",CollaborationCloseReason.normalize("",true));}
 @Test void ordinaryTasksRejectSkuSpecificReasons(){for(String reason:List.of("AMAZON_APPROVAL","INVOICE_NEEDED"))assertThrows(IllegalArgumentException.class,()->CollaborationCloseReason.normalize(reason,false));assertEquals("UNRESOLVED",CollaborationCloseReason.normalize("UNRESOLVED",false));}
 @Test void skuTasksAllowExactlyTheOwnerReasons(){for(String reason:CollaborationCloseReason.SKU)assertEquals(reason,CollaborationCloseReason.normalize(reason,true));assertThrows(IllegalArgumentException.class,()->CollaborationCloseReason.normalize("WAITING",true));}
 @Test void classificationUsesOnlyPersistedTenantMatchedHunterLinks(){var jdbc=mock(JdbcTemplate.class);UUID tenant=UUID.randomUUID(),review=UUID.randomUUID();when(jdbc.queryForObject(anyString(),eq(Boolean.class),eq(tenant),eq(review),eq(tenant),eq(review))).thenReturn(true);assertTrue(CollaborationCloseReason.sku(jdbc,tenant,review));verify(jdbc).queryForObject(contains("sku_hunter_template_files"),eq(Boolean.class),eq(tenant),eq(review),eq(tenant),eq(review));}
 @Test void unknownHistoricalReasonIsOnlyClosed(){assertEquals("Closed",CollaborationCloseReason.label(""));}
}
