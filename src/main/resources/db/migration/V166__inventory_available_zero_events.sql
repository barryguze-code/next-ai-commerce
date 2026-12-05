-- Forward-only product available-stock episodes. No historical backfill and no stock mutation.
-- Audit snapshot of InventoryRepository.inventory() positions/reservations/uncovered-demand contract.
-- Keep parity test with the established read projection; do not substitute marketplace sellability.
CREATE FUNCTION inventory_available_snapshot(p_tenant uuid,p_items uuid[])
RETURNS TABLE(account_catalog_item_id uuid,available_quantity numeric)
LANGUAGE sql VOLATILE SET jit=off AS $fn$
WITH positions AS MATERIALIZED (
                SELECT ledger.tenant_id,ledger.account_catalog_item_id,ledger.location_id,ledger.expiration_date,
                       sum(ledger.quantity) quantity,
                       CASE WHEN bool_or(ledger.source_type NOT IN ('MANUAL','ADJUSTMENT'))
                         THEN max(ledger.unit_cost) ELSE nullif(max(ledger.unit_cost),0) END unit_cost,
                       max(ledger.currency) currency,
                       CASE WHEN bool_or(ledger.cost_status='PROVISIONAL') THEN 'PROVISIONAL' ELSE 'FINAL' END cost_status,
                       coalesce(sum(ledger.quantity) FILTER (WHERE ledger.entry_type='RECEIPT' AND ledger.quantity>0),0) initially_received,
                       min(ledger.occurred_at) FILTER (WHERE ledger.entry_type='RECEIPT' AND ledger.quantity>0) first_received,
                       max(ledger.occurred_at) last_movement,0::numeric uncovered_demand
                FROM inventory_ledger_entries ledger
                WHERE ledger.tenant_id=p_tenant AND (p_items IS NULL OR ledger.account_catalog_item_id=ANY(p_items))
                GROUP BY ledger.tenant_id,ledger.account_catalog_item_id,ledger.location_id,ledger.expiration_date
                HAVING sum(ledger.quantity)>0
            ), active_reservations AS MATERIALIZED (
                SELECT reservation.tenant_id,reservation.account_catalog_item_id,reservation.location_id,reservation.expiration_date,
                       sum(reservation.quantity) quantity
                FROM order_inventory_reservations reservation
                LEFT JOIN amazon_orders orders ON orders.tenant_id=reservation.tenant_id
                  AND orders.marketplace_connection_id=reservation.marketplace_connection_id
                  AND orders.amazon_order_id=reservation.amazon_order_id
                WHERE reservation.tenant_id=p_tenant AND (p_items IS NULL OR reservation.account_catalog_item_id=ANY(p_items)) AND reservation.status='ACTIVE'
                  AND (reservation.shopify_order_line_id IS NOT NULL OR (upper(trim(coalesce(orders.order_status,''))) IN ('PENDING','UNSHIPPED') AND upper(trim(coalesce(orders.fulfillment_channel,''))) IN ('MFN','FBM','DEFAULT','MERCHANT')))
                GROUP BY reservation.tenant_id,reservation.account_catalog_item_id,reservation.location_id,reservation.expiration_date
            ), uncovered_order_demand AS MATERIALIZED (
                SELECT orders.tenant_id,component.account_catalog_item_id,location.id location_id,
                       sum(greatest((item.quantity_ordered-item.quantity_shipped)*component.quantity
                           -coalesce(allocated.quantity,0),0)) quantity
                FROM amazon_orders orders
                JOIN amazon_order_items item ON item.tenant_id=orders.tenant_id
                  AND item.marketplace_connection_id=orders.marketplace_connection_id AND item.amazon_order_id=orders.amazon_order_id
                JOIN marketplace_sku_mappings mapping ON mapping.tenant_id=item.tenant_id
                  AND mapping.marketplace_connection_id=item.marketplace_connection_id AND mapping.marketplace_sku=item.seller_sku
                  AND mapping.status='ACTIVE'
                JOIN marketplace_sku_mapping_components component ON component.tenant_id=mapping.tenant_id
                  AND component.marketplace_sku_mapping_id=mapping.id
                JOIN LATERAL (
                    SELECT candidate.id FROM warehouse_locations candidate
                    LEFT JOIN account_catalog_item_locations assignment ON assignment.tenant_id=component.tenant_id
                      AND assignment.account_catalog_item_id=component.account_catalog_item_id AND assignment.location_id=candidate.id
                    WHERE candidate.tenant_id=component.tenant_id AND candidate.status='ACTIVE'
                    ORDER BY assignment.is_default DESC NULLS LAST,candidate.created_at LIMIT 1
                ) location ON true
                LEFT JOIN LATERAL (
                    SELECT sum(reservation.quantity) quantity FROM order_inventory_reservations reservation
                    WHERE reservation.tenant_id=item.tenant_id AND reservation.amazon_order_item_id=item.id
                      AND reservation.account_catalog_item_id=component.account_catalog_item_id AND reservation.status='ACTIVE'
                ) allocated ON true
                WHERE orders.tenant_id=p_tenant AND (p_items IS NULL OR component.account_catalog_item_id=ANY(p_items)) AND upper(trim(coalesce(orders.order_status,''))) IN ('PENDING','UNSHIPPED') AND upper(trim(coalesce(orders.fulfillment_channel,''))) IN ('MFN','FBM','DEFAULT','MERCHANT')
                GROUP BY orders.tenant_id,component.account_catalog_item_id,location.id
                HAVING sum(greatest((item.quantity_ordered-item.quantity_shipped)*component.quantity
                    -coalesce(allocated.quantity,0),0))>0
            ), display_positions AS MATERIALIZED (
                SELECT * FROM positions
                UNION ALL
                SELECT reservation.tenant_id,reservation.account_catalog_item_id,reservation.location_id,reservation.expiration_date,
                       0::numeric quantity,NULL::numeric unit_cost,NULL::text currency,'FINAL' cost_status,
                       0::numeric initially_received,NULL::timestamptz first_received,NULL::timestamptz last_movement,0::numeric uncovered_demand
                FROM active_reservations reservation
                WHERE NOT EXISTS (
                    SELECT 1 FROM positions position
                    WHERE position.tenant_id=reservation.tenant_id
                      AND position.account_catalog_item_id=reservation.account_catalog_item_id
                      AND position.location_id=reservation.location_id
                      AND position.expiration_date IS NOT DISTINCT FROM reservation.expiration_date
                )
                UNION ALL
                SELECT demand.tenant_id,demand.account_catalog_item_id,demand.location_id,NULL::date,
                       0::numeric quantity,NULL::numeric unit_cost,NULL::text currency,'FINAL' cost_status,
                       0::numeric initially_received,NULL::timestamptz first_received,NULL::timestamptz last_movement,demand.quantity
                FROM uncovered_order_demand demand
            )
