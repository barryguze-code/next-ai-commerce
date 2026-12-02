package com.nextaicommerce.platform.skuhunter;
import java.util.*;import java.time.*;import org.springframework.jdbc.core.JdbcTemplate;
/** Read-only manual evidence; never updates the operational Amazon listing cache. */
final class SkuHunterCoverage {
 private SkuHunterCoverage(){}
 static List<Map<String,Object>> snapshots(JdbcTemplate jdbc,UUID tenant,UUID store,String market){
  return jdbc.queryForList("SELECT DISTINCT ON (asin) asin,listing_rows::text rows,checked_at FROM sku_hunter_coverage_snapshots WHERE tenant_id=? AND marketplace_connection_id=? AND marketplace_id=? AND checked_at<=now() ORDER BY asin,checked_at DESC,id DESC LIMIT 2001",tenant,store,market);
 }
 static boolean covered(JdbcTemplate jdbc,UUID tenant,UUID store,String asin){
  return asin!=null&&Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM sku_hunter_coverage_snapshots s JOIN marketplace_connections c ON c.tenant_id=s.tenant_id AND c.id=s.marketplace_connection_id AND c.marketplace_identifier=s.marketplace_id WHERE s.tenant_id=? AND s.marketplace_connection_id=? AND s.asin=? AND jsonb_array_length(s.listing_rows)>0)",Boolean.class,tenant,store,asin));
 }
}
