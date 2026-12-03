package com.nextaicommerce.platform.marketplace;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import com.nextaicommerce.platform.web.*;
import com.nextaicommerce.platform.catalog.CatalogRepository;
class MarketplaceFamilyReadScopeTest {
 @Test void staleAccountStoreAndRevokedMembershipCannotReadFamilies(){
  var workspace=mock(WorkspaceAccessRepository.class);var repo=mock(MarketplaceSkuRepository.class);
  var controller=new MarketplaceSkuController(repo,workspace,mock(CatalogRepository.class));
  UUID account=UUID.randomUUID(),store=UUID.randomUUID();var session=new MockHttpSession();
  session.setAttribute(AccountSelectionController.TENANT_ID,account);session.setAttribute(AccountSelectionController.STORE_ID,store);
  when(workspace.findConnection(account,store)).thenReturn(new WorkspaceAccessRepository.ConnectionIdentity(store,"AMAZON"));
  var auth=new UsernamePasswordAuthenticationToken("viewer@test.invalid","",List.of(new SimpleGrantedAuthority("ROLE_VIEWER")));
  assertThatThrownBy(()->controller.family(UUID.randomUUID(),store,"SKU",auth,session,new ExtendedModelMap(),new MockHttpServletResponse())).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
  assertThatThrownBy(()->controller.family(account,UUID.randomUUID(),"SKU",auth,session,new ExtendedModelMap(),new MockHttpServletResponse())).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
  var response=new MockHttpServletResponse();
  assertThatThrownBy(()->controller.family(account,store,"SKU",auth,session,new ExtendedModelMap(),response)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
  assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");verifyNoInteractions(repo);
 }
 @Test void disclosureStillRequiresCurrentVerifiedParentAndSameScope(){
  var jdbc=mock(org.springframework.jdbc.core.JdbcTemplate.class);var repo=mock(MarketplaceSkuRepository.class);var service=new MarketplaceSkuFamilies(jdbc,repo);
  UUID tenant=UUID.randomUUID(),store=UUID.randomUUID();var context=new MarketplaceSkuRepository.ReadContext(tenant,store,MarketplaceInventoryEligibility.disabled(),MarketplaceSkuRelationships.Batch.empty());
  assertThat(service.family(tenant,store,"Unverified",context)).isEmpty();
  assertThatThrownBy(()->service.family(tenant,UUID.randomUUID(),"Unverified",context)).isInstanceOf(IllegalArgumentException.class);
  verifyNoInteractions(jdbc,repo);
 }
}
