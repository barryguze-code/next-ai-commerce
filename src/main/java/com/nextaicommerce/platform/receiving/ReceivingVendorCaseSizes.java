package com.nextaicommerce.platform.receiving;

import java.util.*;
import java.math.BigDecimal;
import com.nextaicommerce.platform.catalog.CatalogIdentity;
import com.nextaicommerce.platform.catalog.VendorPackagingOverrides;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Saves only the selected account/vendor offer's immutable packaging version. */
@Service
public class ReceivingVendorCaseSizes {
 private final JdbcTemplate jdbc;
 private final ReceivingWarehouses warehouses;
 public ReceivingVendorCaseSizes(JdbcTemplate jdbc,ReceivingWarehouses warehouses){this.jdbc=jdbc;this.warehouses=warehouses;}
 public record Command(UUID requestId,UUID itemId,UUID vendorId,int unitsPerCase,UUID expectedOfferId,UUID expectedPackagingVersionId,BigDecimal expectedCaseSize){}
 public record Result(UUID itemId,UUID vendorId,UUID offerId,UUID caseSourcePackagingVersionId,BigDecimal unitsPerCase){}
 public static class Conflict extends IllegalArgumentException{private final Result current;public Conflict(Result current){super("The vendor case size changed. Review the current value before saving again.");this.current=current;}public Result current(){return current;}}
 @Transactional public Result save(UUID tenant,String actor,Command command){
  if(command==null||command.requestId()==null||command.itemId()==null||command.vendorId()==null||command.expectedOfferId()==null||command.unitsPerCase()<1||command.unitsPerCase()>100000)throw new IllegalArgumentException("Choose a vendor product and a whole case size from 1 to 100000.");
  warehouses.scope(tenant);jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?::text,0))",rs->{},tenant);CatalogIdentity.lock(jdbc);
  String fingerprint=ManualPackingLists.hash(actor+"|"+command);
  var previous=jdbc.queryForList("SELECT operation,target_id,fingerprint FROM receiving_commands WHERE tenant_id=? AND request_id=?",tenant,command.requestId());
  var row=current(tenant,command.itemId(),command.vendorId());Result current=result(command,row);
  if(!previous.isEmpty()){
   var old=previous.getFirst();if(!"VENDOR_CASE_SIZE".equals(old.get("operation"))||!fingerprint.equals(old.get("fingerprint")))throw new IllegalArgumentException("This request was already used for another change.");return current;
  }
  if(!Objects.equals(command.expectedOfferId(),current.offerId())||!Objects.equals(command.expectedPackagingVersionId(),current.caseSourcePackagingVersionId())||!ManualPackingLists.sameDecimal(command.expectedCaseSize(),current.unitsPerCase()))throw new Conflict(current);
  if(current.unitsPerCase()!=null&&current.unitsPerCase().compareTo(BigDecimal.valueOf(command.unitsPerCase()))==0){record(tenant,actor,command,fingerprint,current);return current;}
  String scope=VendorPackagingOverrides.scope(tenant,command.vendorId(),command.itemId(),current.offerId());
  jdbc.update("UPDATE global_product_packaging_versions SET status='SUPERSEDED',effective_to=greatest(effective_from,current_date),updated_at=now() WHERE id=? AND catalog_scope=? AND global_product_id=? AND status='ACTIVE'",current.caseSourcePackagingVersionId(),scope,row.get("global_product_id"));
  UUID version=jdbc.queryForObject("INSERT INTO global_product_packaging_versions(global_product_id,vendor_key,catalog_scope,normalized_vendor_item_code,package_size,unit_of_measure,units_per_case,units_of_sale,effective_from) VALUES (?,?,?,?,?,?,?, ?,current_date) RETURNING id",UUID.class,row.get("global_product_id"),row.get("vendor_key"),scope,row.get("normalized_code"),row.get("package_size"),row.get("unit_of_measure")==null?"EA":row.get("unit_of_measure"),command.unitsPerCase(),row.get("units_of_sale"));
  if(jdbc.update("UPDATE vendor_catalog_offers SET packaging_version_id=?,updated_at=now() WHERE tenant_id=? AND vendor_id=? AND account_catalog_item_id=? AND id=? AND packaging_version_id IS NOT DISTINCT FROM ?::uuid",version,tenant,command.vendorId(),command.itemId(),current.offerId(),current.caseSourcePackagingVersionId())!=1)throw new Conflict(current);
  Result saved=new Result(command.itemId(),command.vendorId(),current.offerId(),version,BigDecimal.valueOf(command.unitsPerCase()));record(tenant,actor,command,fingerprint,saved);return saved;
 }
 private void record(UUID tenant,String actor,Command command,String fingerprint,Result saved){
  jdbc.update("INSERT INTO receiving_commands(tenant_id,request_id,operation,target_id,fingerprint) VALUES (?,?,'VENDOR_CASE_SIZE',?,?)",tenant,command.requestId(),saved.caseSourcePackagingVersionId()==null?saved.offerId():saved.caseSourcePackagingVersionId(),fingerprint);
  if(jdbc.update("INSERT INTO audit_events(tenant_id,actor_user_id,action,target_type,target_id,details) SELECT ?,id,'VENDOR_CASE_SIZE_UPDATED','vendor_catalog_offer',?,jsonb_build_object('requestId',?::text,'oldPackagingVersionId',?::text,'newPackagingVersionId',?::text,'oldUnitsPerCase',?::numeric,'newUnitsPerCase',?::numeric) FROM app_users WHERE lower(email)=lower(?)",tenant,saved.offerId().toString(),command.requestId().toString(),Objects.toString(command.expectedPackagingVersionId(),null),Objects.toString(saved.caseSourcePackagingVersionId(),null),command.expectedCaseSize(),saved.unitsPerCase(),actor)!=1)throw new IllegalArgumentException("The operator identity could not be recorded. Nothing was saved.");
 }
 Map<String,Object> current(UUID tenant,UUID item,UUID vendor){
  var rows=jdbc.queryForList("SELECT o.id offer_id,o.packaging_version_id, p.units_per_case, a.global_product_id,"+VendorPackagingOverrides.vendorSql("v")+" vendor_key,"+VendorPackagingOverrides.codeSql("o")+" normalized_code,p.package_size,p.unit_of_measure,coalesce(p.units_of_sale,o.units_of_sale) units_of_sale FROM account_catalog_items a JOIN vendors v ON v.tenant_id=a.tenant_id AND v.id=? AND v.status='ACTIVE' JOIN vendor_catalog_offers o ON o.tenant_id=a.tenant_id AND o.account_catalog_item_id=a.id AND o.vendor_id=v.id AND o.id=(SELECT offer.id FROM vendor_catalog_offers offer WHERE offer.tenant_id=a.tenant_id AND offer.account_catalog_item_id=a.id AND offer.vendor_id=v.id AND offer.effective_from<=current_date AND (offer.effective_to IS NULL OR offer.effective_to>current_date) ORDER BY offer.is_default DESC,offer.effective_from DESC,offer.id LIMIT 1) LEFT JOIN global_product_packaging_versions p ON p.id=o.packaging_version_id AND p.global_product_id=a.global_product_id AND p.status='ACTIVE' AND p.vendor_key="+VendorPackagingOverrides.vendorSql("v")+" AND p.normalized_vendor_item_code="+VendorPackagingOverrides.codeSql("o")+" AND (p.catalog_scope=catalog_vendor_scope(o.tenant_id,v.distribution_center) OR ("+VendorPackagingOverrides.validSql("p","o","a","v")+")) WHERE a.tenant_id=? AND a.id=? AND a.status='ACTIVE' AND a.deleted_at IS NULL FOR UPDATE OF o",vendor,tenant,item);
  if(rows.size()!=1)throw new IllegalArgumentException("Choose an active product with current buying terms for this vendor.");var row=rows.getFirst();if(row.get("packaging_version_id")!=null&&row.get("units_per_case")==null)throw new IllegalArgumentException("The current vendor packaging needs review before editing its case size.");return row;
 }
 static Result result(Command command,Map<String,Object> row){return new Result(command.itemId(),command.vendorId(),(UUID)row.get("offer_id"),(UUID)row.get("packaging_version_id"),(BigDecimal)row.get("units_per_case"));}
}
