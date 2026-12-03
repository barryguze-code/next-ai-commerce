package com.nextaicommerce.platform.supplierinventory;
import java.util.*;import java.time.*;import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.stereotype.Repository;
/** Existing outbox, supplier source only. Claim commits before the first possible outbound PATCH. */
@Repository
public class SupplierPublicationRepository{
 private final JdbcTemplate jdbc;private final SupplierInventoryRepository supplier;private final SupplierPublicationPolicy policy;
 public SupplierPublicationRepository(JdbcTemplate jdbc,SupplierInventoryRepository supplier,SupplierPublicationPolicy policy){this.jdbc=jdbc;this.supplier=supplier;this.policy=policy;}
 public record Claim(UUID tenant,UUID store,String market,String sku,String seller,int quantity,long revision,int attempt,UUID binding,UUID intent,UUID snapshot,UUID token,boolean zero,boolean send){}
 public List<UUID> tenants(){return jdbc.queryForList("SELECT id FROM tenants WHERE status='ACTIVE' ORDER BY id",UUID.class);}
 public Optional<Claim> claim(UUID tenant){supplier.lock(tenant);var rows=jdbc.queryForList("""
  SELECT p.*,connection.seller_identifier,b.id binding_id,i.snapshot_id,i.trigger_kind
  FROM inventory_publications p JOIN supplier_inventory_intents i ON i.tenant_id=p.tenant_id AND i.id=p.supplier_intent_id AND i.state='PENDING'
  JOIN supplier_inventory_bindings b ON b.tenant_id=i.tenant_id AND b.id=i.binding_id AND b.owns_quantity
  JOIN marketplace_connections connection ON connection.tenant_id=p.tenant_id AND connection.id=p.connection_id AND connection.channel='AMAZON'
  WHERE p.tenant_id=? AND p.quantity_source='SUPPLIER' AND p.status IN('PENDING','VERIFYING','RETRY') AND p.next_attempt_at<=now()
  ORDER BY p.desired_quantity=0 DESC,p.next_attempt_at,p.seller_sku FOR UPDATE OF p,b SKIP LOCKED LIMIT 1
  """,tenant);if(rows.isEmpty())return Optional.empty();var r=rows.getFirst();var p=new Claim(tenant,(UUID)r.get("connection_id"),r.get("marketplace_id").toString(),r.get("seller_sku").toString(),r.get("seller_identifier").toString(),((Number)r.get("desired_quantity")).intValue(),((Number)r.get("revision")).longValue(),((Number)r.get("attempts")).intValue()+1,(UUID)r.get("binding_id"),(UUID)r.get("supplier_intent_id"),(UUID)r.get("snapshot_id"),(UUID)r.get("ownership_token"),"ZERO_ALL".equals(r.get("trigger_kind")),"PENDING".equals(r.get("status")));
  if(!valid(p,false)){finish(p,"ATTENTION","REVIEW","Supplier ownership, source, template or mapping changed; no request sent.",null,300);return Optional.empty();}
  if(!new com.nextaicommerce.platform.sync.InventoryPublicationRepository(jdbc).acquireRequestSlot())return Optional.empty();
  jdbc.update("UPDATE inventory_publications SET status='VERIFYING',attempts=?,next_attempt_at=now()+interval '2 minutes',last_error='Supplier attempt reserved; uncertain attempts reconcile without positive refill.',updated_at=now() WHERE tenant_id=? AND connection_id=? AND marketplace_id=? AND seller_sku=? AND revision=?",p.attempt(),p.tenant(),p.store(),p.market(),p.sku(),p.revision());return Optional.of(p);
 }
 public boolean current(Claim p){supplier.lock(p.tenant());return valid(p,true);}
 private boolean valid(Claim p,boolean attempt){
  var rows=jdbc.queryForList("""
   SELECT publication.status,publication.attempts,intent.created_at intent_created FROM inventory_publications publication
   JOIN supplier_inventory_intents intent ON intent.tenant_id=publication.tenant_id AND intent.id=publication.supplier_intent_id
   JOIN supplier_inventory_bindings binding ON binding.tenant_id=intent.tenant_id AND binding.id=intent.binding_id
   JOIN amazon_listings listing ON listing.tenant_id=publication.tenant_id AND listing.marketplace_connection_id=publication.connection_id AND listing.marketplace_id=publication.marketplace_id AND listing.seller_sku=publication.seller_sku
   JOIN marketplace_connections connection ON connection.tenant_id=publication.tenant_id AND connection.id=publication.connection_id
   WHERE publication.tenant_id=? AND publication.connection_id=? AND publication.marketplace_id=? AND publication.seller_sku=? AND publication.revision=? AND publication.desired_quantity=? AND publication.quantity_source='SUPPLIER'
    AND publication.supplier_intent_id=? AND intent.state='PENDING' AND intent.target_quantity=publication.desired_quantity
    AND publication.ownership_token=? AND binding.ownership_token=publication.ownership_token AND binding.owns_quantity
    AND intent.ownership_token=publication.ownership_token AND intent.binding_id=? AND intent.marketplace_connection_id=publication.connection_id
    AND binding.marketplace_connection_id=publication.connection_id AND binding.marketplace_id=publication.marketplace_id AND binding.seller_sku=publication.seller_sku
    AND connection.channel='AMAZON' AND connection.status='ACTIVE' AND connection.marketplace_identifier=publication.marketplace_id
    AND upper(coalesce(listing.fulfillment_channel,'')) IN('MFN','FBM','DEFAULT','MERCHANT') FOR UPDATE OF publication,binding
   """,p.tenant(),p.store(),p.market(),p.sku(),p.revision(),p.quantity(),p.intent(),p.token(),p.binding());if(rows.size()!=1)return false;var row=rows.getFirst();if(!policy.newEvent(((java.sql.Timestamp)row.get("intent_created")).toInstant()))return false;if(attempt&&(!"VERIFYING".equals(row.get("status"))||((Number)row.get("attempts")).intValue()!=p.attempt()))return false;
  return supplier.publicationBindingCurrent(new SupplierInventoryRepository.Scope(p.tenant(),p.store(),p.market()),p.binding(),p.snapshot(),p.quantity(),p.zero());
 }
 public void finish(Claim p,String publicationState,String intentState,String message,Integer observed,int delay){
  int changed=jdbc.update("UPDATE inventory_publications SET status=?,last_error=?,observed_quantity=?,next_attempt_at=now()+make_interval(secs=>?),updated_at=now() WHERE tenant_id=? AND connection_id=? AND marketplace_id=? AND seller_sku=? AND revision=? AND quantity_source='SUPPLIER' AND supplier_intent_id=? AND ownership_token=?",publicationState,message,observed,delay,p.tenant(),p.store(),p.market(),p.sku(),p.revision(),p.intent(),p.token());if(changed!=1)return;
  if(intentState!=null)jdbc.update("UPDATE supplier_inventory_intents SET state=? WHERE tenant_id=? AND id=? AND state='PENDING'",intentState,p.tenant(),p.intent());
  jdbc.update("INSERT INTO supplier_inventory_events(tenant_id,marketplace_connection_id,binding_id,event_kind,quantity,detail) VALUES(?,?,?,?,?,jsonb_build_object('intent',?::text,'message',?::text,'observed',?::integer))",p.tenant(),p.store(),p.binding(),intentState!=null&&intentState.equals("CONFIRMED")?"QUANTITY_CONFIRMED":"PUBLICATION_STATUS",p.quantity(),p.intent().toString(),message,observed);
 }
}
