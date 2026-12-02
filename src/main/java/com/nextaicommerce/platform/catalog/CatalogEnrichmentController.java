package com.nextaicommerce.platform.catalog;

import jakarta.servlet.http.HttpSession;
import java.time.LocalDate;
import java.util.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import com.nextaicommerce.platform.web.WorkspaceAccessRepository;

@Controller
public class CatalogEnrichmentController {
 private final CatalogEnrichmentService facts;private final WorkspaceAccessRepository access;
 public CatalogEnrichmentController(CatalogEnrichmentService facts,WorkspaceAccessRepository access){this.facts=facts;this.access=access;}
 @ExceptionHandler(IllegalArgumentException.class) @ResponseBody @ResponseStatus(HttpStatus.BAD_REQUEST)
 public Map<String,String> invalid(IllegalArgumentException error){return Map.of("error",error.getMessage());}
 private void global(Authentication actor,HttpSession session){
  if(actor==null||actor.getAuthorities().stream().noneMatch(a->"ROLE_PLATFORM_ADMIN".equals(a.getAuthority())))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  Object selected=session.getAttribute("selectedTenantId");if(selected!=null&&!access.canOperateAccount(UUID.fromString(selected.toString()),actor.getName()))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
 }
 private UUID account(Authentication actor,HttpSession session,UUID store){
  Object selected=session.getAttribute("selectedTenantId");if(actor==null||selected==null)throw new ResponseStatusException(HttpStatus.FORBIDDEN);UUID tenant=UUID.fromString(selected.toString());
  if(!store.equals(session.getAttribute("selectedStoreId"))||!access.canOperateAccount(tenant,actor.getName()))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  boolean admin=actor.getAuthorities().stream().anyMatch(a->"ROLE_PLATFORM_ADMIN".equals(a.getAuthority()));
  boolean visible=access.listAccountOptions(actor.getName(),admin).stream().filter(a->tenant.equals(a.id())).flatMap(a->a.stores().stream()).anyMatch(s->store.equals(s.id())&&"AMAZON".equals(s.channel()));
  if(!visible)throw new ResponseStatusException(HttpStatus.FORBIDDEN);return tenant;
 }
 @GetMapping("/app/platform/catalog/products/{id}/facts") @ResponseBody
 public List<Map<String,Object>> publicFacts(@PathVariable UUID id,Authentication actor,HttpSession session){global(actor,session);return facts.publicFacts(id);}
 @GetMapping("/app/platform/catalog/products/{id}/account-facts/{store}") @ResponseBody
 public List<Map<String,Object>> privateFactsForGlobal(@PathVariable UUID id,@PathVariable UUID store,Authentication actor,HttpSession session){global(actor,session);return facts.privateFactsForGlobal(account(actor,session,store),store,id);}
 @PostMapping(value="/app/platform/catalog/products/{id}/facts",consumes="application/json") @ResponseBody
 public Map<String,UUID> publicFact(@PathVariable UUID id,@RequestBody CatalogEnrichmentService.Fact fact,Authentication actor,HttpSession session){global(actor,session);return Map.of("id",facts.savePublic(id,fact,actor.getName()));}
 @GetMapping("/app/catalog/enrichment/{store}/{candidate}") @ResponseBody
 public List<Map<String,Object>> privateFacts(@PathVariable UUID store,@PathVariable UUID candidate,Authentication actor,HttpSession session){return facts.privateFacts(account(actor,session,store),store,candidate);}
 @PostMapping(value="/app/catalog/enrichment/{store}/{candidate}",consumes="application/json") @ResponseBody
 public Map<String,UUID> privateFact(@PathVariable UUID store,@PathVariable UUID candidate,@RequestBody CatalogEnrichmentService.Fact fact,Authentication actor,HttpSession session){return Map.of("id",facts.savePrivate(account(actor,session,store),store,candidate,fact,actor.getName()));}
 @PostMapping(value="/app/platform/catalog/products/{id}/facts",consumes="application/x-www-form-urlencoded")
 public String form(@PathVariable UUID id,@RequestParam String field,@RequestParam String value,@RequestParam(defaultValue="") String unit,@RequestParam(defaultValue="") String basis,@RequestParam(defaultValue="") String market,@RequestParam(defaultValue="") String pack,@RequestParam String sourceReference,@RequestParam LocalDate checkedDate,@RequestParam(defaultValue="false") boolean identityVerified,@RequestParam(required=false) UUID supersedes,Authentication actor,HttpSession session,RedirectAttributes redirect){
  global(actor,session);try{facts.savePublic(id,new CatalogEnrichmentService.Fact(field,value,unit,basis,market,pack,"USER_INPUT",sourceReference,checkedDate,identityVerified,supersedes==null?"DRAFT":"CORRECTION",supersedes),actor.getName());redirect.addFlashAttribute("catalogSuccess","Proposed correction saved as a draft. Operational product values are unchanged.");}catch(IllegalArgumentException e){redirect.addFlashAttribute("catalogError",e.getMessage());}return "redirect:/app/platform/catalog";
 }
}
