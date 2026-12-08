-- Future-only presentation lifecycle. V166 events and stock/reservation math stay immutable.
-- No backfill: events predating this migration have no lifecycle row and remain visible.
ALTER TABLE inventory_out_of_stock_events ADD CONSTRAINT inventory_oos_tenant_item_event_unique
 UNIQUE(tenant_id,account_catalog_item_id,id);
CREATE TABLE inventory_zero_episodes (
 tenant_id uuid NOT NULL, account_catalog_item_id uuid NOT NULL, event_id uuid NOT NULL,
 permanent boolean NOT NULL DEFAULT false, hidden boolean NOT NULL DEFAULT false,
 closed_at timestamptz, PRIMARY KEY(tenant_id,event_id),
 FOREIGN KEY(tenant_id,account_catalog_item_id) REFERENCES account_catalog_items(tenant_id,id),
 FOREIGN KEY(tenant_id,account_catalog_item_id,event_id)
  REFERENCES inventory_out_of_stock_events(tenant_id,account_catalog_item_id,id),
 CHECK(NOT(hidden AND permanent))
);
CREATE UNIQUE INDEX inventory_zero_one_open_episode ON inventory_zero_episodes(tenant_id,account_catalog_item_id)
 WHERE closed_at IS NULL;
CREATE TABLE inventory_zero_episode_orders (
 tenant_id uuid NOT NULL,event_id uuid NOT NULL,provider text NOT NULL CHECK(provider IN('AMAZON','SHOPIFY')),
 connection_id uuid NOT NULL,order_id uuid NOT NULL,line_id uuid NOT NULL,
 PRIMARY KEY(tenant_id,event_id,provider,connection_id,order_id,line_id),
 FOREIGN KEY(tenant_id,event_id) REFERENCES inventory_zero_episodes(tenant_id,event_id)
);
-- Transaction-local audit facts survive DELETE/rebuild of ACTIVE reservation IDs.
CREATE TABLE inventory_zero_transaction_facts (
 tenant_id uuid NOT NULL,account_catalog_item_id uuid NOT NULL,transaction_id bigint NOT NULL,
 shipped boolean NOT NULL DEFAULT false,restored boolean NOT NULL DEFAULT false,
 physical_delta numeric NOT NULL DEFAULT 0,cancelled boolean NOT NULL DEFAULT false,
 PRIMARY KEY(tenant_id,account_catalog_item_id,transaction_id)
);
CREATE TABLE inventory_zero_transaction_orders (
 tenant_id uuid NOT NULL,account_catalog_item_id uuid NOT NULL,transaction_id bigint NOT NULL,
 provider text NOT NULL CHECK(provider IN('AMAZON','SHOPIFY')),connection_id uuid NOT NULL,
 order_id uuid NOT NULL,line_id uuid NOT NULL,
 PRIMARY KEY(tenant_id,account_catalog_item_id,transaction_id,provider,connection_id,order_id,line_id)
);
DO $rls$ DECLARE tab text; BEGIN
 FOREACH tab IN ARRAY ARRAY['inventory_zero_episodes','inventory_zero_episode_orders',
  'inventory_zero_transaction_facts','inventory_zero_transaction_orders'] LOOP
  EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY',tab);
  EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY',tab);
  EXECUTE format('CREATE POLICY tenant_scope ON %I USING(tenant_id=nullif(current_setting(''app.tenant_id'',true),'''')::uuid)',tab);
 END LOOP;
END $rls$;

CREATE FUNCTION capture_inventory_zero_facts() RETURNS trigger LANGUAGE plpgsql AS $fn$
DECLARE d jsonb; linked record; is_shipped boolean; is_restored boolean; is_cancelled boolean; delta numeric;
BEGIN
 IF TG_TABLE_NAME='inventory_ledger_entries' THEN
  -- Only newly recorded facts; do not reinterpret old ledger rows or repair history.
  is_shipped:=NEW.entry_type='SHIPMENT' AND NEW.quantity<0;
  is_restored:=NEW.quantity>0 AND NEW.entry_type IN('RECEIPT','ADJUSTMENT','TRANSFER');
  delta:=CASE WHEN NEW.entry_type IN('RECEIPT','ADJUSTMENT','TRANSFER') THEN NEW.quantity ELSE 0 END;
  INSERT INTO inventory_zero_transaction_facts(tenant_id,account_catalog_item_id,transaction_id,shipped,restored,physical_delta)
   VALUES(NEW.tenant_id,NEW.account_catalog_item_id,txid_current(),is_shipped,is_restored,delta)
   ON CONFLICT(tenant_id,account_catalog_item_id,transaction_id) DO UPDATE
    SET shipped=inventory_zero_transaction_facts.shipped OR excluded.shipped,
        restored=inventory_zero_transaction_facts.restored OR excluded.restored,
        physical_delta=inventory_zero_transaction_facts.physical_delta+excluded.physical_delta;
 ELSIF TG_TABLE_NAME IN('amazon_orders','shopify_orders') THEN
  d:=to_jsonb(NEW);
  IF TG_TABLE_NAME='amazon_orders' THEN
   is_cancelled:=regexp_replace(upper(coalesce(d->>'order_status','')),'[^A-Z]','','g') IN('CANCELLED','CANCELED')
    AND regexp_replace(upper(coalesce(to_jsonb(OLD)->>'order_status','')),'[^A-Z]','','g') NOT IN('CANCELLED','CANCELED');
   is_shipped:=regexp_replace(upper(coalesce(d->>'order_status','')),'[^A-Z]','','g') IN('SHIPPED','DELIVERED','COMPLETED','INTRANSIT','OUTFORDELIVERY')
    AND regexp_replace(upper(coalesce(to_jsonb(OLD)->>'order_status','')),'[^A-Z]','','g') NOT IN('SHIPPED','DELIVERED','COMPLETED','INTRANSIT','OUTFORDELIVERY');
  ELSE
   is_cancelled:=d->>'cancelled_at' IS NOT NULL AND to_jsonb(OLD)->>'cancelled_at' IS NULL;
   is_shipped:=upper(coalesce(d->>'fulfillment_status',''))='FULFILLED'
    AND upper(coalesce(to_jsonb(OLD)->>'fulfillment_status',''))<>'FULFILLED';
  END IF;
  IF NOT(is_cancelled OR is_shipped) THEN RETURN NULL; END IF;
  FOR linked IN SELECT DISTINCT e.account_catalog_item_id FROM inventory_zero_episodes e
   JOIN inventory_zero_episode_orders link ON link.tenant_id=e.tenant_id AND link.event_id=e.event_id
   WHERE e.tenant_id=NEW.tenant_id AND e.closed_at IS NULL AND link.connection_id=NEW.marketplace_connection_id
    AND link.order_id=NEW.id AND link.provider=CASE TG_TABLE_NAME WHEN 'amazon_orders' THEN 'AMAZON' ELSE 'SHOPIFY' END LOOP
   INSERT INTO inventory_zero_transaction_facts(tenant_id,account_catalog_item_id,transaction_id,cancelled,shipped)
    VALUES(NEW.tenant_id,linked.account_catalog_item_id,txid_current(),is_cancelled,is_shipped)
    ON CONFLICT(tenant_id,account_catalog_item_id,transaction_id) DO UPDATE
     SET cancelled=inventory_zero_transaction_facts.cancelled OR excluded.cancelled,
         shipped=inventory_zero_transaction_facts.shipped OR excluded.shipped;
   PERFORM queue_inventory_availability(NEW.tenant_id,linked.account_catalog_item_id);
  END LOOP;
 ELSE
  FOR d IN SELECT v FROM (VALUES(CASE WHEN TG_OP<>'INSERT' THEN to_jsonb(OLD) END),
   (CASE WHEN TG_OP<>'DELETE' THEN to_jsonb(NEW) END)) rows(v) WHERE v IS NOT NULL LOOP
   IF d->>'status' NOT IN('ACTIVE','SHIPPED') THEN CONTINUE; END IF;
   FOR linked IN
    SELECT 'AMAZON' provider,o.id order_id,(d->>'amazon_order_item_id')::uuid line_id,
     regexp_replace(upper(coalesce(o.order_status,'')),'[^A-Z]','','g') IN('CANCELLED','CANCELED') cancelled
     FROM amazon_orders o WHERE d->>'shopify_order_line_id' IS NULL
      AND o.tenant_id=(d->>'tenant_id')::uuid AND o.marketplace_connection_id=(d->>'marketplace_connection_id')::uuid
      AND o.amazon_order_id=d->>'amazon_order_id'
    UNION ALL
    SELECT 'SHOPIFY',line.order_id,line.id,o.cancelled_at IS NOT NULL FROM shopify_order_lines line
     JOIN shopify_orders o ON o.tenant_id=line.tenant_id AND o.marketplace_connection_id=line.marketplace_connection_id AND o.id=line.order_id
     WHERE line.tenant_id=(d->>'tenant_id')::uuid AND line.marketplace_connection_id=(d->>'marketplace_connection_id')::uuid
      AND line.id=(d->>'shopify_order_line_id')::uuid
   LOOP
    INSERT INTO inventory_zero_transaction_orders VALUES((d->>'tenant_id')::uuid,(d->>'account_catalog_item_id')::uuid,
     txid_current(),linked.provider,(d->>'marketplace_connection_id')::uuid,linked.order_id,linked.line_id)
     ON CONFLICT DO NOTHING;
    -- Delayed cleanup of THIS linked cancelled order is cancellation evidence too.
    -- Merely observing an old cancelled order during an unrelated rebuild is not.
    is_cancelled:=linked.cancelled AND TG_OP IN('DELETE','UPDATE') AND d->>'status'='ACTIVE'
     AND (TG_OP='DELETE' OR to_jsonb(NEW)->>'status'<>'ACTIVE')
     AND EXISTS(SELECT 1 FROM inventory_zero_episodes e JOIN inventory_zero_episode_orders link
      ON link.tenant_id=e.tenant_id AND link.event_id=e.event_id
      WHERE e.tenant_id=(d->>'tenant_id')::uuid AND e.account_catalog_item_id=(d->>'account_catalog_item_id')::uuid
       AND e.closed_at IS NULL AND link.provider=linked.provider AND link.connection_id=(d->>'marketplace_connection_id')::uuid
       AND link.order_id=linked.order_id AND link.line_id=linked.line_id);
    is_shipped:=TG_OP IN('INSERT','UPDATE') AND d->>'status'='SHIPPED'
     AND (TG_OP='INSERT' OR to_jsonb(OLD)->>'status'<>'SHIPPED');
    IF is_cancelled OR is_shipped THEN
     INSERT INTO inventory_zero_transaction_facts(tenant_id,account_catalog_item_id,transaction_id,cancelled,shipped)
      VALUES((d->>'tenant_id')::uuid,(d->>'account_catalog_item_id')::uuid,txid_current(),is_cancelled,is_shipped)
      ON CONFLICT(tenant_id,account_catalog_item_id,transaction_id) DO UPDATE
       SET cancelled=inventory_zero_transaction_facts.cancelled OR excluded.cancelled,
           shipped=inventory_zero_transaction_facts.shipped OR excluded.shipped;
    END IF;
   END LOOP;
  END LOOP;
 END IF;
 RETURN NULL;
END $fn$;
-- Alphabetically before inventory_available_changed: safe with IMMEDIATE constraints too.
CREATE TRIGGER inventory_0_zero_movement_fact AFTER INSERT ON inventory_ledger_entries
 FOR EACH ROW EXECUTE FUNCTION capture_inventory_zero_facts();
CREATE TRIGGER inventory_0_zero_reservation_fact AFTER INSERT OR DELETE OR UPDATE OF
 tenant_id,account_catalog_item_id,location_id,expiration_date,quantity,status,marketplace_connection_id,
 amazon_order_id,amazon_order_item_id,shopify_order_line_id ON order_inventory_reservations
 FOR EACH ROW EXECUTE FUNCTION capture_inventory_zero_facts();
CREATE TRIGGER inventory_0_zero_amazon_status AFTER UPDATE OF order_status ON amazon_orders
 FOR EACH ROW EXECUTE FUNCTION capture_inventory_zero_facts();
CREATE TRIGGER inventory_0_zero_shopify_status AFTER UPDATE OF cancelled_at,fulfillment_status ON shopify_orders
 FOR EACH ROW EXECUTE FUNCTION capture_inventory_zero_facts();

-- Partial fulfillment must be evidenced by the EXACT linked line, never another SKU in its order.
-- Shopify current/unfulfilled quantities can change on cancellation/edit; use only its accepted
-- SUCCESS-fulfillment checkpoint (the same source used by ShopifyOrderLifecycle), not subtraction.
CREATE FUNCTION capture_inventory_zero_line_fulfillment() RETURNS trigger LANGUAGE plpgsql AS $fn$
DECLARE linked record; confirmed boolean;
BEGIN
 IF TG_TABLE_NAME='amazon_order_items' THEN
  confirmed:=NEW.quantity_shipped>OLD.quantity_shipped;
 ELSE
  SELECT EXISTS(SELECT 1 FROM jsonb_each(NEW.success_checkpoint) entry
   WHERE CASE WHEN jsonb_typeof(entry.value)='number' THEN (entry.value::text)::numeric ELSE 0 END>
    CASE WHEN jsonb_typeof(OLD.success_checkpoint->entry.key)='number'
     THEN (OLD.success_checkpoint->>entry.key)::numeric ELSE 0 END) INTO confirmed;
 END IF;
 IF NOT confirmed THEN RETURN NULL; END IF;
 FOR linked IN SELECT DISTINCT e.account_catalog_item_id FROM inventory_zero_episodes e
  JOIN inventory_zero_episode_orders link ON link.tenant_id=e.tenant_id AND link.event_id=e.event_id
  WHERE e.tenant_id=NEW.tenant_id AND e.closed_at IS NULL AND link.connection_id=NEW.marketplace_connection_id
   AND link.line_id=NEW.id AND link.provider=CASE TG_TABLE_NAME WHEN 'amazon_order_items' THEN 'AMAZON' ELSE 'SHOPIFY' END LOOP
  INSERT INTO inventory_zero_transaction_facts(tenant_id,account_catalog_item_id,transaction_id,shipped)
   VALUES(NEW.tenant_id,linked.account_catalog_item_id,txid_current(),true)
   ON CONFLICT(tenant_id,account_catalog_item_id,transaction_id) DO UPDATE SET shipped=true;
  PERFORM queue_inventory_availability(NEW.tenant_id,linked.account_catalog_item_id);
 END LOOP;
 RETURN NULL;
END $fn$;
CREATE TRIGGER inventory_0_zero_amazon_line AFTER UPDATE OF quantity_shipped ON amazon_order_items
 FOR EACH ROW EXECUTE FUNCTION capture_inventory_zero_line_fulfillment();
CREATE TRIGGER inventory_0_zero_shopify_line AFTER UPDATE OF success_checkpoint ON shopify_order_lines
 FOR EACH ROW EXECUTE FUNCTION capture_inventory_zero_line_fulfillment();

-- Current contributing demand plus captured OLD/NEW stable identities; no reservation UUID references.
CREATE FUNCTION inventory_zero_order_sources(p_tenant uuid,p_item uuid)
RETURNS TABLE(provider text,connection_id uuid,order_id uuid,line_id uuid)
LANGUAGE sql VOLATILE AS $fn$
 SELECT provider,connection_id,order_id,line_id FROM inventory_zero_transaction_orders
  WHERE tenant_id=p_tenant AND account_catalog_item_id=p_item AND transaction_id=txid_current()
 UNION
 SELECT 'AMAZON',o.marketplace_connection_id,o.id,line.id
 FROM amazon_orders o JOIN amazon_order_items line ON line.tenant_id=o.tenant_id
  AND line.marketplace_connection_id=o.marketplace_connection_id AND line.amazon_order_id=o.amazon_order_id
 JOIN marketplace_sku_mappings mapping ON mapping.tenant_id=line.tenant_id
  AND mapping.marketplace_connection_id=line.marketplace_connection_id AND mapping.marketplace_sku=line.seller_sku AND mapping.status='ACTIVE'
 JOIN marketplace_sku_mapping_components component ON component.tenant_id=mapping.tenant_id AND component.marketplace_sku_mapping_id=mapping.id
 WHERE o.tenant_id=p_tenant AND component.account_catalog_item_id=p_item
  AND upper(trim(o.order_status)) IN('PENDING','UNSHIPPED')
  AND upper(trim(o.fulfillment_channel)) IN('MFN','FBM','DEFAULT','MERCHANT')
  AND line.quantity_ordered>line.quantity_shipped
 UNION
 SELECT 'SHOPIFY',r.marketplace_connection_id,line.order_id,line.id
 FROM order_inventory_reservations r JOIN shopify_order_lines line ON line.tenant_id=r.tenant_id
  AND line.marketplace_connection_id=r.marketplace_connection_id AND line.id=r.shopify_order_line_id
 WHERE r.tenant_id=p_tenant AND r.account_catalog_item_id=p_item AND r.status='ACTIVE'
$fn$;

CREATE OR REPLACE FUNCTION finish_inventory_availability() RETURNS trigger LANGUAGE plpgsql AS $fn$
DECLARE r record;old_quantity numeric;new_quantity numeric;episode inventory_zero_episodes%ROWTYPE;
 fact inventory_zero_transaction_facts%ROWTYPE;created_event uuid;
BEGIN
 FOR r IN SELECT tenant_id,account_catalog_item_id FROM inventory_availability_checks
  WHERE transaction_id=txid_current() ORDER BY tenant_id,account_catalog_item_id LOOP
  INSERT INTO inventory_availability_state(tenant_id,account_catalog_item_id,available_quantity)
   VALUES(r.tenant_id,r.account_catalog_item_id,inventory_product_available(r.tenant_id,r.account_catalog_item_id)) ON CONFLICT DO NOTHING;
  SELECT available_quantity INTO old_quantity FROM inventory_availability_state
   WHERE tenant_id=r.tenant_id AND account_catalog_item_id=r.account_catalog_item_id FOR UPDATE;
  new_quantity:=inventory_product_available(r.tenant_id,r.account_catalog_item_id);
  SELECT * INTO fact FROM inventory_zero_transaction_facts WHERE tenant_id=r.tenant_id
   AND account_catalog_item_id=r.account_catalog_item_id AND transaction_id=txid_current();
  SELECT * INTO episode FROM inventory_zero_episodes WHERE tenant_id=r.tenant_id
   AND account_catalog_item_id=r.account_catalog_item_id AND closed_at IS NULL FOR UPDATE;
  IF episode.event_id IS NULL AND old_quantity>0 AND new_quantity<=0 THEN
   INSERT INTO inventory_out_of_stock_events(tenant_id,account_catalog_item_id,previous_available,transaction_id)
    VALUES(r.tenant_id,r.account_catalog_item_id,old_quantity,txid_current()) RETURNING id INTO created_event;
   INSERT INTO inventory_zero_episodes(tenant_id,account_catalog_item_id,event_id,permanent)
    VALUES(r.tenant_id,r.account_catalog_item_id,created_event,coalesce(fact.shipped,false) OR coalesce(fact.physical_delta,0)<0);
   SELECT * INTO episode FROM inventory_zero_episodes WHERE tenant_id=r.tenant_id AND event_id=created_event;
  END IF;
  IF episode.event_id IS NOT NULL THEN
   INSERT INTO inventory_zero_episode_orders SELECT r.tenant_id,episode.event_id,s.*
    FROM inventory_zero_order_sources(r.tenant_id,r.account_catalog_item_id) s ON CONFLICT DO NOTHING;
   -- Positive availability alone never rearms an episode (reservation rebuilding is not restocking).
   UPDATE inventory_zero_episodes SET
    permanent=permanent OR coalesce(fact.shipped,false) OR coalesce(fact.physical_delta,0)<0 OR (new_quantity>0 AND coalesce(fact.restored,false)),
    hidden=NOT(permanent OR coalesce(fact.shipped,false) OR coalesce(fact.physical_delta,0)<0 OR coalesce(fact.restored,false)) AND new_quantity>0 AND coalesce(fact.cancelled,false),
    closed_at=CASE WHEN new_quantity>0 AND (coalesce(fact.restored,false) OR (coalesce(fact.cancelled,false) AND NOT permanent AND NOT coalesce(fact.shipped,false) AND coalesce(fact.physical_delta,0)>=0))
     THEN clock_timestamp() ELSE NULL END
    WHERE tenant_id=r.tenant_id AND event_id=episode.event_id;
  END IF;
  UPDATE inventory_availability_state SET available_quantity=new_quantity,checked_at=clock_timestamp()
   WHERE tenant_id=r.tenant_id AND account_catalog_item_id=r.account_catalog_item_id;
 END LOOP;
 DELETE FROM inventory_availability_checks WHERE transaction_id=txid_current();
 DELETE FROM inventory_zero_transaction_orders WHERE transaction_id=txid_current();
 DELETE FROM inventory_zero_transaction_facts WHERE transaction_id=txid_current();
 RETURN NULL;
END $fn$;

-- Presentation only: original stock ledger and V166 event audit remain untouched.
CREATE OR REPLACE VIEW inventory_history_rows WITH(security_invoker=true) AS
 SELECT * FROM inventory_ledger_entries WHERE entry_type<>'RESERVATION_RELEASED'
 UNION ALL
 SELECT (jsonb_populate_record(NULL::inventory_ledger_entries,jsonb_build_object(
  'id',event.id,'tenant_id',event.tenant_id,'account_catalog_item_id',event.account_catalog_item_id,
  'entry_type','OUT_OF_STOCK','quantity',0,'source_type','AVAILABILITY_EVENT','source_id',event.id,
  'occurred_at',event.occurred_at,'created_at',event.occurred_at,'idempotency_key','availability-event:'||event.id,
  'notes','Available inventory reached zero across all warehouses.','cost_status','FINAL'))).*
 FROM inventory_out_of_stock_events event
 WHERE NOT EXISTS(SELECT 1 FROM inventory_zero_episodes episode WHERE episode.tenant_id=event.tenant_id
  AND episode.event_id=event.id AND episode.hidden);
