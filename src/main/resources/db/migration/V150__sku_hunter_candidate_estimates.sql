-- Internal merchandising groups and read-only prospective estimates; never listing writes.
ALTER TABLE sku_hunter_candidates
 ADD CONSTRAINT sku_hunter_candidate_store_id UNIQUE(tenant_id,marketplace_connection_id,id),
 ADD COLUMN category varchar(40) NOT NULL DEFAULT 'Review',
 ADD COLUMN base_product_key varchar(160),
 ADD COLUMN image_url text,
 ADD CHECK(category IN ('Cheese','Prepared meals','Crackers','Review'));
CREATE TABLE sku_hunter_estimate_policies (
 tenant_id uuid NOT NULL,marketplace_connection_id uuid NOT NULL,batch_id uuid NOT NULL,
 markup_rate numeric(8,4) NOT NULL CHECK(markup_rate>=0 AND markup_rate<=10),
 source_reference text NOT NULL CHECK(length(btrim(source_reference))>0),
 approved_at timestamptz NOT NULL,
 PRIMARY KEY(tenant_id,marketplace_connection_id,batch_id),
 FOREIGN KEY(tenant_id,marketplace_connection_id,batch_id) REFERENCES sku_hunter_batches(tenant_id,marketplace_connection_id,id)
);
CREATE TABLE sku_hunter_candidate_costs (
 tenant_id uuid NOT NULL,marketplace_connection_id uuid NOT NULL,candidate_id uuid NOT NULL,
 unit_cost numeric(16,4),unit_currency varchar(3),unit_source text,unit_checked_at timestamptz,
 package_names jsonb NOT NULL DEFAULT '[]',
 package_basis varchar(24) NOT NULL DEFAULT 'UNKNOWN' CHECK(package_basis IN ('UNKNOWN','MEASURED_PACKOUT','PLANNING_FIT','SAVED_RECIPE','QUOTE')),
 packed_weight_oz numeric(16,4),packout_source text,packout_checked_at timestamptz,fit_verified boolean NOT NULL DEFAULT false,
 cold_chain boolean NOT NULL DEFAULT false,cold_chain_validated boolean NOT NULL DEFAULT false,
 shipping_quote numeric(16,4),quote_currency varchar(3),quote_source text,quote_checked_at timestamptz,
 extras numeric(16,4),extras_source text,
 fee_policy varchar(24) NOT NULL DEFAULT 'UNKNOWN' CHECK(fee_policy IN ('UNKNOWN','PLATFORM_GROCERY','EXACT_RATE')),
 referral_rate numeric(8,6),fee_source text,
 buybox numeric(16,4),buybox_currency varchar(3),buybox_asin varchar(10),buybox_pack integer,buybox_at timestamptz,buybox_source text,
 PRIMARY KEY(tenant_id,marketplace_connection_id,candidate_id),
 FOREIGN KEY(tenant_id,marketplace_connection_id,candidate_id) REFERENCES sku_hunter_candidates(tenant_id,marketplace_connection_id,id),
 CHECK(jsonb_typeof(package_names)='array' AND jsonb_array_length(package_names)<=20),
 CHECK(unit_cost IS NULL OR (unit_cost>=0 AND unit_currency IS NOT NULL AND unit_currency='USD' AND unit_source IS NOT NULL AND length(btrim(unit_source))>0 AND unit_checked_at IS NOT NULL)),
 CHECK(packed_weight_oz IS NULL OR (packed_weight_oz>0 AND packout_source IS NOT NULL AND length(btrim(packout_source))>0 AND packout_checked_at IS NOT NULL)),
 CHECK(NOT fit_verified OR (packout_source IS NOT NULL AND length(btrim(packout_source))>0 AND packout_checked_at IS NOT NULL)),
 CHECK(NOT cold_chain_validated OR (cold_chain AND packout_source IS NOT NULL AND length(btrim(packout_source))>0 AND packout_checked_at IS NOT NULL)),
 CHECK(shipping_quote IS NULL OR (shipping_quote>=0 AND quote_currency IS NOT NULL AND quote_currency='USD' AND quote_source IS NOT NULL AND length(btrim(quote_source))>0 AND quote_checked_at IS NOT NULL)),
 CHECK(extras IS NULL OR (extras>=0 AND extras_source IS NOT NULL AND length(btrim(extras_source))>0)),
 CHECK(fee_policy<>'EXACT_RATE' OR (referral_rate IS NOT NULL AND referral_rate>=0 AND referral_rate<1 AND fee_source IS NOT NULL AND length(btrim(fee_source))>0)),
 CHECK(buybox IS NULL OR (buybox>=0 AND buybox_currency IS NOT NULL AND buybox_currency='USD' AND buybox_asin IS NOT NULL AND buybox_pack IS NOT NULL AND buybox_pack>0 AND buybox_at IS NOT NULL AND buybox_source IS NOT NULL AND length(btrim(buybox_source))>0))
);
ALTER TABLE sku_hunter_estimate_policies ENABLE ROW LEVEL SECURITY;
ALTER TABLE sku_hunter_estimate_policies FORCE ROW LEVEL SECURITY;
ALTER TABLE sku_hunter_candidate_costs ENABLE ROW LEVEL SECURITY;
ALTER TABLE sku_hunter_candidate_costs FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON sku_hunter_estimate_policies
 USING(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid)
 WITH CHECK(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid);
CREATE POLICY tenant_isolation ON sku_hunter_candidate_costs
 USING(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid)
 WITH CHECK(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid);
