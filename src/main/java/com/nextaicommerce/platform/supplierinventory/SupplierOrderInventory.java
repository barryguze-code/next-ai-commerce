package com.nextaicommerce.platform.supplierinventory;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Receiving obligations have no marketplace quantity side effect. All callers hold the tenant allocator lock. */
@Repository
public class SupplierOrderInventory {
    private final JdbcTemplate jdbc;
    public SupplierOrderInventory(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public static String physical(String alias,String itemColumn){
        if(!alias.matches("[a-z_]+")||!itemColumn.matches("[a-z_]+"))throw new IllegalArgumentException("Invalid reservation identity");
        return "NOT EXISTS(SELECT 1 FROM supplier_order_commitments virtual WHERE virtual.tenant_id="+alias+".tenant_id AND virtual.order_item_id="+alias+"."+itemColumn+" AND virtual.stage NOT IN ('WAREHOUSE','CANCELLED'))";
    }
    public static String unassigned(String alias){return "NOT EXISTS(SELECT 1 FROM supplier_receipt_assignments hold WHERE hold.tenant_id="+alias+".tenant_id AND hold.reservation_id="+alias+".id AND hold.released_at IS NULL)";}
    public void reconcile(UUID tenant,UUID connection){
        // A purchase date, not today's import time, determines whether the order belongs to this source.
        var fresh=jdbc.queryForList("""
            SELECT i.id,o.purchase_date,i.quantity_ordered,b.id binding,b.account_catalog_item_id,b.eaches_per_listing,
              b.config_id,b.state binding_state,b.marketplace_connection_id,o.amazon_order_id
            FROM amazon_order_items i JOIN amazon_orders o ON o.tenant_id=i.tenant_id AND o.marketplace_connection_id=i.marketplace_connection_id AND o.amazon_order_id=i.amazon_order_id
            JOIN supplier_inventory_bindings b ON b.tenant_id=i.tenant_id AND b.marketplace_connection_id=i.marketplace_connection_id AND b.seller_sku=i.seller_sku AND b.marketplace_id=o.marketplace_id
            WHERE i.tenant_id=? AND i.marketplace_connection_id=? AND b.owns_quantity
              AND (o.operational_scope='LIVE' OR o.purchase_date IS NULL) AND upper(coalesce(o.fulfillment_channel,'')) IN ('MFN','FBM','DEFAULT','MERCHANT')
              AND (o.purchase_date IS NULL OR o.purchase_date>=b.activation_cutoff)
              AND o.created_at>=b.activation_cutoff AND i.quantity_ordered>0
              AND NOT EXISTS(SELECT 1 FROM supplier_order_commitments c WHERE c.tenant_id=i.tenant_id AND c.order_item_id=i.id)
              AND NOT EXISTS(SELECT 1 FROM order_inventory_reservations r WHERE r.tenant_id=i.tenant_id AND r.amazon_order_item_id=i.id)
              AND NOT EXISTS(SELECT 1 FROM order_unrecorded_shipments u WHERE u.tenant_id=i.tenant_id AND u.amazon_order_item_id=i.id)
            ORDER BY o.purchase_date NULLS LAST,o.created_at,i.id
            """,tenant,connection);
        for(var line:fresh){
            var required=((BigDecimal)line.get("eaches_per_listing")).multiply(BigDecimal.valueOf(((Number)line.get("quantity_ordered")).longValue()));
            UUID id=jdbc.queryForObject("INSERT INTO supplier_order_commitments(tenant_id,marketplace_connection_id,binding_id,order_item_id,account_catalog_item_id,original_purchase_at,ordered_listing_units,required_eaches,stage) VALUES(?,?,?,?,?,?,?,?,?) ON CONFLICT(tenant_id,marketplace_connection_id,order_item_id) DO NOTHING RETURNING id",UUID.class,tenant,connection,line.get("binding"),line.get("id"),line.get("account_catalog_item_id"),line.get("purchase_date"),line.get("quantity_ordered"),required,line.get("purchase_date")==null||!"ACTIVE".equals(line.get("binding_state"))?"REVIEW":"WAITING");
            if(id!=null)event(tenant,connection,(UUID)line.get("binding"),id,"COMMITMENT_CAPTURED",required,Map.of("order",line.get("amazon_order_id"),"basis","retail units"));
        }
        cancel(tenant,connection);
        // A mutable order quantity/mapping must not silently expand the original obligation or touch stock.
        jdbc.update("""
            UPDATE supplier_order_commitments c SET stage='REVIEW',updated_at=now()
            FROM amazon_order_items i WHERE c.tenant_id=? AND c.marketplace_connection_id=? AND i.tenant_id=c.tenant_id AND i.id=c.order_item_id
              AND c.stage IN ('WAITING','PARTIAL') AND i.quantity_ordered<>c.ordered_listing_units
            """,tenant,connection);
    }
    private void cancel(UUID tenant,UUID connection){
        var cancelled=jdbc.queryForList("""
            SELECT c.id,c.binding_id FROM supplier_order_commitments c JOIN amazon_order_items i ON i.tenant_id=c.tenant_id AND i.id=c.order_item_id
            JOIN amazon_orders o ON o.tenant_id=i.tenant_id AND o.marketplace_connection_id=i.marketplace_connection_id AND o.amazon_order_id=i.amazon_order_id
            WHERE c.tenant_id=? AND c.marketplace_connection_id=? AND c.stage<>'CANCELLED'
              AND regexp_replace(upper(o.order_status),'[^A-Z]','','g') IN ('CANCELED','CANCELLED') FOR UPDATE OF c
            """,tenant,connection);
        for(var row:cancelled){
            jdbc.update("UPDATE supplier_receipt_assignments SET released_at=now() WHERE tenant_id=? AND commitment_id=? AND released_at IS NULL",tenant,row.get("id"));
            jdbc.update("UPDATE order_inventory_reservations r SET status='RELEASED',updated_at=now() FROM supplier_receipt_assignments a WHERE r.tenant_id=? AND a.tenant_id=r.tenant_id AND a.commitment_id=? AND a.reservation_id=r.id AND r.status='ACTIVE'",tenant,row.get("id"));
            // Released assignment provenance survives; reservation FK is intentionally retained by cancellation below.
            jdbc.update("UPDATE supplier_order_commitments SET stage='CANCELLED',updated_at=now() WHERE tenant_id=? AND id=?",tenant,row.get("id"));
            event(tenant,connection,(UUID)row.get("binding_id"),(UUID)row.get("id"),"COMMITMENT_CANCELLED",null,Map.of("quantityRefilled",false));
        }
    }
    private void reviewDrift(UUID tenant){
        jdbc.update("""
            UPDATE supplier_order_commitments c SET stage=CASE WHEN c.handoff_id IS NULL THEN 'REVIEW' ELSE 'HANDOFF_REVIEW' END,updated_at=now()
            FROM supplier_inventory_bindings b WHERE c.tenant_id=? AND b.tenant_id=c.tenant_id AND b.id=c.binding_id
              AND c.stage IN ('WAITING','PARTIAL','WAREHOUSE') AND (b.state<>'ACTIVE' OR NOT b.owns_quantity
                OR NOT EXISTS(SELECT 1 FROM amazon_order_items captured_line WHERE captured_line.tenant_id=c.tenant_id AND captured_line.id=c.order_item_id AND captured_line.marketplace_connection_id=c.marketplace_connection_id AND captured_line.quantity_ordered=c.ordered_listing_units)
                OR b.account_catalog_item_id<>c.account_catalog_item_id
                OR c.required_eaches<>c.ordered_listing_units*b.eaches_per_listing
                OR NOT EXISTS(SELECT 1 FROM marketplace_sku_mappings m JOIN marketplace_sku_mapping_components p ON p.tenant_id=m.tenant_id AND p.marketplace_sku_mapping_id=m.id
                  WHERE m.tenant_id=b.tenant_id AND m.id=b.mapping_id AND m.marketplace_connection_id=b.marketplace_connection_id
                    AND m.marketplace_sku=b.seller_sku AND m.status='ACTIVE'
                    AND p.account_catalog_item_id=c.account_catalog_item_id AND p.quantity=b.eaches_per_listing
                    AND (SELECT count(*) FROM marketplace_sku_mapping_components all_parts WHERE all_parts.tenant_id=m.tenant_id AND all_parts.marketplace_sku_mapping_id=m.id)=1))
            """,tenant);
    }
    public void allocateReceipts(UUID tenant){
        reviewDrift(tenant);
        var waiting=jdbc.queryForList("""
            SELECT c.*,i.amazon_order_id,b.activation_cutoff,s.vendor_id FROM supplier_order_commitments c
            JOIN amazon_order_items i ON i.tenant_id=c.tenant_id AND i.id=c.order_item_id
            JOIN supplier_inventory_bindings b ON b.tenant_id=c.tenant_id AND b.id=c.binding_id
            JOIN supplier_inventory_configs cfg ON cfg.tenant_id=b.tenant_id AND cfg.id=b.config_id
            JOIN supplier_inventory_sources s ON s.tenant_id=cfg.tenant_id AND s.id=cfg.source_id
            WHERE c.tenant_id=? AND c.stage IN ('WAITING','PARTIAL')
            ORDER BY c.original_purchase_at,c.created_at,c.id FOR UPDATE OF c
            """,tenant);
        var blockedItems=new HashSet<UUID>();
        for(var c:waiting){UUID product=(UUID)c.get("account_catalog_item_id");if(blockedItems.contains(product))continue;
            BigDecimal remaining=((BigDecimal)c.get("required_eaches")).subtract((BigDecimal)c.get("received_eaches"));
            var layers=jdbc.queryForList("""
                WITH positive AS (
                  SELECT l.*,coalesce(sum(l.quantity) OVER(PARTITION BY l.location_id,l.expiration_date ORDER BY l.occurred_at,l.id ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING),0) prior_received
                  FROM inventory_ledger_entries l WHERE l.tenant_id=? AND l.account_catalog_item_id=? AND l.quantity>0
                ), depleted AS (SELECT location_id,expiration_date,-coalesce(sum(quantity) FILTER(WHERE quantity<0),0) quantity FROM inventory_ledger_entries WHERE tenant_id=? AND account_catalog_item_id=? GROUP BY location_id,expiration_date)
                SELECT p.*,p.quantity-least(p.quantity,greatest(coalesce(d.quantity,0)-p.prior_received,0))-coalesce(held.quantity,0) available
                FROM positive p JOIN receiving_line_receipts receipt ON receipt.tenant_id=p.tenant_id AND receipt.id=p.source_id AND receipt.voided_at IS NULL
                JOIN purchase_order_items poi ON poi.tenant_id=receipt.tenant_id AND poi.id=receipt.purchase_order_item_id
                JOIN purchase_orders po ON po.tenant_id=poi.tenant_id AND po.id=poi.purchase_order_id AND po.vendor_id=?
                LEFT JOIN depleted d ON d.location_id=p.location_id AND d.expiration_date IS NOT DISTINCT FROM p.expiration_date
                LEFT JOIN LATERAL(SELECT sum(r.quantity) quantity FROM order_inventory_reservations r WHERE r.tenant_id=p.tenant_id AND r.cost_layer_id=p.id AND r.status='ACTIVE') held ON true
                WHERE p.source_type='RECEIVING' AND p.occurred_at>=? AND receipt.disposition IN ('SELLABLE','OVER_SHIPPED')
                  AND (p.expiration_date IS NULL OR p.expiration_date>current_date+coalesce((SELECT minimum_sellable_days FROM inventory_shelf_life_policies WHERE tenant_id=?),10))
                  AND p.quantity-least(p.quantity,greatest(coalesce(d.quantity,0)-p.prior_received,0))-coalesce(held.quantity,0)>0
                ORDER BY p.expiration_date NULLS LAST,p.occurred_at,p.id
                """,tenant,product,tenant,product,c.get("vendor_id"),c.get("activation_cutoff"),tenant);
            for(var layer:layers){if(remaining.signum()<=0)break;var take=remaining.min((BigDecimal)layer.get("available"));
                UUID reservation=jdbc.queryForObject("INSERT INTO order_inventory_reservations(tenant_id,marketplace_connection_id,amazon_order_id,amazon_order_item_id,account_catalog_item_id,cost_layer_id,location_id,expiration_date,unit_cost,cost_currency,quantity,status) VALUES(?,?,?,?,?,?,?,?,?,?,?,'ACTIVE') RETURNING id",UUID.class,tenant,c.get("marketplace_connection_id"),c.get("amazon_order_id"),c.get("order_item_id"),product,layer.get("id"),layer.get("location_id"),layer.get("expiration_date"),layer.get("unit_cost"),layer.get("currency"),take);
                jdbc.update("INSERT INTO supplier_receipt_assignments(tenant_id,commitment_id,cost_layer_id,reservation_id,quantity) VALUES(?,?,?,?,?)",tenant,c.get("id"),layer.get("id"),reservation,take);
                jdbc.update("UPDATE supplier_order_commitments SET received_eaches=received_eaches+?,stage='PARTIAL',updated_at=now() WHERE tenant_id=? AND id=?",take,tenant,c.get("id"));
                event(tenant,(UUID)c.get("marketplace_connection_id"),(UUID)c.get("binding_id"),(UUID)c.get("id"),"RECEIPT_ALLOCATED",take,Map.of("receipt",layer.get("source_id").toString(),"basis","retail units"));remaining=remaining.subtract(take);
            }
            if(remaining.signum()>0){blockedItems.add(product);continue;}
            UUID handoff=UUID.randomUUID();jdbc.update("UPDATE supplier_order_commitments SET stage='WAREHOUSE',handoff_id=?,handoff_at=now(),updated_at=now() WHERE tenant_id=? AND id=? AND stage IN ('WAITING','PARTIAL')",handoff,tenant,c.get("id"));
            event(tenant,(UUID)c.get("marketplace_connection_id"),(UUID)c.get("binding_id"),(UUID)c.get("id"),"WAREHOUSE_HANDOFF",(BigDecimal)c.get("required_eaches"),Map.of("handoff",handoff.toString(),"basis","retail units"));
        }
    }
    @Transactional(readOnly=true)
    public Set<String> virtualOrders(UUID tenant,UUID connection){
        jdbc.queryForObject("SELECT set_config('app.tenant_id',?,true)",String.class,tenant.toString());
        return new HashSet<>(jdbc.queryForList("SELECT DISTINCT item.amazon_order_id FROM supplier_order_commitments commitment JOIN amazon_order_items item ON item.tenant_id=commitment.tenant_id AND item.marketplace_connection_id=commitment.marketplace_connection_id AND item.id=commitment.order_item_id WHERE commitment.tenant_id=? AND commitment.marketplace_connection_id=? AND commitment.stage IN('WAITING','PARTIAL','REVIEW','HANDOFF_REVIEW')",String.class,tenant,connection));
    }
    public Map<UUID,Map<String,String>> orderItems(UUID tenant,UUID connection){
        jdbc.queryForObject("SELECT set_config('app.tenant_id',?,true)",String.class,tenant.toString());
        var out=new LinkedHashMap<UUID,Map<String,String>>();jdbc.query("SELECT order_item_id,stage FROM supplier_order_commitments WHERE tenant_id=? AND marketplace_connection_id=?",rs->{String stage=rs.getString(2);out.put(rs.getObject(1,UUID.class),Map.of("label",switch(stage){case "PARTIAL"->"Partially received";case "WAREHOUSE"->"Ready";case "CANCELLED"->"Cancelled";case "REVIEW","HANDOFF_REVIEW"->"Needs review";default->"Waiting";}));},tenant,connection);return out;
    }
    private void event(UUID tenant,UUID connection,UUID binding,UUID commitment,String kind,BigDecimal quantity,Map<String,Object> detail){jdbc.update("INSERT INTO supplier_inventory_events(tenant_id,marketplace_connection_id,binding_id,commitment_id,event_kind,quantity,detail) VALUES(?,?,?,?,?,?,?::jsonb)",tenant,connection,binding,commitment,kind,quantity,new tools.jackson.databind.ObjectMapper().writeValueAsString(detail));}
}