SELECT position.account_catalog_item_id,greatest(coalesce(sum(position.quantity),0)-coalesce(sum(coalesce(reserved.quantity,0)+position.uncovered_demand),0),0)
FROM display_positions position
JOIN warehouse_locations location ON location.tenant_id=position.tenant_id AND location.id=position.location_id
LEFT JOIN active_reservations reserved ON reserved.tenant_id=position.tenant_id
 AND reserved.account_catalog_item_id=position.account_catalog_item_id AND reserved.location_id=position.location_id
 AND reserved.expiration_date IS NOT DISTINCT FROM position.expiration_date
GROUP BY position.account_catalog_item_id
$fn$;
CREATE FUNCTION inventory_product_available(p_tenant uuid,p_item uuid) RETURNS numeric
LANGUAGE sql VOLATILE SET jit=off AS $fn$
 SELECT coalesce((SELECT available_quantity FROM inventory_available_snapshot(p_tenant,ARRAY[p_item])),0)
$fn$;
CREATE TABLE inventory_availability_state(
 tenant_id uuid NOT NULL,account_catalog_item_id uuid NOT NULL,available_quantity numeric NOT NULL,
 coverage_started_at timestamptz NOT NULL DEFAULT clock_timestamp(),checked_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 PRIMARY KEY(tenant_id,account_catalog_item_id),
 FOREIGN KEY(tenant_id,account_catalog_item_id) REFERENCES account_catalog_items(tenant_id,id));
