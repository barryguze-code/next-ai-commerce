package com.nextaicommerce.platform.skuhunter;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import java.security.MessageDigest;
import com.nextaicommerce.platform.web.*;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.server.ResponseStatusException;

class SkuHunterContractTest {
 @Test void artifactRequiresExactHashAndSafePrivateFilename() throws Exception {
  byte[] bytes="SKU,ASIN\na,B012345678".getBytes(java.nio.charset.StandardCharsets.UTF_8);
  String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
  assertDoesNotThrow(()->SkuHunterRepository.validateArtifact(new SkuHunterRepository.Artifact("brand-v1.csv","text/csv",hash,bytes)));
  assertThrows(IllegalArgumentException.class,()->SkuHunterRepository.validateArtifact(new SkuHunterRepository.Artifact("brand-v1.csv","text/csv","0".repeat(64),bytes)));
  assertThrows(IllegalArgumentException.class,()->SkuHunterRepository.validateArtifact(new SkuHunterRepository.Artifact("../private.csv","text/csv",hash,bytes)));
  assertThrows(IllegalArgumentException.class,()->SkuHunterRepository.validateArtifact(new SkuHunterRepository.Artifact("brand.html","text/html",hash,bytes)));
 }
 @Test void asinActionNeverGuessesMarketOrAcceptsArbitraryUrl(){
  assertEquals("https://sellercentral.amazon.com/product-search/keywords/search?q=B012345678",SkuHunterRepository.asinUrl("ATVPDKIKX0DER","ATVPDKIKX0DER","B012345678"));
  assertNull(SkuHunterRepository.asinUrl("A2EUQ1WTGCTBG2","ATVPDKIKX0DER","B012345678"));
  assertNull(SkuHunterRepository.asinUrl("ATVPDKIKX0DER","ATVPDKIKX0DER","https://evil.test"));
 }
 @Test void staleSessionStoreDoesNotGrantAccessOrReadArtifacts(){
  var workspace=mock(WorkspaceAccessRepository.class);var hunter=mock(SkuHunterRepository.class);
  var controller=new SkuHunterController(workspace,hunter);var session=new MockHttpSession();
  session.setAttribute(AccountSelectionController.TENANT_ID,UUID.randomUUID());session.setAttribute(AccountSelectionController.STORE_ID,UUID.randomUUID());
  var user=new UsernamePasswordAuthenticationToken("viewer@test","",List.of(new SimpleGrantedAuthority("ROLE_OPERATOR")));
  when(workspace.listAccountOptions("viewer@test",false)).thenReturn(List.of());
  assertThrows(ResponseStatusException.class,()->controller.download(UUID.randomUUID(),session,user));verifyNoInteractions(hunter);
 }
 @Test void repeatStartReusesExistingConversationWithoutPublishingAgain(){
  var jdbc=mock(org.springframework.jdbc.core.JdbcTemplate.class);
  var conversations=mock(com.nextaicommerce.platform.collaboration.CollaborationRepository.class);
  var eligibility=mock(SkuHunterEligibility.class);
  var hunter=new SkuHunterRepository(jdbc,conversations,eligibility);
  UUID tenant=UUID.randomUUID(),store=UUID.randomUUID(),id=UUID.randomUUID(),review=UUID.randomUUID();
  when(jdbc.queryForMap(anyString(),eq(tenant),eq(store),eq(id))).thenReturn(Map.of("brand","Sunnie","review_id",review,"asin","B012345678","asin_marketplace_id","ATVPDKIKX0DER"));
  var candidate=new SkuHunterEligibility.Candidate(UUID.randomUUID(),id,"Sunnie","NEW",false,null,"B012345678",1,"1 unit","NEW","FBM",true,null,null,"source",java.time.Instant.now(),"",null,null);
  when(eligibility.requireCandidate(eq(tenant),eq(store),eq(id),any())).thenReturn(new SkuHunterEligibility.Item(candidate,new SkuHunterEligibility.Verdict("ACTIONABLE","Actionable","checked")));
  assertEquals(review,hunter.start(tenant,store,id,"ATVPDKIKX0DER","operator@test","ASIN_ACTION",null,UUID.randomUUID()));
  verifyNoInteractions(conversations);
  verify(jdbc).queryForMap(contains("FOR UPDATE"),eq(tenant),eq(store),eq(id));
 }
}
