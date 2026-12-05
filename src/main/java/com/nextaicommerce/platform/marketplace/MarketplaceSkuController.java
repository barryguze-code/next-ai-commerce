package com.nextaicommerce.platform.marketplace;

import com.nextaicommerce.platform.catalog.CatalogRepository;
import com.nextaicommerce.platform.web.AccountSelectionController;
import com.nextaicommerce.platform.web.PageController;
import com.nextaicommerce.platform.web.WorkspaceAccessRepository;
import jakarta.servlet.http.HttpSession;
import java.util.UUID;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import com.nextaicommerce.platform.collaboration.CollaborationRepository;

@Controller
public class MarketplaceSkuController {
    private static final Logger log=LoggerFactory.getLogger(MarketplaceSkuController.class);
    @org.springframework.beans.factory.annotation.Value("${app.amazon.fee-variance-ui-enabled:false}") private boolean feeVarianceUi;
    private final MarketplaceSkuRepository skus;
    @Autowired private MarketplaceWarehouseAvailability warehouseAvailability;
    @Autowired(required=false) private com.nextaicommerce.platform.fees.AmazonFeeVarianceRepository feeVariances;
    @Autowired private com.nextaicommerce.platform.orders.SkuRefundHistory refunds;
    @Autowired private com.nextaicommerce.platform.fba.FbaReadRepository fba;
    private final WorkspaceAccessRepository workspace;
    private final CatalogRepository catalog;
    @Autowired private MarketplaceMappingDraft mappingDraft;
    @Autowired(required=false) private MarketplaceSkuFamilies families;
    private CollaborationRepository collaboration;
    private com.nextaicommerce.platform.sync.AmazonManualListingSync listingSync;
    @Autowired(required=false) private com.nextaicommerce.platform.web.ShopifyConnectionService shopify;
    @Autowired(required=false) private com.nextaicommerce.platform.shopify.ShopifyCatalogJobs shopifyJobs;
    @Autowired(required=false) private ShopifySkuRepository shopifySkus;
    @Autowired(required=false) private com.nextaicommerce.platform.shopify.ShopifyOrderJobs shopifyOrders;
    @Autowired(required=false) private com.nextaicommerce.platform.shopify.ShopifyOrderReadRepository shopifyOrderReads;

    MarketplaceSkuController(MarketplaceSkuRepository skus, WorkspaceAccessRepository workspace,
            CatalogRepository catalog) {
        this.skus = skus;
        this.workspace = workspace;
        this.catalog = catalog;
    }
    @Autowired(required=false)
    void configureCollaboration(CollaborationRepository repository){this.collaboration=repository;}
    @Autowired(required=false)
    void configureListingSync(com.nextaicommerce.platform.sync.AmazonManualListingSync sync){this.listingSync=sync;}