CREATE TABLE inventory_out_of_stock_events(
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),tenant_id uuid NOT NULL,account_catalog_item_id uuid NOT NULL,
 occurred_at timestamptz NOT NULL DEFAULT clock_timestamp(),previous_available numeric NOT NULL CHECK(previous_available>0),
 transaction_id bigint NOT NULL,
 FOREIGN KEY(tenant_id,account_catalog_item_id) REFERENCES account_catalog_items(tenant_id,id),
 UNIQUE(tenant_id,account_catalog_item_id,transaction_id));
CREATE INDEX inventory_out_of_stock_events_item_time ON inventory_out_of_stock_events(tenant_id,account_catalog_item_id,occurred_at DESC,id DESC);
CREATE TABLE inventory_availability_checks(
 transaction_id bigint NOT NULL,tenant_id uuid NOT NULL,account_catalog_item_id uuid NOT NULL,
 PRIMARY KEY(transaction_id,tenant_id,account_catalog_item_id));
SET LOCAL lock_timeout='1s';
LOCK TABLE account_catalog_item_locations,account_catalog_items,amazon_order_items,amazon_orders,inventory_ledger_entries,marketplace_sku_mapping_components,marketplace_sku_mappings,order_inventory_reservations,warehouse_locations IN SHARE ROW EXCLUSIVE MODE;
-- Baseline only: an already-zero product does not create an event.
DO $baseline$ DECLARE t uuid;prior_context text:=current_setting('app.tenant_id',true);BEGIN
 FOR t IN SELECT id FROM tenants ORDER BY id LOOP
  PERFORM set_config('app.tenant_id',t::text,true);
  WITH snapshot AS MATERIALIZED (SELECT * FROM inventory_available_snapshot(t,NULL))
  INSERT INTO inventory_availability_state(tenant_id,account_catalog_item_id,available_quantity)
   SELECT item.tenant_id,item.id,coalesce(snapshot.available_quantity,0) FROM account_catalog_items item
   LEFT JOIN snapshot ON snapshot.account_catalog_item_id=item.id WHERE item.tenant_id=t;
 END LOOP;
 PERFORM set_config('app.tenant_id',coalesce(prior_context,''),true);
END $baseline$;
CREATE FUNCTION queue_inventory_availability(p_tenant uuid,p_item uuid) RETURNS void LANGUAGE plpgsql AS $fn$
BEGIN
 IF p_tenant IS NULL OR p_item IS NULL THEN RETURN; END IF;
 IF NOT EXISTS(SELECT 1 FROM account_catalog_items WHERE tenant_id=p_tenant AND id=p_item) THEN RETURN; END IF;
 INSERT INTO inventory_availability_checks VALUES(txid_current(),p_tenant,p_item) ON CONFLICT DO NOTHING;
END $fn$;
CREATE FUNCTION finish_inventory_availability() RETURNS trigger LANGUAGE plpgsql AS $fn$
DECLARE r record;old_quantity numeric;new_quantity numeric;
BEGIN
 -- First deferred callback handles ALL affected products in deterministic order.
 -- Later callbacks see no queue. Locks are audit-state-only, never stock/reservation rows.
 FOR r IN SELECT tenant_id,account_catalog_item_id FROM inventory_availability_checks
  WHERE transaction_id=txid_current() ORDER BY tenant_id,account_catalog_item_id LOOP
  INSERT INTO inventory_availability_state(tenant_id,account_catalog_item_id,available_quantity)
   VALUES(r.tenant_id,r.account_catalog_item_id,inventory_product_available(r.tenant_id,r.account_catalog_item_id)) ON CONFLICT DO NOTHING;
  SELECT available_quantity INTO old_quantity FROM inventory_availability_state
   WHERE tenant_id=r.tenant_id AND account_catalog_item_id=r.account_catalog_item_id FOR UPDATE;
  new_quantity:=inventory_product_available(r.tenant_id,r.account_catalog_item_id);
  IF old_quantity>0 AND new_quantity<=0 THEN
   INSERT INTO inventory_out_of_stock_events(tenant_id,account_catalog_item_id,previous_available,transaction_id)
    VALUES(r.tenant_id,r.account_catalog_item_id,old_quantity,txid_current());
  END IF;
  UPDATE inventory_availability_state SET available_quantity=new_quantity,checked_at=clock_timestamp()
   WHERE tenant_id=r.tenant_id AND account_catalog_item_id=r.account_catalog_item_id;
 END LOOP;
 DELETE FROM inventory_availability_checks WHERE transaction_id=txid_current();
 RETURN NULL;
