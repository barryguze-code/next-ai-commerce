-- Account listing research is not catalogue enrichment or an Amazon write queue.
ALTER TABLE sku_hunter_batches ADD CONSTRAINT sku_hunter_batch_store_id UNIQUE(tenant_id,marketplace_connection_id,id);
ALTER TABLE sku_hunter_batches ADD COLUMN superseded_by uuid,
 ADD COLUMN logo_bytes bytea, ADD COLUMN logo_mime varchar(40),
 ADD COLUMN logo_sha256 varchar(64), ADD COLUMN logo_source text,
 ADD COLUMN logo_checked_at timestamptz,
 ADD FOREIGN KEY(tenant_id,marketplace_connection_id,superseded_by) REFERENCES sku_hunter_batches(tenant_id,marketplace_connection_id,id),
 ADD CHECK(superseded_by IS NULL OR superseded_by<>id),
 ADD CHECK(logo_bytes IS NULL OR (octet_length(logo_bytes) BETWEEN 1 AND 1048576
  AND logo_mime IS NOT NULL AND logo_mime IN ('image/png','image/jpeg','image/webp')
  AND logo_sha256 IS NOT NULL AND logo_sha256 ~ '^[0-9a-f]{64}$'
  AND nullif(btrim(logo_source),'') IS NOT NULL AND logo_checked_at IS NOT NULL));
CREATE TABLE sku_hunter_candidates (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),tenant_id uuid NOT NULL,
 marketplace_connection_id uuid NOT NULL,batch_id uuid NOT NULL,
 product_name varchar(500) NOT NULL,proposed_sku varchar(160),sku_is_stem boolean NOT NULL DEFAULT false,
 upc varchar(14),asin varchar(10),pack_units integer,pack_label varchar(160),
 condition_key varchar(40) NOT NULL DEFAULT 'UNKNOWN',fulfillment varchar(12) NOT NULL DEFAULT 'UNKNOWN',
 identity_verified boolean NOT NULL DEFAULT false,
 account_item_id uuid,source_reference text NOT NULL,checked_at timestamptz NOT NULL,
 research_note varchar(1000) NOT NULL DEFAULT '',
 excluded_reason varchar(500),included_artifact_sha256 varchar(64),sort_order integer NOT NULL DEFAULT 0,
 UNIQUE(tenant_id,id),UNIQUE(tenant_id,marketplace_connection_id,batch_id,id),
 FOREIGN KEY(tenant_id,marketplace_connection_id,batch_id) REFERENCES sku_hunter_batches(tenant_id,marketplace_connection_id,id),
 FOREIGN KEY(tenant_id,account_item_id) REFERENCES account_catalog_items(tenant_id,id),
 CHECK(upc IS NULL OR upc ~ '^([0-9]{8}|[0-9]{12}|[0-9]{13}|[0-9]{14})$'),
 CHECK(asin IS NULL OR asin ~ '^B[0-9A-Z]{9}$'),CHECK(pack_units IS NULL OR pack_units>0),
 CHECK(fulfillment IN ('FBM','FBA','UNKNOWN')),
 CHECK(included_artifact_sha256 IS NULL OR (included_artifact_sha256 ~ '^[0-9a-f]{64}$'
  AND identity_verified AND asin IS NOT NULL AND pack_units IS NOT NULL AND NOT sku_is_stem
  AND nullif(btrim(proposed_sku),'') IS NOT NULL AND excluded_reason IS NULL))
);
CREATE INDEX sku_hunter_candidate_batch ON sku_hunter_candidates(tenant_id,marketplace_connection_id,batch_id,sort_order,id);
-- Explicit selected-store coverage evidence. Public product research cannot prove account absence.
CREATE TABLE sku_hunter_offer_checks (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),tenant_id uuid NOT NULL,marketplace_connection_id uuid NOT NULL,
 asin varchar(10) NOT NULL,condition_key varchar(40) NOT NULL,fulfillment varchar(12) NOT NULL,
 result varchar(24) NOT NULL CHECK(result IN ('ACTIVE','NOT_COVERED','INACTIVE','UNKNOWN')),
 source_reference text NOT NULL,checked_at timestamptz NOT NULL,
 checked_by uuid NOT NULL REFERENCES app_users(id),
 evidence_type varchar(32) NOT NULL CHECK(evidence_type IN ('MANUAL_SELLER_CENTRAL','IMPORTED_FULL_REPORT')),
 FOREIGN KEY(tenant_id,marketplace_connection_id) REFERENCES marketplace_connections(tenant_id,id),
 CHECK(asin ~ '^B[0-9A-Z]{9}$'),CHECK(fulfillment IN ('FBM','FBA')),
 CHECK(length(btrim(source_reference))>0)
);
CREATE INDEX sku_hunter_offer_check_scope ON sku_hunter_offer_checks(tenant_id,marketplace_connection_id,asin,checked_at DESC,id);
ALTER TABLE sku_hunter_candidates ENABLE ROW LEVEL SECURITY;
ALTER TABLE sku_hunter_candidates FORCE ROW LEVEL SECURITY;
ALTER TABLE sku_hunter_offer_checks ENABLE ROW LEVEL SECURITY;
ALTER TABLE sku_hunter_offer_checks FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON sku_hunter_candidates
 USING(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid)
 WITH CHECK(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid);
CREATE POLICY tenant_isolation ON sku_hunter_offer_checks
 USING(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid)
 WITH CHECK(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid);