    @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    @GetMapping("/app/marketplace-skus")
    String marketplaceSkus(@RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "ALL") String status,
            @RequestParam(defaultValue = "status") String sort,
            @RequestParam(defaultValue = "asc") String direction,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(required = false) Integer goToPage,
            @RequestParam(defaultValue = com.nextaicommerce.platform.web.TablePaging.DEFAULT_PARAMETER) int size,
            @RequestParam java.util.Map<String,String> filters, Authentication authentication, HttpSession session, Model model,
            @CookieValue(name="nextai.table.rows.marketplace-skus",defaultValue="") String amazonRows,
            @CookieValue(name="nextai.table.rows.shopify-marketplace-skus",defaultValue="") String shopifyRows) {
        if (!PageController.addTenantModel(session, model)) return "redirect:/app/select-account";
        PageController.addAccessModel(authentication, model);
        model.addAttribute("query", q == null ? "" : q.trim());
        model.addAttribute("selectedStatus", normalizeStatus(status));
        model.addAttribute("selectedSort", normalizeSort(sort));
        model.addAttribute("sortDirection", "desc".equalsIgnoreCase(direction)?"desc":"asc");
        model.addAttribute("selectedStoreName", session.getAttribute(AccountSelectionController.STORE_NAME));

        UUID tenantId = (UUID) session.getAttribute(AccountSelectionController.TENANT_ID);
        Object selectedStore = session.getAttribute(AccountSelectionController.STORE_ID);
        if (!(selectedStore instanceof UUID connectionId)) {
            model.addAttribute("storeSelectionRequired", true);
            model.addAttribute("chooseStore", true);
            return "marketplace-skus";
        }

        var connection = workspace.findConnection(tenantId, connectionId);
        if("AMAZON".equalsIgnoreCase(connection.channel()))model.addAttribute("skuUpdateTimezone",com.nextaicommerce.platform.sync.AmazonMarketplaceTime.zone(connection.marketplaceId()).getId());
        if ("SHOPIFY".equalsIgnoreCase(connection.channel())) {
            model.addAttribute("skuUpdateTimezone",workspace.connectionTimezone(tenantId,connectionId));
            boolean administrator=authentication!=null&&authentication.getAuthorities().stream()
                .anyMatch(a->"ROLE_PLATFORM_ADMIN".equals(a.getAuthority()))
                &&workspace.isCurrentPlatformAdmin(authentication.getName());
            boolean allowed=authentication!=null&&workspace.listAccountOptions(authentication.getName(),administrator).stream()
                .filter(a->a.id().equals(tenantId)).flatMap(a->a.stores().stream())
                .anyMatch(s->s.id().equals(connectionId)&&"SHOPIFY".equals(s.channel()));
            if(!allowed)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN,"Store access unavailable.");
            model.addAttribute("shopifySetup",shopify==null
                ?new com.nextaicommerce.platform.web.ShopifyConnectionService.SetupState(false,false)
                :shopify.setupState(tenantId,connectionId));
            if(shopifyJobs!=null&&shopifyJobs.enabled()){
                if(filters.entrySet().stream().anyMatch(e->e.getKey().startsWith("f_")&&!e.getValue().isBlank()))throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"Clear Amazon-only filters before viewing Shopify variants.");
                String nativeStatus=status==null?"ALL":status.toUpperCase(java.util.Locale.ROOT),nativeSort=SetHolder.SHOPIFY_SORTS.contains(sort)?sort:"listing";
                if(!java.util.Set.of("ALL","ACTIVE","DRAFT","ARCHIVED","UNLISTED","UNMAPPED").contains(nativeStatus))throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"Unsupported Shopify product status.");
                model.addAttribute("shopifyStatuses",java.util.List.of("ALL","ACTIVE","DRAFT","ARCHIVED","UNLISTED","UNMAPPED"));model.addAttribute("shopifyCatalogEnabled",true);model.addAttribute("shopifyJob",shopifyJobs.status(tenantId,connectionId));
                model.addAttribute("selectedStatus",nativeStatus);model.addAttribute("selectedSort",nativeSort);
                var shopifyPage=shopifySkus.list(tenantId,connectionId,q,nativeStatus,nativeSort,direction,goToPage==null?page:Math.max(0,goToPage-1),com.nextaicommerce.platform.web.TablePaging.preferred(size,filters.containsKey("size"),shopifyRows));
                var parts=shopifySkus.componentBatch(tenantId,connectionId,shopifyPage.rows().stream().map(ShopifySkuRepository.Row::id).toList());
                model.addAttribute("shopifyPage",shopifyPage);model.addAttribute("shopifyComponents",parts);model.addAttribute("shopifyAvailability",shopifySkus.availabilityBatch(tenantId,connectionId,shopifyPage.rows().stream().map(ShopifySkuRepository.Row::id).toList()));
                boolean orderReads=shopifyOrders!=null&&shopifyOrders.enabled();
                model.addAttribute("shopifyOrdersEnabled",orderReads);model.addAttribute("shopifyInitializationComplete",orderReads&&shopifyOrders.initialized(tenantId,connectionId));
                model.addAttribute("shopifyOrderJob",orderReads?shopifyOrders.status(tenantId,connectionId):null);
                model.addAttribute("shopifyWeekly",orderReads&&shopifyOrderReads!=null?shopifyOrderReads.weekly(tenantId,connectionId,shopifyPage.rows().stream().map(ShopifySkuRepository.Row::id).toList()):java.util.Map.of());
                model.addAttribute("shopifyThreads",collaboration==null?java.util.Map.of():collaboration.openSubjectSummaries(tenantId,"MARKETPLACE_SKU",shopifyPage.rows().stream().map(ShopifySkuRepository.Row::subjectKey).toList(),authentication.getName()));
                model.addAttribute("shopifyCounts",shopifySkus.counts(tenantId,connectionId));
                model.addAttribute("canSyncShopify",maySync(tenantId,connectionId,authentication));
            }
            return "marketplace-skus";
        }
        if (!"AMAZON".equalsIgnoreCase(connection.channel())) {
            model.addAttribute("unsupportedChannel", true);
            model.addAttribute("chooseStore", true);
            return "marketplace-skus";
        }

        // Resolve counts after the shared advice restores account/store context.
        if(feeVariances!=null&&feeVariances.visible())model.addAttribute("feeVarianceSkus",feeVariances.count(tenantId,connectionId,true));
        if(!feeVarianceUi&&filters.containsKey("f_fee_variance"))throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
        filters=MarketplaceSkuFilters.defaults(filters);
        model.addAttribute("selectedCondition",filters.get("f_condition"));
        model.addAttribute("selectedFulfillment",filters.getOrDefault("f_channel",""));
        var conditionOptions=SkuCondition.orderedOptions();
        model.addAttribute("conditionOptions",conditionOptions);
        String normalizedStatus = normalizeStatus(status);
        if(listingSync!=null && maySync(tenantId,connectionId,authentication))
            model.addAttribute("listingSync",listingSync.availability(tenantId,connectionId));
        model.addAttribute("inventoryStore",connectionId);
        model.addAttribute("canRefreshFbaInventory",maySync(tenantId,connectionId,authentication));
        model.addAttribute("selectedStatus", normalizedStatus);
        var readContext=skus.readContext(tenantId,connectionId);
        var policy=readContext.inventory();
        model.addAttribute("inventoryDecisions",policy.decisions());
        model.addAttribute("summary", skus.summary(tenantId, connectionId,readContext));
        model.addAttribute("insights", skus.insights(tenantId, connectionId));
        int requestedPage=goToPage==null?page:Math.max(0,goToPage-1);
        var skuPage=skus.list(tenantId, connectionId, q, normalizedStatus,
            normalizeSort(sort),"desc".equalsIgnoreCase(direction)?"desc":"asc",requestedPage, com.nextaicommerce.platform.web.TablePaging.preferred(size,filters.containsKey("size"),amazonRows),filters,readContext);
        model.addAttribute("skuPage",skuPage);
        var relationships=readContext.relationships();
        model.addAttribute("parentContexts",relationships.children());
        model.addAttribute("emptyParentContext",skuPage.total()==0?relationships.exactParent(q):null);
        var contextList=skuPage.rows();
        populateAmazonRows(tenantId,connectionId,policy,contextList,authentication,model);
        return "marketplace-skus";
    }
    private void populateAmazonRows(UUID tenantId,UUID connectionId,MarketplaceInventoryEligibility.Batch policy,
            List<MarketplaceSkuRepository.SkuView> contextList,Authentication authentication,Model model){
        model.addAttribute("supplierConfirmationTimes",skus.supplierConfirmationTimes(tenantId,connectionId,contextList.stream().map(MarketplaceSkuRepository.SkuView::sellerSku).toList()));
        var allStock=new java.util.LinkedHashMap<String,com.nextaicommerce.platform.fba.FbaReadRepository.Stock>();
        var stockKeys=contextList.stream().filter(MarketplaceSkuRepository.SkuView::fba).map(MarketplaceSkuRepository.SkuView::sellerSku).toList();
        for(int i=0;i<stockKeys.size();i+=1000)allStock.putAll(fba.stocks(tenantId,connectionId,stockKeys.subList(i,Math.min(i+1000,stockKeys.size()))));
        model.addAttribute("fbaStock",allStock);
        var warehouseStock=new java.util.LinkedHashMap<String,MarketplaceWarehouseAvailability.Availability>();
        var warehouseKeys=MarketplaceWarehouseAvailability.eligibleKeys(contextList,policy.decisions());
        try {
            for(int i=0;i<warehouseKeys.size();i+=1000)warehouseStock.putAll(warehouseAvailability.load(tenantId,connectionId,
                warehouseKeys.subList(i,Math.min(i+1000,warehouseKeys.size()))));
        } catch(RuntimeException failure) {
            warehouseStock.clear();
            log.warn("Physical warehouse availability could not be loaded for the visible Marketplace SKU page",failure);
        }
        model.addAttribute("warehouseAvailability",warehouseStock);

        model.addAttribute("refundHistory",refunds.fourWeeks(tenantId,connectionId,contextList.stream().map(row->row.sellerSku()).toList()));
        model.addAttribute("salesAsOf",java.time.Instant.now());
        model.addAttribute("threadsByMarketplaceSku",collaboration==null?java.util.Map.of():collaboration.openSubjectSummaries(
            tenantId,"MARKETPLACE_SKU",contextList.stream().map(MarketplaceSkuRepository.SkuView::sellerSku).toList(),authentication.getName()));
        model.addAttribute("mappingComponents",skus.mappingComponents(tenantId,connectionId,
            contextList.stream().map(MarketplaceSkuRepository.SkuView::sellerSku).toList()));
        model.addAttribute("vendors",Boolean.TRUE.equals(model.asMap().get("canEditCatalog"))
            ?catalog.listVendorChoices(tenantId):List.of());
    }
    @org.springframework.transaction.annotation.Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    @GetMapping("/app/marketplace-skus/family")
    String family(@RequestParam UUID account,@RequestParam UUID store,@RequestParam String sku,
            Authentication authentication,HttpSession session,Model model,jakarta.servlet.http.HttpServletResponse response){
        response.setHeader("Cache-Control","no-store");
        UUID tenant=requiredTenant(session),connection=requiredAmazonConnection(tenant,session);
        if(!tenant.equals(account)||!connection.equals(store)||sku.isBlank()||sku.length()>250)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"Store changed. Reopen this family.");
        boolean admin=authentication!=null&&authentication.getAuthorities().stream().anyMatch(a->"ROLE_PLATFORM_ADMIN".equals(a.getAuthority()))
            &&workspace.isCurrentPlatformAdmin(authentication.getName());
        if(authentication==null||workspace.listAccountOptions(authentication.getName(),admin).stream()
            .filter(a->a.id().equals(tenant)).flatMap(a->a.stores().stream()).noneMatch(s->s.id().equals(store)&&"AMAZON".equals(s.channel())))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN);
        if(!PageController.addTenantModel(session,model))throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT);
        PageController.addAccessModel(authentication,model);
        var context=skus.readContext(tenant,connection);
        var rows=families==null?List.<MarketplaceSkuRepository.SkuView>of():families.family(tenant,connection,sku,context);
        model.addAttribute("familyKey","family-"+java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(sku.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        model.addAttribute("familyChildren",rows);model.addAttribute("inventoryDecisions",context.inventory().decisions());
        model.addAttribute("parentContexts",context.relationships().children());model.addAttribute("inventoryStore",connection);
        populateAmazonRows(tenant,connection,context.inventory(),rows,authentication,model);
        return "marketplace-skus :: familyContent";
    }
    private static class SetHolder {static final java.util.Set<String> SHOPIFY_SORTS=java.util.Set.of("listing","sku","status","price","date","mapping");}

    @PostMapping("/app/marketplace-skus/sync")
    String syncListings(@RequestParam UUID expectedStore,Authentication authentication,HttpSession session,RedirectAttributes redirect) {
        UUID tenant=requiredTenant(session),connection=requiredAmazonConnection(tenant,session);
        if(!connection.equals(expectedStore)||!maySync(tenant,connection,authentication))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN);
        try {
            if(listingSync==null) throw new IllegalStateException("Amazon SKU sync is temporarily unavailable.");
            listingSync.request(tenant,connection);
            redirect.addFlashAttribute("mappingSuccess","Amazon SKU sync requested. It runs in the background after any current sync; refresh this page to see updated listings.");
        } catch(IllegalStateException ex) { redirect.addFlashAttribute("mappingError",ex.getMessage()); }
        return "redirect:/app/marketplace-skus";
    }

    public record ListingSyncState(boolean allowed,String message,boolean running,java.time.Instant lastCompleted,String stage,String statusLabel,String lastCheck,String error){}
    private static ListingSyncState listingState(com.nextaicommerce.platform.sync.AmazonManualListingSync.Availability state,String error){return new ListingSyncState(state.allowed(),state.message(),state.running(),state.lastCompleted(),state.stage(),state.statusLabel(),state.lastCheck(),error);}
    @GetMapping("/app/marketplace-skus/sync/status") @ResponseBody
    ListingSyncState listingSyncState(@RequestParam UUID store,Authentication authentication,HttpSession session){
        UUID tenant=requiredTenant(session),connection=requiredAmazonConnection(tenant,session);
        if(!connection.equals(store)||!maySync(tenant,connection,authentication))throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN);
        if(listingSync==null)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
        return listingState(listingSync.availability(tenant,connection),null);
    }
    @PostMapping(value="/app/marketplace-skus/sync",produces="application/json") @ResponseBody
    org.springframework.http.ResponseEntity<ListingSyncState> syncListingsJson(@RequestParam UUID expectedStore,Authentication authentication,HttpSession session){
        UUID tenant=requiredTenant(session),connection=requiredAmazonConnection(tenant,session);
        if(!connection.equals(expectedStore)||!maySync(tenant,connection,authentication))throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN);
        if(listingSync==null)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
        try{listingSync.request(tenant,connection);return org.springframework.http.ResponseEntity.ok(listingState(listingSync.availability(tenant,connection),null));}
        catch(IllegalStateException error){return org.springframework.http.ResponseEntity.status(409).body(listingState(listingSync.availability(tenant,connection),error.getMessage()));}
    }

    @Autowired(required=false) private com.nextaicommerce.platform.sync.FbaInventoryRefresh inventoryRefresh;
    @GetMapping("/app/marketplace-skus/fba-inventory") @ResponseBody
    Object inventoryState(@RequestParam UUID store,Authentication authentication,HttpSession session){
        var tenant=requiredTenant(session);var connection=requiredAmazonConnection(tenant,session);
        if(!connection.equals(store)||!maySync(tenant,connection,authentication))throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN);
        if(inventoryRefresh==null)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
        return inventoryRefresh.state(tenant,connection);
    }
    @PostMapping("/app/marketplace-skus/fba-inventory") @ResponseBody
    Object refreshInventory(@RequestParam UUID store,Authentication authentication,HttpSession session){
        var tenant=requiredTenant(session);var connection=requiredAmazonConnection(tenant,session);
        if(!connection.equals(store)||!maySync(tenant,connection,authentication))throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN);
        if(inventoryRefresh==null)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
        try{return java.util.Map.of("job",inventoryRefresh.request(tenant,connection));}
        catch(IllegalStateException|IllegalArgumentException e){throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,e.getMessage());}
    }

    private boolean maySync(UUID tenant,UUID connection,Authentication authentication) {
        if(authentication==null || !workspace.canOperateAccount(tenant,authentication.getName()))return false;
        boolean admin=authentication.getAuthorities().stream().anyMatch(a->"ROLE_PLATFORM_ADMIN".equals(a.getAuthority()));
        return workspace.listAccountOptions(authentication.getName(),admin).stream()
            .filter(a->a.id().equals(tenant)).flatMap(a->a.stores().stream()).anyMatch(s->s.id().equals(connection));
    }

    @GetMapping("/app/marketplace-skus/mappings/asin-preview") @ResponseBody
    MarketplaceSkuRepository.AsinMappingPreview asinPreview(@RequestParam String sku,HttpSession session,Authentication actor){
        var tenant=requiredTenant(session);var connection=requiredAmazonConnection(tenant,session);
        if(!maySync(tenant,connection,actor))throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN);
        return skus.asinMappingPreview(tenant,connection,sku);
    }

    @PostMapping("/app/marketplace-skus/mappings")
    String saveMapping(@RequestParam String sellerSku,@RequestParam Map<String,String> origin,
            @RequestParam(defaultValue="false") boolean replaceAsinMappings,@RequestParam(defaultValue="") String asinMappingRevision,
            @RequestParam(name="productId") List<String> productIds,
            @RequestParam(name="quantity") List<String> quantities,
            @RequestParam(defaultValue="") String q,@RequestParam(defaultValue="ALL") String status,
            @RequestParam(defaultValue="status") String sort,@RequestParam(defaultValue="asc") String direction,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="") String returnTo,
            HttpSession session,RedirectAttributes redirect,Authentication authentication){
        UUID tenantId=requiredTenant(session);UUID connectionId=requiredAmazonConnection(tenantId,session);
        verifyMappingWorkspace(origin,tenantId,connectionId);
        if(!maySync(tenantId,connectionId,authentication))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN);
        try{
            skus.saveMapping(tenantId,connectionId,sellerSku,productIds,quantities,replaceAsinMappings,asinMappingRevision);
            redirect.addFlashAttribute("mappingSuccess","Marketplace SKU mapping saved.");
        }catch(IllegalArgumentException e){redirect.addFlashAttribute("mappingError",e.getMessage());}
        catch(Exception e){log.error("Marketplace SKU mapping failed sellerSku={}",sellerSku,e);
            redirect.addFlashAttribute("mappingError","The mapping could not be saved. Nothing was changed; please try again.");}
        return safeReturn(returnTo,redirectView(q,status,sort,direction,page));
    }

    @GetMapping("/app/catalog/product-search")
    @ResponseBody
    List<CatalogProductOption> productSearch(@RequestParam(defaultValue="") String q,HttpSession session){
        UUID tenantId=requiredTenant(session);
        var items=catalog.searchAccountItems(tenantId,q,20);
        var images=catalog.pickerImages(tenantId,items.stream().map(CatalogRepository.AccountItemView::id).toList());
        return items.stream()
            .map(item->new CatalogProductOption(item.id(),item.name(),item.brand(),item.vendorItemCode(),
                item.identifier(),item.accountSku(),images.get(item.id()),item.expirationRequired()))
            .toList();
    }

    @Autowired private MarketplaceInventoryMovements inventoryMovements;
    @GetMapping("/app/marketplace-skus/inventory-movements") @ResponseBody
    org.springframework.http.ResponseEntity<MarketplaceInventoryMovements.Result> inventoryMovements(
            @RequestParam String sku,@RequestParam(required=false) UUID component,
            @RequestParam(defaultValue="false") boolean fba,@RequestParam(defaultValue="0") int page,
            @org.springframework.web.bind.annotation.RequestHeader("X-Workspace-Account") UUID account,
            @org.springframework.web.bind.annotation.RequestHeader("X-Workspace-Store") UUID store,HttpSession session){
        UUID tenant=requiredTenant(session),connection=requiredAmazonConnection(tenant,session);
        if(!tenant.equals(account)||!connection.equals(store))throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"Workspace changed. Reopen inventory movements.");
        try{return org.springframework.http.ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(inventoryMovements.read(tenant,connection,sku,component,fba,page));}
        catch(IllegalArgumentException error){throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"Mapping changed. Reopen inventory movements.");}
    }

    @GetMapping("/app/marketplace-skus/mappings/components")
    @ResponseBody
    List<MarketplaceSkuRepository.MappingComponentView> mappingComponents(@RequestParam String sku,HttpSession session){
        UUID tenantId=requiredTenant(session);UUID connectionId=requiredAmazonConnection(tenantId,session);
        return skus.mappingComponents(tenantId,connectionId,List.of(sku)).getOrDefault(sku,List.of());
    }

    @GetMapping("/app/marketplace-skus/mappings/draft") @ResponseBody
    MarketplaceMappingDraft.Suggestion mappingDraft(@RequestParam String sku,HttpSession session,Authentication authentication){
        UUID tenant=requiredTenant(session),connection=requiredAmazonConnection(tenant,session);
        if(!maySync(tenant,connection,authentication))throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN);
        return mappingDraft.suggest(tenant,sku);
    }

    @GetMapping("/app/marketplace-skus/mappings/ledger")
    String mappingLedger(@RequestParam String sku,@RequestParam String code,HttpSession session){
        var matches=mappingComponents(sku,session).stream()
            .filter(c->code.equals(c.vendorItemCode())||code.equals(c.accountSku())).map(c->c.itemId()).distinct().toList();
        if(matches.size()!=1)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND,"The mapped item changed. Refresh Orders and try again.");
        return "redirect:/app/inventory/ledger?itemId="+matches.getFirst();
    }

    record CatalogProductOption(UUID id,String name,String brand,String vendorItemCode,String identifier,
            String accountSku,String imageUrl,boolean expirationRequired){}

    @PostMapping("/app/marketplace-skus/mappings/clear")
    String clearMapping(@RequestParam String sellerSku,@RequestParam Map<String,String> origin,
            @RequestParam(defaultValue="") String q,@RequestParam(defaultValue="ALL") String status,
            @RequestParam(defaultValue="status") String sort,@RequestParam(defaultValue="asc") String direction,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="") String returnTo,HttpSession session,RedirectAttributes redirect){
        try{
            UUID tenantId=requiredTenant(session);UUID connectionId=requiredAmazonConnection(tenantId,session);
            verifyMappingWorkspace(origin,tenantId,connectionId);
            skus.clearMapping(tenantId,connectionId,sellerSku);
            redirect.addFlashAttribute("mappingSuccess","Mapping cleared. Automatic matching is paused for this SKU.");
        }catch(IllegalArgumentException e){redirect.addFlashAttribute("mappingError",e.getMessage());}
        catch(Exception e){log.error("Marketplace SKU mapping clear failed sellerSku={}",sellerSku,e);
            redirect.addFlashAttribute("mappingError","The mapping could not be cleared. Nothing was changed.");}
        return safeReturn(returnTo,redirectView(q,status,sort,direction,page));
    }

    private static String normalizeStatus(String status) {
        if (status == null) return "ALL";
        String normalized = status.trim().toUpperCase(java.util.Locale.ROOT);
        return java.util.Set.of("ALL", "ACTIVE", "OOS", "NEVER_SOLD", "INACTIVE", "AMAZON_PROBLEM", "DELETED", "UNMAPPED", "BUY_BOX_LOST").contains(normalized)
            ? normalized : "ALL";
    }

    private static String normalizeSort(String sort){
        return java.util.Set.of("listing","sku","status","price","buyBox","fulfillment","available",
            "fourWeek","fees","profit","catalog").contains(sort)?sort:"status";
    }

    private static UUID requiredTenant(HttpSession session){
        Object value=session.getAttribute(AccountSelectionController.TENANT_ID);
        if(value instanceof UUID tenantId)return tenantId;
        throw new IllegalArgumentException("Choose an account before mapping a marketplace SKU.");
    }
    private UUID requiredAmazonConnection(UUID tenantId,HttpSession session){
        Object value=session.getAttribute(AccountSelectionController.STORE_ID);
        if(!(value instanceof UUID connectionId))throw new IllegalArgumentException("Choose an Amazon store before mapping a marketplace SKU.");
        var connection=workspace.findConnection(tenantId,connectionId);
        if(!"AMAZON".equalsIgnoreCase(connection.channel()))throw new IllegalArgumentException("Choose an Amazon store before mapping a marketplace SKU.");
        return connectionId;
    }
    private static String redirectView(String q,String status,String sort,String direction,int page){
        String target=UriComponentsBuilder.fromPath("/app/marketplace-skus")
            .queryParam("q",q==null?"":q).queryParam("status",normalizeStatus(status))
            .queryParam("sort",normalizeSort(sort)).queryParam("direction","desc".equalsIgnoreCase(direction)?"desc":"asc")
            .queryParam("page",Math.max(0,page)).build().encode().toUriString();
        return "redirect:"+target;
    }
    static void verifyMappingWorkspace(Map<String,String> origin,UUID tenant,UUID connection){
        if(!"true".equals(origin.get("_mappingInline")))return;
        if(!tenant.toString().equals(origin.get("originAccount"))||!connection.toString().equals(origin.get("originStore")))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"Workspace changed. Refresh before saving the mapping.");
    }

    private static String safeReturn(String returnTo,String fallback){
        return returnTo!=null && returnTo.matches("/app/(?:orders|marketplace-skus|catalog|inventory(?:/fba-replenishment)?|receiving)(?:\\?[^\\r\\n]*)?") ? "redirect:"+returnTo : fallback;
    }
}