END $fn$;
CREATE CONSTRAINT TRIGGER inventory_availability_transaction_finished AFTER INSERT ON inventory_availability_checks
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION finish_inventory_availability();
CREATE FUNCTION capture_inventory_availability() RETURNS trigger LANGUAGE plpgsql AS $fn$
DECLARE row_data jsonb;t uuid;item uuid;m uuid;connection uuid;order_id text;sku text;r record;
BEGIN
 FOR row_data IN SELECT v FROM (VALUES(CASE WHEN TG_OP<>'INSERT' THEN to_jsonb(OLD) END),
  (CASE WHEN TG_OP<>'DELETE' THEN to_jsonb(NEW) END)) d(v) WHERE v IS NOT NULL LOOP
  t:=(row_data->>'tenant_id')::uuid;
  IF TG_TABLE_NAME IN('inventory_ledger_entries','order_inventory_reservations','account_catalog_item_locations','marketplace_sku_mapping_components') THEN
   PERFORM queue_inventory_availability(t,(row_data->>'account_catalog_item_id')::uuid);
  ELSIF TG_TABLE_NAME='account_catalog_items' THEN
   PERFORM queue_inventory_availability(t,(row_data->>'id')::uuid);
  ELSIF TG_TABLE_NAME='marketplace_sku_mappings' THEN
   PERFORM queue_inventory_availability(t,(row_data->>'account_catalog_item_id')::uuid);
   FOR r IN SELECT account_catalog_item_id FROM marketplace_sku_mapping_components WHERE tenant_id=t
    AND marketplace_sku_mapping_id=(row_data->>'id')::uuid LOOP PERFORM queue_inventory_availability(t,r.account_catalog_item_id);END LOOP;
  ELSIF TG_TABLE_NAME IN('amazon_orders','amazon_order_items') THEN
   connection:=(row_data->>'marketplace_connection_id')::uuid;order_id:=row_data->>'amazon_order_id';
   FOR r IN SELECT DISTINCT c.account_catalog_item_id FROM marketplace_sku_mapping_components c
    JOIN marketplace_sku_mappings map ON map.tenant_id=c.tenant_id AND map.id=c.marketplace_sku_mapping_id
    JOIN amazon_order_items line ON line.tenant_id=map.tenant_id AND line.marketplace_connection_id=map.marketplace_connection_id AND line.seller_sku=map.marketplace_sku
    WHERE line.tenant_id=t AND line.marketplace_connection_id=connection AND line.amazon_order_id=order_id
    UNION SELECT c.account_catalog_item_id FROM marketplace_sku_mapping_components c
    JOIN marketplace_sku_mappings map ON map.tenant_id=c.tenant_id AND map.id=c.marketplace_sku_mapping_id
    WHERE map.tenant_id=t AND map.marketplace_connection_id=connection AND map.marketplace_sku=row_data->>'seller_sku'
    LOOP PERFORM queue_inventory_availability(t,r.account_catalog_item_id);END LOOP;
  ELSIF TG_TABLE_NAME='warehouse_locations' THEN
   -- Location selection can change the uncovered-demand fallback location for any mapped item.
   FOR r IN SELECT id FROM account_catalog_items WHERE tenant_id=t LOOP PERFORM queue_inventory_availability(t,r.id);END LOOP;
  END IF;
 END LOOP;
 IF TG_OP='DELETE' THEN RETURN OLD;END IF;RETURN NEW;
END $fn$;
-- Dependency-filtered updates: image/cost/metadata refreshes do not recompute availability.
CREATE TRIGGER inventory_available_changed AFTER INSERT OR DELETE OR UPDATE OF tenant_id,account_catalog_item_id,location_id,expiration_date,quantity ON inventory_ledger_entries
 FOR EACH ROW EXECUTE FUNCTION capture_inventory_availability();
CREATE TRIGGER inventory_available_changed AFTER INSERT OR DELETE OR UPDATE OF tenant_id,account_catalog_item_id,location_id,expiration_date,quantity,status,marketplace_connection_id,amazon_order_id,amazon_order_item_id,shopify_order_line_id ON order_inventory_reservations
 FOR EACH ROW EXECUTE FUNCTION capture_inventory_availability();
