package com.nextaicommerce.platform.skuhunter;
import java.util.*;import java.math.BigDecimal;import org.springframework.jdbc.core.JdbcTemplate;
/** Reads existing supplier packaging; never confuses case eaches with order increments or sold packs. */
final class SkuHunterCaseQuantity {
 static Map<UUID,Integer> read(JdbcTemplate jdbc,UUID tenant,UUID store){return resolve(jdbc.queryForList("""
  SELECT c.id candidate_id,
   coalesce(packaging.units_per_case,CASE WHEN offer.packaging_version_id IS NULL THEN product.units_per_case END) case_each
  FROM sku_hunter_candidates c
  JOIN account_catalog_items item ON item.tenant_id=c.tenant_id AND item.id=c.account_item_id AND item.deleted_at IS NULL
  JOIN global_catalog_products product ON product.id=item.global_product_id AND product.deleted_at IS NULL
  JOIN vendor_catalog_offers offer ON offer.tenant_id=item.tenant_id AND offer.account_catalog_item_id=item.id
   AND offer.effective_from<=current_date AND (offer.effective_to IS NULL OR offer.effective_to>=current_date)
   AND regexp_replace(upper(regexp_replace(offer.vendor_item_code,'[^A-Za-z0-9]','','g')),'^0+(?!$)','')=
    regexp_replace(upper(regexp_replace(regexp_replace(c.base_product_key,'^retail-',''),'[^A-Za-z0-9]','','g')),'^0+(?!$)','')
  JOIN vendors vendor ON vendor.tenant_id=offer.tenant_id AND vendor.id=offer.vendor_id
  LEFT JOIN global_product_packaging_versions packaging ON packaging.id=offer.packaging_version_id
   AND packaging.global_product_id=product.id AND packaging.status='ACTIVE'
   AND packaging.vendor_key=upper(regexp_replace(coalesce(vendor.vendor_code,vendor.name),'[^A-Za-z0-9]','','g'))
   AND (packaging.catalog_scope=catalog_vendor_scope(c.tenant_id,vendor.distribution_center) OR (%s))
   AND packaging.normalized_vendor_item_code=regexp_replace(upper(regexp_replace(offer.vendor_item_code,'[^A-Za-z0-9]','','g')),'^0+(?!$)','')
  WHERE c.tenant_id=? AND c.marketplace_connection_id=?
   AND EXISTS(SELECT 1 FROM global_product_identifiers identifier WHERE identifier.global_product_id=product.id AND identifier.identity_key=catalog_identifier_key('UPC',c.upc))
  ORDER BY c.id LIMIT 4001
  """.formatted(com.nextaicommerce.platform.catalog.VendorPackagingOverrides.validSql("packaging","offer","item","vendor")),tenant,store));}
 static Map<UUID,Integer> resolve(List<Map<String,Object>> rows){if(rows.size()>4000)throw new IllegalArgumentException("Narrow supplier case catalogue rows.");var values=new HashMap<UUID,Set<Integer>>();var invalid=new HashSet<UUID>();for(var row:rows){UUID id=(UUID)row.get("candidate_id");try{BigDecimal value=new BigDecimal(Objects.toString(row.get("case_each"),""));int count=value.intValueExact();if(count<=0)throw new ArithmeticException();values.computeIfAbsent(id,k->new HashSet<>()).add(count);}catch(NumberFormatException|ArithmeticException error){invalid.add(id);}}var result=new HashMap<UUID,Integer>();values.forEach((id,counts)->{if(counts.size()==1&&!invalid.contains(id))result.put(id,counts.iterator().next());});return Map.copyOf(result);}
 static boolean singleUnitCase(JdbcTemplate jdbc,UUID tenant,UUID store,UUID candidate){var anchors=jdbc.queryForList("SELECT retail.id FROM sku_hunter_candidates pack JOIN sku_hunter_candidates retail ON retail.tenant_id=pack.tenant_id AND retail.marketplace_connection_id=pack.marketplace_connection_id AND retail.batch_id=pack.batch_id AND retail.base_product_key='retail-'||pack.base_product_key AND retail.account_item_id=pack.account_item_id WHERE pack.tenant_id=? AND pack.marketplace_connection_id=? AND pack.id=? AND pack.pack_units=1",UUID.class,tenant,store,candidate);return anchors.size()==1&&Integer.valueOf(1).equals(read(jdbc,tenant,store).get(anchors.getFirst()));}
 static String label(Integer count){return count==null?"—":"1 case · "+count+(count==1?" unit":" units");}
}
