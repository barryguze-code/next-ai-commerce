-- Supplier availability and procurement are account data, never owned stock.
CREATE TABLE supplier_inventory_sources (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(), tenant_id uuid NOT NULL,
 vendor_id uuid NOT NULL, customer_reference varchar(100) NOT NULL CHECK(length(btrim(customer_reference))>0),
 distribution_center varchar(40) NOT NULL, business_timezone varchar(80) NOT NULL,
 quantity_basis varchar(80) NOT NULL, basis_verified boolean NOT NULL DEFAULT false,
 created_by uuid NOT NULL REFERENCES app_users(id), created_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(tenant_id,id), UNIQUE(tenant_id,vendor_id,customer_reference,distribution_center),
 FOREIGN KEY(tenant_id,vendor_id) REFERENCES vendors(tenant_id,id)
);
CREATE TABLE supplier_inventory_imports (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(), tenant_id uuid NOT NULL, source_id uuid NOT NULL,
 filename varchar(240) NOT NULL, file_sha256 varchar(64) NOT NULL, content_sha256 varchar(64),
 file_bytes bytea NOT NULL CHECK(octet_length(file_bytes) BETWEEN 1 AND 10485760),
 source_observed_at timestamptz NOT NULL, source_business_date date NOT NULL,
 context_confirmed boolean NOT NULL, state varchar(16) NOT NULL CHECK(state IN ('PREVIEW','INVALID','ACCEPTED','REPLAY')),
 parsed_rows jsonb NOT NULL CHECK(jsonb_typeof(parsed_rows)='array'), errors jsonb NOT NULL CHECK(jsonb_typeof(errors)='array'),
 row_count integer NOT NULL CHECK(row_count>=0), uploaded_by uuid NOT NULL REFERENCES app_users(id), uploaded_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(tenant_id,id), UNIQUE(tenant_id,source_id,id),
 FOREIGN KEY(tenant_id,source_id) REFERENCES supplier_inventory_sources(tenant_id,id)
);
CREATE TABLE supplier_inventory_snapshots (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),tenant_id uuid NOT NULL,source_id uuid NOT NULL,import_id uuid NOT NULL,
 source_business_date date NOT NULL,source_observed_at timestamptz NOT NULL,file_sha256 varchar(64) NOT NULL,
 accepted_by uuid NOT NULL REFERENCES app_users(id),accepted_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(tenant_id,id),UNIQUE(tenant_id,source_id,source_business_date),UNIQUE(tenant_id,source_id,file_sha256),
 FOREIGN KEY(tenant_id,source_id,import_id) REFERENCES supplier_inventory_imports(tenant_id,source_id,id)
);
CREATE TABLE supplier_inventory_rows (
 tenant_id uuid NOT NULL,snapshot_id uuid NOT NULL,item_key varchar(160) NOT NULL,item_code varchar(160) NOT NULL,
 upc varchar(40) NOT NULL,description varchar(500) NOT NULL,quantity bigint NOT NULL CHECK(quantity>=0),order_unit varchar(80) NOT NULL,
 PRIMARY KEY(tenant_id,snapshot_id,item_key),FOREIGN KEY(tenant_id,snapshot_id) REFERENCES supplier_inventory_snapshots(tenant_id,id)
);
CREATE TABLE supplier_inventory_configs (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),tenant_id uuid NOT NULL,marketplace_connection_id uuid NOT NULL,
 marketplace_id varchar(32) NOT NULL,source_id uuid NOT NULL,shipping_template varchar(160) NOT NULL CHECK(length(btrim(shipping_template))>0),
 stock_threshold bigint NOT NULL CHECK(stock_threshold>=0),fixed_quantity integer NOT NULL CHECK(fixed_quantity>0),
 paused boolean NOT NULL DEFAULT false,revision bigint NOT NULL DEFAULT 1 CHECK(revision>0),
 created_by uuid NOT NULL REFERENCES app_users(id),created_at timestamptz NOT NULL DEFAULT now(),updated_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(tenant_id,id),UNIQUE(tenant_id,marketplace_connection_id,id),
 UNIQUE(tenant_id,marketplace_connection_id,marketplace_id,shipping_template),
 FOREIGN KEY(tenant_id,marketplace_connection_id) REFERENCES marketplace_connections(tenant_id,id),
 FOREIGN KEY(tenant_id,source_id) REFERENCES supplier_inventory_sources(tenant_id,id)
);
CREATE TABLE supplier_inventory_bindings (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),tenant_id uuid NOT NULL,marketplace_connection_id uuid NOT NULL,
 marketplace_id varchar(32) NOT NULL,seller_sku varchar(240) NOT NULL,config_id uuid NOT NULL,
 account_catalog_item_id uuid NOT NULL,mapping_id uuid NOT NULL,item_code varchar(160) NOT NULL,item_key varchar(160) NOT NULL,
 eaches_per_listing numeric(16,4) NOT NULL CHECK(eaches_per_listing>0 AND eaches_per_listing=trunc(eaches_per_listing)),
 ownership_token uuid NOT NULL DEFAULT gen_random_uuid(),owns_quantity boolean NOT NULL DEFAULT true,
 state varchar(16) NOT NULL CHECK(state IN ('ACTIVE','REVIEW')),activation_cutoff timestamptz NOT NULL DEFAULT now(),
 last_snapshot_id uuid,last_error text,created_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(tenant_id,id),UNIQUE(tenant_id,marketplace_connection_id,id),UNIQUE(tenant_id,marketplace_connection_id,marketplace_id,seller_sku),
 FOREIGN KEY(tenant_id,marketplace_connection_id,config_id) REFERENCES supplier_inventory_configs(tenant_id,marketplace_connection_id,id),
 FOREIGN KEY(tenant_id,account_catalog_item_id) REFERENCES account_catalog_items(tenant_id,id),
 FOREIGN KEY(tenant_id,last_snapshot_id) REFERENCES supplier_inventory_snapshots(tenant_id,id)
);
CREATE TABLE supplier_inventory_intents (
 id uuid PRIMARY KEY,tenant_id uuid NOT NULL,marketplace_connection_id uuid NOT NULL,binding_id uuid NOT NULL,
 snapshot_id uuid,ownership_token uuid NOT NULL,event_key varchar(240) NOT NULL,
 trigger_kind varchar(24) NOT NULL CHECK(trigger_kind IN ('ONBOARDING','DAILY_SNAPSHOT','ZERO_ALL')),
 target_quantity integer NOT NULL CHECK(target_quantity>=0),state varchar(16) NOT NULL CHECK(state IN ('SIMULATED','PENDING','CONFIRMED','REVIEW','SUPERSEDED')),
 created_at timestamptz NOT NULL DEFAULT now(),UNIQUE(tenant_id,id),UNIQUE(tenant_id,binding_id,event_key),
 FOREIGN KEY(tenant_id,marketplace_connection_id,binding_id) REFERENCES supplier_inventory_bindings(tenant_id,marketplace_connection_id,id),
 FOREIGN KEY(tenant_id,snapshot_id) REFERENCES supplier_inventory_snapshots(tenant_id,id)
);
CREATE TABLE supplier_order_commitments (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),tenant_id uuid NOT NULL,marketplace_connection_id uuid NOT NULL,
 binding_id uuid NOT NULL,order_item_id uuid NOT NULL,account_catalog_item_id uuid NOT NULL,
 original_purchase_at timestamptz,ordered_listing_units integer NOT NULL CHECK(ordered_listing_units>=0),
 required_eaches numeric(16,4) NOT NULL CHECK(required_eaches>=0),received_eaches numeric(16,4) NOT NULL DEFAULT 0 CHECK(received_eaches>=0),
 stage varchar(20) NOT NULL CHECK(stage IN ('WAITING','PARTIAL','WAREHOUSE','CANCELLED','REVIEW','HANDOFF_REVIEW')),
 handoff_id uuid UNIQUE,handoff_at timestamptz,created_at timestamptz NOT NULL DEFAULT now(),updated_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(tenant_id,id),UNIQUE(tenant_id,marketplace_connection_id,order_item_id),
 FOREIGN KEY(tenant_id,marketplace_connection_id,binding_id) REFERENCES supplier_inventory_bindings(tenant_id,marketplace_connection_id,id),
 FOREIGN KEY(tenant_id,marketplace_connection_id,order_item_id) REFERENCES amazon_order_items(tenant_id,marketplace_connection_id,id),
 FOREIGN KEY(tenant_id,account_catalog_item_id) REFERENCES account_catalog_items(tenant_id,id),
 CHECK((handoff_id IS NULL)=(handoff_at IS NULL)), CHECK(stage NOT IN ('WAREHOUSE','HANDOFF_REVIEW') OR handoff_id IS NOT NULL), CHECK(stage NOT IN ('WAITING','PARTIAL','REVIEW') OR handoff_id IS NULL)
);
CREATE TABLE supplier_receipt_assignments (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),tenant_id uuid NOT NULL,commitment_id uuid NOT NULL,
 cost_layer_id uuid NOT NULL,reservation_id uuid NOT NULL,quantity numeric(16,4) NOT NULL CHECK(quantity>0),
 released_at timestamptz,created_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(tenant_id,id),UNIQUE(tenant_id,reservation_id),
 FOREIGN KEY(tenant_id,commitment_id) REFERENCES supplier_order_commitments(tenant_id,id),
 FOREIGN KEY(tenant_id,cost_layer_id) REFERENCES inventory_ledger_entries(tenant_id,id),
 FOREIGN KEY(tenant_id,reservation_id) REFERENCES order_inventory_reservations(tenant_id,id)
);
CREATE TABLE supplier_inventory_events (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),tenant_id uuid NOT NULL,marketplace_connection_id uuid,
 source_id uuid,config_id uuid,binding_id uuid,commitment_id uuid,event_kind varchar(40) NOT NULL,
 quantity numeric(16,4),detail jsonb NOT NULL DEFAULT '{}'::jsonb,actor_id uuid REFERENCES app_users(id),created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(tenant_id,marketplace_connection_id) REFERENCES marketplace_connections(tenant_id,id),
 FOREIGN KEY(tenant_id,source_id) REFERENCES supplier_inventory_sources(tenant_id,id),
 FOREIGN KEY(tenant_id,config_id) REFERENCES supplier_inventory_configs(tenant_id,id),
 FOREIGN KEY(tenant_id,binding_id) REFERENCES supplier_inventory_bindings(tenant_id,id),
 FOREIGN KEY(tenant_id,commitment_id) REFERENCES supplier_order_commitments(tenant_id,id)
);
ALTER TABLE inventory_publications ADD COLUMN quantity_source varchar(16) NOT NULL DEFAULT 'WAREHOUSE'
 CHECK(quantity_source IN ('WAREHOUSE','SUPPLIER')),
 ADD COLUMN ownership_token uuid,
 ADD COLUMN supplier_intent_id uuid;