CREATE TRIGGER inventory_available_changed AFTER INSERT OR DELETE OR UPDATE OF tenant_id,account_catalog_item_id,location_id,is_default ON account_catalog_item_locations
 FOR EACH ROW EXECUTE FUNCTION capture_inventory_availability();
CREATE TRIGGER inventory_available_changed AFTER INSERT OR DELETE OR UPDATE OF tenant_id,marketplace_sku_mapping_id,account_catalog_item_id,quantity ON marketplace_sku_mapping_components
 FOR EACH ROW EXECUTE FUNCTION capture_inventory_availability();
CREATE TRIGGER inventory_available_changed AFTER INSERT OR DELETE OR UPDATE OF tenant_id,marketplace_connection_id,amazon_order_id,order_status,fulfillment_channel ON amazon_orders
 FOR EACH ROW EXECUTE FUNCTION capture_inventory_availability();
CREATE TRIGGER inventory_available_changed AFTER INSERT OR DELETE OR UPDATE OF tenant_id,marketplace_connection_id,amazon_order_id,seller_sku,quantity_ordered,quantity_shipped ON amazon_order_items
 FOR EACH ROW EXECUTE FUNCTION capture_inventory_availability();
CREATE TRIGGER inventory_available_changed AFTER INSERT OR DELETE OR UPDATE OF tenant_id,status,created_at ON warehouse_locations
 FOR EACH ROW EXECUTE FUNCTION capture_inventory_availability();
CREATE TRIGGER inventory_available_item_created AFTER INSERT ON account_catalog_items
 FOR EACH ROW EXECUTE FUNCTION capture_inventory_availability();
-- BEFORE preserves component identities on mapping cascade deletion; audit locks remain deferred.
CREATE TRIGGER inventory_available_mapping_changed BEFORE INSERT OR DELETE OR UPDATE OF tenant_id,account_catalog_item_id,status,marketplace_sku,marketplace_connection_id ON marketplace_sku_mappings
 FOR EACH ROW EXECUTE FUNCTION capture_inventory_availability();
CREATE FUNCTION preserve_inventory_oos_event() RETURNS trigger LANGUAGE plpgsql AS $fn$
BEGIN RAISE EXCEPTION 'Out-of-stock events are append-only';END $fn$;
CREATE TRIGGER inventory_oos_append_only BEFORE UPDATE OR DELETE ON inventory_out_of_stock_events
 FOR EACH ROW EXECUTE FUNCTION preserve_inventory_oos_event();
ALTER TABLE inventory_availability_state ENABLE ROW LEVEL SECURITY;
ALTER TABLE inventory_availability_state FORCE ROW LEVEL SECURITY;
CREATE POLICY inventory_availability_state_tenant ON inventory_availability_state USING(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid);
ALTER TABLE inventory_out_of_stock_events ENABLE ROW LEVEL SECURITY;
ALTER TABLE inventory_out_of_stock_events FORCE ROW LEVEL SECURITY;
CREATE POLICY inventory_oos_events_tenant ON inventory_out_of_stock_events USING(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid);
ALTER TABLE inventory_availability_checks ENABLE ROW LEVEL SECURITY;
ALTER TABLE inventory_availability_checks FORCE ROW LEVEL SECURITY;
CREATE POLICY inventory_availability_checks_tenant ON inventory_availability_checks USING(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid);

-- Informational history projection only: zero is a virtual record, never a stock movement INSERT.
CREATE VIEW inventory_history_rows WITH(security_invoker=true) AS
 SELECT * FROM inventory_ledger_entries
 UNION ALL
 SELECT (jsonb_populate_record(NULL::inventory_ledger_entries,jsonb_build_object(
  'id',event.id,'tenant_id',event.tenant_id,'account_catalog_item_id',event.account_catalog_item_id,
  'entry_type','OUT_OF_STOCK','quantity',0,'source_type','AVAILABILITY_EVENT','source_id',event.id,
  'occurred_at',event.occurred_at,'created_at',event.occurred_at,'idempotency_key','availability-event:'||event.id,
  'notes','Available inventory reached zero across all warehouses.','cost_status','FINAL'))).*
 FROM inventory_out_of_stock_events event;
