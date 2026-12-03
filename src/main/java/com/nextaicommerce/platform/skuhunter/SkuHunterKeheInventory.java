package com.nextaicommerce.platform.skuhunter;

import java.util.*;
import java.time.*;
import java.math.BigDecimal;
import org.springframework.jdbc.core.JdbcTemplate;

/** Accepted supplier availability only: no quantity ownership, publication or stock mutation. */
final class SkuHunterKeheInventory {
 record Stock(long quantity,Instant observedAt,ZoneId timezone,String timeBasis,Instant uploadedAt) {
  Stock(long quantity,Instant observedAt,ZoneId timezone){this(quantity,observedAt,timezone,"SUPPLIER_OBSERVED",null);}
  public String label(){return Long.toString(quantity);}
  public String description(){return "KEHE inventory · retail units · "+(timeBasis.equals("UPLOAD_RECEIPT")?"Uploaded at "+uploadedAt.atZone(timezone).format(java.time.format.DateTimeFormatter.ofPattern("MM/dd/uuuu h:mm a VV",Locale.US))+" · Supplier stock time not recorded":"Source as of "+observedAt.atZone(timezone).format(java.time.format.DateTimeFormatter.ofPattern("MM/dd/uuuu h:mm a VV",Locale.US)));}
 }
 static Map<UUID,Stock> read(JdbcTemplate jdbc,UUID tenant,UUID store,String market){return read(jdbc,tenant,store,market,null);}
 static Map<UUID,Stock> read(JdbcTemplate jdbc,UUID tenant,UUID store,String market,Set<UUID> candidates){if(candidates!=null&&candidates.isEmpty())return Map.of();String sql="""
  SELECT DISTINCT c.id candidate_id,source.id source_id,source.basis_verified,source.quantity_basis,
   source.business_timezone,snapshot.source_observed_at,snapshot.time_basis,snapshot.upload_received_at,stock.quantity,
   catalog_identifier_key('UPC',stock.upc)=catalog_identifier_key('UPC',c.upc) upc_matches
  FROM sku_hunter_candidates c
  JOIN account_catalog_items item ON item.tenant_id=c.tenant_id AND item.id=c.account_item_id AND item.deleted_at IS NULL
  JOIN global_catalog_products product ON product.id=item.global_product_id AND product.deleted_at IS NULL
  JOIN vendor_catalog_offers offer ON offer.tenant_id=item.tenant_id AND offer.account_catalog_item_id=item.id
   AND offer.effective_from<=current_date AND (offer.effective_to IS NULL OR offer.effective_to>=current_date)
   AND regexp_replace(upper(regexp_replace(offer.vendor_item_code,'[^A-Za-z0-9]','','g')),'^0+(?!$)','')=
    regexp_replace(upper(regexp_replace(regexp_replace(c.base_product_key,'^retail-',''),'[^A-Za-z0-9]','','g')),'^0+(?!$)','')
  JOIN vendors vendor ON vendor.tenant_id=offer.tenant_id AND vendor.id=offer.vendor_id AND vendor.status='ACTIVE'
   AND upper(regexp_replace(coalesce(vendor.vendor_code,vendor.name),'[^A-Za-z0-9]','','g'))='KEHE'
  JOIN supplier_inventory_sources source ON source.tenant_id=c.tenant_id AND source.vendor_id=vendor.id
   AND source.distribution_center=vendor.distribution_center
  LEFT JOIN LATERAL (SELECT s.*,imported.uploaded_at upload_received_at FROM supplier_inventory_snapshots s
   JOIN supplier_inventory_imports imported ON imported.tenant_id=s.tenant_id AND imported.id=s.import_id AND imported.state='ACCEPTED'
   WHERE s.tenant_id=source.tenant_id AND s.source_id=source.id
   ORDER BY s.source_business_date DESC,s.accepted_at DESC LIMIT 1) snapshot ON true
  LEFT JOIN supplier_inventory_rows stock ON stock.tenant_id=c.tenant_id AND stock.snapshot_id=snapshot.id
   AND stock.item_key=regexp_replace(upper(regexp_replace(offer.vendor_item_code,'[^A-Za-z0-9]','','g')),'^0+(?!$)','')
  WHERE c.tenant_id=? AND c.marketplace_connection_id=? %s
   AND EXISTS(SELECT 1 FROM supplier_inventory_configs config WHERE config.tenant_id=c.tenant_id
    AND config.marketplace_connection_id=c.marketplace_connection_id AND config.marketplace_id=? AND config.source_id=source.id)
   AND EXISTS(SELECT 1 FROM global_product_identifiers identifier WHERE identifier.global_product_id=product.id
    AND identifier.identity_key=catalog_identifier_key('UPC',c.upc))
  ORDER BY c.id LIMIT 4001
  """.formatted(candidates==null?"":"AND c.id=ANY(?::uuid[])");return resolve(candidates==null?jdbc.queryForList(sql,tenant,store,market):jdbc.queryForList(sql,tenant,store,candidates.toArray(UUID[]::new),market));}
 static Map<UUID,Stock> resolve(List<Map<String,Object>> rows){
  if(rows.size()>4000)throw new IllegalArgumentException("Narrow the supplier inventory candidate set.");
  var sources=new HashMap<UUID,Set<UUID>>();var values=new HashMap<UUID,Set<Stock>>();var invalid=new HashSet<UUID>();
  for(var row:rows){UUID id=(UUID)row.get("candidate_id");sources.computeIfAbsent(id,k->new HashSet<>()).add((UUID)row.get("source_id"));
   try{
    if(!Boolean.TRUE.equals(row.get("basis_verified"))||!Set.of("EACH","Retail eaches").contains(Objects.toString(row.get("quantity_basis"),""))||!Boolean.TRUE.equals(row.get("upc_matches")))throw new IllegalArgumentException();
    long quantity=new BigDecimal(Objects.toString(row.get("quantity"),"")).longValueExact();if(quantity<0)throw new IllegalArgumentException();
    Object time=row.get("source_observed_at");Instant at=time instanceof java.sql.Timestamp t?t.toInstant():time instanceof OffsetDateTime t?t.toInstant():(Instant)time;
    String basis=Objects.toString(row.get("time_basis"),"SUPPLIER_OBSERVED");Object uploaded=row.get("upload_received_at");Instant receipt=uploaded instanceof java.sql.Timestamp t?t.toInstant():uploaded instanceof OffsetDateTime t?t.toInstant():uploaded instanceof Instant t?t:null;
    if(basis.equals("SUPPLIER_OBSERVED")?at==null:!basis.equals("UPLOAD_RECEIPT")||receipt==null)throw new IllegalArgumentException();var value=new Stock(quantity,basis.equals("SUPPLIER_OBSERVED")?at:null,ZoneId.of(Objects.toString(row.get("business_timezone"),"")),basis,receipt);
    values.computeIfAbsent(id,k->new HashSet<>()).add(value);
   }catch(IllegalArgumentException|ArithmeticException|DateTimeException|ClassCastException e){invalid.add(id);}
  }
  var result=new HashMap<UUID,Stock>();values.forEach((id,stock)->{if(!invalid.contains(id)&&sources.get(id).size()==1&&stock.size()==1)result.put(id,stock.iterator().next());});return Map.copyOf(result);
 }
 private SkuHunterKeheInventory(){}
}
