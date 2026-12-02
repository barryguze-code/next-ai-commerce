package com.nextaicommerce.platform.skuhunter;

import java.time.*;import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import com.nextaicommerce.platform.marketplace.SkuCondition;

/** Bounded account/store reads. Missing or stale evidence is never proof that an ASIN is uncovered. */
@Component
public class SkuHunterEligibility {
 public record Candidate(UUID id,UUID batch,String product,String sku,boolean stem,String upc,String asin,Integer pack,
  String packLabel,String condition,String fulfillment,boolean verified,UUID accountItem,String accountSku,
  String source,Instant checked,String note,String excluded,String artifactSha){}
 public record Observation(String asin,String condition,String fulfillment,String status,Instant checked,boolean trusted){}
 public record Verdict(String key,String label,String reason){public boolean actionable(){return key.equals("ACTIONABLE");}}
 public record Item(Candidate candidate,Verdict eligibility){}
 private final JdbcTemplate jdbc;
 public SkuHunterEligibility(JdbcTemplate jdbc){this.jdbc=jdbc;}
 static boolean fresh(Instant at,Instant now){return at!=null&&!at.isAfter(now)&&!at.isBefore(now.minus(Duration.ofHours(24)));}
 static String channel(String value){String v=value==null?"":value.toUpperCase(Locale.ROOT);return v.contains("AMAZON")||Set.of("AFN","FBA").contains(v)?"FBA":Set.of("DEFAULT","MFN","FBM","MERCHANT").contains(v)?"FBM":"UNKNOWN";}
 static Verdict verdict(Candidate item,List<Observation> observations,Instant now){
  var exact=observations.stream().filter(o->Objects.equals(item.asin(),o.asin())).toList();
  // Any current active offer prevents an accidental duplicate; ambiguous condition/channel is not a loophole.
  if(exact.stream().anyMatch(o->o.trusted()&&fresh(o.checked(),now)&&o.status().equals("ACTIVE")))return new Verdict("ALREADY_ACTIVE","Already active","This account already has an active offer for this ASIN. It is excluded from proposals.");
  if(exact.stream().anyMatch(o->!o.trusted()||!fresh(o.checked(),now)||o.condition().equals("UNKNOWN")||o.fulfillment().equals("UNKNOWN")||o.status().equals("UNKNOWN")))return review("Existing account offer evidence is unresolved or stale. Reconcile it before proposing another SKU.");
  if(item.excluded()!=null&&!item.excluded().isBlank())return review(item.excluded());
  if(item.asin()==null||!item.verified()||item.pack()==null||item.pack()<1||item.stem()||item.sku()==null||item.sku().isBlank()||item.condition().equals("UNKNOWN")||item.fulfillment().equals("UNKNOWN"))return review("Exact product, pack, proposed SKU, condition and fulfillment evidence need review.");
  var matching=exact.stream().filter(o->o.condition().equals(item.condition())&&o.fulfillment().equals(item.fulfillment())).sorted(Comparator.comparing(Observation::checked,Comparator.nullsFirst(Comparator.naturalOrder())).reversed()).toList();
  if(matching.isEmpty())return review("Current account coverage has not been verified.");
  var latest=matching.getFirst();if(!latest.trusted()||!fresh(latest.checked(),now))return review("Account offer evidence is missing or stale. Do not assume this ASIN is uncovered.");
  if(latest.status().equals("NOT_COVERED"))return new Verdict("ACTIONABLE","Actionable","Exact selected-store coverage checked; Amazon acceptance is not guaranteed.");
  return review(latest.status().equals("INACTIVE")?"An existing inactive offer needs review for reactivation before proposing another SKU.":"Current account eligibility needs review.");
 }
 static Verdict review(String reason){return new Verdict("NEEDS_REVIEW","Needs review",reason);}
 public Map<UUID,List<Item>> read(UUID tenant,UUID store){
  var candidates=jdbc.query("""
   SELECT c.*,a.account_sku FROM sku_hunter_candidates c
   JOIN sku_hunter_batches b ON b.tenant_id=c.tenant_id AND b.marketplace_connection_id=c.marketplace_connection_id AND b.id=c.batch_id AND b.superseded_by IS NULL
   LEFT JOIN account_catalog_items a ON a.tenant_id=c.tenant_id AND a.id=c.account_item_id AND a.deleted_at IS NULL
   WHERE c.tenant_id=? AND c.marketplace_connection_id=? ORDER BY c.batch_id,c.sort_order,c.id LIMIT 2001
   """,(r,n)->new Candidate(r.getObject("id",UUID.class),r.getObject("batch_id",UUID.class),r.getString("product_name"),r.getString("proposed_sku"),r.getBoolean("sku_is_stem"),r.getString("upc"),r.getString("asin"),(Integer)r.getObject("pack_units"),r.getString("pack_label"),r.getString("condition_key"),r.getString("fulfillment"),r.getBoolean("identity_verified"),r.getObject("account_item_id",UUID.class),r.getString("account_sku"),r.getString("source_reference"),r.getTimestamp("checked_at").toInstant(),r.getString("research_note"),r.getString("excluded_reason"),r.getString("included_artifact_sha256")),tenant,store);
  if(candidates.size()>2000)throw new IllegalArgumentException("This research set is too large to validate safely. Narrow the handoff.");
  var asins=candidates.stream().map(Candidate::asin).filter(Objects::nonNull).distinct().toArray(String[]::new);
  var observations=new ArrayList<Observation>();
  if(asins.length>0){
   observations.addAll(jdbc.query("""
    SELECT l.asin,l.condition_type,l.fulfillment_channel,l.listing_status,l.platform_status,l.last_seen_at,
     d.normalized_at IS NOT NULL AND d.source_type='LISTINGS_SNAPSHOT' AND r.status='DONE'
      AND r.report_type='GET_MERCHANT_LISTINGS_ALL_DATA' trusted
    FROM amazon_listings l LEFT JOIN amazon_source_documents d ON d.tenant_id=l.tenant_id AND d.marketplace_connection_id=l.marketplace_connection_id AND d.id=l.source_document_id
    LEFT JOIN amazon_report_requests r ON r.tenant_id=d.tenant_id AND r.marketplace_connection_id=d.marketplace_connection_id AND r.id=d.report_request_id
    JOIN marketplace_connections connection ON connection.tenant_id=l.tenant_id AND connection.id=l.marketplace_connection_id AND connection.marketplace_identifier=l.marketplace_id
    WHERE l.tenant_id=? AND l.marketplace_connection_id=? AND l.asin=ANY(?::text[]) LIMIT 4001
    """,(r,n)->new Observation(r.getString(1),SkuCondition.key(r.getString(2)),channel(r.getString(3)),"VISIBLE".equals(r.getString(5))?Objects.toString(r.getString(4),"UNKNOWN").toUpperCase(Locale.ROOT):"UNKNOWN",r.getTimestamp(6)==null?null:r.getTimestamp(6).toInstant(),r.getBoolean(7)),tenant,store,asins));
   var manual=jdbc.query("""
    SELECT asin,condition_key,fulfillment,result,checked_at FROM sku_hunter_offer_checks
    WHERE tenant_id=? AND marketplace_connection_id=? AND asin=ANY(?::text[]) ORDER BY checked_at DESC,id LIMIT 2001
    """,(r,n)->new Observation(r.getString(1),r.getString(2),r.getString(3),r.getString(4),r.getTimestamp(5).toInstant(),true),tenant,store,asins);
   if(manual.size()>2000)throw new IllegalArgumentException("Offer evidence needs a narrower handoff.");observations.addAll(manual);
   if(observations.size()>4000)throw new IllegalArgumentException("Offer evidence needs a narrower handoff.");
  }
  Instant now=Instant.now();var result=new LinkedHashMap<UUID,List<Item>>();
  for(var c:candidates)result.computeIfAbsent(c.batch(),id->new ArrayList<>()).add(new Item(c,verdict(c,observations,now)));
  return result;
 }
 public static boolean templateEligible(List<Item> items,String sha){
  if(sha==null||items==null)return false;
  var included=items.stream().filter(i->sha.equals(i.candidate().artifactSha())).toList();
  return !included.isEmpty()&&included.stream().allMatch(i->i.eligibility().actionable());
 }
 public void requireTemplate(UUID tenant,UUID store,UUID batch,String sha){
  if(!templateEligible(read(tenant,store).get(batch),sha))throw new IllegalArgumentException("This template's products need a current account eligibility check. Existing files are retained as history.");
 }
 public Item requireCandidate(UUID tenant,UUID store,UUID batch,UUID candidate){
  return read(tenant,store).getOrDefault(batch,List.of()).stream().filter(i->i.candidate().id().equals(candidate)&&i.eligibility().actionable()).findFirst().orElseThrow(()->new IllegalArgumentException("This product is not eligible for a new offer. Review account coverage first."));
 }
}
