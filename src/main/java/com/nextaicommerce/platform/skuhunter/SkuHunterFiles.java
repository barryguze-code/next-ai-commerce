package com.nextaicommerce.platform.skuhunter;
import java.util.*;import java.time.*;
import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.stereotype.Repository;import org.springframework.transaction.annotation.Transactional;
import com.nextaicommerce.platform.collaboration.CollaborationRepository;
/** Immutable file/version owns progress. Category, workflow and overlapping views never own tasks. */
@Repository
public class SkuHunterFiles {
 public record Member(String key,String role,UUID candidate,UUID match,String sku,int row){}
 public record File(UUID id,UUID batch,String brand,String category,String storage,String fulfillment,String kind,String productType,String version,String filename,String readiness,String blocker,Instant prepared,String state,UUID review,String subjectKey,List<Member> members,boolean hasLogo){
  public boolean fullCategory(){return kind.equals("NEW_CATALOG")&&version.matches("Full category v[1-9][0-9]*")&&parentCount()==1&&childCount()==skuCount();}
  public long skuCount(){return members.stream().filter(m->!m.role().equals("PARENT")).count();}
  public long childCount(){return members.stream().filter(m->m.role().equals("CHILD")).count();}
  public long parentCount(){return members.stream().filter(m->m.role().equals("PARENT")).count();}
 }
 private final JdbcTemplate jdbc;private final CollaborationRepository conversations;private final SkuHunterEligibility eligibility;
 public SkuHunterFiles(JdbcTemplate jdbc,CollaborationRepository conversations,SkuHunterEligibility eligibility){this.jdbc=jdbc;this.conversations=conversations;this.eligibility=eligibility;}
 private void scope(UUID tenant){jdbc.queryForObject("SELECT set_config('app.tenant_id',?,true)",String.class,tenant.toString());}
 @Transactional(readOnly=true) public List<File> list(UUID tenant,UUID store){
  scope(tenant);var rows=jdbc.queryForList("SELECT * FROM sku_hunter_file_rows WHERE tenant_id=? AND marketplace_connection_id=? ORDER BY file_id,row_number,row_key LIMIT 4001",tenant,store);if(rows.size()>4000)throw new IllegalArgumentException("Narrow the template file set.");
  var members=new HashMap<UUID,List<Member>>();for(var r:rows)members.computeIfAbsent((UUID)r.get("file_id"),k->new ArrayList<>()).add(new Member(r.get("row_key").toString(),r.get("role").toString(),(UUID)r.get("candidate_id"),(UUID)r.get("match_id"),Objects.toString(r.get("seller_sku"),null),((Number)r.get("row_number")).intValue()));
  return jdbc.query("""
   SELECT f.id,f.batch_id,f.category,f.storage_class,f.fulfillment,f.template_kind,f.product_type,f.version,f.filename,f.readiness,f.blocker,f.prepared_at,f.review_id,b.brand,b.logo_bytes IS NOT NULL has_logo,r.status,r.close_reason,r.subject_key FROM sku_hunter_template_files f
   JOIN sku_hunter_batches b ON b.tenant_id=f.tenant_id AND b.marketplace_connection_id=f.marketplace_connection_id AND b.id=f.batch_id
   LEFT JOIN collaboration_reviews r ON r.tenant_id=f.tenant_id AND r.id=f.review_id
   WHERE f.tenant_id=? AND f.marketplace_connection_id=? AND b.superseded_by IS NULL AND f.superseded_by IS NULL AND f.retired_at IS NULL ORDER BY f.prepared_at DESC,f.category,f.product_type,f.id LIMIT 250
   """,(r,n)->new File(r.getObject("id",UUID.class),r.getObject("batch_id",UUID.class),r.getString("brand"),r.getString("category"),r.getString("storage_class"),r.getString("fulfillment"),r.getString("template_kind"),r.getString("product_type"),r.getString("version"),r.getString("filename"),r.getString("readiness"),r.getString("blocker"),r.getTimestamp("prepared_at").toInstant(),fileState(r.getObject("review_id",UUID.class),r.getString("status"),r.getString("close_reason")),r.getObject("review_id",UUID.class),r.getString("subject_key"),List.copyOf(members.getOrDefault(r.getObject("id",UUID.class),List.of())),r.getBoolean("has_logo")),tenant,store);
 }
 @Transactional(readOnly=true) public SkuHunterRepository.Artifact historicalArtifact(UUID tenant,UUID store,String market,UUID id){scope(tenant);return SkuHunterHistoricalFiles.read(jdbc,tenant,store,market,id);}
 @Transactional(readOnly=true) public SkuHunterRepository.Artifact artifact(UUID tenant,UUID store,UUID id){scope(tenant);return load(tenant,store,id);}
 private SkuHunterRepository.Artifact load(UUID tenant,UUID store,UUID id){
  var r=jdbc.queryForList("SELECT * FROM sku_hunter_template_files WHERE tenant_id=? AND marketplace_connection_id=? AND id=?",tenant,store,id);if(r.size()!=1)throw new IllegalArgumentException("Template file unavailable for this store.");var f=r.getFirst();
  if(f.get("retired_at")!=null)throw new IllegalArgumentException("This draft has been retired. Refresh SKU Hunter for current results.");
  if(f.get("superseded_by")!=null)throw new IllegalArgumentException("This file has been replaced. Refresh SKU Hunter to download the current workbook.");
  var artifact=new SkuHunterRepository.Artifact(f.get("filename").toString(),f.get("mime").toString(),f.get("sha256").toString(),(byte[])f.get("bytes"));SkuHunterRepository.validateArtifact(artifact);
  var members=jdbc.queryForList("SELECT candidate_id,match_id,role,seller_sku FROM sku_hunter_file_rows WHERE tenant_id=? AND marketplace_connection_id=? AND file_id=? ORDER BY row_number LIMIT 2001",tenant,store,id);if(members.size()>2000)throw new IllegalArgumentException("Template manifest is too large.");if(members.isEmpty())throw new IllegalArgumentException("The file needs an explicit row manifest.");
  if(Set.of("OFFER","NEW_CATALOG").contains(f.get("template_kind")))for(var member:members)if(member.get("seller_sku") instanceof String sku&&!sku.isBlank())for(String identity:SkuHunterSkuIdentity.variants(sku))if(jdbc.queryForObject("SELECT count(*) FROM amazon_listings l JOIN marketplace_connections mc ON mc.tenant_id=l.tenant_id AND mc.id=l.marketplace_connection_id AND mc.marketplace_identifier=l.marketplace_id WHERE l.tenant_id=? AND l.marketplace_connection_id=? AND l.seller_sku=?",Integer.class,tenant,store,identity)>0)throw new IllegalArgumentException("An existing seller SKU must be excluded from creation files.");
  var scoped=eligibility.read(tenant,store).getOrDefault((UUID)f.get("batch_id"),List.of());
  for(var member:members)if(Set.of("OFFER","NEW_CATALOG").contains(f.get("template_kind"))&&member.get("candidate_id") instanceof UUID candidate){
   var item=scoped.stream().filter(i->i.candidate().id().equals(candidate)).findFirst().orElseThrow(()->new IllegalArgumentException("File member is unavailable for this store."));
   
   if("NEW_CATALOG".equals(f.get("template_kind"))&&Integer.valueOf(1).equals(item.candidate().pack())&&!SkuHunterCaseQuantity.singleUnitCase(jdbc,tenant,store,candidate))throw new IllegalArgumentException("A single-unit creation file requires a confirmed supplier case of one.");
   if(SkuHunterCoverage.covered(jdbc,tenant,store,item.candidate().asin())||item.eligibility().key().equals("ALREADY_ACTIVE")||item.candidate().asin()!=null&&jdbc.queryForObject("SELECT count(*) FROM amazon_listings l JOIN marketplace_connections mc ON mc.tenant_id=l.tenant_id AND mc.id=l.marketplace_connection_id AND mc.marketplace_identifier=l.marketplace_id WHERE l.tenant_id=? AND l.marketplace_connection_id=? AND l.asin=?",Integer.class,tenant,store,item.candidate().asin())>0)throw new IllegalArgumentException("An existing account SKU must be excluded from this creation file. Review the refreshed template.");
  }
  if(Set.of("OFFER","NEW_CATALOG").contains(f.get("template_kind")))for(var member:members)if(member.get("match_id") instanceof UUID match){
   var matches=jdbc.queryForList("SELECT * FROM sku_hunter_catalog_matches WHERE tenant_id=? AND marketplace_connection_id=? AND batch_id=? AND id=?",tenant,store,f.get("batch_id"),match);if(matches.size()!=1)throw new IllegalArgumentException("Catalog match unavailable for this file.");var m=matches.getFirst();
   if("NEW_CATALOG".equals(f.get("template_kind"))&&((Number)m.get("pack_units")).intValue()==1)throw new IllegalArgumentException("Single units are not included in new family creation files.");
   if(jdbc.queryForObject("SELECT count(*) FROM sku_hunter_candidate_acknowledgements WHERE tenant_id=? AND marketplace_connection_id=? AND match_id=?",Integer.class,tenant,store,match)>0)throw new IllegalArgumentException("An acknowledged match must be excluded from creation files.");
   if(SkuHunterCoverage.covered(jdbc,tenant,store,m.get("asin").toString())||jdbc.queryForObject("SELECT count(*) FROM amazon_listings l JOIN marketplace_connections mc ON mc.tenant_id=l.tenant_id AND mc.id=l.marketplace_connection_id AND mc.marketplace_identifier=l.marketplace_id WHERE l.tenant_id=? AND l.marketplace_connection_id=? AND l.asin=?",Integer.class,tenant,store,m.get("asin"))>0)throw new IllegalArgumentException("An existing account SKU must be excluded from creation files.");
  }
  if("DRAFT".equals(f.get("readiness"))){if(!artifact.filename().toLowerCase(Locale.ROOT).contains("draft"))throw new IllegalArgumentException("Draft template filename must identify it as a draft.");return artifact;}
  if(!"OFFER".equals(f.get("template_kind")))throw new IllegalArgumentException("New catalogue templates require verified submission-ready field evidence; download the draft instead.");
  var candidates=eligibility.read(tenant,store).getOrDefault((UUID)f.get("batch_id"),List.of());
  for(var m:members){if("PARENT".equals(m.get("role")))throw new IllegalArgumentException("Offer templates cannot contain invented parent relationships.");if(!(m.get("seller_sku") instanceof String sku)||sku.isBlank())throw new IllegalArgumentException("A ready offer file needs every seller SKU.");var item=candidates.stream().filter(i->i.candidate().id().equals(m.get("candidate_id"))).findFirst().orElseThrow(()->new IllegalArgumentException("File row is not available for this store."));if(!item.eligibility().actionable())throw new IllegalArgumentException("This file's account coverage needs verification before download.");}
  return artifact;
 }
 @Transactional public UUID start(UUID tenant,UUID store,UUID id,String actor,String receivedSha){
  scope(tenant);jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?::text,0))",Object.class,tenant+":"+store+":sku-hunter-run");var file=jdbc.queryForList("SELECT b.brand,f.review_id,f.filename FROM sku_hunter_template_files f JOIN sku_hunter_batches b ON b.tenant_id=f.tenant_id AND b.marketplace_connection_id=f.marketplace_connection_id AND b.id=f.batch_id WHERE f.tenant_id=? AND f.marketplace_connection_id=? AND f.id=? AND b.superseded_by IS NULL AND f.superseded_by IS NULL AND f.retired_at IS NULL FOR UPDATE OF f",tenant,store,id);if(file.size()!=1)throw new IllegalArgumentException("Template file unavailable.");var row=file.getFirst();var artifact=load(tenant,store,id);if(!artifact.sha().equals(receivedSha))throw new IllegalArgumentException("The received template does not match this file version.");
  if(row.get("review_id") instanceof UUID existing)return existing;
  var posted=conversations.createStoreTask(tenant,store,"SKU template work · "+row.get("brand")+" · "+row.get("filename"),"The user received this template file. Completion is a user confirmation, not Amazon verification.",actor,Set.of(),null,"America/Los_Angeles");
  jdbc.update("UPDATE collaboration_reviews SET parent_url=? WHERE tenant_id=? AND id=?","/app/sku-hunter?file="+id,tenant,posted.reviewId());
  if(jdbc.update("UPDATE sku_hunter_template_files SET review_id=?,started_by=(SELECT id FROM app_users WHERE lower(email)=lower(?)),started_at=now() WHERE tenant_id=? AND marketplace_connection_id=? AND id=?",posted.reviewId(),actor,tenant,store,id)!=1)throw new IllegalArgumentException("Template file changed.");return posted.reviewId();
 }
 @Transactional public Map<String,Object> startFromAsin(UUID tenant,UUID store,UUID id,String actor,UUID candidate,String market){
  scope(tenant);var rows=jdbc.queryForList("SELECT batch_id,template_kind,readiness FROM sku_hunter_template_files WHERE tenant_id=? AND marketplace_connection_id=? AND id=? AND superseded_by IS NULL AND retired_at IS NULL",tenant,store,id);
  if(rows.size()!=1||!"OFFER".equals(rows.getFirst().get("template_kind"))||!"READY".equals(rows.getFirst().get("readiness")))throw new IllegalArgumentException("A verified offer file is required for this Amazon action.");
  Integer count=jdbc.queryForObject("SELECT count(*) FROM sku_hunter_file_rows WHERE tenant_id=? AND marketplace_connection_id=? AND file_id=? AND candidate_id=?",Integer.class,tenant,store,id,candidate);if(count==null||count!=1)throw new IllegalArgumentException("This product is not included in the offer file.");
  var item=eligibility.requireCandidate(tenant,store,(UUID)rows.getFirst().get("batch_id"),candidate);String url=SkuHunterRepository.asinUrl(market,market,item.candidate().asin());if(url==null)throw new IllegalArgumentException("No verified manual Amazon link is available.");
  var artifact=load(tenant,store,id);UUID review=start(tenant,store,id,actor,artifact.sha());return Map.of("review",review,"amazonUrl",url);
 }
 static String fileState(UUID review,String status,String reason){if(review==null)return "Draft";if(!"CLOSED".equals(status))return "Working";return switch(Objects.toString(reason,"")){case "COMPLETED"->"Completed";case "UNRESOLVED"->"Closed · Unresolved";case "AMAZON_APPROVAL"->"Closed · Amazon approval";case "INVOICE_NEEDED"->"Closed · Invoice needed";default->"Closed · legacy";};}
 @Transactional public void complete(UUID tenant,UUID store,UUID id,String actor,boolean reopen){complete(tenant,store,id,actor,reopen,"COMPLETED");}
 @Transactional public void complete(UUID tenant,UUID store,UUID id,String actor,boolean reopen,String closeReason){scope(tenant);var rows=jdbc.queryForList("SELECT review_id FROM sku_hunter_template_files WHERE tenant_id=? AND marketplace_connection_id=? AND id=? FOR UPDATE",tenant,store,id);if(rows.size()!=1||!(rows.getFirst().get("review_id") instanceof UUID review))throw new IllegalArgumentException("Start this file before closing its task.");if(reopen){conversations.reopen(tenant,review,actor);return;}String reason=closeReason==null||closeReason.isBlank()?"COMPLETED":closeReason;if(!Set.of("COMPLETED","UNRESOLVED","AMAZON_APPROVAL","INVOICE_NEEDED").contains(reason))throw new IllegalArgumentException("Choose a supported close reason.");conversations.reply(tenant,review,actor,"User closed this template file task. Reason: "+reason+". This does not verify Amazon listing creation.","TEAM_CHAT","CLOSED",List.of(),reason);}
}
