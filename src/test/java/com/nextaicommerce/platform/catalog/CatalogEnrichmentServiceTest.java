package com.nextaicommerce.platform.catalog;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class CatalogEnrichmentServiceTest {
 CatalogEnrichmentService.Fact fact(String value,String source,boolean verified,String status,UUID previous){return new CatalogEnrichmentService.Fact("STORAGE",value,"","Unopened","US","single",source,"Official product evidence",LocalDate.now(),verified,status,previous);}
 @Test void privateVendorEvidenceCannotBecomeShared(){var f=fact("FROZEN","KEHE",true,"DRAFT",null);assertDoesNotThrow(()->CatalogEnrichmentService.validate(f,false));assertThrows(IllegalArgumentException.class,()->CatalogEnrichmentService.validate(f,true));}
 @Test void unknownRemainsExplicit(){assertEquals("UNKNOWN",CatalogEnrichmentService.validate(fact("UNKNOWN","OFFICIAL_BRAND",true,"DRAFT",null),true).value());assertThrows(IllegalArgumentException.class,()->CatalogEnrichmentService.validate(fact("","USER_INPUT",true,"DRAFT",null),true));}
 @Test void unverifiedIdentityCannotAttachGlobally(){assertThrows(IllegalArgumentException.class,()->CatalogEnrichmentService.validate(fact("AMBIENT","OFFICIAL_BRAND",false,"DRAFT",null),true));}
 @Test void correctionNeedsHistoryReference(){assertThrows(IllegalArgumentException.class,()->CatalogEnrichmentService.validate(fact("FROZEN","USER_INPUT",true,"CORRECTION",null),true));assertDoesNotThrow(()->CatalogEnrichmentService.validate(fact("FROZEN","USER_INPUT",true,"CORRECTION",UUID.randomUUID()),true));}
 @Test void shippingWordsDoNotInferStorage(){assertThrows(IllegalArgumentException.class,()->CatalogEnrichmentService.validate(fact("Package ambient","USER_INPUT",true,"DRAFT",null),true));}
 @Test void globalPrivateLookupRequiresExplicitScopedAccountRelation(){var jdbc=org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class);var service=new CatalogEnrichmentService(jdbc);UUID tenant=UUID.randomUUID(),store=UUID.randomUUID(),product=UUID.randomUUID();service.privateFactsForGlobal(tenant,store,product);var sql=org.mockito.ArgumentCaptor.forClass(String.class);org.mockito.Mockito.verify(jdbc).queryForList(sql.capture(),org.mockito.ArgumentMatchers.eq(tenant),org.mockito.ArgumentMatchers.eq(store),org.mockito.ArgumentMatchers.eq(product));assertTrue(sql.getValue().contains("item.id=c.account_item_id"));assertTrue(sql.getValue().contains("item.tenant_id=c.tenant_id"));assertTrue(sql.getValue().contains("f.marketplace_connection_id=?"));assertTrue(sql.getValue().contains("item.global_product_id=?"));assertFalse(sql.getValue().toLowerCase().contains("upc"));}
 @Test void merchandisingCategoryIsAccountOnlyEvenWithVerifiedPublicSource(){var f=new CatalogEnrichmentService.Fact("CATEGORY","Prepared Meals","","Merchandising navigation","US","retail","OFFICIAL_BRAND","Verified source",LocalDate.now(),true,"DRAFT",null);assertDoesNotThrow(()->CatalogEnrichmentService.validate(f,false));assertThrows(IllegalArgumentException.class,()->CatalogEnrichmentService.validate(f,true));var longName=new CatalogEnrichmentService.Fact("CATEGORY","x".repeat(81),"","","US","retail","KEHE","Source",LocalDate.now(),false,"DRAFT",null);assertThrows(IllegalArgumentException.class,()->CatalogEnrichmentService.validate(longName,false));}

 @Test void retiredCandidateCannotReceivePrivateCorrection(){
  var jdbc=org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class);var service=new CatalogEnrichmentService(jdbc);UUID tenant=UUID.randomUUID(),store=UUID.randomUUID(),candidate=UUID.randomUUID();
  org.mockito.Mockito.when(jdbc.queryForObject(org.mockito.ArgumentMatchers.contains("SELECT EXISTS"),org.mockito.ArgumentMatchers.eq(Boolean.class),org.mockito.ArgumentMatchers.eq(tenant),org.mockito.ArgumentMatchers.eq(store),org.mockito.ArgumentMatchers.eq(candidate))).thenReturn(false);
  var failure=assertThrows(IllegalArgumentException.class,()->service.savePrivate(tenant,store,candidate,fact("FROZEN","USER_INPUT",false,"CORRECTION",UUID.randomUUID()),"owner"));assertTrue(failure.getMessage().contains("Reopen the current results"));
  org.mockito.Mockito.verify(jdbc,org.mockito.Mockito.never()).queryForObject(org.mockito.ArgumentMatchers.startsWith("INSERT"),org.mockito.ArgumentMatchers.eq(UUID.class),org.mockito.ArgumentMatchers.any(Object[].class));
 }
 @Test void currentCandidateIsCheckedAfterSharedRunLockBeforeInsert(){
  var jdbc=org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class);var service=new CatalogEnrichmentService(jdbc);UUID tenant=UUID.randomUUID(),store=UUID.randomUUID(),candidate=UUID.randomUUID();
  org.mockito.Mockito.when(jdbc.queryForObject(org.mockito.ArgumentMatchers.contains("SELECT EXISTS"),org.mockito.ArgumentMatchers.eq(Boolean.class),org.mockito.ArgumentMatchers.eq(tenant),org.mockito.ArgumentMatchers.eq(store),org.mockito.ArgumentMatchers.eq(candidate))).thenReturn(true);
  service.savePrivate(tenant,store,candidate,fact("FROZEN","KEHE",false,"DRAFT",null),"owner");
  var order=org.mockito.Mockito.inOrder(jdbc);order.verify(jdbc).queryForObject("SELECT set_config('app.tenant_id',?,true)",String.class,tenant.toString());
  order.verify(jdbc).queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?::text,0))",Object.class,tenant+":"+store+":sku-hunter-run");
  order.verify(jdbc).queryForObject(org.mockito.ArgumentMatchers.contains("b.superseded_by IS NULL"),org.mockito.ArgumentMatchers.eq(Boolean.class),org.mockito.ArgumentMatchers.eq(tenant),org.mockito.ArgumentMatchers.eq(store),org.mockito.ArgumentMatchers.eq(candidate));
  order.verify(jdbc).queryForObject(org.mockito.ArgumentMatchers.startsWith("INSERT INTO catalog_private_product_facts"),org.mockito.ArgumentMatchers.eq(UUID.class),org.mockito.ArgumentMatchers.any(Object[].class));
 }
 @Test void websiteRequiresPublicHttpsAndVerifiedSharedIdentity(){
  for(String value:java.util.List.of("javascript:alert(1)","http://brand.com","https://user@brand.com","https://127.0.0.1/","https://host.local/","https://localhost/")){
   var f=new CatalogEnrichmentService.Fact("BRAND_WEBSITE",value,"","Brand reference","US","retail","OFFICIAL_BRAND","Official site",LocalDate.now(),true,"DRAFT",null);
   assertThrows(IllegalArgumentException.class,()->CatalogEnrichmentService.validate(f,true));
  }
  var good=new CatalogEnrichmentService.Fact("BRAND_WEBSITE","https://wildwoodfoods.com/","","Brand reference","US","retail","OFFICIAL_BRAND","Official site",LocalDate.now(),true,"DRAFT",null);
  assertDoesNotThrow(()->CatalogEnrichmentService.validate(good,true));
 }
 @Test void logoReferenceUsesSamePublicHttpsAndIdentityBoundary(){
  var logo=new CatalogEnrichmentService.Fact("BRAND_LOGO","https://wildwoodfoods.com/logo.png","","Brand reference, not listing artwork","US","retail","OFFICIAL_BRAND","Official site",LocalDate.now(),true,"DRAFT",null);
  assertDoesNotThrow(()->CatalogEnrichmentService.validate(logo,true));
  var unsafe=new CatalogEnrichmentService.Fact("BRAND_LOGO","data:image/png;base64,x","","Brand reference","US","retail","OFFICIAL_BRAND","Source",LocalDate.now(),true,"DRAFT",null);assertThrows(IllegalArgumentException.class,()->CatalogEnrichmentService.validate(unsafe,true));
  var unverified=new CatalogEnrichmentService.Fact("BRAND_LOGO",logo.value(),"","Brand reference","US","retail","OFFICIAL_BRAND","Source",LocalDate.now(),false,"DRAFT",null);assertThrows(IllegalArgumentException.class,()->CatalogEnrichmentService.validate(unverified,true));
 }

 CatalogEnrichmentService.Fact keywords(String value,String source,String status,boolean identity){return new CatalogEnrichmentService.Fact("GENERIC_KEYWORDS",value,"","Derived editorial from exact sourced identity; not manufacturer fact","US","retail",source,"Source product + SKUH editorial handoff",LocalDate.now(),identity,status,null);}
 @Test void editorialKeywordsHaveStrictTruthfulSourceAndIdentity(){assertDoesNotThrow(()->CatalogEnrichmentService.validate(keywords("fermented tea beverage","DERIVED_EDITORIAL","DRAFT",true),true));assertThrows(IllegalArgumentException.class,()->CatalogEnrichmentService.validate(keywords("fermented tea","OFFICIAL_BRAND","DRAFT",true),true));assertThrows(IllegalArgumentException.class,()->CatalogEnrichmentService.validate(keywords("fermented tea","DERIVED_EDITORIAL","DRAFT",false),true));assertThrows(IllegalArgumentException.class,()->CatalogEnrichmentService.validate(fact("AMBIENT","DERIVED_EDITORIAL",true,"DRAFT",null),true));}
 @Test void editorialKeywordsAreUtf8BytesNotCharactersAndDeduplicated(){assertDoesNotThrow(()->CatalogEnrichmentService.validate(keywords("x".repeat(249),"DERIVED_EDITORIAL","DRAFT",true),true));assertThrows(IllegalArgumentException.class,()->CatalogEnrichmentService.validate(keywords("é".repeat(125),"DERIVED_EDITORIAL","DRAFT",true),true));assertThrows(IllegalArgumentException.class,()->CatalogEnrichmentService.validate(keywords("Tea fermented tea","DERIVED_EDITORIAL","DRAFT",true),true));}

 CatalogEnrichmentService.Fact typed(String key,String value,String unit,String pack,String ref){return new CatalogEnrichmentService.Fact(key,value,unit,"Exact sourced retail attribute","US",pack,"USER_INPUT",ref,LocalDate.now(),true,"DRAFT",null);}
 @Test void supportedTypedRetailFactsKeepExplicitBasis(){for(String key:java.util.List.of("MANUFACTURER","FLAVOR","FORM","CONTAINER","LIQUID_CONTENTS","LIQUID_PACKAGING"))assertDoesNotThrow(()->CatalogEnrichmentService.validate(typed(key,"Recorded value","","retail unit","Owner confirmed physical product"),true));assertDoesNotThrow(()->CatalogEnrichmentService.validate(typed("DOUBLE_SEALED","No","","retail unit","Owner cap-only confirmation"),true));assertThrows(IllegalArgumentException.class,()->CatalogEnrichmentService.validate(typed("DOUBLE_SEALED","Unknown","","retail unit","Owner"),true));assertThrows(IllegalArgumentException.class,()->CatalogEnrichmentService.validate(typed("MANUFACTURER","Generic","","retail unit","Draft setting"),true));}
 @Test void globalVolumeRequiresRetailVolumeBasisNotPackOrMass(){assertDoesNotThrow(()->CatalogEnrichmentService.validate(typed("LIQUID_VOLUME","16","fl oz","retail unit","Exact official bottle label"),true));for(var f:java.util.List.of(typed("LIQUID_VOLUME","32","fl oz","2 pack","Source"),typed("LIQUID_VOLUME","16","oz","retail unit","Source"),typed("LIQUID_VOLUME","0","fl oz","retail unit","Source")))assertThrows(IllegalArgumentException.class,()->CatalogEnrichmentService.validate(f,true));}
 @Test void sharedReferencesCannotExposePrivateMachinePaths(){assertThrows(IllegalArgumentException.class,()->CatalogEnrichmentService.validate(typed("FLAVOR","Ginger","","retail unit","/Users/owner/private-evidence.json"),true));assertDoesNotThrow(()->CatalogEnrichmentService.validate(typed("FLAVOR","Ginger","","retail unit","/Users/owner/private-evidence.json"),false));}

}
