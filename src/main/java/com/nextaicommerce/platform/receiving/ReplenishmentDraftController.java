package com.nextaicommerce.platform.receiving;

import com.nextaicommerce.platform.web.PageController;
import jakarta.servlet.http.HttpSession;
import java.util.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class ReplenishmentDraftController {
 private final com.nextaicommerce.platform.orders.SkuRefundHistory refunds;
 private final ReplenishmentSuggestions suggestions;
 @org.springframework.beans.factory.annotation.Autowired private ReplenishmentOtherProducts otherProducts;
 private final com.nextaicommerce.platform.catalog.CatalogRepository catalog;
 public ReplenishmentDraftController(ReplenishmentSuggestions suggestions,com.nextaicommerce.platform.catalog.CatalogRepository catalog,com.nextaicommerce.platform.orders.SkuRefundHistory refunds){this.suggestions=suggestions;this.catalog=catalog;this.refunds=refunds;}
 String draft(HttpSession session,Authentication auth,Model model,String q,int page,int size,String status){return draft(session,auth,model,q,page,size,status,"",Map.of("size",Integer.toString(size)),"");}
 @GetMapping("/app/inventory/replenishment")
 String draft(HttpSession session,Authentication auth,Model model,@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size,@RequestParam(defaultValue="forecast") String status,@CookieValue(name="nextai.table.rows.replenishment-draft",defaultValue="") String savedRows,@RequestParam Map<String,String> parameters,@RequestHeader(name="X-Replenishment-Page",defaultValue="") String pageRequest){
  if(!PageController.addTenantModel(session,model))return "redirect:/app/select-account";
  PageController.addAccessModel(auth,model);UUID tenant=(UUID)session.getAttribute("selectedTenantId");
  model.addAttribute("basketScope",tenant+":"+auth.getName());
  var snapshot=suggestions.snapshot(tenant);suggestions.ensureFresh(tenant);String search=q.trim().toLowerCase(Locale.ROOT);
  var all=snapshot==null?List.<Map<String,Object>>of():snapshot.items();
  String selected=Set.of("forecast","all","oos","low","healthy","overstock","other").contains(status)?status:"forecast";
  var filtered=selected.equals("other")?List.<Map<String,Object>>of():select(all,selected,search);
  int preferred=com.nextaicommerce.platform.web.TablePaging.preferred(size,parameters.containsKey("size"),savedRows);int pageSize=Set.of(25,50,100).contains(preferred)?preferred:25;
  var catalogue=selected.equals("other")?otherProducts.read(tenant,all,search,page,pageSize):null;
  long total=catalogue==null?filtered.size():catalogue.total();
  model.addAttribute("status",selected);model.addAttribute("forecastCount",all.stream().filter(r->((Number)r.get("cases")).longValue()>0).count());model.addAttribute("allCount",all.size());model.addAttribute("otherCount",catalogue==null?otherProducts.count(tenant,all):catalogue.allCount());
  int current=catalogue==null?Math.min(Math.max(0,page),Math.max(0,(filtered.size()-1)/pageSize)):catalogue.page(),start=current*pageSize;
  var visible=catalogue==null?filtered.subList(start,Math.min(start+pageSize,filtered.size())):catalogue.rows();
  model.addAttribute("items",visible);
  model.addAttribute("productRefundHistory",refunds.productFourWeeks(tenant,visible.stream().map(row->(UUID)row.get("id")).toList()));
  if(selected.equals("other")){model.addAttribute("lazySkus",true);model.addAttribute("skuCounts",otherProducts.skuCounts(tenant,visible.stream().map(row->(UUID)row.get("id")).toList()));model.addAttribute("skuRefundHistory",Map.of());}else addSkuRefunds(tenant,visible,model);
  model.addAttribute("q",q);model.addAttribute("page",current);model.addAttribute("more",start+pageSize<total);
  model.addAttribute("pageSize",pageSize);model.addAttribute("pageMax",Math.toIntExact(Math.max(1,(total+pageSize-1)/pageSize)));
  model.addAttribute("generatedAt",snapshot==null?null:snapshot.generatedAt());model.addAttribute("pending",snapshot==null||suggestions.pending(tenant)||snapshot!=suggestions.snapshot(tenant));
  model.addAttribute("forecastError",suggestions.error(tenant));

  var counts=new HashMap<String,Long>();for(String category:List.of("oos","low","healthy","overstock"))counts.put(category,all.stream().filter(r->category.equals(r.get("status"))).count());model.addAttribute("counts",counts);
  if(!tenant.equals(session.getAttribute("selectedTenantId")))throw new ResponseStatusException(HttpStatus.CONFLICT,"Workspace changed. Retry from the current account.");
  if(selected.equals("other")&&pageRequest.equals("rows"))return "replenishment-draft :: purchasingPage";
  model.addAttribute("configuration",suggestions.configuration(tenant));model.addAttribute("vendors",suggestions.vendors(tenant));model.addAttribute("locations",catalog.listLocations(tenant));
  return "replenishment-draft";
 }
 private void addSkuRefunds(UUID tenant,List<Map<String,Object>> items,Model model){
  var history=new HashMap<String,String>();var grouped=new HashMap<UUID,Set<String>>();for(var item:items)for(Object raw:(List<?>)item.get("skus")){var sku=(Map<?,?>)raw;if(sku.get("connection_id") instanceof UUID connection)grouped.computeIfAbsent(connection,key->new HashSet<>()).add((String)sku.get("sku"));}
  grouped.forEach((connection,keys)->refunds.fourWeeks(tenant,connection,keys).forEach((sku,value)->history.put(connection+":"+sku,value)));model.addAttribute("skuRefundHistory",history);
 }
 @GetMapping("/app/inventory/replenishment/items/{item}/skus")
 String skuDetails(HttpSession session,Authentication auth,Model model,@PathVariable UUID item){
  if(auth==null||!auth.isAuthenticated()||auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken||!(session.getAttribute("selectedTenantId") instanceof UUID tenant))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  PageController.addAccessModel(auth,model);var snapshot=suggestions.snapshot(tenant);var row=otherProducts.details(tenant,item,snapshot==null?List.of():snapshot.items());model.addAttribute("items",List.of(row));model.addAttribute("basketScope",tenant+":"+auth.getName());addSkuRefunds(tenant,List.of(row),model);
  if(!tenant.equals(session.getAttribute("selectedTenantId")))throw new ResponseStatusException(HttpStatus.CONFLICT,"Workspace changed.");return "replenishment-draft :: skuDetails";
 }
 static List<Map<String,Object>> select(List<Map<String,Object>> all,String selected,String search){
  return all.stream().filter(r->((Number)r.get("demand")).doubleValue()>0)
   .filter(r->selected.equals("all")||(selected.equals("forecast")?((Number)r.get("cases")).longValue()>0:selected.equals(r.get("status"))))
   .filter(r->(r.get("name")+" "+r.get("code")+" "+r.get("vendor_code")).toLowerCase(Locale.ROOT).contains(search))
   .sorted(Comparator.<Map<String,Object>>comparingDouble(r->((Number)r.get("demand")).doubleValue()).reversed().thenComparing(r->r.get("id").toString())).toList();
 }
 @GetMapping("/app/inventory/replenishment/forecast-state") @ResponseBody
 Map<String,Object> forecastState(HttpSession session){
  if(!(session.getAttribute("selectedTenantId") instanceof UUID tenant))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  var snapshot=suggestions.snapshot(tenant);String error=suggestions.error(tenant);
  return Map.of("pending",suggestions.pending(tenant),"ready",snapshot!=null,"failed",error!=null);
 }
 @GetMapping("/app/inventory/replenishment/download")
 @ResponseBody
 org.springframework.http.ResponseEntity<String> download(HttpSession session,@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="forecast") String status){
  UUID tenant=(UUID)session.getAttribute("selectedTenantId");
  if(tenant==null)throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  var snapshot=suggestions.snapshot(tenant);
  if(snapshot==null)throw new ResponseStatusException(HttpStatus.CONFLICT,"Forecast is still being prepared");
  if("other".equals(status))return org.springframework.http.ResponseEntity.ok().header("Content-Type","text/csv; charset=UTF-8").header("Content-Disposition","attachment; filename=\"replenishment-other-products.csv\"").body(csv(otherProducts.export(tenant,snapshot.items(),q)));
  String selected=Set.of("forecast","all","oos","low","healthy","overstock").contains(status)?status:"forecast";
  return org.springframework.http.ResponseEntity.ok().header("Content-Type","text/csv; charset=UTF-8")
   .header("Content-Disposition","attachment; filename=\"replenishment.csv\"")
   .body(csv(select(snapshot.items(),selected,q.trim().toLowerCase(Locale.ROOT))));
 }
 static String csv(List<Map<String,Object>> rows){
  StringBuilder result=new StringBuilder("Item code,Vendor,UPC / EAN,Case qty (suggested),Replenish to buy (eaches)\r\n");
  for(var row:rows){
   var fields=new ArrayList<String>();
   for(String key:List.of("code","vendor_code","upc","cases","suggested_each")){
    Object value=Boolean.FALSE.equals(row.get("planning_available"))&&Set.of("cases","suggested_each").contains(key)?null:row.get(key);
    String text=value instanceof Number?new java.math.BigDecimal(value.toString()).stripTrailingZeros().toPlainString():Objects.toString(value,"");
    if(text.matches("(?s)^[\\s]*[=+@-].*")||text.startsWith("\t")||text.startsWith("\r"))text="'"+text;
    fields.add("\""+text.replace("\"","\"\"")+"\"");
   }
   result.append(String.join(",",fields)).append("\r\n");
  }
  return result.toString();
 }
 @PostMapping("/app/inventory/replenishment/case-size")
 String caseSize(HttpSession session,Authentication auth,Model model,@RequestParam UUID itemId,@RequestParam(required=false) Integer units,RedirectAttributes redirect){
  UUID tenant=(UUID)session.getAttribute("selectedTenantId");if(tenant==null)return "redirect:/app/select-account";
  PageController.addAccessModel(auth,model);if(!Boolean.TRUE.equals(model.getAttribute("canEditCatalog")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  try{suggestions.saveCaseSize(tenant,itemId,units);redirect.addFlashAttribute("planningMessage","Account case size saved. Forecast refreshes within a minute; master catalogue is unchanged.");}
  catch(IllegalArgumentException e){redirect.addFlashAttribute("planningMessage",e.getMessage());}
  return "redirect:/app/inventory/replenishment";
 }
 @PostMapping(value="/app/inventory/replenishment/case-size",params="inline=true")
 @ResponseBody
 Map<String,Object> inlineCaseSize(HttpSession session,Authentication auth,Model model,@RequestParam UUID itemId,@RequestParam(required=false) Integer units){
  UUID tenant=(UUID)session.getAttribute("selectedTenantId");
  if(tenant==null)throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  PageController.addAccessModel(auth,model);
  if(!Boolean.TRUE.equals(model.getAttribute("canEditCatalog")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  try{suggestions.saveCaseSize(tenant,itemId,units);return suggestions.caseSizePreview(tenant,itemId);}
  catch(IllegalArgumentException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,e.getMessage());}
 }
 @PostMapping("/app/inventory/replenishment/settings")
 String settings(HttpSession session,Authentication auth,Model model,@RequestParam int low,@RequestParam int target,@RequestParam int overstock,@RequestParam Map<String,String> form,RedirectAttributes redirect){
  UUID tenant=(UUID)session.getAttribute("selectedTenantId");if(tenant==null)return "redirect:/app/select-account";
  PageController.addAccessModel(auth,model);if(!Boolean.TRUE.equals(model.getAttribute("canEditCatalog")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  try{suggestions.save(tenant,auth.getName(),low,target,overstock,form);redirect.addFlashAttribute("planningMessage","Settings saved. Suggestions will refresh within one minute.");}
  catch(IllegalArgumentException e){redirect.addFlashAttribute("planningMessage",e.getMessage());}
  return "redirect:/app/inventory/replenishment";
 }
 @PostMapping("/app/inventory/replenishment/refresh")
 String refresh(HttpSession session,Authentication auth,Model model,RedirectAttributes redirect,@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="forecast") String status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size){
  UUID tenant=(UUID)session.getAttribute("selectedTenantId");if(tenant==null)return "redirect:/app/select-account";
  PageController.addAccessModel(auth,model);if(!Boolean.TRUE.equals(model.getAttribute("canEditCatalog")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  suggestions.requestRefresh(tenant);
  redirect.addFlashAttribute("planningMessage","Forecast queued. Preparation starts within one minute; your last forecast stays visible.");
  return "redirect:"+org.springframework.web.util.UriComponentsBuilder.fromPath("/app/inventory/replenishment").queryParam("q",q).queryParam("status",status).queryParam("page",Math.max(0,page)).queryParam("size",size).build().encode().toUriString();
 }
}
