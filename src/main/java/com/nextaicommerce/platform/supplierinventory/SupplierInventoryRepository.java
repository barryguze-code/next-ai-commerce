package com.nextaicommerce.platform.supplierinventory;

import com.nextaicommerce.platform.catalog.CatalogIdentity;
import com.nextaicommerce.platform.marketplace.MarketplaceSkuRelationships;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Repository
public class SupplierInventoryRepository {
    public record Scope(UUID account, UUID store, String market) {}
    public record Settings(String shippingTemplate, UUID vendorId, String customerReference, String distributionCenter, String timezone,
                           String quantityBasis, boolean basisVerified, long threshold, int fixedQuantity) {}
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final MarketplaceSkuRelationships relationships;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private SupplierPublicationPolicy publicationPolicy;
    boolean live(){return publicationPolicy!=null&&publicationPolicy.live();}
    private boolean liveEvent(UUID tenant,UUID snapshot,String trigger){if(!live())return false;if("ZERO_ALL".equals(trigger))return publicationPolicy.newEvent(Instant.now());if(snapshot==null)return false;var at=jdbc.queryForObject("SELECT accepted_at FROM supplier_inventory_snapshots WHERE tenant_id=? AND id=?",Timestamp.class,tenant,snapshot);return at!=null&&publicationPolicy.newEvent(at.toInstant());}
    private final SupplierSnapshotParser parser = new SupplierSnapshotParser();
    public SupplierInventoryRepository(JdbcTemplate jdbc, ObjectMapper json, MarketplaceSkuRelationships relationships) {
        this.jdbc = jdbc; this.json = json; this.relationships = relationships;
    }
    public void scope(UUID tenant) { jdbc.queryForObject("SELECT set_config('app.tenant_id',?,true)", String.class, tenant.toString()); }
    public void lock(UUID tenant) {
        scope(tenant);
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?::text,0))", rs -> {}, tenant);
    }
    private UUID actor(String email) {
        return jdbc.queryForObject("SELECT id FROM app_users WHERE lower(email)=lower(?) AND status='ACTIVE'", UUID.class, email);
    }
    @Transactional(readOnly=true) public List<String> savedShippingTemplates(Scope s){scope(s.account());return templates(s).stream().map(t->t.get("name").toString()).toList();}
    private List<Map<String,Object>> templates(Scope s) {
        var names=jdbc.queryForList("""
            SELECT DISTINCT merchant_shipping_group FROM amazon_listings
            WHERE tenant_id=? AND marketplace_connection_id=? AND marketplace_id=?
             AND upper(coalesce(fulfillment_channel,'')) IN ('MFN','FBM','DEFAULT','MERCHANT')
             AND nullif(btrim(merchant_shipping_group),'') IS NOT NULL AND seller_sku<>ALL(?::text[]) ORDER BY merchant_shipping_group
            """,String.class,s.account(),s.store(),s.market(),relationships.load(s.account(),s.store()).parents().toArray(String[]::new));
        var vendors=jdbc.queryForList("SELECT id FROM vendors WHERE tenant_id=? AND status='ACTIVE' AND upper(regexp_replace(coalesce(vendor_code,name),'[^A-Za-z0-9]','','g'))='KEHE' AND nullif(btrim(distribution_center),'') IS NOT NULL",UUID.class,s.account());
        var saved=new HashSet<>(jdbc.queryForList("SELECT shipping_template FROM supplier_inventory_configs WHERE tenant_id=? AND marketplace_connection_id=? AND marketplace_id=?",String.class,s.account(),s.store(),s.market()));
        var allNames=new TreeSet<>(names);allNames.addAll(saved);var result=new ArrayList<Map<String,Object>>();
        for(String name:allNames){var members=new TreeMap<String,Map<String,Object>>();for(UUID vendor:vendors)for(var member:eligible(s,Map.of("shipping_template",name,"vendor_id",vendor)))members.putIfAbsent(member.get("sku").toString(),Map.of("sku",member.get("sku"),"itemCode",member.get("item_code"),"packEach",member.get("pack_each"),"state","VERIFIED"));
            result.add(Map.of("name",name,"skuCount",members.size(),"members",clean(new ArrayList<>(members.values()))));}
        return List.copyOf(result);
    }
    /** Dialog options are observed/saved names, not an inventory-eligibility recalculation. */
    private List<Map<String,Object>> templateOptions(Scope s){
        return jdbc.queryForList("""
          SELECT merchant_shipping_group AS name FROM amazon_listings
          WHERE tenant_id=? AND marketplace_connection_id=? AND marketplace_id=?
            AND upper(coalesce(fulfillment_channel,'')) IN ('MFN','FBM','DEFAULT','MERCHANT')
            AND nullif(btrim(merchant_shipping_group),'') IS NOT NULL AND seller_sku<>ALL(?::text[])
          UNION SELECT shipping_template FROM supplier_inventory_configs WHERE tenant_id=? AND marketplace_connection_id=? AND marketplace_id=?
          ORDER BY name
          """,String.class,s.account(),s.store(),s.market(),relationships.load(s.account(),s.store()).parents().toArray(String[]::new),s.account(),s.store(),s.market()).stream().map(name->Map.<String,Object>of("name",name)).toList();
    }
    private String selectedTemplate(List<Map<String,Object>> templates,String selected) {
        if(selected==null||selected.isBlank())return null;
        if(templates.stream().noneMatch(t->selected.equals(t.get("name"))))throw new IllegalArgumentException("Choose an observed FBM shipping template in this Amazon store.");
        return selected;
    }
    private Map<String,Object> config(Scope s, UUID id) {
        var rows=jdbc.queryForList("""
            SELECT c.*,source.vendor_id,source.customer_reference,source.distribution_center,source.business_timezone,
              source.quantity_basis,source.basis_verified FROM supplier_inventory_configs c
            JOIN supplier_inventory_sources source ON source.tenant_id=c.tenant_id AND source.id=c.source_id
            WHERE c.tenant_id=? AND c.marketplace_connection_id=? AND c.marketplace_id=? AND c.id=?
            """,s.account(),s.store(),s.market(),id);
        if(rows.size()!=1)throw new IllegalArgumentException("This supplier configuration is unavailable in the current store.");
        return rows.getFirst();
    }
    @Transactional(readOnly=true)
    public Map<String,Object> view(Scope s,String shippingTemplate) {
        scope(s.account());var options=templateOptions(s);
        if(shippingTemplate==null){var saved=jdbc.queryForList("SELECT shipping_template FROM supplier_inventory_configs WHERE tenant_id=? AND marketplace_connection_id=? AND marketplace_id=?",String.class,s.account(),s.store(),s.market());if(saved.size()==1)shippingTemplate=saved.getFirst();}
        String selected=selectedTemplate(options,shippingTemplate);var out=new LinkedHashMap<String,Object>();out.put("scope",s);out.put("mode",live()?"LIVE":"DRY_RUN");out.put("shippingTemplates",options);out.put("shippingTemplate",selected);out.put("eligibleMembers",List.of());
        var found=jdbc.queryForList("SELECT id FROM supplier_inventory_configs WHERE tenant_id=? AND marketplace_connection_id=? AND marketplace_id=? AND shipping_template=?",s.account(),s.store(),s.market(),selected);
        out.put("config",null);out.put("members",List.of());out.put("lastSnapshot",null);out.put("latestImport",null);
        if(!found.isEmpty()){
            var c=config(s,(UUID)found.getFirst().get("id"));out.put("config",configView(c));out.put("publicationSummary",jdbc.queryForMap("SELECT count(*) FILTER(WHERE i.state='PENDING') AS queued,count(*) FILTER(WHERE i.state='CONFIRMED') AS confirmed,count(*) FILTER(WHERE i.state='REVIEW') AS review,count(*) FILTER(WHERE i.state='SIMULATED') AS simulated FROM supplier_inventory_intents i JOIN supplier_inventory_bindings b ON b.tenant_id=i.tenant_id AND b.id=i.binding_id JOIN inventory_publications p ON p.tenant_id=i.tenant_id AND p.supplier_intent_id=i.id AND p.quantity_source='SUPPLIER' WHERE i.tenant_id=? AND i.marketplace_connection_id=? AND b.config_id=?",s.account(),s.store(),c.get("id")));
            out.put("members",clean(jdbc.queryForList("SELECT id,seller_sku AS sku,item_code AS \"itemCode\",eaches_per_listing AS \"packEach\",state,activation_cutoff AS cutoff,last_error AS reason FROM supplier_inventory_bindings WHERE tenant_id=? AND config_id=? ORDER BY seller_sku",s.account(),c.get("id"))));
            var snapshot=latest(s.account(),(UUID)c.get("source_id")); if(snapshot!=null)out.put("lastSnapshot",clean(jdbc.queryForMap("SELECT s.time_basis AS \"timeBasis\",i.uploaded_at AS \"uploadedAt\",CASE WHEN s.time_basis='SUPPLIER_OBSERVED' THEN s.source_observed_at END AS \"observedAt\",CASE WHEN s.time_basis='SUPPLIER_OBSERVED' THEN s.source_observed_at END AS \"supplierObservedAt\",s.source_business_date AS \"sourceDay\",floor(extract(epoch FROM now()-coalesce(s.source_observed_at,i.uploaded_at))/3600)::text||' hours old' AS age,i.row_count AS \"rowCount\" FROM supplier_inventory_snapshots s JOIN supplier_inventory_imports i ON i.tenant_id=s.tenant_id AND i.id=s.import_id WHERE s.tenant_id=? AND s.id=?",s.account(),snapshot.get("id"))));
            var imports=jdbc.queryForList("SELECT id,state,filename,time_basis AS \"timeBasis\",CASE WHEN time_basis='SUPPLIER_OBSERVED' THEN source_observed_at END AS \"observedAt\",CASE WHEN time_basis='SUPPLIER_OBSERVED' THEN source_observed_at END AS \"supplierObservedAt\",uploaded_at AS \"uploadedAt\",row_count AS \"rowCount\",errors FROM supplier_inventory_imports WHERE tenant_id=? AND source_id=? ORDER BY uploaded_at DESC,id DESC LIMIT 1",s.account(),c.get("source_id"));
            if(!imports.isEmpty())out.put("latestImport",clean(imports.getFirst()));
        }
        if(selected!=null){try{automaticSettings(s,selected,0,1);out.put("setupError",null);}catch(IllegalArgumentException error){out.put("setupError",error.getMessage());}}
        return out;
    }
    private Map<String,Object> configView(Map<String,Object> c) {
        var out=new LinkedHashMap<String,Object>();for(String[] pair:new String[][]{{"revision","revision"},{"id","id"},{"stock_threshold","threshold"},{"fixed_quantity","fixedQuantity"},{"paused","paused"},{"created_at","cutoff"},{"shipping_template","shippingTemplate"}})out.put(pair[1],clean(c.get(pair[0])));return out;
    }
    private Settings automaticSettings(Scope s,String template,long threshold,int maskedQuantity) {
        var vendors=jdbc.queryForList("SELECT id,distribution_center FROM vendors WHERE tenant_id=? AND status='ACTIVE' AND upper(regexp_replace(coalesce(vendor_code,name),'[^A-Za-z0-9]','','g'))='KEHE' AND nullif(btrim(distribution_center),'') IS NOT NULL",s.account());
        var bound=jdbc.queryForList("SELECT source.* FROM supplier_inventory_configs config JOIN supplier_inventory_sources source ON source.tenant_id=config.tenant_id AND source.id=config.source_id WHERE config.tenant_id=? AND config.marketplace_connection_id=? AND config.marketplace_id=? AND config.shipping_template=?",s.account(),s.store(),s.market(),template);
        if(bound.size()==1){UUID vendor=(UUID)bound.getFirst().get("vendor_id");String dc=bound.getFirst().get("distribution_center").toString();vendors=vendors.stream().filter(v->vendor.equals(v.get("id"))&&dc.equals(v.get("distribution_center"))).toList();}
        if(vendors.size()!=1)throw new IllegalArgumentException("The catalogue must identify one KEHE supplier location before this file can be used.");
        UUID vendor=(UUID)vendors.getFirst().get("id");String dc=vendors.getFirst().get("distribution_center").toString();
        String zone=jdbc.queryForObject("SELECT reporting_timezone FROM marketplace_connections WHERE tenant_id=? AND id=? AND marketplace_identifier=?",String.class,s.account(),s.store(),s.market());
        try{ZoneId.of(zone);}catch(RuntimeException error){throw new IllegalArgumentException("Set the Amazon store time zone before uploading inventory.");}
        String partition="STORE:"+s.store()+":"+s.market();
        var sources=bound.size()==1?bound:jdbc.queryForList("SELECT * FROM supplier_inventory_sources WHERE tenant_id=? AND vendor_id=? AND distribution_center=? AND customer_reference=?",s.account(),vendor,dc,partition);
        if(sources.isEmpty())sources=jdbc.queryForList("SELECT source.* FROM supplier_inventory_sources source WHERE source.tenant_id=? AND source.vendor_id=? AND source.distribution_center=? AND source.customer_reference NOT LIKE 'STORE:%' AND NOT EXISTS(SELECT 1 FROM supplier_inventory_configs config WHERE config.tenant_id=source.tenant_id AND config.source_id=source.id AND (config.marketplace_connection_id<>? OR config.marketplace_id<>?))",s.account(),vendor,dc,s.store(),s.market());
        if(sources.size()>1)throw new IllegalArgumentException("The catalogue has conflicting KEHE source settings. Resolve them before uploading inventory.");
        if(!sources.isEmpty()&&jdbc.queryForObject("SELECT count(*) FROM supplier_inventory_configs WHERE tenant_id=? AND source_id=? AND (marketplace_connection_id<>? OR marketplace_id<>?)",Integer.class,s.account(),sources.getFirst().get("id"),s.store(),s.market())>0)throw new IllegalArgumentException("Existing KEHE settings are shared with another Amazon store. Separate the source settings before using this upload.");
        String customer=partition,basis="EACH";
        if(!sources.isEmpty()){var source=sources.getFirst();if(!Boolean.TRUE.equals(source.get("basis_verified"))||!Set.of("EACH","Retail eaches").contains(source.get("quantity_basis")))throw new IllegalArgumentException("The KEHE source quantity must be verified as retail units before it can be used.");customer=Objects.toString(source.get("customer_reference"),null);basis=source.get("quantity_basis").toString();if(!zone.equals(source.get("business_timezone")))throw new IllegalArgumentException("The existing KEHE source uses a different daily time zone. Review its settings before uploading.");ZoneId.of(zone);}
        return new Settings(template,vendor,customer,dc,zone,basis,true,threshold,maskedQuantity);
    }
    @Transactional
    public Map<String,Object> saveAutomatic(Scope s,String template,long threshold,int maskedQuantity,String email){lock(s.account());return saveInternal(s,automaticSettings(s,template,threshold,maskedQuantity),email,false);}
    /** One user action and one transaction: rejected uploads leave no staged or active change. */
    @Transactional
    public Map<String,Object> saveConfiguration(Scope s,String template,long threshold,int quantity,UUID expectedId,long expectedRevision,boolean enabled,String email){
        lock(s.account());String selected=selectedTemplate(templates(s),template);if(selected==null)throw new IllegalArgumentException("Choose a shipping template.");
        var rows=jdbc.queryForList("SELECT id,revision FROM supplier_inventory_configs WHERE tenant_id=? AND marketplace_connection_id=? AND marketplace_id=? AND shipping_template=? FOR UPDATE",s.account(),s.store(),s.market(),selected);
        if(rows.isEmpty()?expectedId!=null||expectedRevision!=0:!Objects.equals(expectedId,rows.getFirst().get("id"))||expectedRevision!=((Number)rows.getFirst().get("revision")).longValue())throw new IllegalArgumentException("This configuration changed. Reopen it before saving.");
        var saved=saveAutomatic(s,selected,threshold,quantity,email);UUID id=UUID.fromString(((Map<?,?>)saved.get("config")).get("id").toString());
        if(enabled)resume(s,id,email);else pause(s,id,email);
        return view(s,selected);
    }
    @Transactional
    public Map<String,Object> upload(Scope s,String template,long threshold,int maskedQuantity,byte[] bytes,String filename,String email){
        var staged=previewAutomatic(s,template,threshold,maskedQuantity,bytes,filename,email);
        if(!"PREVIEW".equals(staged.get("state")))throw new IllegalArgumentException("Inventory file was not uploaded. "+String.join(" ",((List<String>)staged.get("errors")).stream().limit(3).toList()));
        var result=new LinkedHashMap<>(acceptUpload(s,(UUID)staged.get("id"),email));result.put("rowCount",staged.get("rowCount"));
        var rows=(List<Map<String,Object>>)staged.get("rows");long matched=rows.stream().filter(r->r.get("target")!=null).count();result.put("matchedSkuCount",matched);result.put("reviewSkuCount",rows.size()-matched);result.put("countsLimited",((Number)staged.get("matchedSkuCount")).longValue()>rows.size());return result;
    }
    @Transactional
    public Map<String,Object> previewAutomatic(Scope s,String template,long threshold,int maskedQuantity,byte[] bytes,String filename,String email){
        lock(s.account());String selected=selectedTemplate(templates(s),template);if(selected==null)throw new IllegalArgumentException("Choose a shipping template first.");
        SupplierQuantityPolicy.evaluate(0L,false,threshold,maskedQuantity);var settings=automaticSettings(s,selected,threshold,maskedQuantity);
        var sources=jdbc.queryForList("SELECT id FROM supplier_inventory_sources WHERE tenant_id=? AND vendor_id=? AND customer_reference=? AND distribution_center=?",s.account(),settings.vendorId(),settings.customerReference(),settings.distributionCenter());
        UUID source=sources.isEmpty()?jdbc.queryForObject("INSERT INTO supplier_inventory_sources(tenant_id,vendor_id,customer_reference,distribution_center,business_timezone,quantity_basis,basis_verified,created_by) VALUES(?,?,?,?,?,?,?,?) RETURNING id",UUID.class,s.account(),settings.vendorId(),settings.customerReference(),settings.distributionCenter(),settings.timezone(),settings.quantityBasis(),settings.basisVerified(),actor(email)):(UUID)sources.getFirst().get("id");
        var current=jdbc.queryForList("SELECT id,revision,source_id FROM supplier_inventory_configs WHERE tenant_id=? AND marketplace_connection_id=? AND marketplace_id=? AND shipping_template=?",s.account(),s.store(),s.market(),selected);
        if(!current.isEmpty()&&!source.equals(current.getFirst().get("source_id")))throw new IllegalArgumentException("This template already has different supplier settings. Review its mapping first.");
        var proposed=new LinkedHashMap<String,Object>();proposed.put("shippingTemplate",selected);proposed.put("threshold",threshold);proposed.put("maskedQuantity",maskedQuantity);proposed.put("store",s.store().toString());proposed.put("market",s.market());proposed.put("expectedConfigId",current.isEmpty()?"":current.getFirst().get("id").toString());proposed.put("expectedRevision",current.isEmpty()?0:current.getFirst().get("revision"));
        var context=new LinkedHashMap<String,Object>();context.put("source_id",source);context.put("vendor_id",settings.vendorId());context.put("shipping_template",selected);context.put("stock_threshold",threshold);context.put("fixed_quantity",maskedQuantity);context.put("basis_verified",settings.basisVerified());context.put("business_timezone",settings.timezone());
        return persistPreview(s,context,bytes,filename,Instant.now(),true,email,"UPLOAD_RECEIPT",proposed);
    }
    @Transactional
    public Map<String,Object> acceptUpload(Scope s,UUID importId,String email){
        lock(s.account());var imports=jdbc.queryForList("SELECT * FROM supplier_inventory_imports WHERE tenant_id=? AND id=? FOR UPDATE",s.account(),importId);if(imports.size()!=1)throw new IllegalArgumentException("This preview is unavailable.");var file=imports.getFirst();
        var proposed=json.readTree(file.get("proposed_settings").toString());if(!s.store().toString().equals(proposed.path("store").asText())||!s.market().equals(proposed.path("market").asText()))throw new IllegalArgumentException("This preview belongs to another Amazon store.");
        String template=proposed.path("shippingTemplate").asText();var current=jdbc.queryForList("SELECT id,revision FROM supplier_inventory_configs WHERE tenant_id=? AND marketplace_connection_id=? AND marketplace_id=? AND shipping_template=?",s.account(),s.store(),s.market(),template);
        if(current.isEmpty()?proposed.path("expectedRevision").asLong()!=0:!current.getFirst().get("id").toString().equals(proposed.path("expectedConfigId").asText())||((Number)current.getFirst().get("revision")).longValue()!=proposed.path("expectedRevision").asLong())throw new IllegalArgumentException("This configuration changed after preview. Preview the file again.");
        if(!"PREVIEW".equals(file.get("state")))throw new IllegalArgumentException("Only a valid, unaccepted preview can be accepted.");
        var saved=saveAutomatic(s,template,proposed.path("threshold").asLong(),proposed.path("maskedQuantity").asInt(),email);UUID configId=UUID.fromString(((Map<?,?>)saved.get("config")).get("id").toString());
        return accept(s,configId,importId,email);
    }
    @Transactional
    public Map<String,Object> previewUpload(Scope s,UUID configId,byte[] bytes,String filename,String email){scope(s.account());var c=config(s,configId);automaticSettings(s,c.get("shipping_template").toString(),((Number)c.get("stock_threshold")).longValue(),((Number)c.get("fixed_quantity")).intValue());return previewWithBasis(s,configId,bytes,filename,Instant.now(),true,email,"UPLOAD_RECEIPT");}
    @Transactional
    public Map<String,Object> save(Scope s,Settings request,String email) {return saveInternal(s,request,email,true);}
    private Map<String,Object> saveInternal(Scope s,Settings request,String email,boolean onboard) {
        lock(s.account());String selected=selectedTemplate(templates(s),request.shippingTemplate());if(selected==null)throw new IllegalArgumentException("Choose a shipping template first.");
        SupplierQuantityPolicy.evaluate(0L,false,request.threshold(),request.fixedQuantity());
        ZoneId.of(request.timezone());String customer=required(request.customerReference(),100,"Supplier customer"),basis=required(request.quantityBasis(),80,"Source quantity basis");UUID who=actor(email);
        var vendor=jdbc.queryForList("SELECT distribution_center FROM vendors WHERE tenant_id=? AND id=? AND status='ACTIVE'",s.account(),request.vendorId());if(vendor.size()!=1)throw new IllegalArgumentException("Choose an active account supplier.");String dc=Objects.toString(vendor.getFirst().get("distribution_center"),"");if(dc.isBlank())throw new IllegalArgumentException("Record the supplier DC in the catalogue before configuring supplier inventory.");
        if(!dc.equals(required(request.distributionCenter(),100,"Supplier DC")))throw new IllegalArgumentException("Confirm the current catalogue supplier DC.");
        var sources=jdbc.queryForList("SELECT * FROM supplier_inventory_sources WHERE tenant_id=? AND vendor_id=? AND customer_reference=? AND distribution_center=?",s.account(),request.vendorId(),customer,dc);UUID source;
        if(sources.isEmpty())source=jdbc.queryForObject("INSERT INTO supplier_inventory_sources(tenant_id,vendor_id,customer_reference,distribution_center,business_timezone,quantity_basis,basis_verified,created_by) VALUES(?,?,?,?,?,?,?,?) RETURNING id",UUID.class,s.account(),request.vendorId(),customer,dc,request.timezone(),basis,request.basisVerified(),who);
        else {var current=sources.getFirst();source=(UUID)current.get("id");if(!current.get("business_timezone").equals(request.timezone())||!current.get("quantity_basis").equals(basis))throw new IllegalArgumentException("This source context already has a different timezone or quantity basis; review it before changing the source.");jdbc.update("UPDATE supplier_inventory_sources SET basis_verified=? WHERE tenant_id=? AND id=?",request.basisVerified(),s.account(),source);}
        var existing=jdbc.queryForList("SELECT id,source_id FROM supplier_inventory_configs WHERE tenant_id=? AND marketplace_connection_id=? AND marketplace_id=? AND shipping_template=?",s.account(),s.store(),s.market(),selected);UUID id;
        if(existing.isEmpty())id=jdbc.queryForObject("INSERT INTO supplier_inventory_configs(tenant_id,marketplace_connection_id,marketplace_id,source_id,shipping_template,stock_threshold,fixed_quantity,created_by) VALUES(?,?,?,?,?,?,?,?) RETURNING id",UUID.class,s.account(),s.store(),s.market(),source,selected,request.threshold(),request.fixedQuantity(),who);
        else {id=(UUID)existing.getFirst().get("id");if(!source.equals(existing.getFirst().get("source_id")))throw new IllegalArgumentException("An existing template configuration cannot silently change supplier ownership.");jdbc.update("UPDATE supplier_inventory_configs SET stock_threshold=?,fixed_quantity=?,revision=revision+1,updated_at=now() WHERE tenant_id=? AND id=?",request.threshold(),request.fixedQuantity(),s.account(),id);}
        event(s,id,source,null,null,"CONFIG_SAVED",null,Map.of("changesApplyAtNextSnapshot",true),who);
        if(onboard)enroll(s,id,latest(s.account(),source),"ONBOARDING");return view(s,selected);
    }
    @Transactional
    public Map<String,Object> preview(Scope s,UUID configId,byte[] bytes,String filename,Instant observedAt,boolean confirmed,String email) {return previewWithBasis(s,configId,bytes,filename,observedAt,confirmed,email,"SUPPLIER_OBSERVED");}
    private Map<String,Object> previewWithBasis(Scope s,UUID configId,byte[] bytes,String filename,Instant observedAt,boolean confirmed,String email,String timeBasis) {
        scope(s.account());return persistPreview(s,config(s,configId),bytes,filename,observedAt,confirmed,email,timeBasis,Map.of());
    }
    private SupplierSnapshotParser.Parsed mappedRows(Scope s,Map<String,Object> context,SupplierSnapshotParser.Parsed parsed){
        var evidence=jdbc.queryForList("""
            SELECT DISTINCT product.id product_id,offer.vendor_item_code,identifier.identifier_value,identifier.identity_key
            FROM vendor_catalog_offers offer JOIN account_catalog_items item ON item.tenant_id=offer.tenant_id AND item.id=offer.account_catalog_item_id AND item.deleted_at IS NULL
            JOIN global_catalog_products product ON product.id=item.global_product_id AND product.deleted_at IS NULL
            JOIN global_product_identifiers identifier ON identifier.global_product_id=product.id AND identifier.identifier_type='UPC'
            WHERE offer.tenant_id=? AND offer.vendor_id=? AND offer.effective_from<=current_date AND (offer.effective_to IS NULL OR offer.effective_to>=current_date)
            """,s.account(),context.get("vendor_id"));
        var byCode=new HashMap<String,List<Map<String,Object>>>();var byUpc=new HashMap<String,List<Map<String,Object>>>();
        for(var item:evidence){byCode.computeIfAbsent(CatalogIdentity.vendorCode(item.get("vendor_item_code").toString()),k->new ArrayList<>()).add(item);byUpc.computeIfAbsent(item.get("identity_key").toString(),k->new ArrayList<>()).add(item);}
        var rows=new ArrayList<SupplierSnapshotParser.Item>();var errors=new ArrayList<>(parsed.errors());var used=new HashSet<String>();
        for(var raw:parsed.items()){
            var matches=raw.itemCode().isBlank()?byUpc.getOrDefault(barcode(raw.upc()),List.of()):byCode.getOrDefault(CatalogIdentity.vendorCode(raw.itemCode()),List.of());
            var identities=new HashSet<String>();for(var match:matches)identities.add(match.get("product_id")+"|"+CatalogIdentity.vendorCode(match.get("vendor_item_code").toString()));
            var value=raw;
            if(identities.size()==1&&!matches.isEmpty()){
                var match=matches.getFirst();var barcodes=new HashSet<String>();matches.forEach(m->barcodes.add(m.get("identity_key").toString()));
                String upc=raw.upc();if(upc.isBlank()&&barcodes.size()==1)upc=match.get("identifier_value").toString();
                if(raw.itemCode().isBlank()||!upc.equals(raw.upc()))value=new SupplierSnapshotParser.Item(raw.row(),match.get("vendor_item_code").toString(),CatalogIdentity.vendorCode(match.get("vendor_item_code").toString()),upc,raw.description(),raw.brand(),raw.size(),raw.storage(),raw.orderUnit(),raw.quantity());
            }
            if(!used.add(value.itemKey()))errors.add("Row "+raw.row()+": more than one source row resolves to the same KEHE item.");rows.add(value);
        }
        return new SupplierSnapshotParser.Parsed(parsed.fileSha256(),parsed.contentSha256(),parsed.sheet(),List.copyOf(rows),List.copyOf(errors));
    }
    private static String barcode(String raw){return raw==null||!raw.matches("[0-9]{8}|[0-9]{12,14}")?"":"GTIN:"+"0".repeat(14-raw.length())+raw;}
    private Map<String,Object> persistPreview(Scope s,Map<String,Object> c,byte[] bytes,String filename,Instant observedAt,boolean confirmed,String email,String timeBasis,Map<String,Object> proposed){
        if(observedAt==null||observedAt.isAfter(Instant.now()))throw new IllegalArgumentException("Enter the confirmed export time, not a future time.");
        Instant receivedAt=Instant.now();Instant basisAt=timeBasis.equals("UPLOAD_RECEIPT")?receivedAt:observedAt;var parsed=mappedRows(s,c,parser.parse(bytes,filename));var day=basisAt.atZone(ZoneId.of(c.get("business_timezone").toString())).toLocalDate();
        var errors=new ArrayList<>(parsed.errors());if(!confirmed)errors.add("Confirm the supplier customer, DC, quantity basis and export time before acceptance.");if(!Boolean.TRUE.equals(c.get("basis_verified")))errors.add("The supplier quantity basis is not verified.");
        UUID id=jdbc.queryForObject("INSERT INTO supplier_inventory_imports(tenant_id,source_id,filename,file_sha256,content_sha256,file_bytes,source_observed_at,source_business_date,context_confirmed,state,parsed_rows,errors,row_count,uploaded_by,time_basis,proposed_settings,uploaded_at) VALUES(?,?,?,?,?,?,?,?,?,?,?::jsonb,?::jsonb,?,?,?,?::jsonb,?) RETURNING id",UUID.class,s.account(),c.get("source_id"),required(filename,240,"Filename"),parsed.fileSha256(),parsed.contentSha256(),bytes,Timestamp.from(basisAt),day,confirmed,errors.isEmpty()?"PREVIEW":"INVALID",json.writeValueAsString(parsed.items()),json.writeValueAsString(errors),parsed.items().size(),actor(email),timeBasis,json.writeValueAsString(proposed),Timestamp.from(receivedAt));
        return Map.of("id",id,"state",errors.isEmpty()?"PREVIEW":"INVALID","sourceDay",day.toString(),"rowCount",parsed.items().size(),"errors",errors,"rows",previewRows(s,c,parsed),"matchedSkuCount",eligible(s,c).size());
    }
    private List<Map<String,Object>> previewRows(Scope scope,Map<String,Object> config,SupplierSnapshotParser.Parsed parsed) {
        var byKey=new HashMap<String,SupplierSnapshotParser.Item>();parsed.items().forEach(i->byKey.put(i.itemKey(),i));
        var rows=new ArrayList<Map<String,Object>>();
        for(var member:eligible(scope,config)){var item=byKey.get(member.get("item_key"));
            boolean match=item!=null&&jdbc.queryForObject("SELECT count(*) FROM global_product_identifiers WHERE global_product_id=? AND identity_key=catalog_identifier_key('UPC',?)",Integer.class,member.get("global_product_id"),item.upc())>0;
            var gate=SupplierQuantityPolicy.evaluate(match?item.quantity():null,Boolean.TRUE.equals(config.get("basis_verified")),((Number)config.get("stock_threshold")).longValue(),((Number)config.get("fixed_quantity")).intValue());
            var row=new LinkedHashMap<String,Object>();row.put("sku",member.get("sku"));row.put("itemCode",member.get("item_code"));row.put("quantity",item==null?null:item.quantity());row.put("target",gate.newSnapshotAllowance());row.put("state",match?"Simulated":"Needs review");row.put("reason",match?"":"Missing source row or exact UPC mismatch");rows.add(row);
        }return rows;
    }
    @Transactional
    public Map<String,Object> accept(Scope s,UUID configId,UUID importId,String email) {
        lock(s.account());var c=config(s,configId);var imports=jdbc.queryForList("SELECT * FROM supplier_inventory_imports WHERE tenant_id=? AND source_id=? AND id=? FOR UPDATE",s.account(),c.get("source_id"),importId);if(imports.size()!=1)throw new IllegalArgumentException("Preview this file in the current supplier context first.");var file=imports.getFirst();
        if(!"PREVIEW".equals(file.get("state")))throw new IllegalArgumentException("Only a valid, unaccepted preview can be accepted.");if(!Boolean.TRUE.equals(file.get("context_confirmed"))||!Boolean.TRUE.equals(c.get("basis_verified")))throw new IllegalArgumentException("Confirm the verified source context first.");
        int replay=jdbc.queryForObject("SELECT count(*) FROM supplier_inventory_snapshots WHERE tenant_id=? AND source_id=? AND file_sha256=?",Integer.class,s.account(),c.get("source_id"),file.get("file_sha256"));var last=latest(s.account(),(UUID)c.get("source_id"));LocalDate day=((java.sql.Date)file.get("source_business_date")).toLocalDate();
        if(replay>0||last!=null&&!day.isAfter(((java.sql.Date)last.get("source_business_date")).toLocalDate()))throw new IllegalArgumentException("This file or source business date has already been accepted. Retrying does not refill quantities.");
        UUID snapshot=jdbc.queryForObject("INSERT INTO supplier_inventory_snapshots(tenant_id,source_id,import_id,source_business_date,source_observed_at,file_sha256,accepted_by,time_basis) VALUES(?,?,?,?,?,?,?,?) RETURNING id",UUID.class,s.account(),c.get("source_id"),importId,day,file.get("source_observed_at"),file.get("file_sha256"),actor(email),file.get("time_basis"));
        jdbc.update("""
            INSERT INTO supplier_inventory_rows(tenant_id,snapshot_id,item_key,item_code,upc,description,quantity,order_unit)
            SELECT ?,?,r."itemKey",r."itemCode",r.upc,r.description,r.quantity,r."orderUnit"
            FROM supplier_inventory_imports i CROSS JOIN LATERAL jsonb_to_recordset(i.parsed_rows)
              AS r("itemKey" text,"itemCode" text,upc text,description text,quantity bigint,"orderUnit" text)
            WHERE i.tenant_id=? AND i.id=?
            """,s.account(),snapshot,s.account(),importId);
        jdbc.update("UPDATE supplier_inventory_imports SET state='ACCEPTED' WHERE tenant_id=? AND id=?",s.account(),importId);
        var sourceSnapshot=latest(s.account(),(UUID)c.get("source_id"));var configurations=jdbc.queryForList("SELECT id,marketplace_connection_id,marketplace_id FROM supplier_inventory_configs WHERE tenant_id=? AND source_id=? ORDER BY id",s.account(),c.get("source_id"));
        for(var cfg:configurations){if("UPLOAD_RECEIPT".equals(file.get("time_basis"))&&(!s.store().equals(cfg.get("marketplace_connection_id"))||!s.market().equals(cfg.get("marketplace_id"))))continue;var scope=new Scope(s.account(),(UUID)cfg.get("marketplace_connection_id"),cfg.get("marketplace_id").toString());enroll(scope,(UUID)cfg.get("id"),sourceSnapshot,"DAILY_SNAPSHOT");}
        event(s,configId,(UUID)c.get("source_id"),null,null,"SNAPSHOT_ACCEPTED",null,Map.of("snapshot",snapshot,"sourceDay",day.toString(),"timeBasis",file.get("time_basis"),"simulated",!live()),actor(email));
        var counts=jdbc.queryForMap("SELECT count(*) FILTER(WHERE state='PENDING') AS queued,count(*) FILTER(WHERE state='SIMULATED') AS simulated FROM supplier_inventory_intents WHERE tenant_id=? AND snapshot_id=?",s.account(),snapshot);
        return Map.of("state","ACCEPTED","snapshotId",snapshot,"simulated",!live(),"queuedSkuCount",counts.get("queued"),"simulatedSkuCount",counts.get("simulated"));
    }
    private Map<String,Object> latest(UUID tenant,UUID source) {
        var rows=jdbc.queryForList("SELECT * FROM supplier_inventory_snapshots WHERE tenant_id=? AND source_id=? ORDER BY source_business_date DESC,accepted_at DESC LIMIT 1",tenant,source);return rows.isEmpty()?null:rows.getFirst();
    }
    private List<Map<String,Object>> eligible(Scope s,Map<String,Object> c) {
        var parents=relationships.load(s.account(),s.store()).parents();
        var rows=jdbc.queryForList("""
            SELECT l.seller_sku AS sku,m.id AS mapping_id,part.account_catalog_item_id AS item_id,part.quantity AS pack_each,
              item.global_product_id,coalesce(v.vendor_code,v.name) AS vendor_key,v.distribution_center
            FROM amazon_listings l JOIN marketplace_sku_mappings m ON m.tenant_id=l.tenant_id
              AND m.marketplace_connection_id=l.marketplace_connection_id AND m.marketplace_sku=l.seller_sku AND m.status='ACTIVE'
            JOIN marketplace_sku_mapping_components part ON part.tenant_id=m.tenant_id AND part.marketplace_sku_mapping_id=m.id
            JOIN account_catalog_items item ON item.tenant_id=part.tenant_id AND item.id=part.account_catalog_item_id AND item.status='ACTIVE' AND item.deleted_at IS NULL
            JOIN vendors v ON v.tenant_id=l.tenant_id AND v.id=? AND v.status='ACTIVE' AND (?::text IS NULL OR v.distribution_center=?)
            WHERE l.tenant_id=? AND l.marketplace_connection_id=? AND l.marketplace_id=? AND l.merchant_shipping_group=?
              AND upper(coalesce(l.fulfillment_channel,'')) IN ('MFN','FBM','DEFAULT','MERCHANT')
              AND (SELECT count(*) FROM marketplace_sku_mapping_components p WHERE p.tenant_id=m.tenant_id AND p.marketplace_sku_mapping_id=m.id)=1
            ORDER BY l.seller_sku
            """,c.get("vendor_id"),c.get("distribution_center"),c.get("distribution_center"),s.account(),s.store(),s.market(),c.get("shipping_template"));
        var result=new ArrayList<Map<String,Object>>();
        for(var row:rows){
            if(parents.contains(row.get("sku")))continue;
            BigDecimal each=(BigDecimal)row.get("pack_each");if(each==null||each.signum()<=0||each.stripTrailingZeros().scale()>0)continue;
            String vendorKey=CatalogIdentity.vendorCode(row.get("vendor_key").toString());String dc=row.get("distribution_center").toString();String catalogScope="DC:"+dc.replaceFirst("^0+(?!$)","");
            var codes=jdbc.queryForList("""
                SELECT DISTINCT code.vendor_item_code,code.normalized_item_code FROM global_product_vendor_codes code
                JOIN global_product_packaging_versions version ON version.vendor_key=code.vendor_key AND version.catalog_scope=code.catalog_scope
                  AND version.normalized_vendor_item_code=code.normalized_item_code AND version.global_product_id=code.global_product_id AND version.status='ACTIVE'
                WHERE code.global_product_id=? AND code.vendor_key=? AND code.catalog_scope=?
                  AND EXISTS(SELECT 1 FROM vendor_catalog_offers offer WHERE offer.tenant_id=? AND offer.vendor_id=?
                    AND offer.account_catalog_item_id=? AND offer.effective_from<=current_date AND (offer.effective_to IS NULL OR offer.effective_to>=current_date)
                    AND regexp_replace(upper(regexp_replace(offer.vendor_item_code,'[^A-Za-z0-9]','','g')),'^0+(?!$)','')=code.normalized_item_code)
                """,row.get("global_product_id"),vendorKey,catalogScope,s.account(),c.get("vendor_id"),row.get("item_id"));
            if(codes.size()!=1)continue;
            var member=new LinkedHashMap<>(row);member.put("item_code",codes.getFirst().get("vendor_item_code"));member.put("item_key",codes.getFirst().get("normalized_item_code"));result.add(member);
        }
        return result;
    }
    private boolean sourceMatches(UUID tenant,UUID snapshot,Map<String,Object> member,Map<String,Object> stock) {
        if(stock==null)return false;
        if(!Objects.toString(stock.get("upc"),"").isBlank())return jdbc.queryForObject("SELECT count(*) FROM global_product_identifiers WHERE global_product_id=? AND identity_key=catalog_identifier_key('UPC',?)",Integer.class,member.get("global_product_id"),stock.get("upc"))>0;
        if(Objects.toString(stock.get("item_code"),"").isBlank()||!Objects.equals(stock.get("item_key"),member.get("item_key")))return false;
        var products=jdbc.queryForList("""
            SELECT DISTINCT item.global_product_id FROM supplier_inventory_snapshots snapshot
            JOIN supplier_inventory_sources source ON source.tenant_id=snapshot.tenant_id AND source.id=snapshot.source_id
            JOIN vendors current_vendor ON current_vendor.tenant_id=source.tenant_id AND current_vendor.id=source.vendor_id AND current_vendor.status='ACTIVE' AND current_vendor.distribution_center=source.distribution_center
            JOIN vendor_catalog_offers offer ON offer.tenant_id=source.tenant_id AND offer.vendor_id=source.vendor_id
            JOIN account_catalog_items item ON item.tenant_id=offer.tenant_id AND item.id=offer.account_catalog_item_id AND item.status='ACTIVE' AND item.deleted_at IS NULL
            WHERE snapshot.tenant_id=? AND snapshot.id=? AND offer.effective_from<=current_date AND (offer.effective_to IS NULL OR offer.effective_to>=current_date)
              AND regexp_replace(upper(regexp_replace(offer.vendor_item_code,'[^A-Za-z0-9]','','g')),'^0+(?!$)','')=?
            """,UUID.class,tenant,snapshot,member.get("item_key"));
        return products.size()==1&&products.getFirst().equals(member.get("global_product_id"));
    }
    private void enroll(Scope s,UUID configId,Map<String,Object> snapshot,String trigger) {
        var c=config(s,configId);if(snapshot==null||!Boolean.TRUE.equals(c.get("basis_verified")))return;
        var eligible=eligible(s,c);var seen=new HashSet<String>();
        for(var member:eligible){String sku=member.get("sku").toString();seen.add(sku);
            var stocks=jdbc.queryForList("SELECT r.* FROM supplier_inventory_rows r WHERE r.tenant_id=? AND r.snapshot_id=? AND(r.item_key=? OR (r.item_code='' AND EXISTS(SELECT 1 FROM global_product_identifiers i WHERE i.global_product_id=? AND i.identity_key=catalog_identifier_key('UPC',r.upc))))",s.account(),snapshot.get("id"),member.get("item_key"),member.get("global_product_id"));var stock=stocks.size()==1?stocks.getFirst():null;
            var existing=jdbc.queryForList("SELECT * FROM supplier_inventory_bindings WHERE tenant_id=? AND marketplace_connection_id=? AND marketplace_id=? AND seller_sku=?",s.account(),s.store(),s.market(),sku);
            if(!existing.isEmpty()&&!existing.getFirst().get("config_id").equals(configId))continue;
            if(!sourceMatches(s.account(),(UUID)snapshot.get("id"),member,stock)){
                if(!existing.isEmpty())review(s,(UUID)existing.getFirst().get("id"),"The accepted source row is missing or its UPC does not match the verified catalogue product.");continue;
            }
            Map<String,Object> binding;
            if(existing.isEmpty()){
                UUID id=jdbc.queryForObject("INSERT INTO supplier_inventory_bindings(tenant_id,marketplace_connection_id,marketplace_id,seller_sku,config_id,account_catalog_item_id,mapping_id,item_code,item_key,eaches_per_listing,state) VALUES(?,?,?,?,?,?,?,?,?,?,'ACTIVE') RETURNING id",UUID.class,s.account(),s.store(),s.market(),sku,configId,member.get("item_id"),member.get("mapping_id"),member.get("item_code"),member.get("item_key"),member.get("pack_each"));
                binding=jdbc.queryForMap("SELECT * FROM supplier_inventory_bindings WHERE tenant_id=? AND id=?",s.account(),id);
                event(s,configId,(UUID)c.get("source_id"),id,null,"ENROLLED",null,Map.of("sku",sku,"cutoff",binding.get("activation_cutoff").toString()),null);
            }else{
                binding=existing.getFirst();
                if(!binding.get("account_catalog_item_id").equals(member.get("item_id"))||!binding.get("mapping_id").equals(member.get("mapping_id"))||((BigDecimal)binding.get("eaches_per_listing")).compareTo((BigDecimal)member.get("pack_each"))!=0||!binding.get("item_key").equals(member.get("item_key"))){review(s,(UUID)binding.get("id"),"The verified product mapping changed. Review ownership before using the new mapping.");continue;}
                if(!"ACTIVE".equals(binding.get("state"))){jdbc.update("UPDATE supplier_inventory_bindings SET state='ACTIVE',last_error=NULL,ownership_token=gen_random_uuid() WHERE tenant_id=? AND id=?",s.account(),binding.get("id"));binding=jdbc.queryForMap("SELECT * FROM supplier_inventory_bindings WHERE tenant_id=? AND id=?",s.account(),binding.get("id"));}
            }
            jdbc.update("UPDATE supplier_inventory_bindings SET last_snapshot_id=? WHERE tenant_id=? AND id=?",snapshot.get("id"),s.account(),binding.get("id"));
            if(!Boolean.TRUE.equals(c.get("paused")) && ("DAILY_SNAPSHOT".equals(trigger)||existing.isEmpty())) {
                var decision=SupplierQuantityPolicy.evaluate(((Number)stock.get("quantity")).longValue(),true,((Number)c.get("stock_threshold")).longValue(),((Number)c.get("fixed_quantity")).intValue());
                intent(s,c,binding,(UUID)snapshot.get("id"),"snapshot:"+snapshot.get("id"),trigger,decision.newSnapshotAllowance());
            }
        }
        for(var binding:jdbc.queryForList("SELECT id,seller_sku FROM supplier_inventory_bindings WHERE tenant_id=? AND config_id=? AND owns_quantity",s.account(),configId))if(!seen.contains(binding.get("seller_sku")))review(s,(UUID)binding.get("id"),"The SKU no longer has the same verified FBM shipping-template and supplier mapping. Existing quantity is retained; review required.");
    }
    boolean publicationBindingCurrent(Scope s,UUID bindingId,UUID snapshot,int target,boolean emergencyZero){
        var rows=jdbc.queryForList("SELECT * FROM supplier_inventory_bindings WHERE tenant_id=? AND marketplace_connection_id=? AND marketplace_id=? AND id=? AND owns_quantity",s.account(),s.store(),s.market(),bindingId);if(rows.size()!=1)return false;var b=rows.getFirst();var c=config(s,(UUID)b.get("config_id"));
        if(emergencyZero&&target==0)return true;
        if(Boolean.TRUE.equals(c.get("paused"))||!"ACTIVE".equals(b.get("state"))||!Objects.equals(snapshot,b.get("last_snapshot_id"))||!Boolean.TRUE.equals(c.get("basis_verified")))return false;
        var latest=latest(s.account(),(UUID)c.get("source_id"));if(latest==null||!Objects.equals(snapshot,latest.get("id")))return false;
        // Hold only this publication's identity dependencies through dispatch. Parent row locks also fence FK inserts.
        jdbc.queryForList("SELECT id FROM marketplace_sku_mappings WHERE tenant_id=? AND id=? FOR UPDATE",s.account(),b.get("mapping_id"));
        jdbc.queryForList("SELECT account_catalog_item_id FROM marketplace_sku_mapping_components WHERE tenant_id=? AND marketplace_sku_mapping_id=? FOR SHARE",s.account(),b.get("mapping_id"));
        jdbc.queryForList("SELECT id FROM vendors WHERE tenant_id=? AND id=? FOR UPDATE",s.account(),c.get("vendor_id"));
        var products=jdbc.queryForList("SELECT item.global_product_id FROM account_catalog_items item JOIN global_catalog_products product ON product.id=item.global_product_id WHERE item.tenant_id=? AND item.id=? FOR SHARE OF item FOR UPDATE OF product",UUID.class,s.account(),b.get("account_catalog_item_id"));if(products.size()!=1)return false;UUID product=products.getFirst();
        jdbc.queryForList("SELECT id FROM vendor_catalog_offers WHERE tenant_id=? AND vendor_id=? AND account_catalog_item_id=? FOR SHARE",s.account(),c.get("vendor_id"),b.get("account_catalog_item_id"));
        jdbc.queryForList("SELECT id FROM global_product_vendor_codes WHERE global_product_id=? FOR SHARE",product);
        jdbc.queryForList("SELECT id FROM global_product_packaging_versions WHERE global_product_id=? FOR SHARE",product);
        jdbc.queryForList("SELECT id FROM global_product_identifiers WHERE global_product_id=? FOR SHARE",product);
        jdbc.queryForList("SELECT id FROM supplier_inventory_sources WHERE tenant_id=? AND id=? FOR SHARE",s.account(),c.get("source_id"));
        jdbc.queryForList("SELECT item_key FROM supplier_inventory_rows WHERE tenant_id=? AND snapshot_id=? FOR SHARE",s.account(),snapshot);
        var members=eligible(s,c).stream().filter(m->m.get("sku").equals(b.get("seller_sku"))&&m.get("item_id").equals(b.get("account_catalog_item_id"))&&m.get("mapping_id").equals(b.get("mapping_id"))&&m.get("item_key").equals(b.get("item_key"))&&((BigDecimal)m.get("pack_each")).compareTo((BigDecimal)b.get("eaches_per_listing"))==0).toList();if(members.size()!=1)return false;var m=members.getFirst();
        var stocks=jdbc.queryForList("SELECT r.* FROM supplier_inventory_rows r WHERE r.tenant_id=? AND r.snapshot_id=? AND(r.item_key=? OR(r.item_code='' AND EXISTS(SELECT 1 FROM global_product_identifiers i WHERE i.global_product_id=? AND i.identity_key=catalog_identifier_key('UPC',r.upc))))",s.account(),snapshot,m.get("item_key"),m.get("global_product_id"));if(stocks.size()!=1||!sourceMatches(s.account(),snapshot,m,stocks.getFirst()))return false;
        return target==SupplierQuantityPolicy.evaluate(((Number)stocks.getFirst().get("quantity")).longValue(),true,((Number)c.get("stock_threshold")).longValue(),((Number)c.get("fixed_quantity")).intValue()).newSnapshotAllowance();
    }
    private void review(Scope s,UUID binding,String reason) {
        jdbc.update("UPDATE supplier_inventory_bindings SET state='REVIEW',last_error=?,ownership_token=CASE WHEN state='ACTIVE' THEN gen_random_uuid() ELSE ownership_token END WHERE tenant_id=? AND id=?",reason,s.account(),binding);
    }
    @Transactional
    public void enrollStore(UUID tenant,UUID store,String market) {
        lock(tenant);var s=new Scope(tenant,store,market);
        for(var c:jdbc.queryForList("SELECT id,source_id FROM supplier_inventory_configs WHERE tenant_id=? AND marketplace_connection_id=? AND marketplace_id=?",tenant,store,market))enroll(s,(UUID)c.get("id"),latest(tenant,(UUID)c.get("source_id")),"ONBOARDING");
    }
    private void intent(Scope s,Map<String,Object> c,Map<String,Object> binding,UUID snapshot,String eventKey,String trigger,int target) {
        boolean live=liveEvent(s.account(),snapshot,trigger);
        UUID id=UUID.nameUUIDFromBytes((s.account()+":"+binding.get("id")+":"+eventKey).getBytes(StandardCharsets.UTF_8));
        int added=jdbc.update("INSERT INTO supplier_inventory_intents(id,tenant_id,marketplace_connection_id,binding_id,snapshot_id,ownership_token,event_key,trigger_kind,target_quantity,state) VALUES(?,?,?,?,?,?,?,?,?,?) ON CONFLICT(tenant_id,binding_id,event_key) DO NOTHING",id,s.account(),s.store(),binding.get("id"),snapshot,binding.get("ownership_token"),eventKey,trigger,target,live?"PENDING":"SIMULATED");
        if(added==0)return;
        jdbc.update("UPDATE supplier_inventory_intents SET state='SUPERSEDED' WHERE tenant_id=? AND binding_id=? AND id<>? AND state='PENDING'",s.account(),binding.get("id"),id);
        jdbc.update("""
            INSERT INTO inventory_publications(tenant_id,connection_id,marketplace_id,seller_sku,desired_quantity,status,quantity_source,ownership_token,supplier_intent_id)
            VALUES(?,?,?,?,?,?,'SUPPLIER',?,?)
            ON CONFLICT(tenant_id,connection_id,marketplace_id,seller_sku) DO UPDATE SET desired_quantity=EXCLUDED.desired_quantity,
              status=EXCLUDED.status,quantity_source='SUPPLIER',ownership_token=EXCLUDED.ownership_token,supplier_intent_id=EXCLUDED.supplier_intent_id,
              revision=inventory_publications.revision+1,attempts=0,next_attempt_at=now(),last_error=EXCLUDED.last_error,updated_at=now()
            """,s.account(),s.store(),s.market(),binding.get("seller_sku"),target,live?"PENDING":"DRY_RUN",binding.get("ownership_token"),id);
        event(s,(UUID)c.get("id"),(UUID)c.get("source_id"),(UUID)binding.get("id"),null,live?"TARGET_QUEUED":"TARGET_SIMULATED",BigDecimal.valueOf(target),Map.of("trigger",trigger,"snapshot",Objects.toString(snapshot,""),"sku",binding.get("seller_sku")),null);
    }
    @Transactional
    public Map<String,Object> pause(Scope s,UUID configId,String email) {
        lock(s.account());var c=config(s,configId);if(Boolean.TRUE.equals(c.get("paused")))return Map.of("paused",true,"simulated",!live());
        jdbc.update("UPDATE supplier_inventory_configs SET paused=true,revision=revision+1,updated_at=now() WHERE tenant_id=? AND id=?",s.account(),configId);
        jdbc.update("UPDATE supplier_inventory_bindings SET ownership_token=gen_random_uuid() WHERE tenant_id=? AND config_id=? AND owns_quantity",s.account(),configId);
        var updated=config(s,configId);
        for(var b:jdbc.queryForList("SELECT * FROM supplier_inventory_bindings WHERE tenant_id=? AND config_id=? AND owns_quantity ORDER BY seller_sku",s.account(),configId))intent(s,updated,b,null,"zero:"+updated.get("revision"),"ZERO_ALL",0);
        event(s,configId,(UUID)c.get("source_id"),null,null,"PAUSED",null,Map.of("simulated",!live()),actor(email));return Map.of("paused",true,"simulated",!live());
    }
    @Transactional
    public Map<String,Object> resume(Scope s,UUID configId,String email) {
        lock(s.account());var c=config(s,configId);
        if(Boolean.TRUE.equals(c.get("paused"))){jdbc.update("UPDATE supplier_inventory_configs SET paused=false,revision=revision+1,updated_at=now() WHERE tenant_id=? AND id=?",s.account(),configId);event(s,configId,(UUID)c.get("source_id"),null,null,"RESUMED",null,Map.of("refilled",false),actor(email));}
        return Map.of("paused",false,"refilled",false,"simulated",!live());
    }
    @Transactional(readOnly=true)
    public Map<String,Object> history(Scope s,UUID configId,UUID bindingId,UUID orderItemId) {
        scope(s.account());if(configId!=null)config(s,configId);
        if(bindingId!=null&&jdbc.queryForObject("SELECT count(*) FROM supplier_inventory_bindings WHERE tenant_id=? AND marketplace_connection_id=? AND id=?",Integer.class,s.account(),s.store(),bindingId)!=1)throw new IllegalArgumentException("This supplier SKU is unavailable.");
        if(orderItemId!=null&&jdbc.queryForObject("SELECT count(*) FROM supplier_order_commitments WHERE tenant_id=? AND marketplace_connection_id=? AND order_item_id=?",Integer.class,s.account(),s.store(),orderItemId)!=1)throw new IllegalArgumentException("This virtual order line is unavailable.");
        var events=jdbc.queryForList("""
            SELECT e.created_at AS at,e.event_kind AS kind,coalesce(o.amazon_order_id,'') AS "order",e.quantity,
              coalesce(b.seller_sku,'') AS source,e.detail
            FROM supplier_inventory_events e LEFT JOIN supplier_inventory_bindings b ON b.tenant_id=e.tenant_id AND b.id=e.binding_id
            LEFT JOIN supplier_order_commitments c ON c.tenant_id=e.tenant_id AND c.id=e.commitment_id
            LEFT JOIN amazon_order_items o ON o.tenant_id=c.tenant_id AND o.id=c.order_item_id
            WHERE e.tenant_id=? AND (e.marketplace_connection_id=? OR e.marketplace_connection_id IS NULL)
              AND (?::uuid IS NULL OR e.config_id=?) AND (?::uuid IS NULL OR e.binding_id=?)
              AND (?::uuid IS NULL OR c.order_item_id=?) ORDER BY e.created_at DESC,e.id DESC LIMIT 500
            """,s.account(),s.store(),configId,configId,bindingId,bindingId,orderItemId,orderItemId);
        var summary=jdbc.queryForMap("SELECT coalesce(sum(required_eaches),0) AS waiting,coalesce(sum(received_eaches),0) AS \"receivedAllocated\",coalesce(sum(greatest(required_eaches-received_eaches,0)),0) AS remaining FROM supplier_order_commitments WHERE tenant_id=? AND marketplace_connection_id=? AND stage<>'CANCELLED' AND (?::uuid IS NULL OR binding_id=?) AND (?::uuid IS NULL OR order_item_id=?) AND (?::uuid IS NULL OR binding_id IN (SELECT id FROM supplier_inventory_bindings WHERE tenant_id=? AND config_id=?))",s.account(),s.store(),bindingId,bindingId,orderItemId,orderItemId,configId,s.account(),configId);
        summary.put("unit","retail units");return Map.of("context",Map.of("account",s.account(),"store",s.store(),"market",s.market()),"summary",clean(summary),"events",clean(events));
    }
    private void event(Scope s,UUID config,UUID source,UUID binding,UUID commitment,String kind,BigDecimal quantity,Map<String,?> detail,UUID actor) {
        jdbc.update("INSERT INTO supplier_inventory_events(tenant_id,marketplace_connection_id,source_id,config_id,binding_id,commitment_id,event_kind,quantity,detail,actor_id) VALUES(?,?,?,?,?,?,?,?,?::jsonb,?)",s.account(),s.store(),source,config,binding,commitment,kind,quantity,json.writeValueAsString(detail),actor);
    }
    static Object clean(Object value) {
        if(value!=null&&value.getClass().getName().equals("org.postgresql.util.PGobject"))return new ObjectMapper().readTree(value.toString());
        if(value instanceof Timestamp t)return t.toInstant().toString();if(value instanceof java.sql.Date d)return d.toLocalDate().toString();if(value instanceof UUID u)return u.toString();if(value instanceof BigDecimal b)return b.toPlainString();
        if(value instanceof Map<?,?> map){var out=new LinkedHashMap<String,Object>();map.forEach((k,v)->out.put(k.toString(),clean(v)));return out;}if(value instanceof Collection<?> list)return list.stream().map(SupplierInventoryRepository::clean).toList();return value;
    }
    private static String required(String value,int max,String label) {String s=Objects.toString(value,"").strip();if(s.isEmpty()||s.length()>max||s.indexOf('\n')>=0||s.indexOf('\r')>=0)throw new IllegalArgumentException(label+" is required (up to "+max+" characters).");return s;}
}