CREATE INDEX supplier_commitment_fifo ON supplier_order_commitments(tenant_id,account_catalog_item_id,original_purchase_at,created_at,id)
 WHERE stage IN ('WAITING','PARTIAL');
CREATE INDEX supplier_binding_config ON supplier_inventory_bindings(tenant_id,config_id);
CREATE INDEX supplier_events_history ON supplier_inventory_events(tenant_id,binding_id,created_at DESC,id);
DO $$ DECLARE tab text;BEGIN
 FOREACH tab IN ARRAY ARRAY['supplier_inventory_sources','supplier_inventory_imports','supplier_inventory_snapshots','supplier_inventory_rows',
  'supplier_inventory_configs','supplier_inventory_bindings','supplier_inventory_intents','supplier_order_commitments','supplier_receipt_assignments','supplier_inventory_events'] LOOP
  EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY',tab);
  EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY',tab);
  EXECUTE format('CREATE POLICY tenant_isolation ON %I USING(tenant_id=nullif(current_setting(''app.tenant_id'',true),'''')::uuid) WITH CHECK(tenant_id=nullif(current_setting(''app.tenant_id'',true),'''')::uuid)',tab);
 END LOOP;
END $$;
-- No backfill/reclassification, physical ledger mutation, scheduling or live activation.
