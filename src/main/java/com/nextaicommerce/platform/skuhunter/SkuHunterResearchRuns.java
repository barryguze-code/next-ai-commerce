package com.nextaicommerce.platform.skuhunter;
import java.util.*;import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.stereotype.Service;import org.springframework.transaction.annotation.Transactional;
/** Called inside a bounded producer import transaction, never from page reads or refreshes. */
@Service
public class SkuHunterResearchRuns {
 private final JdbcTemplate jdbc;
 public SkuHunterResearchRuns(JdbcTemplate jdbc){this.jdbc=jdbc;}
 @Transactional public void activate(UUID tenant,UUID store,String runKey,Map<UUID,UUID> replacements){
  Objects.requireNonNull(tenant);Objects.requireNonNull(store);if(runKey==null||!runKey.matches("[A-Za-z0-9._-]{1,80}")||replacements==null||replacements.isEmpty()||replacements.size()>50)throw new IllegalArgumentException("Provide a bounded research-run manifest.");
  var oldIds=new HashSet<>(replacements.keySet());var newIds=new HashSet<>(replacements.values());if(newIds.contains(null)||oldIds.contains(null)||newIds.size()!=oldIds.size()||!Collections.disjoint(oldIds,newIds))throw new IllegalArgumentException("Each brand needs a distinct new batch identity.");
  jdbc.queryForObject("SELECT set_config('app.tenant_id',?,true)",String.class,tenant.toString());
  // Serialize imports for this selected store, including the new-row creation and publication.
  jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?::text,0))",Object.class,tenant+":"+store+":sku-hunter-run");
  var rows=jdbc.queryForList("SELECT id,brand,batch_key,superseded_by,review_id,source_reference,prepared_at FROM sku_hunter_batches WHERE tenant_id=? AND marketplace_connection_id=? AND (superseded_by IS NULL OR id=ANY(?::uuid[])) ORDER BY id FOR UPDATE",tenant,store,oldIds.toArray(UUID[]::new));
  var byId=new HashMap<UUID,Map<String,Object>>();for(var row:rows)byId.put((UUID)row.get("id"),row);
  var active=new HashSet<UUID>();for(var row:rows)if(row.get("superseded_by")==null)active.add((UUID)row.get("id"));var expected=new HashSet<>(oldIds);expected.addAll(newIds);if(!expected.containsAll(active))throw new IllegalArgumentException("The new manifest must replace the complete active store research set.");
  for(var pair:replacements.entrySet()){var old=byId.get(pair.getKey());var fresh=byId.get(pair.getValue());if(old==null||fresh==null||!Objects.equals(old.get("brand"),fresh.get("brand"))||!Objects.toString(fresh.get("batch_key"),"").startsWith(runKey+"/")||Objects.toString(fresh.get("source_reference"),"").isBlank()||fresh.get("prepared_at")==null||fresh.get("superseded_by")!=null||old.get("superseded_by")!=null&&!pair.getValue().equals(old.get("superseded_by")))throw new IllegalArgumentException("Research-run identities or brand scope do not match the producer manifest.");}
  if(replacements.entrySet().stream().allMatch(pair->pair.getValue().equals(byId.get(pair.getKey()).get("superseded_by"))))return;
  if(replacements.values().stream().anyMatch(id->byId.get(id).get("review_id")!=null))throw new IllegalArgumentException("New research batches must start without previous task progress.");
  if(jdbc.queryForObject("SELECT count(*) FROM sku_hunter_template_files WHERE tenant_id=? AND marketplace_connection_id=? AND batch_id=ANY(?::uuid[]) AND (review_id IS NOT NULL OR started_at IS NOT NULL)",Integer.class,tenant,store,newIds.toArray(UUID[]::new))>0)throw new IllegalArgumentException("New research files must start without previous task progress.");
  for(var pair:replacements.entrySet())if(byId.get(pair.getKey()).get("superseded_by")==null&&jdbc.update("UPDATE sku_hunter_batches SET superseded_by=? WHERE tenant_id=? AND marketplace_connection_id=? AND id=? AND superseded_by IS NULL",pair.getValue(),tenant,store,pair.getKey())!=1)throw new IllegalStateException("The active run changed; retry the complete import.");
 }
}
