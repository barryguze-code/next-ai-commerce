package com.nextaicommerce.platform.profit;

import com.nextaicommerce.platform.orders.PackingPackageNames;
import java.math.*;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Read-only package-rate planning, not physical packout verification or a carrier quote. */
@Repository
public class FbmPackagingEstimates {
 private final JdbcTemplate jdbc;private final PackingPackageNames names;private final ProfitCostRepository costs;
 public FbmPackagingEstimates(JdbcTemplate jdbc,PackingPackageNames names,ProfitCostRepository costs){this.jdbc=jdbc;this.names=names;this.costs=costs;}
 public record Estimate(List<ProfitRepository.PackageCost> packages,String source){}
 record Product(BigDecimal eaches,BigDecimal caseUnits,BigDecimal length,BigDecimal width,BigDecimal height,String dimensionUnit,BigDecimal caseWeight,String weightUnit,String storage){}
 @Transactional(readOnly=true)
 public Map<String,Estimate> forSkus(UUID tenant,UUID store,Collection<String> keys,LocalDate date){
  if(keys.isEmpty())return Map.of();
  jdbc.queryForObject("SELECT set_config('app.tenant_id',?,true)",String.class,tenant.toString());
  var choices=names.choices(tenant,costs.rates(tenant),date);
  if(choices.stream().noneMatch(FbmPackagingEstimates::rated))return Map.of();
  var rows=new NamedParameterJdbcTemplate(jdbc).queryForList("""
   SELECT l.seller_sku,part.quantity,g.units_per_case,g.length,g.width,g.height,g.dimension_unit,g.net_weight,g.weight_unit,
    coalesce(storage.value,'UNKNOWN') storage
   FROM amazon_listings l LEFT JOIN marketplace_sku_mappings m ON m.tenant_id=l.tenant_id
    AND m.marketplace_connection_id=l.marketplace_connection_id AND m.marketplace_sku=l.seller_sku
    AND m.status='ACTIVE' AND m.shopify_variant_id IS NULL
   LEFT JOIN LATERAL (
    SELECT x.account_catalog_item_id item,x.quantity FROM marketplace_sku_mapping_components x
     WHERE x.tenant_id=m.tenant_id AND x.marketplace_sku_mapping_id=m.id
    UNION ALL SELECT m.account_catalog_item_id,m.quantity_per_marketplace_unit
     WHERE m.account_catalog_item_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM marketplace_sku_mapping_components x WHERE x.tenant_id=m.tenant_id AND x.marketplace_sku_mapping_id=m.id)
   ) part ON true
   LEFT JOIN account_catalog_items i ON i.tenant_id=l.tenant_id AND i.id=part.item AND i.status='ACTIVE'
   LEFT JOIN global_catalog_products g ON g.id=i.global_product_id
   LEFT JOIN LATERAL (SELECT f.value FROM catalog_product_facts f WHERE f.global_product_id=g.id
    AND f.field_key='STORAGE' AND f.identity_verified ORDER BY f.checked_date DESC,f.created_at DESC,f.id DESC LIMIT 1) storage ON true
   WHERE l.tenant_id=:tenant AND l.marketplace_connection_id=:store AND l.seller_sku IN (:keys)
    AND upper(coalesce(l.fulfillment_channel,'')) IN ('MFN','DEFAULT','FBM')
   """,Map.of("tenant",tenant,"store",store,"keys",keys));
  var storage=new HashMap<String,String>();
  for(var r:jdbc.queryForList("SELECT packing_package_display(tenant_id,name) name,temperature_class FROM shipping_package_profiles WHERE tenant_id=? AND status='ACTIVE'",tenant)){
   String name=Objects.toString(r.get("name"),""),value=Objects.toString(r.get("temperature_class"),"UNKNOWN");
   storage.merge(name,value,(a,b)->a.equals(b)?a:"UNKNOWN");
  }
  var grouped=new LinkedHashMap<String,List<Product>>();
  for(var r:rows)grouped.computeIfAbsent(r.get("seller_sku").toString(),k->new ArrayList<>()).add(new Product(number(r,"quantity"),number(r,"units_per_case"),number(r,"length"),number(r,"width"),number(r,"height"),Objects.toString(r.get("dimension_unit"),""),number(r,"net_weight"),Objects.toString(r.get("weight_unit"),""),Objects.toString(r.get("storage"),"UNKNOWN")));
  var result=new HashMap<String,Estimate>();grouped.forEach((sku,products)->{var estimate=estimate(products,choices,storage);if(estimate!=null)result.put(sku,estimate);});return Map.copyOf(result);
 }
 private static BigDecimal number(Map<String,Object> row,String key){return row.get(key) instanceof Number n?new BigDecimal(n.toString()):null;}
 private static boolean positive(BigDecimal n){return n!=null&&n.signum()>0;}
 private static boolean rated(PackingPackageNames.Choice c){return "USD".equals(c.currency())&&c.cost()!=null&&c.cost().signum()>=0&&c.cost().scale()<=2&&c.cost().compareTo(new BigDecimal("100000"))<=0;}
 static BigDecimal inches(BigDecimal value,String unit){if(!positive(value))return null;return switch(unit.toLowerCase(Locale.ROOT)){case "in","inch","inches"->value;case "cm","centimeter","centimeters"->value.divide(new BigDecimal("2.54"),12,RoundingMode.HALF_UP);default->null;};}
 static BigDecimal pounds(BigDecimal value,String unit){if(!positive(value))return null;return switch(unit.toLowerCase(Locale.ROOT)){case "lb"->value;case "oz"->value.divide(new BigDecimal("16"),12,RoundingMode.HALF_UP);case "g"->value.divide(new BigDecimal("453.59237"),12,RoundingMode.HALF_UP);case "kg"->value.multiply(new BigDecimal("2.20462262185"));default->null;};}
 private static BigDecimal volume(BigDecimal l,BigDecimal w,BigDecimal h,String unit){var x=inches(l,unit);var y=inches(w,unit);var z=inches(h,unit);return x==null||y==null||z==null?null:x.multiply(y).multiply(z);}
 private static BigDecimal volume(PackingPackageNames.Choice c){var d=c.dimensions();return d==null?null:volume(d.length(),d.width(),d.height(),d.unit());}
 static Estimate estimate(List<Product> products,List<PackingPackageNames.Choice> choices,Map<String,String> storage){
  // Ambiguous duplicate account names must not become a confirmable package selection.
  var counts=new HashMap<String,Integer>();choices.forEach(c->counts.merge(c.name(),1,Integer::sum));
  var rated=choices.stream().filter(FbmPackagingEstimates::rated).filter(c->counts.get(c.name())==1).toList();if(rated.isEmpty())return null;
  BigDecimal contents=BigDecimal.ZERO,weight=BigDecimal.ZERO;boolean dimensionsKnown=!products.isEmpty(),weightKnown=!products.isEmpty();var storageValues=new TreeSet<String>();
  for(var p:products){
   boolean basis=positive(p.eaches())&&positive(p.caseUnits());var v=volume(p.length(),p.width(),p.height(),p.dimensionUnit());var w=pounds(p.caseWeight(),p.weightUnit());
   if(!basis||v==null)dimensionsKnown=false;else contents=contents.add(v.multiply(p.eaches()).divide(p.caseUnits(),12,RoundingMode.HALF_UP));
   if(!basis||w==null)weightKnown=false;else weight=weight.add(w.multiply(p.eaches()).divide(p.caseUnits(),12,RoundingMode.HALF_UP));
   storageValues.add(Set.of("AMBIENT","REFRIGERATED","FROZEN").contains(p.storage())?p.storage():"UNKNOWN");
  }
  String storageBasis=storageValues.size()==1?storageValues.first():storageValues.isEmpty()?"UNKNOWN":"MIXED";
  final String requiredCold=Set.of("FROZEN","REFRIGERATED","MIXED").contains(storageBasis)?storageBasis:"";final BigDecimal required=contents.multiply(new BigDecimal("1.25"));
  var ordered=rated.stream().filter(c->requiredCold.isEmpty()||requiredCold.equals(storage.get(c.name())))
   .filter(c->volume(c)!=null&&volume(c).compareTo(required)>=0)
   .sorted(Comparator.comparing((PackingPackageNames.Choice c)->volume(c)).thenComparing(PackingPackageNames.Choice::cost,Comparator.reverseOrder()).thenComparing(PackingPackageNames.Choice::name)).toList();
  boolean volumetric=dimensionsKnown&&contents.signum()>0&&!ordered.isEmpty();
  int parcelCount=1;
  var selected=volumetric?ordered.getFirst():rated.stream().sorted(Comparator.comparing(PackingPackageNames.Choice::cost).reversed().thenComparing(PackingPackageNames.Choice::name)).findFirst().orElseThrow();
  if(!volumetric&&dimensionsKnown&&contents.signum()>0){
   var measured=rated.stream().filter(c->requiredCold.isEmpty()||requiredCold.equals(storage.get(c.name())))
    .filter(c->volume(c)!=null).sorted(Comparator.comparing((PackingPackageNames.Choice c)->volume(c)).reversed().thenComparing(PackingPackageNames.Choice::cost,Comparator.reverseOrder()).thenComparing(PackingPackageNames.Choice::name)).toList();
   if(!measured.isEmpty()&&required.compareTo(volume(measured.getFirst()))>0){
    selected=measured.getFirst();var count=required.divide(volume(selected),0,RoundingMode.CEILING);
    if(count.compareTo(BigDecimal.valueOf(50))>0)return null; // Existing package-count safety boundary, never truncate known volume.
    parcelCount=count.intValueExact();
   }
  }
  String basis=parcelCount>1?"master-case volume / units per case × mapped eaches + 25% space; "+parcelCount+" parcels at largest suitable volume":volumetric?"master-case volume / units per case × mapped eaches + 25% space; smallest covering volume":"highest rated account-package allowance; "+(!dimensionsKnown?"product/case measurements incomplete":"no package clears volume/storage heuristic");
  String measuredWeight=weightKnown?" Contents weight "+weight.setScale(2,RoundingMode.HALF_UP).toPlainString()+" lb (case weight / units × eaches).":" Contents weight unknown.";
  String source="Estimated · "+selected.name()+" · "+basis+". Current USD account rate"+(selected.effectiveFrom()==null?"":" effective "+selected.effectiveFrom())+"."+measuredWeight+("UNKNOWN".equals(storageBasis)?" Storage unknown.":" Storage facts: "+storageBasis+".")+" Fit, parcel count, storage/coolant and gross weight unverified; not a carrier quote or cost ceiling. Save & Close confirms costs only.";
  return new Estimate(List.copyOf(Collections.nCopies(parcelCount,new ProfitRepository.PackageCost(selected.name(),selected.cost()))),source);
 }
}
