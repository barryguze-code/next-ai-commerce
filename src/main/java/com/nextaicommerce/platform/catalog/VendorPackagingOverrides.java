package com.nextaicommerce.platform.catalog;

import java.util.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** Account/vendor/offer-owned packaging. Shared catalogue packages are never edited. */
public final class VendorPackagingOverrides {
 private VendorPackagingOverrides(){}
 public static String scopeSql(String offer){return "('ACCOUNT:'||"+offer+".tenant_id||':VENDOR:'||"+offer+".vendor_id||':ITEM:'||"+offer+".account_catalog_item_id||':OFFER:'||"+offer+".id)";}
 public static String codeSql(String offer){return "coalesce(nullif(regexp_replace(upper(regexp_replace("+offer+".vendor_item_code,'[^A-Za-z0-9]','','g')),'^0+(?!$)',''),''),'ITEM:'||"+offer+".account_catalog_item_id)";}
 public static String vendorSql(String vendor){return "upper(regexp_replace(coalesce("+vendor+".vendor_code,"+vendor+".name),'[^A-Za-z0-9]','','g'))";}
 public static String validSql(String pack,String offer,String item,String vendor){return pack+".id="+offer+".packaging_version_id AND "+pack+".status='ACTIVE' AND "+pack+".global_product_id="+item+".global_product_id AND "+pack+".catalog_scope="+scopeSql(offer)+" AND "+pack+".vendor_key="+vendorSql(vendor)+" AND "+pack+".normalized_vendor_item_code="+codeSql(offer);}
 public static String preservedSql(String offer){return "(SELECT private.id FROM global_product_packaging_versions private JOIN account_catalog_items private_item ON private_item.tenant_id="+offer+".tenant_id AND private_item.id="+offer+".account_catalog_item_id JOIN vendors private_vendor ON private_vendor.tenant_id="+offer+".tenant_id AND private_vendor.id="+offer+".vendor_id WHERE "+validSql("private",offer,"private_item","private_vendor")+")";}
 public record Prior(UUID item,UUID offer,UUID version,LocalDate effectiveFrom){}
 /** Capture before ordinary offer/import edits, under the existing catalogue identity lock. */
 public static Map<UUID,Prior> capture(JdbcTemplate jdbc,UUID tenant,UUID vendor,List<UUID> items){
  if(items.isEmpty())return Map.of();
  String marks=String.join(",",Collections.nCopies(items.size(),"?"));
  String sql="WITH context AS (SELECT ?::uuid tenant,?::uuid vendor) SELECT a.id item_id,o.id offer_id,p.id version_id,o.effective_from FROM context ctx JOIN account_catalog_items a ON a.tenant_id=ctx.tenant JOIN LATERAL (SELECT vco.* FROM vendor_catalog_offers vco WHERE vco.tenant_id=a.tenant_id AND vco.account_catalog_item_id=a.id AND vco.vendor_id=ctx.vendor AND vco.effective_from<=current_date AND (vco.effective_to IS NULL OR vco.effective_to>=current_date) ORDER BY vco.is_default DESC,vco.effective_from DESC,vco.id LIMIT 1) o ON true JOIN vendors v ON v.tenant_id=o.tenant_id AND v.id=o.vendor_id JOIN global_product_packaging_versions p ON "+validSql("p","o","a","v")+" WHERE a.deleted_at IS NULL AND a.id IN ("+marks+")";
  var args=new ArrayList<Object>();args.add(tenant);args.add(vendor);args.addAll(items);var result=new LinkedHashMap<UUID,Prior>();
  for(var row:jdbc.queryForList(sql,args.toArray())){UUID item=(UUID)row.get("item_id");var date=row.get("effective_from");result.put(item,new Prior(item,(UUID)row.get("offer_id"),(UUID)row.get("version_id"),date instanceof java.sql.Date d?d.toLocalDate():(LocalDate)date));}return result;
 }
 /** Carry only exact identity and forward chronology into a new offer; never rewrites the source version. */
 public static void carry(JdbcTemplate jdbc,UUID tenant,UUID vendor,UUID target,Prior prior){
  if(prior==null)return;
  var rows=jdbc.queryForList("SELECT o.id,o.packaging_version_id,o.effective_from,p.id source_id FROM vendor_catalog_offers o JOIN account_catalog_items a ON a.tenant_id=o.tenant_id AND a.id=o.account_catalog_item_id JOIN vendors v ON v.tenant_id=o.tenant_id AND v.id=o.vendor_id JOIN global_product_packaging_versions p ON p.id=? AND p.status='ACTIVE' AND p.global_product_id=a.global_product_id AND p.vendor_key="+vendorSql("v")+" AND p.normalized_vendor_item_code="+codeSql("o")+" AND p.catalog_scope=? WHERE o.tenant_id=? AND o.vendor_id=? AND o.account_catalog_item_id=? AND o.id=? AND o.effective_from>=?::date FOR UPDATE OF o",prior.version(),scope(tenant,vendor,prior.item(),prior.offer()),tenant,vendor,prior.item(),target,prior.effectiveFrom());
  if(rows.isEmpty()||prior.offer().equals(target))return;
  if(jdbc.queryForObject("SELECT "+preservedSql("o")+" FROM vendor_catalog_offers o WHERE o.tenant_id=? AND o.id=?",UUID.class,tenant,target)!=null)return;
  UUID version=jdbc.queryForObject("INSERT INTO global_product_packaging_versions(global_product_id,vendor_key,catalog_scope,normalized_vendor_item_code,package_size,unit_of_measure,units_per_case,units_of_sale,effective_from) SELECT global_product_id,vendor_key,?,normalized_vendor_item_code,package_size,unit_of_measure,units_per_case,units_of_sale,?::date FROM global_product_packaging_versions WHERE id=? RETURNING id",UUID.class,scope(tenant,vendor,prior.item(),target),rows.getFirst().get("effective_from"),prior.version());
  if(jdbc.update("UPDATE vendor_catalog_offers SET packaging_version_id=? WHERE tenant_id=? AND vendor_id=? AND account_catalog_item_id=? AND id=? AND packaging_version_id IS NOT DISTINCT FROM ?::uuid",version,tenant,vendor,prior.item(),target,rows.getFirst().get("packaging_version_id"))!=1)throw new IllegalArgumentException("Vendor packaging changed. Refresh before saving.");
 }
 public static String identityCode(String code,UUID item){String normalized=code==null?"":code.replaceAll("[^A-Za-z0-9]","").toUpperCase(Locale.ROOT).replaceFirst("^0+(?!$)","");return normalized.isBlank()?"ITEM:"+item:normalized;}
 public static String scope(UUID tenant,UUID vendor,UUID item,UUID offer){return "ACCOUNT:"+tenant+":VENDOR:"+vendor+":ITEM:"+item+":OFFER:"+offer;}
}
