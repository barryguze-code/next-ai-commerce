package com.nextaicommerce.platform.catalog;

import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Append-only sourced research. These claims never mutate accepted catalogue fields. */
@Service
public class CatalogEnrichmentService {
 public record Fact(String field,String value,String unit,String basis,String market,String pack,String sourceKind,String sourceReference,LocalDate checkedDate,boolean identityVerified,String status,UUID supersedes) {}
 private final JdbcTemplate jdbc;
 public CatalogEnrichmentService(JdbcTemplate jdbc){this.jdbc=jdbc;}
 public static Fact validate(Fact f,boolean shared){
  if(f==null||f.field()==null||!Set.of("CATEGORY","STORAGE","INGREDIENTS","ALLERGENS","NUTRITION","SHELF_LIFE","DESCRIPTION","SIZE","WEIGHT","DIMENSIONS","DIETARY","CERTIFICATION","BRAND_WEBSITE","BRAND_LOGO","GENERIC_KEYWORDS","MANUFACTURER","FLAVOR","FORM","CONTAINER","LIQUID_VOLUME","LIQUID_CONTENTS","LIQUID_PACKAGING","DOUBLE_SEALED").contains(f.field()))throw new IllegalArgumentException("Choose a supported product fact.");
  if(f.value()==null||f.value().isBlank()||f.value().length()>16000||f.sourceReference()==null||f.sourceReference().isBlank()||f.sourceReference().length()>4000||f.checkedDate()==null||f.checkedDate().isAfter(LocalDate.now()))throw new IllegalArgumentException("Enter a value, source reference and checked date.");
  if(f.status()==null||f.sourceKind()==null||!Set.of("DRAFT","CORRECTION").contains(f.status())||!Set.of("OFFICIAL_BRAND","USER_INPUT","KEHE","DERIVED_EDITORIAL").contains(f.sourceKind()))throw new IllegalArgumentException("Choose a supported source and claim status.");
  if("GENERIC_KEYWORDS".equals(f.field())){
   if(!"DERIVED_EDITORIAL".equals(f.sourceKind())||!"DRAFT".equals(f.status())||f.supersedes()!=null||safe(f.basis()).isBlank())throw new IllegalArgumentException("Generic keywords require an explicit derived editorial draft basis.");
   if(f.value().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>=250)throw new IllegalArgumentException("Generic keywords must be fewer than 250 UTF-8 bytes.");
   var tokens=new HashSet<String>();for(String token:f.value().strip().split("\\s+"))if(!tokens.add(token.toLowerCase(Locale.ROOT)))throw new IllegalArgumentException("Remove repeated search words.");
  }else if("DERIVED_EDITORIAL".equals(f.sourceKind()))throw new IllegalArgumentException("Editorial search copy cannot become a manufacturer product fact.");
  if(shared&&(!f.identityVerified()||"KEHE".equals(f.sourceKind())))throw new IllegalArgumentException("Shared facts require verified exact product identity and public or owner evidence.");
  if(shared&&(f.sourceReference().contains("/Users/")||f.sourceReference().contains("/home/")||f.sourceReference().contains("file://")||f.sourceReference().contains("jdbc:")))throw new IllegalArgumentException("Shared fact provenance must use public references, not private machine paths.");
  if("MANUFACTURER".equals(f.field())&&"Generic".equalsIgnoreCase(f.value().strip()))throw new IllegalArgumentException("A draft listing brand is not a manufacturer identity.");
  if("DOUBLE_SEALED".equals(f.field())&&!Set.of("Yes","No").contains(f.value()))throw new IllegalArgumentException("Record a confirmed Yes or No; unknown seal details stay unrecorded.");
  if("LIQUID_VOLUME".equals(f.field())){
   try{if(new java.math.BigDecimal(f.value()).signum()<=0)throw new IllegalArgumentException();}catch(NumberFormatException error){throw new IllegalArgumentException("Liquid volume must be a positive sourced amount.");}
   if(!Set.of("fl oz","Fluid Ounces","ml","Milliliters","l","Liters").contains(safe(f.unit()))||shared&&!"retail unit".equals(f.pack()))throw new IllegalArgumentException("Shared liquid volume must describe the retail unit with an explicit volume unit, not multipack totals or weight.");
  }
  if("CATEGORY".equals(f.field())&&(shared||f.value().length()>80))throw new IllegalArgumentException("Merchandising categories are short account-only research labels.");
  if("STORAGE".equals(f.field())&&!Set.of("AMBIENT","REFRIGERATED","FROZEN","UNKNOWN").contains(f.value()))throw new IllegalArgumentException("Storage must be ambient, refrigerated, frozen or unknown.");
  if(Set.of("BRAND_WEBSITE","BRAND_LOGO").contains(f.field()))validateWebsite(f.value());
  if("CORRECTION".equals(f.status())!=(f.supersedes()!=null))throw new IllegalArgumentException("A correction must reference its previous fact.");
  if(safe(f.unit()).length()>80||safe(f.market()).length()>80||safe(f.pack()).length()>160)throw new IllegalArgumentException("Unit, market or pack is too long.");
  for(String text:List.of(safe(f.unit()),safe(f.basis()),safe(f.market()),safe(f.pack())))if(text.length()>2000)throw new IllegalArgumentException("Fact context is too long.");
  return f;
 }
 private static void validateWebsite(String value){
  try{var url=new java.net.URI(value);String host=url.getHost();
   if(!"https".equalsIgnoreCase(url.getScheme())||host==null||url.getUserInfo()!=null||url.getPort()!=-1||!host.contains(".")||host.matches("[0-9.]+")||host.contains(":")||host.endsWith(".local")||host.endsWith(".localhost")||host.endsWith(".internal"))throw new IllegalArgumentException();
  }catch(Exception error){throw new IllegalArgumentException("Enter a confirmed official public HTTPS brand reference.");}
 }
 private static String safe(String s){return s==null?"":s;}
 @Transactional(readOnly=true) public List<Map<String,Object>> publicFacts(UUID product){return jdbc.queryForList("SELECT * FROM catalog_product_facts WHERE global_product_id=? ORDER BY created_at,id",product);}
 @Transactional public UUID savePublic(UUID product,Fact input,String actor){
  Fact f=validate(input,true);requireActor(actor);
  if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM global_catalog_products WHERE id=? AND deleted_at IS NULL)",Boolean.class,product)))throw new IllegalArgumentException("Product not found.");
  if(f.supersedes()!=null&&!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM catalog_product_facts WHERE id=? AND global_product_id=?)",Boolean.class,f.supersedes(),product)))throw new IllegalArgumentException("Previous fact belongs to another product.");
  return insert("catalog_product_facts","global_product_id",product,null,null,f,actor);
 }
 @Transactional(readOnly=true) public List<Map<String,Object>> privateFacts(UUID tenant,UUID store,UUID candidate){scope(tenant);return jdbc.queryForList("SELECT * FROM catalog_private_product_facts WHERE tenant_id=? AND marketplace_connection_id=? AND candidate_id=? ORDER BY created_at,id",tenant,store,candidate);}
 @Transactional(readOnly=true) public List<Map<String,Object>> privateFactsForGlobal(UUID tenant,UUID store,UUID product){
  scope(tenant);return jdbc.queryForList("SELECT f.* FROM catalog_private_product_facts f JOIN sku_hunter_candidates c ON c.tenant_id=f.tenant_id AND c.marketplace_connection_id=f.marketplace_connection_id AND c.id=f.candidate_id JOIN sku_hunter_batches b ON b.tenant_id=c.tenant_id AND b.marketplace_connection_id=c.marketplace_connection_id AND b.id=c.batch_id AND b.superseded_by IS NULL JOIN account_catalog_items item ON item.tenant_id=c.tenant_id AND item.id=c.account_item_id WHERE f.tenant_id=? AND f.marketplace_connection_id=? AND item.global_product_id=? ORDER BY f.created_at,f.id",tenant,store,product);
 }
 @Transactional public UUID savePrivate(UUID tenant,UUID store,UUID candidate,Fact input,String actor){
  scope(tenant);Fact f=validate(input,false);requireActor(actor);
  jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?::text,0))",Object.class,tenant+":"+store+":sku-hunter-run");
  boolean current=Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM sku_hunter_candidates c JOIN sku_hunter_batches b ON b.tenant_id=c.tenant_id AND b.marketplace_connection_id=c.marketplace_connection_id AND b.id=c.batch_id WHERE c.tenant_id=? AND c.marketplace_connection_id=? AND c.id=? AND b.superseded_by IS NULL)",Boolean.class,tenant,store,candidate));
  if(!current)throw new IllegalArgumentException("These results belong to an older research run. Reopen the current results before saving a correction.");
  return insert("catalog_private_product_facts","candidate_id",candidate,tenant,store,f,actor);
 }
 private void scope(UUID tenant){Objects.requireNonNull(tenant);jdbc.queryForObject("SELECT set_config('app.tenant_id',?,true)",String.class,tenant.toString());}
 private static void requireActor(String actor){if(actor==null||actor.isBlank())throw new IllegalArgumentException("An actor is required.");}
 private UUID insert(String table,String key,UUID subject,UUID tenant,UUID store,Fact f,String actor){
  var args=new ArrayList<Object>();if(tenant!=null){args.add(tenant);args.add(store);}Collections.addAll(args,subject,f.field(),f.value(),safe(f.unit()),safe(f.basis()),safe(f.market()),safe(f.pack()),f.sourceKind(),f.sourceReference(),f.checkedDate(),f.identityVerified(),f.status(),actor,f.supersedes());
  return jdbc.queryForObject("INSERT INTO "+table+"("+(tenant==null?"":"tenant_id,marketplace_connection_id,")+key+",field_key,value,unit,basis,market,pack,source_kind,source_reference,checked_date,identity_verified,claim_status,actor,supersedes_id) VALUES ("+String.join(",",Collections.nCopies(args.size(),"?"))+") RETURNING id",UUID.class,args.toArray());
 }
}
