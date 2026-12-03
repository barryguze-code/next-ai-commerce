package com.nextaicommerce.platform.skuhunter;
import java.util.*;import java.net.URI;import org.springframework.jdbc.core.JdbcTemplate;import tools.jackson.databind.ObjectMapper;import com.nextaicommerce.platform.skuhunter.nativeworkbook.NativeInput;
/** Read-only display references anchored to the exact saved child. Never supplies generator facts. */
final class SkuHunterImages {
 record Reference(String url,String description){}
 static String publicImage(String value){try{var u=URI.create(value);String h=u.getHost();if(!"https".equals(u.getScheme())||h==null||u.getUserInfo()!=null||u.getPort()!=-1||!h.contains(".")||h.matches("[0-9.]+")||h.contains(":")||h.endsWith(".local")||h.endsWith(".localhost")||h.endsWith(".internal"))return null;return value;}catch(RuntimeException e){return null;}}
 static Reference reference(NativeInput row,String sku,String item,String upc,int pack){if(!"CHILD".equals(row.role())||!row.sku().equals(sku)||!value(row,"identity.keheItem").equals(item)||!value(row,"identity.retailUpc").equals(upc)||!value(row,"pack.units").equals(Integer.toString(pack)))return null;var f=row.facts().get("pack.mainImageUrl");if(f==null||f.conflict()||f.source()==null||f.source().isBlank()||f.basis()==null||f.basis().isBlank()||publicImage(f.value())==null)return null;return new Reference(f.value(),"Saved product reference · pack depiction and image approval remain unverified");}
 private static String value(NativeInput r,String key){var f=r.facts().get(key);return f==null||f.conflict()?"":Objects.toString(f.value(),"");}
 static Map<UUID,Reference> load(JdbcTemplate jdbc,ObjectMapper json,UUID tenant,UUID store){
  return load(jdbc,json,tenant,store,null);
 }
 static Map<UUID,Reference> load(JdbcTemplate jdbc,ObjectMapper json,UUID tenant,UUID store,Set<UUID> scope){
  if(scope!=null&&scope.isEmpty())return Map.of();
  String sql="""
   WITH child_links AS (
    SELECT c.tenant_id,c.marketplace_connection_id,f.id file_id,f.sha256 artifact_sha256,c.id,c.proposed_sku seller_sku,c.base_product_key,c.upc,c.pack_units
    FROM sku_hunter_candidates c JOIN sku_hunter_batches b ON b.tenant_id=c.tenant_id AND b.marketplace_connection_id=c.marketplace_connection_id AND b.id=c.batch_id AND b.superseded_by IS NULL
    JOIN sku_hunter_file_rows r ON r.tenant_id=c.tenant_id AND r.marketplace_connection_id=c.marketplace_connection_id AND r.candidate_id=c.id AND r.batch_id=c.batch_id AND r.role='CHILD' AND r.seller_sku=c.proposed_sku
    JOIN sku_hunter_template_files f ON f.tenant_id=r.tenant_id AND f.marketplace_connection_id=r.marketplace_connection_id AND f.id=r.file_id AND f.batch_id=r.batch_id AND f.superseded_by IS NULL AND f.retired_at IS NULL AND f.template_kind='NEW_CATALOG'
    JOIN sku_hunter_native_validation_reports pinned ON pinned.tenant_id=f.tenant_id AND pinned.marketplace_connection_id=f.marketplace_connection_id AND pinned.file_id=f.id AND pinned.artifact_sha256=f.sha256
    WHERE c.tenant_id=? AND c.marketplace_connection_id=? %s LIMIT 2001
   ), links AS (
    SELECT tenant_id,marketplace_connection_id,file_id,artifact_sha256,
     jsonb_agg(jsonb_build_object('id',id,'seller_sku',seller_sku,'base_product_key',base_product_key,'upc',upc,'pack_units',pack_units)) candidates
    FROM child_links GROUP BY tenant_id,marketplace_connection_id,file_id,artifact_sha256
   )
   SELECT links.file_id,links.candidates,v.input_snapshot FROM links JOIN sku_hunter_native_validation_reports v
    ON v.tenant_id=links.tenant_id AND v.marketplace_connection_id=links.marketplace_connection_id AND v.file_id=links.file_id AND v.artifact_sha256=links.artifact_sha256
   """.formatted(scope==null?"":"AND c.id=ANY(?::uuid[])");
  var rows=scope==null?jdbc.queryForList(sql,tenant,store):jdbc.queryForList(sql,tenant,store,scope.toArray(UUID[]::new));
  var found=new HashMap<UUID,Set<Reference>>();int count=0;
  for(var r:rows){
   var candidates=json.readTree(r.get("candidates").toString());count+=candidates.size();if(count>2000)throw new IllegalArgumentException("Narrow the saved image reference set.");
   // One pinned file crosses JDBC and is parsed/indexed once, regardless of its number of children.
   var bySku=new HashMap<String,List<NativeInput>>();for(var input:json.readValue(r.get("input_snapshot").toString(),NativeInput[].class))bySku.computeIfAbsent(input.sku(),k->new ArrayList<>()).add(input);
   for(var c:candidates){var references=found.computeIfAbsent(UUID.fromString(c.path("id").asString()),k->new HashSet<>());for(var input:bySku.getOrDefault(c.path("seller_sku").asString(),List.of())){var ref=reference(input,c.path("seller_sku").asString(),c.path("base_product_key").asString(""),c.path("upc").asString(""),c.path("pack_units").asInt());if(ref!=null)references.add(ref);}}
  }
  var result=new HashMap<UUID,Reference>();found.forEach((id,refs)->{if(refs.size()==1)result.put(id,refs.iterator().next());});return Map.copyOf(result);
 }
}
