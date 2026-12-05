package com.nextaicommerce.platform.orders;
import com.nextaicommerce.platform.web.*;import jakarta.servlet.http.HttpSession;import java.util.*;
import org.springframework.stereotype.Controller;import org.springframework.security.core.Authentication;import org.springframework.web.bind.annotation.*;import org.springframework.http.*;import org.springframework.web.server.ResponseStatusException;
@Controller
public class OrderSummaryController {
 @org.springframework.beans.factory.annotation.Value("${app.amazon.fee-variance-ui-enabled:false}")private boolean feeVarianceUi;
 @org.springframework.beans.factory.annotation.Autowired private OrderSummaryChartService charts;
 @org.springframework.beans.factory.annotation.Autowired private OrderSummaryHourlyService hourly;
 @org.springframework.beans.factory.annotation.Autowired private OrderSummaryReadCache chartCache;
 @org.springframework.beans.factory.annotation.Autowired private OrderSummaryWarmer chartWarmer;
 private final OrderSummaryService summaries;private final WorkspaceAccessRepository access;
 @org.springframework.beans.factory.annotation.Value("${app.shopify.orders.enabled:false}")private boolean shopifyEnabled;
 public OrderSummaryController(OrderSummaryService s,WorkspaceAccessRepository a){summaries=s;access=a;}
 @GetMapping("/app/orders/summary")@ResponseBody
 ResponseEntity<OrderSummaryService.Result> summary(@RequestParam UUID expectedAccount,@RequestParam UUID expectedStore,@RequestParam(defaultValue="ALL")String status,@RequestParam(defaultValue="")String q,@RequestParam Map<String,String> parameters,HttpSession session,Authentication auth){
  if(auth==null||!auth.isAuthenticated())throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  if(!expectedAccount.equals(session.getAttribute(AccountSelectionController.TENANT_ID))||!expectedStore.equals(session.getAttribute(AccountSelectionController.STORE_ID)))throw new ResponseStatusException(HttpStatus.CONFLICT,"Workspace changed. Open the summary again.");
  boolean admin=auth.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_PLATFORM_ADMIN"))&&access.isCurrentPlatformAdmin(auth.getName());
  if(access.listAccountOptions(auth.getName(),admin).stream().filter(a->a.id().equals(expectedAccount)).flatMap(a->a.stores().stream()).noneMatch(s->s.id().equals(expectedStore)))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  var identity=access.findConnection(expectedAccount,expectedStore);String provider=identity.channel();if("SHOPIFY".equals(provider)&&!shopifyEnabled)throw new ResponseStatusException(HttpStatus.NOT_FOUND);
  String selected=status.toUpperCase(Locale.ROOT);if(q.length()>250)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  if("AMAZON".equals(provider)&&!OrderRepository.TAB_KEYS.contains(selected)||"SHOPIFY".equals(provider)&&!com.nextaicommerce.platform.shopify.ShopifyOrderReadRepository.TABS.contains(selected))throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  if(!feeVarianceUi&&parameters.containsKey("f_fee_variance"))throw new ResponseStatusException(HttpStatus.NOT_FOUND);
  try{var filters=OrderSmartFilters.clean(parameters);if("SHOPIFY".equals(provider)&&filters.keySet().stream().anyMatch(k->k.startsWith("f_")))throw new IllegalArgumentException("This summary does not support Amazon-specific filters.");var result=summaries.read(expectedAccount,expectedStore,provider,access.connectionTimezone(expectedAccount,expectedStore),selected,q,filters,"true".equals(parameters.get("compact")));
   if(!expectedAccount.equals(session.getAttribute(AccountSelectionController.TENANT_ID))||!expectedStore.equals(session.getAttribute(AccountSelectionController.STORE_ID)))throw new ResponseStatusException(HttpStatus.CONFLICT,"Workspace changed.");
   return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
  }catch(IllegalArgumentException invalid){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,invalid.getMessage());}
 }
 @GetMapping("/app/orders/summary/chart")@ResponseBody
 ResponseEntity<?> chart(@RequestParam UUID expectedAccount,@RequestParam UUID expectedStore,@RequestParam(defaultValue="30d")String range,@RequestParam(required=false)UUID refreshAfter,HttpSession session,Authentication auth){
  if(auth==null||!auth.isAuthenticated())throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  if(!expectedAccount.equals(session.getAttribute(AccountSelectionController.TENANT_ID))||!expectedStore.equals(session.getAttribute(AccountSelectionController.STORE_ID)))throw new ResponseStatusException(HttpStatus.CONFLICT,"Workspace changed. Open the summary again.");
  boolean admin=auth.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_PLATFORM_ADMIN"))&&access.isCurrentPlatformAdmin(auth.getName());
  if(access.listAccountOptions(auth.getName(),admin).stream().filter(a->a.id().equals(expectedAccount)).flatMap(a->a.stores().stream()).noneMatch(s->s.id().equals(expectedStore)))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  var identity=access.findConnection(expectedAccount,expectedStore);if("SHOPIFY".equals(identity.channel())&&!shopifyEnabled)throw new ResponseStatusException(HttpStatus.NOT_FOUND);
  try{String timezone=access.connectionTimezone(expectedAccount,expectedStore);var day=java.time.LocalDate.now(java.time.ZoneId.of(timezone));var result=chartCache.getPeriod(expectedAccount,expectedStore,identity.channel(),timezone,day,"period:"+range,refreshAfter,()->charts.read(expectedAccount,expectedStore,identity.channel(),timezone,range,day));
   if(!expectedAccount.equals(session.getAttribute(AccountSelectionController.TENANT_ID))||!expectedStore.equals(session.getAttribute(AccountSelectionController.STORE_ID)))throw new ResponseStatusException(HttpStatus.CONFLICT,"Workspace changed.");
   chartWarmer.register(expectedAccount,expectedStore,identity.channel(),range);
   return ResponseEntity.ok().cacheControl(CacheControl.noStore())
    .header("X-Order-Summary-Snapshot",result.token().toString())
    .header("X-Order-Summary-Updated-At",result.completedAt().toString())
    .header("X-Order-Summary-Stale",Boolean.toString(result.stale()))
    .header("X-Order-Summary-Cache",result.state()).body(result.value());
  }catch(IllegalArgumentException invalid){return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,invalid.getMessage()));}
 }
 @GetMapping("/app/orders/summary/hourly")@ResponseBody
 ResponseEntity<?> hourly(@RequestParam UUID expectedAccount,@RequestParam UUID expectedStore,@RequestParam(defaultValue="today")String comparison,HttpSession session,Authentication auth){
  if(auth==null||!auth.isAuthenticated())throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  if(!expectedAccount.equals(session.getAttribute(AccountSelectionController.TENANT_ID))||!expectedStore.equals(session.getAttribute(AccountSelectionController.STORE_ID)))throw new ResponseStatusException(HttpStatus.CONFLICT,"Workspace changed. Open the summary again.");
  boolean admin=auth.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_PLATFORM_ADMIN"))&&access.isCurrentPlatformAdmin(auth.getName());
  if(access.listAccountOptions(auth.getName(),admin).stream().filter(a->a.id().equals(expectedAccount)).flatMap(a->a.stores().stream()).noneMatch(s->s.id().equals(expectedStore)))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  var identity=access.findConnection(expectedAccount,expectedStore);if("SHOPIFY".equals(identity.channel())&&!shopifyEnabled)throw new ResponseStatusException(HttpStatus.NOT_FOUND);
  try{var result=hourly.read(expectedAccount,expectedStore,identity.channel(),access.connectionTimezone(expectedAccount,expectedStore),comparison);
   if(!expectedAccount.equals(session.getAttribute(AccountSelectionController.TENANT_ID))||!expectedStore.equals(session.getAttribute(AccountSelectionController.STORE_ID)))throw new ResponseStatusException(HttpStatus.CONFLICT,"Workspace changed.");
   return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
  }catch(IllegalArgumentException invalid){return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,invalid.getMessage()));}
 }

}
