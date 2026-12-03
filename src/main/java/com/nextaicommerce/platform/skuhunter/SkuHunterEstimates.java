package com.nextaicommerce.platform.skuhunter;
import java.math.*;import java.time.*;import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.stereotype.Repository;
import com.nextaicommerce.platform.orders.PackingPackageNames;import com.nextaicommerce.platform.profit.ProfitCostRepository;
import tools.jackson.databind.ObjectMapper;
/** Page-batched, read-only candidate estimates. No live listing key, sync or pricing publication. */
@Repository
public class SkuHunterEstimates {
 public record Row(SkuHunterEligibility.Item item,String category,String baseKey,String image,
                   String packageLabel,String packageBasis,SkuHunterEstimate.Result estimate,
                   BigDecimal buybox,Instant buyboxAt,BigDecimal markup,List<String> sources,Forecast forecast,PackagePlanning planning,boolean knownGlutenFreeLabel){
  public Row(SkuHunterEligibility.Item i,String c,String b,String image,String label,String basis,SkuHunterEstimate.Result e,BigDecimal box,Instant at,BigDecimal markup,List<String> sources,Forecast forecast,PackagePlanning planning){this(i,c,b,image,label,basis,e,box,at,markup,sources,forecast,planning,false);}
  public Row(SkuHunterEligibility.Item i,String c,String b,String image,String label,String basis,SkuHunterEstimate.Result e,BigDecimal box,Instant at,BigDecimal markup,List<String> sources,Forecast forecast){this(i,c,b,image,label,basis,e,box,at,markup,sources,forecast,null);}
  public Row(SkuHunterEligibility.Item item,String category,String baseKey,String image,String packageLabel,String packageBasis,SkuHunterEstimate.Result estimate,BigDecimal buybox,Instant buyboxAt,BigDecimal markup,List<String> sources){this(item,category,baseKey,image,packageLabel,packageBasis,estimate,buybox,buyboxAt,markup,sources,null);}
  public String imageDescription(){return sources.stream().filter(v->v.startsWith("Product image: ")).map(v->v.substring(15)).findFirst().orElse(image!=null&&image.startsWith("/app/catalog/")?"Owner account reference · main-image match needs review":"Product reference photo");}
  public SkuHunterEligibility.Candidate candidate(){return item.candidate();}
  public SkuHunterEligibility.Verdict eligibility(){return item.eligibility();}
 }
 public record PackagePlanning(String label,BigDecimal rate,String currency,LocalDate effective,String warning,SkuHunterEstimate.Result estimate,boolean extrasAssumed){}
 public record Forecast(String packageLabel,BigDecimal shipping,String currency,LocalDate asOf,LocalDate rateEffective,String confidence,String assumptions,String source,SkuHunterEstimate.Result estimate){}
 public record EstimateView(SkuHunterEligibility.Item item,SkuHunterEstimate.Result estimate,BigDecimal markup,List<String> sources,boolean partial,List<String> warnings,boolean currentRatePlanning,boolean extrasAssumed){public EstimateView(SkuHunterEligibility.Item i,SkuHunterEstimate.Result e,BigDecimal m,List<String>s,boolean p,List<String>w){this(i,e,m,s,p,w,false,p);}}
 public static final String OWNER_OTHER_COST_SOURCE="Other cost: USD1 per sold FBM SKU · owner planning assumption2026-12-02";
 public static boolean ownerOtherCostPlanning(Row row){return row!=null&&row.sources().contains(OWNER_OTHER_COST_SOURCE);}
 public static EstimateView view(Row row){
  var f=row.forecast();var sources=new ArrayList<>(row.sources());
  if(ownerOtherCostPlanning(row)&&(f!=null||row.planning()!=null)){
   var p=row.planning();if(f!=null)sources.add("Owner planning forecast · "+f.packageLabel()+" · "+f.shipping()+" USD · rate effective "+f.rateEffective()+" · "+f.source());else sources.add("Current account package planning rate · "+p.label()+" · "+p.rate()+" USD · effective "+p.effective());
   return new EstimateView(row.item(),f!=null?f.estimate():p.estimate(),row.markup(),List.copyOf(sources),true,List.of("Planning assumption: shipping includes packaging and coolant; Other cost adds $1 per SKU.","Package fit, gross weight and cold-chain suitability remain unverified. This does not change listing eligibility."),f==null,false);
  }
  if(f!=null){sources.add("SKU Hunter forecast: "+f.packageLabel()+" · "+f.shipping()+" "+f.currency()+" · rate effective "+f.rateEffective()+" · forecast "+f.asOf()+" · "+f.source());return new EstimateView(row.item(),f.estimate(),row.markup(),List.copyOf(sources),true,List.of("Forecast profit · before unconfirmed packing costs",f.assumptions(),"Actual packing, insulation, coolant and surcharges are unknown; additional costs reduce profit.","Weight, fit and cold-chain packout are unverified. This forecast does not change listing eligibility."));}
  if(row.planning()!=null){var p=row.planning();sources.add("Current account package planning rate · "+p.label()+" · "+p.rate()+" "+p.currency()+" · effective "+p.effective());return new EstimateView(row.item(),p.estimate(),row.markup(),List.copyOf(sources),true,List.of(p.warning(),p.extrasAssumed()?"Actual packing, insulation, coolant and surcharges are unknown; the explicit zero additional-cost planning assumption excludes them. Additional costs reduce profit. This does not verify fit, cold-chain packout or Amazon eligibility.":"Recorded extra costs are included once. Any additional unconfirmed packing, insulation, coolant and surcharges reduce profit; fit, cold-chain packout and Amazon eligibility remain unverified."),true,p.extrasAssumed());}
  return new EstimateView(row.item(),row.estimate(),row.markup(),row.sources(),false,List.of());
 }
 public record Group(SkuHunterRepository.Batch batch,String key,String label,List<Row> items,int found){}
 static SkuHunterEstimate.Result heldPackageEstimate(BigDecimal unit,int pack){return new SkuHunterEstimate.Result(unit==null?null:unit.multiply(BigDecimal.valueOf(pack)),null,null,null,null,null,null,null,List.of("Split-parcel or validated cold shipping cost needed"));}
 static SkuHunterEstimate.Result currentRatePlanning(BigDecimal unit,Integer pack,BigDecimal shipping,BigDecimal extras,BigDecimal markup,String feePolicy,BigDecimal rate,boolean cold){return SkuHunterEstimate.planningScenario(new SkuHunterEstimate.Inputs(unit,pack,shipping,extras==null?BigDecimal.ZERO:extras,markup,feePolicy,rate,false,false,cold,false));}
 private final JdbcTemplate jdbc;private final PackingPackageNames names;private final ProfitCostRepository costs;private final ObjectMapper json;
 public SkuHunterEstimates(JdbcTemplate jdbc,PackingPackageNames names,ProfitCostRepository costs,ObjectMapper json){this.jdbc=jdbc;this.names=names;this.costs=costs;this.json=json;}
 public List<Group> groups(UUID tenant,UUID store,List<SkuHunterRepository.Batch> batches){return groups(tenant,store,batches,true);}
 public List<Group> groups(UUID tenant,UUID store,List<SkuHunterRepository.Batch> batches,boolean savedImageDetails){
  var facts=jdbc.queryForList("""
   SELECT c.id,c.category,c.base_product_key,coalesce(CASE WHEN uploaded.account_catalog_item_id IS NOT NULL THEN '/app/catalog/products/'||c.account_item_id||'/image' END,nullif(btrim(c.image_url),'')) image_url,k.*,p.markup_rate,p.source_reference policy_source,p.approved_at,
   EXISTS(SELECT 1 FROM catalog_product_facts dietary JOIN account_catalog_items mapped ON mapped.global_product_id=dietary.global_product_id AND mapped.tenant_id=c.tenant_id AND mapped.id=c.account_item_id
     WHERE dietary.id=(SELECT latest.id FROM catalog_product_facts latest WHERE latest.global_product_id=mapped.global_product_id AND latest.field_key='DIETARY' ORDER BY latest.checked_date DESC,latest.created_at DESC,latest.id DESC LIMIT 1)
       AND dietary.source_kind='OFFICIAL_BRAND' AND dietary.identity_verified AND dietary.claim_status='DRAFT'
       AND lower(regexp_replace(dietary.value,'[^A-Za-z]','','g'))='glutenfree'
       AND EXISTS(SELECT 1 FROM global_product_identifiers identifier WHERE identifier.global_product_id=mapped.global_product_id AND identifier.identity_key=catalog_identifier_key('UPC',c.upc))) known_gluten_free_label
   FROM sku_hunter_candidates c JOIN sku_hunter_batches b ON b.tenant_id=c.tenant_id AND b.marketplace_connection_id=c.marketplace_connection_id AND b.id=c.batch_id AND b.superseded_by IS NULL LEFT JOIN sku_hunter_candidate_costs k
    ON k.tenant_id=c.tenant_id AND k.marketplace_connection_id=c.marketplace_connection_id AND k.candidate_id=c.id
   LEFT JOIN account_catalog_product_images uploaded ON uploaded.tenant_id=c.tenant_id AND uploaded.account_catalog_item_id=c.account_item_id
   LEFT JOIN sku_hunter_estimate_policies p ON p.tenant_id=c.tenant_id AND p.marketplace_connection_id=c.marketplace_connection_id AND p.batch_id=c.batch_id
   WHERE c.tenant_id=? AND c.marketplace_connection_id=? ORDER BY c.batch_id,c.sort_order,c.id LIMIT 2001
   """,tenant,store);
  if(facts.size()>2000)throw new IllegalArgumentException("Narrow the candidate estimate set");
  var savedImages=savedImageDetails?SkuHunterImages.load(jdbc,json,tenant,store):Map.<UUID,SkuHunterImages.Reference>of();
  var byId=new HashMap<UUID,Map<String,Object>>();for(var f:facts)byId.put((UUID)f.get("id"),f);
  var choices=facts.stream().anyMatch(f->f.get("package_names")!=null&&!f.get("package_names").toString().equals("[]"))?names.choices(tenant,costs.rates(tenant),LocalDate.now(ZoneId.of("America/Los_Angeles"))):List.<PackingPackageNames.Choice>of();
  var output=new ArrayList<Group>();
  for(var batch:batches){
   var categories=new LinkedHashMap<String,List<Row>>();
   for(var item:batch.items()){
    var f=byId.getOrDefault(item.candidate().id(),Map.of());String category=text(f,"category","Review");
    var sources=new ArrayList<String>();for(String field:List.of("unit_source","quote_source","extras_source","fee_source","policy_source","buybox_source","packout_source")){String v=text(f,field,"");if(!v.isBlank())sources.add(v);}
    Instant unitAt=instant(f.get("unit_checked_at"));if(unitAt!=null)sources.add("Product cost checked "+unitAt);
    BigDecimal shipping=null;String packageLabel="MEASURE",basis=text(f,"package_basis","UNKNOWN");
    BigDecimal quote=decimal(f,"shipping_quote");
    if(quote!=null&&"USD".equals(f.get("quote_currency"))&&f.get("quote_checked_at")!=null){shipping=quote;packageLabel="Quoted package";sources.add("Carrier quote as of "+instant(f.get("quote_checked_at")));}
    else if(f.get("package_names")!=null){
     var packNames=json.readTree(f.get("package_names").toString());var display=new ArrayList<String>();boolean complete=packNames.isArray()&&packNames.size()>0;BigDecimal total=BigDecimal.ZERO;
     if(packNames.isArray())for(var name:packNames){if(!name.isString()){complete=false;continue;}String wanted=name.asText();var matches=choices.stream().filter(c->c.name().equals(wanted)&&"USD".equals(c.currency())).toList();if(matches.size()!=1||matches.getFirst().cost()==null){complete=false;continue;}var choice=matches.getFirst();display.add(choice.name());total=total.add(choice.cost());sources.add(choice.name()+" · account planning rate "+choice.cost()+" USD, effective "+choice.effectiveFrom()+" (not a carrier quote)");}
     if(complete){shipping=total;packageLabel=String.join(" + ",display);}
    }
    String suggestedPackage=packageLabel;
    boolean cold=Boolean.TRUE.equals(f.get("cold_chain")),validated=Boolean.TRUE.equals(f.get("cold_chain_validated"));
    boolean fit=Boolean.TRUE.equals(f.get("fit_verified"))&&!basis.equals("UNKNOWN")&&f.get("packout_checked_at")!=null;
    if(cold&&!validated)packageLabel="Validated cold packout needed";
    else if(!fit||decimal(f,"packed_weight_oz")==null)packageLabel="MEASURE";
    BigDecimal unit="USD".equals(f.get("unit_currency"))&&unitAt!=null?decimal(f,"unit_cost"):null;
    BigDecimal markup=decimal(f,"markup_rate");String feePolicy=text(f,"fee_policy","UNKNOWN");
    var estimate=SkuHunterEstimate.calculate(new SkuHunterEstimate.Inputs(unit,item.candidate().pack(),shipping,decimal(f,"extras"),markup,feePolicy,decimal(f,"referral_rate"),decimal(f,"packed_weight_oz")!=null,fit,cold,validated));
    BigDecimal buybox=null;Instant buyboxAt=instant(f.get("buybox_at"));
    if("USD".equals(f.get("buybox_currency"))&&Objects.equals(item.candidate().asin(),f.get("buybox_asin"))&&Objects.equals(item.candidate().pack(),f.get("buybox_pack"))&&buyboxAt!=null)buybox=decimal(f,"buybox");
    Forecast forecast=null;
    if(decimal(f,"forecast_price")!=null&&"PLANNING_FIT".equals(basis)&&"USD".equals(f.get("forecast_currency"))){
     var labels=new ArrayList<String>();for(var name:json.readTree(f.get("package_names").toString()))labels.add(name.asText());String label=String.join(" + ",labels);
     var forward=SkuHunterEstimate.forecastAtPrice(new SkuHunterEstimate.Inputs(unit,item.candidate().pack(),decimal(f,"forecast_shipping"),decimal(f,"forecast_extras"),markup,feePolicy,decimal(f,"referral_rate"),false,false,cold,false),decimal(f,"forecast_price"));
     String assumptions=text(f,"forecast_assumptions","");BigDecimal currentTotal=BigDecimal.ZERO;boolean sameRate=true;
     for(String name:labels){var current=choices.stream().filter(c->c.name().equals(name)&&"USD".equals(c.currency())&&c.cost()!=null).toList();if(current.size()!=1)sameRate=false;else currentTotal=currentTotal.add(current.getFirst().cost());}
     if(!sameRate||currentTotal.compareTo(decimal(f,"forecast_shipping"))!=0)assumptions+=" Current account rate differs or is unavailable; this forecast retains the producer's dated rate snapshot.";
     forecast=new Forecast(label,decimal(f,"forecast_shipping"),"USD",date(f.get("forecast_asof")),date(f.get("forecast_rate_effective")),text(f,"forecast_confidence","LOW"),assumptions,text(f,"forecast_source",""),forward);
    }
    PackagePlanning planning=null;if(forecast==null&&basis.equals("PLANNING_FIT")&&quote==null&&shipping!=null){String label=suggestedPackage;var effective=choices.stream().filter(c->label.equals(c.name())).map(PackingPackageNames.Choice::effectiveFrom).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);planning=new PackagePlanning(label,shipping,"USD",effective,"Current account planning rate; producer package suggestion. Weight/fit and storage-specific packout are unverified. Planning profit is before unconfirmed packing costs.",currentRatePlanning(unit,item.candidate().pack(),shipping,decimal(f,"extras"),markup,feePolicy,decimal(f,"referral_rate"),cold),decimal(f,"extras")==null);}
    if(forecast==null&&planning==null&&basis.equals("UNKNOWN")&&quote==null&&shipping!=null){
     var held=heldPackageEstimate(unit,item.candidate().pack());
     planning=new PackagePlanning(suggestedPackage,shipping,"USD",null,"Cost-class placeholder only; split-parcel or insulated shipping must be priced. No calculated price or profit.",held,true);
    }
    String image=safeImage(text(f,"image_url",""));var savedImage=savedImages.get(item.candidate().id());if(image==null&&savedImage!=null){image=savedImage.url();sources.add("Product image: "+savedImage.description());}
    var row=new Row(item,category,text(f,"base_product_key",item.candidate().id().toString()),image,packageLabel,basis,estimate,buybox,buyboxAt,markup,List.copyOf(sources),forecast,planning,Boolean.TRUE.equals(f.get("known_gluten_free_label")));
    categories.computeIfAbsent(category,k->new ArrayList<>()).add(row);
   }
   if(categories.isEmpty())categories.put("Review",List.of());
   var orderedCategories=new LinkedHashSet<>(List.of("Cheese","Prepared meals","Crackers","Review"));orderedCategories.addAll(categories.keySet());
   for(String category:orderedCategories)if(categories.containsKey(category)){
    var rows=categories.get(category);String key=batch.id()+"-"+category.toLowerCase(Locale.ROOT).replace(' ','-');output.add(new Group(batch,key,category.equals("Review")?batch.brand():batch.brand()+" · "+category,List.copyOf(rows),(int)rows.stream().map(Row::baseKey).distinct().count()));
   }
  }return List.copyOf(output);
 }
 public static String safeImage(String value){try{if(value.startsWith("/app/catalog/products/")&&value.matches("/app/catalog/products/[0-9a-f-]{36}/image"))return value;var u=java.net.URI.create(value);return "https".equals(u.getScheme())&&Set.of("m.media-amazon.com","images-na.ssl-images-amazon.com").contains(u.getHost())?value:null;}catch(RuntimeException e){return null;}}
 private static String text(Map<String,Object> m,String k,String fallback){Object v=m.get(k);return v==null||v.toString().isBlank()?fallback:v.toString();}
 private static BigDecimal decimal(Map<String,Object> m,String k){return m.get(k) instanceof BigDecimal b?b:null;}
 private static LocalDate date(Object v){return v instanceof java.sql.Date d?d.toLocalDate():v instanceof LocalDate d?d:null;}
 private static Instant instant(Object v){return v instanceof java.sql.Timestamp t?t.toInstant():v instanceof Instant i?i:null;}
}
