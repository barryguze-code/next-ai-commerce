package com.nextaicommerce.platform.skuhunter;

import java.util.*;
import java.time.Instant;
import java.security.MessageDigest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import com.nextaicommerce.platform.collaboration.CollaborationRepository;

/** Account listing work only; never researches, edits catalogue facts or calls Amazon. */
@Repository
public class SkuHunterRepository {
 public record Batch(UUID id,String brand,String version,String readiness,String blocker,Instant prepared,
                     String state,UUID review,String subjectKey,String asin,boolean downloadable,boolean canOpenAsin,List<SkuHunterEligibility.Item> items,boolean hasLogo){}
 public record Artifact(String filename,String mime,String sha,byte[] bytes){}
 private final JdbcTemplate jdbc; private final CollaborationRepository conversations; private final SkuHunterEligibility eligibility;
 private SkuHunterEstimates estimates;
 public SkuHunterRepository(JdbcTemplate jdbc,CollaborationRepository conversations,SkuHunterEligibility eligibility){this.jdbc=jdbc;this.conversations=conversations;this.eligibility=eligibility;}
 @org.springframework.beans.factory.annotation.Autowired
 public SkuHunterRepository(JdbcTemplate jdbc,CollaborationRepository conversations,SkuHunterEligibility eligibility,SkuHunterEstimates estimates){this(jdbc,conversations,eligibility);this.estimates=estimates;}
 @Transactional(readOnly=true)
 public List<SkuHunterEstimates.Group> groups(UUID tenant,UUID store,String market){return estimates.groups(tenant,store,list(tenant,store,market));}
 public List<SkuHunterEstimates.Group> summaryGroups(UUID tenant,UUID store,String market){return estimates.groups(tenant,store,list(tenant,store,market),false);}
 @Transactional(readOnly=true)
 public SkuHunterEstimates.Row estimate(UUID tenant,UUID store,String market,UUID batch,UUID candidate){return groups(tenant,store,market).stream().filter(g->g.batch().id().equals(batch)).flatMap(g->g.items().stream()).filter(r->r.candidate().id().equals(candidate)).findFirst().orElseThrow(()->new IllegalArgumentException("Candidate not available for this store"));}
 private void scope(UUID tenant){jdbc.queryForObject("SELECT set_config('app.tenant_id',?,true)",String.class,tenant.toString());}
 @Transactional(readOnly=true)
 public List<Batch> list(UUID tenant,UUID store,String market){
  scope(tenant);var children=eligibility.read(tenant,store);
  return jdbc.query("""
   SELECT b.id,b.brand,b.artifact_version,b.artifact_readiness,b.artifact_blocker,b.prepared_at,
    b.review_id,r.status,b.asin,b.template_marketplace_id,b.asin_marketplace_id,r.subject_key,b.artifact_sha256,b.logo_bytes IS NOT NULL has_logo,r.close_reason
   FROM sku_hunter_batches b LEFT JOIN collaboration_reviews r ON r.tenant_id=b.tenant_id AND r.id=b.review_id
   WHERE b.tenant_id=? AND b.marketplace_connection_id=? AND b.superseded_by IS NULL ORDER BY b.prepared_at DESC NULLS LAST,b.id LIMIT 250
   """,(r,n)->new Batch(r.getObject(1,UUID.class),r.getString(2),r.getString(3),r.getString(4),"READY".equals(r.getString(4))&&!SkuHunterEligibility.templateEligible(children.get(r.getObject(1,UUID.class)),r.getString(13))?"Account eligibility needs review. "+Objects.toString(r.getString(5),""):r.getString(5),
    r.getTimestamp(6)==null?null:r.getTimestamp(6).toInstant(),SkuHunterFiles.fileState(r.getObject(7,UUID.class),r.getString(8),r.getString("close_reason")),
    r.getObject(7,UUID.class),r.getString(12),r.getString(9),"READY".equals(r.getString(4))&&market.equals(r.getString(10))&&SkuHunterEligibility.templateEligible(children.get(r.getObject(1,UUID.class)),r.getString(13)),
    false,children.getOrDefault(r.getObject(1,UUID.class),List.of()),r.getBoolean("has_logo")),tenant,store);
 }
 @Transactional(readOnly=true)
 public Artifact artifact(UUID tenant,UUID store,UUID id,String market){scope(tenant);var current=jdbc.queryForList("SELECT id FROM sku_hunter_template_files WHERE tenant_id=? AND marketplace_connection_id=? AND batch_id=? AND superseded_by IS NULL AND retired_at IS NULL",UUID.class,tenant,store,id);if(current.size()!=1)throw new IllegalArgumentException("Choose the current workbook in Validation details and complete required information before download.");return new SkuHunterFiles(jdbc,conversations,eligibility).artifact(tenant,store,current.getFirst());}
 private Artifact loadArtifact(UUID tenant,UUID store,UUID id,String market){
  var files=jdbc.query("""
   SELECT artifact_filename,artifact_mime,artifact_sha256,artifact_bytes FROM sku_hunter_batches
   WHERE tenant_id=? AND marketplace_connection_id=? AND id=? AND artifact_readiness='READY' AND superseded_by IS NULL AND template_marketplace_id=?
   """,(r,n)->new Artifact(r.getString(1),r.getString(2),r.getString(3),r.getBytes(4)),tenant,store,id,market);
  if(files.size()!=1)throw new IllegalArgumentException("A ready template for this store is not available.");
  var file=files.getFirst();validateArtifact(file);eligibility.requireTemplate(tenant,store,id,file.sha());return file;
 }
 public static void validateArtifact(Artifact file){
  if(file.bytes()==null||file.bytes().length==0||file.bytes().length>10485760||file.filename()==null
    ||!file.filename().matches("[A-Za-z0-9][A-Za-z0-9 ._()-]{0,220}\\.(xlsx|xlsm|csv|tsv)")
    ||!Set.of("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet","application/vnd.ms-excel.sheet.macroEnabled.12","text/csv","text/tab-separated-values").contains(file.mime()))
   throw new IllegalArgumentException("This template needs a valid file handoff.");
  try{if(!HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file.bytes())).equals(file.sha()))throw new IllegalArgumentException("Template verification failed. Please request a fresh handoff.");}
  catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
 }
 /** Supports the existing US Seller Central manual add-product search; no guessed international URL. */
 static String asinUrl(String market,String evidenceMarket,String asin){
  return "ATVPDKIKX0DER".equals(market)&&market.equals(evidenceMarket)&&asin!=null&&asin.matches("B[0-9A-Z]{9}")
   ?"https://sellercentral.amazon.com/product-search/keywords/search?q="+asin:null;
 }
 @Transactional
 public UUID start(UUID tenant,UUID store,UUID id,String market,String actor,String reason,String artifactSha,UUID candidateId){
  scope(tenant);
  var batch=jdbc.queryForMap("SELECT brand,review_id,asin,asin_marketplace_id FROM sku_hunter_batches WHERE tenant_id=? AND marketplace_connection_id=? AND id=? AND superseded_by IS NULL FOR UPDATE",tenant,store,id);
  if("TEMPLATE_DOWNLOAD".equals(reason)){
   var file=loadArtifact(tenant,store,id,market);
   if(!file.sha().equals(artifactSha))throw new IllegalArgumentException("The template changed. Download the current version before starting.");
  }else if("ASIN_ACTION".equals(reason)&&candidateId!=null){
   var item=eligibility.requireCandidate(tenant,store,id,candidateId);
   if(asinUrl(market,market,item.candidate().asin())==null)throw new IllegalArgumentException("This marketplace does not have a supported manual offer link.");
  }else throw new IllegalArgumentException("A verified, eligible product for this store is required.");
  if(batch.get("review_id") instanceof UUID existing)return existing;
  String title="Create Amazon SKUs · "+batch.get("brand");
  var posted=conversations.createStoreTask(tenant,store,title,
   "SKU Hunter work started. "+("ASIN_ACTION".equals(reason)?"The user chose to open Amazon.":"The template response was received.")+" Amazon SKU creation is manual and has not been verified. Open SKU Hunter for the source template.",actor,Set.of(),null,"America/Los_Angeles");
  jdbc.update("UPDATE collaboration_reviews SET parent_url=? WHERE tenant_id=? AND id=?","/app/sku-hunter?batch="+id,tenant,posted.reviewId());
  jdbc.update("UPDATE sku_hunter_batches SET review_id=?,started_by=(SELECT id FROM app_users WHERE lower(email)=lower(?)),started_at=now(),start_reason=? WHERE tenant_id=? AND marketplace_connection_id=? AND id=?",posted.reviewId(),actor,reason,tenant,store,id);
  return posted.reviewId();
 }
 @Transactional(readOnly=true)
 public String candidateUrl(UUID tenant,UUID store,UUID batch,UUID candidate,String market){scope(tenant);var item=eligibility.requireCandidate(tenant,store,batch,candidate);return asinUrl(market,market,item.candidate().asin());}
 @Transactional(readOnly=true)
 public Artifact logo(UUID tenant,UUID store,UUID id){
  scope(tenant);var files=jdbc.query("SELECT logo_mime,logo_sha256,logo_bytes FROM sku_hunter_batches WHERE tenant_id=? AND marketplace_connection_id=? AND id=? AND logo_bytes IS NOT NULL",(r,n)->new Artifact("brand",r.getString(1),r.getString(2),r.getBytes(3)),tenant,store,id);
  if(files.size()!=1)throw new IllegalArgumentException("Brand logo is not available.");var f=files.getFirst();
  try{if(!HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(f.bytes())).equals(f.sha()))throw new IllegalArgumentException("Brand logo verification failed.");}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
  return f;
 }
 @Transactional
 public void complete(UUID tenant,UUID store,UUID id,String actor,boolean reopen){
  scope(tenant);UUID review=jdbc.queryForObject("SELECT review_id FROM sku_hunter_batches WHERE tenant_id=? AND marketplace_connection_id=? AND id=? FOR UPDATE",UUID.class,tenant,store,id);
  if(review==null)throw new IllegalArgumentException("Start this work before marking it completed.");
  if(reopen)conversations.reopen(tenant,review,actor);
  else conversations.reply(tenant,review,actor,"User confirmed the Amazon listing work is finished. This is not Amazon verification.","TEAM_CHAT","CLOSED",List.of());
 }
}
