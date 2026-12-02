-- Enrichment claims are additive research; never overwrite accepted operational fields.
CREATE TABLE catalog_product_facts (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),global_product_id uuid NOT NULL REFERENCES global_catalog_products(id),
 field_key varchar(80) NOT NULL,value text NOT NULL,unit varchar(80) NOT NULL DEFAULT '',basis text NOT NULL DEFAULT '',
 market varchar(80) NOT NULL DEFAULT '',pack varchar(160) NOT NULL DEFAULT '',
 source_kind varchar(32) NOT NULL CHECK(source_kind IN ('OFFICIAL_BRAND','USER_INPUT')),
 source_reference text NOT NULL CHECK(length(btrim(source_reference))>0),checked_date date NOT NULL,
 identity_verified boolean NOT NULL CHECK(identity_verified),claim_status varchar(16) NOT NULL CHECK(claim_status IN ('DRAFT','CORRECTION')),
 actor text NOT NULL,created_at timestamptz NOT NULL DEFAULT now(),supersedes_id uuid REFERENCES catalog_product_facts(id)
);
CREATE TABLE catalog_private_product_facts (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),tenant_id uuid NOT NULL,marketplace_connection_id uuid NOT NULL,candidate_id uuid NOT NULL,
 field_key varchar(80) NOT NULL,value text NOT NULL,unit varchar(80) NOT NULL DEFAULT '',basis text NOT NULL DEFAULT '',
 market varchar(80) NOT NULL DEFAULT '',pack varchar(160) NOT NULL DEFAULT '',
 source_kind varchar(32) NOT NULL CHECK(source_kind IN ('KEHE','OFFICIAL_BRAND','USER_INPUT')),
 source_reference text NOT NULL CHECK(length(btrim(source_reference))>0),checked_date date NOT NULL,
 identity_verified boolean NOT NULL DEFAULT false,claim_status varchar(16) NOT NULL CHECK(claim_status IN ('DRAFT','CORRECTION')),
 actor text NOT NULL,created_at timestamptz NOT NULL DEFAULT now(),supersedes_id uuid,
 UNIQUE(tenant_id,marketplace_connection_id,candidate_id,id),
 FOREIGN KEY(tenant_id,marketplace_connection_id,candidate_id) REFERENCES sku_hunter_candidates(tenant_id,marketplace_connection_id,id),
 FOREIGN KEY(tenant_id,marketplace_connection_id,candidate_id,supersedes_id) REFERENCES catalog_private_product_facts(tenant_id,marketplace_connection_id,candidate_id,id)
);
CREATE INDEX catalog_product_fact_history ON catalog_product_facts(global_product_id,created_at,id);
CREATE INDEX catalog_private_fact_history ON catalog_private_product_facts(tenant_id,marketplace_connection_id,candidate_id,created_at,id);
ALTER TABLE catalog_private_product_facts ENABLE ROW LEVEL SECURITY;
ALTER TABLE catalog_private_product_facts FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON catalog_private_product_facts USING(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid) WITH CHECK(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid);
