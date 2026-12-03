package com.nextaicommerce.platform.supplierinventory;

import com.nextaicommerce.platform.config.LocalIntegrationSafety;
import com.nextaicommerce.platform.web.AccountSelectionController;
import com.nextaicommerce.platform.web.WorkspaceAccessRepository;
import jakarta.servlet.http.HttpSession;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/app/supplier-inventory")
public class SupplierInventoryController {
    private final SupplierInventoryRepository repository;
    private final WorkspaceAccessRepository workspace;
    private final LocalIntegrationSafety safety;
    @org.springframework.beans.factory.annotation.Autowired(required=false)
    private SupplierPublicationPolicy publicationPolicy;
    private boolean configurationEnabled(){return safety.local() || publicationPolicy!=null && publicationPolicy.live();}
    public SupplierInventoryController(SupplierInventoryRepository repository,WorkspaceAccessRepository workspace,LocalIntegrationSafety safety){this.repository=repository;this.workspace=workspace;this.safety=safety;}
    SupplierInventoryRepository.Scope scope(HttpSession session,Authentication actor,boolean write){
        if(actor==null||!(session.getAttribute(AccountSelectionController.TENANT_ID) instanceof UUID account)||!(session.getAttribute(AccountSelectionController.STORE_ID) instanceof UUID store))throw new ResponseStatusException(HttpStatus.CONFLICT,"Choose an Amazon store first.");
        boolean admin=actor.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_PLATFORM_ADMIN"));
        boolean visible=workspace.listAccountOptions(actor.getName(),admin).stream().filter(a->a.id().equals(account)).flatMap(a->a.stores().stream()).anyMatch(s->s.id().equals(store)&&"AMAZON".equals(s.channel()));
        if(!visible||write&&!workspace.canOperateAccount(account,actor.getName()))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Store operations are unavailable.");
        if(write&&!configurationEnabled())throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Virtual inventory configuration is not enabled in this environment.");
        return new SupplierInventoryRepository.Scope(account,store,workspace.findConnection(account,store).marketplaceId());
    }
    private void origin(SupplierInventoryRepository.Scope scope,Map<String,String> body){if(!scope.account().toString().equals(body.get("originAccount"))||!scope.store().toString().equals(body.get("originStore")))throw new ResponseStatusException(HttpStatus.CONFLICT,"The selected account or store changed. Reopen supplier inventory.");}
    private Map<String,Object> decorate(Map<String,Object> view,SupplierInventoryRepository.Scope s,Authentication actor){
        boolean admin=actor.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_PLATFORM_ADMIN"));
        var account=workspace.listAccountOptions(actor.getName(),admin).stream().filter(a->a.id().equals(s.account())).findFirst().orElseThrow();
        String store=account.stores().stream().filter(c->c.id().equals(s.store())).findFirst().orElseThrow().name();
        view.put("scope",Map.of("account",s.account(),"store",s.store(),"market",s.market(),"accountName",account.name(),"storeName",store,"canEdit",configurationEnabled()&&workspace.canOperateAccount(s.account(),actor.getName())));return view;
    }
    @GetMapping("/config") public Map<String,Object> config(@RequestParam(required=false) String shippingTemplate,HttpSession session,Authentication actor){var s=scope(session,actor,false);return decorate(repository.view(s,shippingTemplate),s,actor);}
    public record ConfigurationRequest(String shippingTemplate,long threshold,int maskedQuantity,UUID expectedConfigId,long expectedRevision,Boolean enabled,UUID originAccount,UUID originStore){}
    @PostMapping("/config") public Map<String,Object> save(@RequestBody ConfigurationRequest body,HttpSession session,Authentication actor){var s=scope(session,actor,true);if(body.enabled()==null)throw new IllegalArgumentException("Choose whether to use virtual inventory.");origin(s,Map.of("originAccount",Objects.toString(body.originAccount(),""),"originStore",Objects.toString(body.originStore(),"")));return decorate(repository.saveConfiguration(s,body.shippingTemplate(),body.threshold(),body.maskedQuantity(),body.expectedConfigId(),body.expectedRevision(),body.enabled(),actor.getName()),s,actor);}
    @PostMapping("/upload") public Map<String,Object> upload(@RequestParam String shippingTemplate,@RequestParam long threshold,@RequestParam int maskedQuantity,@RequestParam MultipartFile file,@RequestParam UUID originAccount,@RequestParam UUID originStore,HttpSession session,Authentication actor)throws java.io.IOException{var s=scope(session,actor,true);origin(s,Map.of("originAccount",originAccount.toString(),"originStore",originStore.toString()));if(file.getSize()>10*1024*1024)throw new IllegalArgumentException("Choose an XLSX file up to 10 MB.");return decorate(repository.upload(s,shippingTemplate,threshold,maskedQuantity,file.getBytes(),file.getOriginalFilename(),actor.getName()),s,actor);}
    @PostMapping("/configs/{id}/zero") public Map<String,Object> zero(@PathVariable UUID id,@RequestBody Map<String,String> body,HttpSession session,Authentication actor){var s=scope(session,actor,true);origin(s,body);return repository.pause(s,id,actor.getName());}
    @PostMapping("/configs/{id}/resume") public Map<String,Object> resume(@PathVariable UUID id,@RequestBody Map<String,String> body,HttpSession session,Authentication actor){var s=scope(session,actor,true);origin(s,body);return repository.resume(s,id,actor.getName());}
    @GetMapping("/history") public Map<String,Object> history(@RequestParam(required=false) UUID configId,@RequestParam(required=false) UUID bindingId,HttpSession session,Authentication actor){if(configId==null&&bindingId==null)throw new IllegalArgumentException("Choose a supplier configuration or SKU.");return repository.history(scope(session,actor,false),configId,bindingId,null);}
    @GetMapping("/orders/{id}/history") public Map<String,Object> orderHistory(@PathVariable UUID id,HttpSession session,Authentication actor){return repository.history(scope(session,actor,false),null,null,id);}
    @ExceptionHandler(IllegalArgumentException.class) @ResponseStatus(HttpStatus.BAD_REQUEST) public Map<String,String> invalid(IllegalArgumentException error){return Map.of("error",Objects.toString(error.getMessage(),"Review the entered values."));}
}
