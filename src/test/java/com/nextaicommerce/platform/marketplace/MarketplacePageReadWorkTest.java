package com.nextaicommerce.platform.marketplace;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class MarketplacePageReadWorkTest {
 @Test void pageAssemblyDoesNotRebuildInventoryOrRelationships(){
  var repository=new MarketplaceSkuRepository(mock(JdbcTemplate.class));
  var inventory=mock(MarketplaceInventoryEligibility.class);
  var relationships=mock(MarketplaceSkuRelationships.class);
  UUID tenant=UUID.randomUUID(),store=UUID.randomUUID();
  when(inventory.load(tenant,store)).thenReturn(MarketplaceInventoryEligibility.disabled());
  when(relationships.load(tenant,store)).thenReturn(MarketplaceSkuRelationships.Batch.empty());
  repository.configureEligibility(inventory);repository.configureRelationships(relationships);
  var context=repository.readContext(tenant,store);
  repository.summary(tenant,store,context);
  repository.list(tenant,store,"","ALL","status","asc",0,25,Map.of(),context);
  assertThat(context.relationships()).isNotNull();
  verify(inventory,times(1)).load(tenant,store);
  verify(relationships,times(1)).load(tenant,store);
 }
 @Test void aNewRequestReadsFreshPoliciesAndWrongScopeIsRejectedBeforeQuery(){
  var jdbc=mock(JdbcTemplate.class);var repository=new MarketplaceSkuRepository(jdbc);
  var inventory=mock(MarketplaceInventoryEligibility.class);var relationships=mock(MarketplaceSkuRelationships.class);
  UUID tenant=UUID.randomUUID(),store=UUID.randomUUID();
  when(inventory.load(tenant,store)).thenReturn(MarketplaceInventoryEligibility.disabled());
  when(relationships.load(tenant,store)).thenReturn(MarketplaceSkuRelationships.Batch.empty());
  repository.configureEligibility(inventory);repository.configureRelationships(relationships);
  var context=repository.readContext(tenant,store);repository.readContext(tenant,store);
  verify(inventory,times(2)).load(tenant,store);verify(relationships,times(2)).load(tenant,store);
  assertThatThrownBy(()->repository.list(UUID.randomUUID(),store,"","ALL","sku","asc",0,25,Map.of(),context)).isInstanceOf(IllegalArgumentException.class);
  assertThatThrownBy(()->repository.summary(tenant,UUID.randomUUID(),context)).isInstanceOf(IllegalArgumentException.class);
  assertThat(repository.exactListings(tenant,store,List.of(),context)).isEmpty();
  assertThat(repository.supplierConfirmationTimes(tenant,store,List.of())).isEmpty();
  verifyNoInteractions(jdbc);
 }
}
