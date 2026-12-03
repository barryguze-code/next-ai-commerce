package com.nextaicommerce.platform.skuhunter;
import java.util.*;import java.net.URI;import org.springframework.jdbc.core.JdbcTemplate;import tools.jackson.databind.ObjectMapper;import com.nextaicommerce.platform.skuhunter.nativeworkbook.NativeInput;
/** Read-only display references anchored to the exact saved child. Never supplies generator facts. */
final class SkuHunterImages {
 record Reference(String url,String description){}
 static String publicImage(String value){try{var u=URI.create(value);String h=u.getHost();if(!"https".equals(u.getScheme())||h==null||u.getUserInfo()!=null||u.getPort()!=-1||!h.contains(".")||h.matches("[0-9.]+")||h.contains(":")||h.endsWith(".local")||h.endsWith(".localhost")||h.endsWith(".internal"))return null;return value;}catch(RuntimeException e){return null;}}
 static Reference reference(NativeInput row,String sku,String item,String upc,int pack){if(!"CHILD".equals(row.role())||!row.sku().equals(sku)||!value(row,"identity.keheItem").equals(item)||!value(row,"identity.retailUpc").equals(upc)||!value(row,"pack.units").equals(Integer.toString(pack)))return null;var f=row.facts().get("pack.mainImageUrl");if(f==null||f.conflict()||f.source()==null||f.source().isBlank()||f.basis()==null||f.basis().isBlank()||publicImage(f.value())==null)return null;return new Reference(f.value(),"Saved product reference · pack depiction and image approval remain unverified");}
 private static String value(NativeInput r,String key){var f=r.facts().get(key);return f==null||f.conflict()?"":Objects.toString(f.value(),"");}
 static Map<UUID,Reference> load(JdbcTemplate jdbc,ObjectMapper json,UUID tenant,UUID store){
  var rows=jdbc.queryForList("""
   SELECT c.id,c.proposed_sku,c.base_product_key,c.upc,c.pack_units,r.seller_sku,v.input_snapshot
   FROM sku_hunter_candidates c JOIN sku_hunter_batches b ON b.tenant_id=c.tenant_id AND b.marketplace_connection_id=c.marketplace_connection_id AND b.id=c.batch_id AND b.superseded_by IS NULL
   JOIN sku_hunter_file_rows r ON r.tenant_id=c.tenant_id AND r.marketplace_connection_id=c.marketplace_connection_id AND r.candidate_id=c.id AND r.batch_id=c.batch_id AND r.role='CHILD' AND r.seller_sku=c.proposed_sku
   JOIN sku_hunter_template_files f ON f.tenant_id=r.tenant_id AND f.marketplace_connection_id=r.marketplace_connection_id AND f.id=r.file_id AND f.batch_id=r.batch_id AND f.superseded_by IS NULL AND f.retired_at IS NULL AND f.template_kind='NEW_CATALOG'
   JOIN sku_hunter_native_validation_reports v ON v.tenant_id=f.tenant_id AND v.marketplace_connection_id=f.marketplace_connection_id AND v.file_id=f.id AND v.artifact_sha256=f.sha256
   WHERE c.tenant_id=? AND c.marketplace_connection_id=? LIMIT 2001
   """,tenant,store);if(rows.size()>2000)throw new IllegalArgumentException("Narrow the saved image reference set.");
  var found=new HashMap<UUID,Set<Reference>>();for(var r:rows){var references=found.computeIfAbsent((UUID)r.get("id"),k->new HashSet<>());for(var input:json.readValue(r.get("input_snapshot").toString(),NativeInput[].class)){var ref=reference(input,r.get("seller_sku").toString(),Objects.toString(r.get("base_product_key"),""),Objects.toString(r.get("upc"),""),((Number)r.get("pack_units")).intValue());if(ref!=null)references.add(ref);}}
  var result=new HashMap<UUID,Reference>();found.forEach((id,refs)->{if(refs.size()==1)result.put(id,refs.iterator().next());});return Map.copyOf(result);
 }
}
