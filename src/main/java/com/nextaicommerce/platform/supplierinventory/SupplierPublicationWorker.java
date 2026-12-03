package com.nextaicommerce.platform.supplierinventory;
import org.springframework.stereotype.Component;import org.springframework.scheduling.annotation.Scheduled;import org.springframework.transaction.support.TransactionTemplate;import com.nextaicommerce.platform.sync.AmazonSpApiClient;
/** No warehouse planning sweep. Only explicit supplier events can enter this transport. */
@Component
public final class SupplierPublicationWorker{
 private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(SupplierPublicationWorker.class);
 private int nextTenant;private final SupplierPublicationPolicy policy;private final SupplierPublicationRepository repository;private final TransactionTemplate tx;private final AmazonSpApiClient amazon;
 public SupplierPublicationWorker(SupplierPublicationPolicy policy,SupplierPublicationRepository repository,TransactionTemplate tx,AmazonSpApiClient amazon){this.policy=policy;this.repository=repository;this.tx=tx;this.amazon=amazon;}
 @Scheduled(fixedDelayString="${app.amazon.supplier-inventory-publication-delay-ms:1000}",initialDelayString="${app.amazon.supplier-inventory-publication-initial-delay-ms:30000}") public void tick(){if(!policy.live())return;var tenants=repository.tenants();for(int offset=0;offset<tenants.size();offset++){int index=Math.floorMod(nextTenant+offset,tenants.size());var tenant=tenants.get(index);try{var claimed=tx.execute(s->repository.claim(tenant));if(claimed==null||claimed.isEmpty())continue;var p=claimed.get();nextTenant=index+1;tx.executeWithoutResult(s->process(p));return;}catch(RuntimeException e){LOG.warn("Supplier inventory attempt requires reconciliation: {}",e.getClass().getSimpleName());}}}
 void process(SupplierPublicationRepository.Claim p){if(!policy.live())return;if(!repository.current(p)){repository.finish(p,"ATTENTION","REVIEW","Supplier generation or ownership changed; no request sent.",null,300);return;}
  try{if(p.send()){
    var response=amazon.supplierQuantity(p.tenant(),p.store(),p.seller(),p.sku(),p.market(),p.quantity(),()->policy.live()&&repository.current(p));
    if(!"ACCEPTED".equals(response.json().path("status").asText()))throw new IllegalStateException("Supplier submission not accepted");
    repository.finish(p,"VERIFYING",null,"Amazon accepted the quantity request; confirmation pending.",null,10);
   }else{
    String path="/listings/2021-08-01/items/"+encode(p.seller())+"/"+encode(p.sku())+"?marketplaceIds="+encode(p.market())+"&includedData=fulfillmentAvailability,issues";var response=amazon.get(p.tenant(),p.store(),path);Integer quantity=null;for(var x:response.json().path("fulfillmentAvailability"))if("DEFAULT".equals(x.path("fulfillmentChannelCode").asText())&&x.path("quantity").isNumber()){int q=x.path("quantity").intValue();if(q>=0)quantity=q;}
    if(quantity!=null&&quantity==p.quantity())repository.finish(p,"CONFIRMED","CONFIRMED","Amazon quantity confirmed.",quantity,900);
    else if(p.quantity()==0)repository.finish(p,"PENDING",null,"Zero quantity remains unconfirmed; zero-only retry queued.",quantity,30);
    else repository.finish(p,"ATTENTION","REVIEW","Quantity differs or is unavailable. Amazon may have deducted orders; no positive refill will be sent.",quantity,300);
   }
  }catch(Exception e){repository.finish(p,"RETRY",null,"Request outcome is unconfirmed; read-only reconciliation will run before any further action.",null,30);}
 }
 private static String encode(String v){return java.net.URLEncoder.encode(v,java.nio.charset.StandardCharsets.UTF_8).replace("+","%20");}
}
