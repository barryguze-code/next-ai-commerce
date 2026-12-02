package com.nextaicommerce.platform.skuhunter;
import java.util.*;import org.springframework.jdbc.core.JdbcTemplate;
/** Active projection only: retirement never deletes source candidates or confirmed listing evidence. */
final class SkuHunterRetirement {
 private SkuHunterRetirement(){}
 static Set<UUID> retiredOnly(JdbcTemplate jdbc,UUID tenant,UUID store){
  var rows=jdbc.queryForList("""
   SELECT DISTINCT r.candidate_id FROM sku_hunter_file_rows r
   JOIN sku_hunter_template_files f ON f.tenant_id=r.tenant_id AND f.marketplace_connection_id=r.marketplace_connection_id AND f.id=r.file_id
   JOIN sku_hunter_batches b ON b.tenant_id=f.tenant_id AND b.marketplace_connection_id=f.marketplace_connection_id AND b.id=f.batch_id
   WHERE r.tenant_id=? AND r.marketplace_connection_id=? AND r.candidate_id IS NOT NULL
    AND r.role<>'PARENT' AND f.retired_at IS NOT NULL AND b.superseded_by IS NULL
    AND NOT EXISTS(SELECT 1 FROM sku_hunter_file_rows active_row
     JOIN sku_hunter_template_files active_file ON active_file.tenant_id=active_row.tenant_id AND active_file.marketplace_connection_id=active_row.marketplace_connection_id AND active_file.id=active_row.file_id
     JOIN sku_hunter_batches active_batch ON active_batch.tenant_id=active_file.tenant_id AND active_batch.marketplace_connection_id=active_file.marketplace_connection_id AND active_batch.id=active_file.batch_id
     WHERE active_row.tenant_id=r.tenant_id AND active_row.marketplace_connection_id=r.marketplace_connection_id AND active_row.candidate_id=r.candidate_id
      AND active_file.retired_at IS NULL AND active_file.superseded_by IS NULL AND active_batch.superseded_by IS NULL)
   LIMIT 2001
   """,UUID.class,tenant,store);
  if(rows.size()>2000)throw new IllegalArgumentException("Narrow the retired research set.");return Set.copyOf(rows);
 }
 static boolean visible(UUID candidate,String sku,Set<UUID> retiredOnly,Map<String,SkuHunterCreation.Evidence> creation){return !retiredOnly.contains(candidate)||sku!=null&&creation.containsKey(sku);}

 static List<SkuHunterEstimates.Row> project(Collection<SkuHunterEstimates.Row> rows,Set<UUID> retiredOnly,Map<String,SkuHunterCreation.Evidence> creation){
  var retiredBases=new HashSet<String>();var survivingPacks=new HashSet<String>();
  for(var row:rows)if(row.candidate().pack()!=null&&row.candidate().pack()>1){String key=base(row);if(visible(row.candidate().id(),row.candidate().sku(),retiredOnly,creation))survivingPacks.add(key);else retiredBases.add(key);}
  return rows.stream().filter(r->visible(r.candidate().id(),r.candidate().sku(),retiredOnly,creation)).filter(r->!r.baseKey().startsWith("retail-")||!retiredBases.contains(base(r))||survivingPacks.contains(base(r))||creation.containsKey(Objects.toString(r.candidate().sku(),""))).toList();
 }
 private static String base(SkuHunterEstimates.Row row){return row.candidate().batch()+":"+row.baseKey().replaceFirst("^retail-","");}
}
