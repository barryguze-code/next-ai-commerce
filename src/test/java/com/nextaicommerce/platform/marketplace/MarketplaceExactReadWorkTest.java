package com.nextaicommerce.platform.marketplace;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.*;
class MarketplaceExactReadWorkTest {
 @Test void familyReadBoundsTheSalesAndListingSourcesBeforeEnrichment(){
  var jdbc=mock(JdbcTemplate.class);var repository=new MarketplaceSkuRepository(jdbc);UUID tenant=UUID.randomUUID(),store=UUID.randomUUID();
  var context=new MarketplaceSkuRepository.ReadContext(tenant,store,MarketplaceInventoryEligibility.disabled(),MarketplaceSkuRelationships.Batch.empty());
  when(jdbc.query(anyString(),any(RowMapper.class),any(Object[].class))).thenAnswer(call->{
   String sql=call.getArgument(0);Object[] args=Arrays.copyOfRange(call.getArguments(),2,call.getArguments().length);
   assertThat(sql).contains("AND item.seller_sku IN (?,?)","AND listing.seller_sku IN (?,?)");
   assertThat(sql.indexOf("AND item.seller_sku IN (?,?)")).isLessThan(sql.indexOf("GROUP BY item.tenant_id"));
   assertThat(args).startsWith(tenant,store,"000A","B",tenant,store,"000A","B");
   assertThat(sql.chars().filter(c->c=='?').count()).isEqualTo(args.length);
   assertThat(sql).doesNotContain("000A");return List.of();
  });
  assertThat(repository.exactListings(tenant,store,List.of("000A","B"),context)).isEmpty();
  verify(jdbc).query(anyString(),any(RowMapper.class),any(Object[].class));
 }
 @Test void confirmationDisplayReadsOnlyTheVisibleKeysWithExistingScopeAndPredicates(){
  var jdbc=mock(JdbcTemplate.class);var repository=new MarketplaceSkuRepository(jdbc);UUID tenant=UUID.randomUUID(),store=UUID.randomUUID();
  when(jdbc.queryForList(anyString(),any(Object[].class))).thenAnswer(call->{
   String sql=call.getArgument(0);assertThat(sql).contains("WHERE listing.tenant_id=? AND listing.marketplace_connection_id=?","AND listing.seller_sku IN (?)","supplier_confirmed.confirmed_at IS NOT NULL");
   assertThat(Arrays.copyOfRange(call.getArguments(),1,call.getArguments().length)).containsExactly(tenant,store,"000A");return List.of();
  });assertThat(repository.supplierConfirmationTimes(tenant,store,List.of("000A"))).isEmpty();
  verify(jdbc).queryForList(anyString(),any(Object[].class));
 }
}
