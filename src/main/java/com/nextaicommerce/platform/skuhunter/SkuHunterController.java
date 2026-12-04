package com.nextaicommerce.platform.skuhunter;

import java.util.*;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.security.core.Authentication;
import org.springframework.ui.Model;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import com.nextaicommerce.platform.web.*;

@Controller
@RequestMapping("/app/sku-hunter")
public class SkuHunterController {
 @org.springframework.beans.factory.annotation.Autowired(required=false) private com.nextaicommerce.platform.skuhunter.nativeworkbook.NativeShippingTemplateRevision shippingRevision;
 @org.springframework.beans.factory.annotation.Autowired(required=false) private com.nextaicommerce.platform.skuhunter.nativeworkbook.NativeProductFactRevision productFactRevision;
 @org.springframework.beans.factory.annotation.Autowired(required=false) private com.nextaicommerce.platform.skuhunter.nativeworkbook.NativeUploadReadiness uploadReadiness;
 @org.springframework.beans.factory.annotation.Autowired(required=false) private com.nextaicommerce.platform.skuhunter.nativeworkbook.NativeUploadPreparation uploadPreparation;
 private final WorkspaceAccessRepository workspace;private final SkuHunterRepository hunter;private SkuHunterFiles files;private SkuHunterWorkspace hunterWorkspace;
 public SkuHunterController(WorkspaceAccessRepository workspace,SkuHunterRepository hunter){this.workspace=workspace;this.hunter=hunter;}
 @org.springframework.beans.factory.annotation.Autowired public SkuHunterController(WorkspaceAccessRepository workspace,SkuHunterRepository hunter,SkuHunterFiles files,SkuHunterWorkspace hunterWorkspace){this(workspace,hunter);this.files=files;this.hunterWorkspace=hunterWorkspace;}
 record Scope(UUID tenant,UUID store,String market){}
 Scope scope(HttpSession session,Authentication actor,boolean write){
  if(actor==null||!(session.getAttribute(AccountSelectionController.TENANT_ID) instanceof UUID tenant)
    ||!(session.getAttribute(AccountSelectionController.STORE_ID) instanceof UUID store))throw new ResponseStatusException(HttpStatus.CONFLICT,"Choose an Amazon store first.");
  boolean admin=actor.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_PLATFORM_ADMIN"));
  boolean allowed=workspace.listAccountOptions(actor.getName(),admin).stream().filter(a->a.id().equals(tenant)).flatMap(a->a.stores().stream()).anyMatch(s->s.id().equals(store)&&"AMAZON".equals(s.channel()));
  if(!allowed||write&&!workspace.canOperateAccount(tenant,actor.getName()))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Access to this Amazon store is required.");
  return new Scope(tenant,store,workspace.findConnection(tenant,store).marketplaceId());
 }
 @GetMapping
 String page(@RequestParam(defaultValue="FBM") String tab,@RequestParam(required=false) UUID file,HttpSession session,Authentication actor,Model model){
  if(!PageController.addTenantModel(session,model))return "redirect:/app/select-account";
  if(actor!=null&&session.getAttribute(AccountSelectionController.TENANT_ID) instanceof UUID tenant&&session.getAttribute(AccountSelectionController.STORE_ID) instanceof UUID store){
   boolean admin=actor.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_PLATFORM_ADMIN"));
   var selected=workspace.listAccountOptions(actor.getName(),admin).stream().filter(a->a.id().equals(tenant)).flatMap(a->a.stores().stream()).filter(connection->connection.id().equals(store)).findFirst();
   if(selected.isPresent()&&!"AMAZON".equals(selected.get().channel())){PageController.addAccessModel(actor,model);model.addAttribute("hunterStoreSelectionRequired",true);model.addAttribute("canWork",false);return "sku-hunter";}
  }
  try{var s=scope(session,actor,false);PageController.addAccessModel(actor,model);String chosen=SkuHunterWorkspace.tab(tab);if(file!=null){var selected=files.list(s.tenant(),s.store()).stream().filter(f->f.id().equals(file)).findFirst();if(selected.isEmpty())model.addAttribute("hunterFileNotice","The requested file is not available in the current research run. Current results are shown below.");if(selected.isPresent())chosen=selected.get().kind().equals("ASIN_REVIEW")||selected.get().fulfillment().equals("MIXED")?"EXISTING":selected.get().fulfillment().equals("FBA")?"FBA":"FBM";}model.addAttribute("hunterScope",s.tenant()+":"+s.store());model.addAttribute("selectedAccountId",s.tenant());model.addAttribute("canEditSupplierInventory",workspace.canOperateAccount(s.tenant(),actor.getName()));model.addAttribute("hunterAmazonDomain",com.nextaicommerce.platform.marketplace.MarketplaceLinks.amazonDomain(s.market()));model.addAttribute("hunterMarketplace",s.market());model.addAttribute("hunterView",hunterWorkspace.summary(s.tenant(),s.store(),s.market(),chosen));model.addAttribute("canWork",workspace.canOperateAccount(s.tenant(),actor.getName()));return "sku-hunter";}
  catch(ResponseStatusException e){if(e.getStatusCode().value()==409)return "redirect:/app/select-account";throw e;}
 }
 @GetMapping("/families/{key}")
 String family(@PathVariable String key,@RequestParam String tab,@RequestParam String revision,@RequestParam String originScope,HttpSession session,Authentication actor,Model model,jakarta.servlet.http.HttpServletResponse response){
  response.setHeader("Cache-Control","no-store");var s=scope(session,actor,false);origin(s,originScope);SkuHunterWorkspace.Family result;try{result=hunterWorkspace.family(s.tenant(),s.store(),s.market(),SkuHunterWorkspace.tab(tab),key,revision);}catch(IllegalArgumentException error){throw new ResponseStatusException(error.getMessage().contains("changed")?HttpStatus.CONFLICT:HttpStatus.NOT_FOUND,error.getMessage());}
  model.addAttribute("hunterView",result.view());model.addAttribute("group",result.group());model.addAttribute("canWork",workspace.canOperateAccount(s.tenant(),actor.getName()));model.addAttribute("hunterAmazonDomain",com.nextaicommerce.platform.marketplace.MarketplaceLinks.amazonDomain(s.market()));model.addAttribute("hunterMarketplace",s.market());return "fragments/sku-hunter-family :: family";
 }
 @GetMapping({"/files/{id}/readiness","/files/{id}/completion"}) @ResponseBody Map<String,Object> readiness(@PathVariable UUID id,@RequestParam String originScope,HttpSession session,Authentication actor,jakarta.servlet.http.HttpServletResponse response){response.setHeader("Cache-Control","no-store");var s=scope(session,actor,false);origin(s,originScope);return uploadReadiness.inspect(s.tenant(),s.store(),id);}
 @PostMapping("/files/{id}/prepare-upload") @ResponseBody Map<String,Object> prepareUpload(@PathVariable UUID id,@RequestBody com.nextaicommerce.platform.skuhunter.nativeworkbook.NativeUploadPreparation.Request request,HttpSession session,Authentication actor){var s=scope(session,actor,true);origin(s,request.originScope());return uploadPreparation.prepare(s.tenant(),s.store(),s.market(),id,request,actor.getName());}
 record ShippingSelection(String shippingTemplate,String expectedSha,String originScope){}
 private void origin(Scope s,String expected){if(!Objects.equals(s.tenant()+":"+s.store(),expected))throw new ResponseStatusException(HttpStatus.CONFLICT,"The selected account or store changed. Reopen SKU Hunter.");}
 record ProductFactSelection(String originScope,String expectedSha,String factsSha256){}
 @GetMapping("/files/{id}/product-fact-revision") @ResponseBody Map<String,Object> productFactOptions(@PathVariable UUID id,@RequestParam String originScope,HttpSession session,Authentication actor){var s=scope(session,actor,false);origin(s,originScope);return productFactRevision.options(s.tenant(),s.store(),id);}
 @PostMapping("/files/{id}/product-fact-revision") @ResponseBody Map<String,Object> productFactRevision(@PathVariable UUID id,@RequestBody ProductFactSelection request,HttpSession session,Authentication actor){var s=scope(session,actor,true);origin(s,request.originScope());return productFactRevision.prepare(s.tenant(),s.store(),s.market(),id,request.expectedSha(),request.factsSha256(),actor.getName());}
 @GetMapping("/files/{id}/shipping-templates") @ResponseBody Map<String,Object> shippingTemplates(@PathVariable UUID id,@RequestParam String originScope,HttpSession session,Authentication actor){var s=scope(session,actor,false);origin(s,originScope);return shippingRevision.options(s.tenant(),s.store(),s.market(),id);}
 @PostMapping("/files/{id}/shipping-template-revision") @ResponseBody Map<String,Object> shippingRevision(@PathVariable UUID id,@RequestBody ShippingSelection request,HttpSession session,Authentication actor){var s=scope(session,actor,true);origin(s,request.originScope());return shippingRevision.prepare(s.tenant(),s.store(),s.market(),id,request.expectedSha(),request.shippingTemplate(),actor.getName());}
 @PostMapping("/files/{id}/template")
 ResponseEntity<byte[]> downloadFile(@PathVariable UUID id,HttpSession session,Authentication actor){var s=scope(session,actor,true);var f=files.artifact(s.tenant(),s.store(),id);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Template-SHA256",f.sha()).header("X-Template-File-Id",id.toString()).header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(f.filename()).build().toString()).contentType(MediaType.parseMediaType(f.mime())).body(f.bytes());}
 @PostMapping("/files/{id}/original")
 ResponseEntity<byte[]> downloadOriginal(@PathVariable UUID id,HttpSession session,Authentication actor){var s=scope(session,actor,true);var f=files.historicalArtifact(s.tenant(),s.store(),s.market(),id);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Template-SHA256",f.sha()).header("X-Template-File-Id",id.toString()).header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(f.filename()).build().toString()).contentType(MediaType.parseMediaType(f.mime())).body(f.bytes());}
 record FileStart(String reason,String artifactSha,UUID candidateId){}
 @PostMapping("/files/{id}/start") @ResponseBody
 Map<String,Object> startFile(@PathVariable UUID id,@RequestBody FileStart request,HttpSession session,Authentication actor){scope(session,actor,true);throw new ResponseStatusException(HttpStatus.GONE,"SKU Hunter downloads no longer create or update Collaboration tasks.");}
 record FileClose(String closeReason){}
 @PostMapping("/files/{id}/complete") @ResponseBody
 Map<String,Boolean> completeFile(@PathVariable UUID id,@RequestBody(required=false) FileClose request,HttpSession session,Authentication actor){scope(session,actor,true);throw new ResponseStatusException(HttpStatus.GONE,"SKU Hunter downloads no longer create or update Collaboration tasks.");}
 @PostMapping("/files/{id}/reopen") @ResponseBody
 Map<String,Boolean> reopenFile(@PathVariable UUID id,HttpSession session,Authentication actor){scope(session,actor,true);throw new ResponseStatusException(HttpStatus.GONE,"SKU Hunter downloads no longer create or update Collaboration tasks.");}
 record Acknowledge(String sellerSku){}
 @PostMapping("/candidates/{id}/acknowledge") @ResponseBody
 Map<String,Boolean> acknowledge(@PathVariable UUID id,@RequestBody Acknowledge request,HttpSession session,Authentication actor){scope(session,actor,true);throw new ResponseStatusException(HttpStatus.GONE,"SKU Hunter status is confirmed by synchronized exact SKU evidence.");}
 @GetMapping("/matches/{id}/estimate") @ResponseBody
 SkuHunterWorkspace.FileEstimate matchEstimate(@PathVariable UUID id,HttpSession session,Authentication actor){var s=scope(session,actor,false);return hunterWorkspace.matchEstimate(s.tenant(),s.store(),s.market(),id);}
 @GetMapping("/files/{id}/candidates/{candidate}/estimate") @ResponseBody
 SkuHunterWorkspace.FileEstimate fileEstimate(@PathVariable UUID id,@PathVariable UUID candidate,HttpSession session,Authentication actor){var s=scope(session,actor,false);return hunterWorkspace.estimate(s.tenant(),s.store(),s.market(),id,candidate);}
 @GetMapping("/{id}/candidates/{candidate}/estimate") @ResponseBody
 Object estimate(@PathVariable UUID id,@PathVariable UUID candidate,HttpSession session,Authentication actor){var s=scope(session,actor,false);return hunterWorkspace.candidateEstimate(s.tenant(),s.store(),s.market(),id,candidate);}
 @GetMapping("/{id}/logo")
 ResponseEntity<byte[]> logo(@PathVariable UUID id,HttpSession session,Authentication actor){var s=scope(session,actor,false);var f=hunter.logo(s.tenant(),s.store(),id);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(f.mime())).body(f.bytes());}
 @PostMapping("/{id}/template")
 ResponseEntity<byte[]> download(@PathVariable UUID id,HttpSession session,Authentication actor){
  var s=scope(session,actor,true);var f=hunter.artifact(s.tenant(),s.store(),id,s.market());
  return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Template-SHA256",f.sha())
   .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(f.filename()).build().toString())
   .contentType(MediaType.parseMediaType(f.mime())).body(f.bytes());
 }
 record Start(String reason,String artifactSha,UUID candidateId){}
 @PostMapping("/{id}/start") @ResponseBody
 Map<String,Object> start(@PathVariable UUID id,@RequestBody Start request,HttpSession session,Authentication actor){scope(session,actor,true);throw new ResponseStatusException(HttpStatus.GONE,"SKU Hunter downloads no longer create or update Collaboration tasks.");}
 @PostMapping("/{id}/complete") @ResponseBody
 Map<String,Boolean> complete(@PathVariable UUID id,HttpSession session,Authentication actor){scope(session,actor,true);throw new ResponseStatusException(HttpStatus.GONE,"SKU Hunter downloads no longer create or update Collaboration tasks.");}
 @PostMapping("/{id}/reopen") @ResponseBody
 Map<String,Boolean> reopen(@PathVariable UUID id,HttpSession session,Authentication actor){scope(session,actor,true);throw new ResponseStatusException(HttpStatus.GONE,"SKU Hunter downloads no longer create or update Collaboration tasks.");}
 @ExceptionHandler(IllegalArgumentException.class)
 ResponseEntity<Map<String,String>> invalid(IllegalArgumentException e){return ResponseEntity.badRequest().body(Map.of("error",e.getMessage()));}
}
