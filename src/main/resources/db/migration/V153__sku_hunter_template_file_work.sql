-- Exact catalog matches are separate from proposed multipack candidates.
CREATE TABLE sku_hunter_catalog_matches (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),tenant_id uuid NOT NULL,marketplace_connection_id uuid NOT NULL,batch_id uuid NOT NULL,
 base_product_key varchar(160) NOT NULL,product_name varchar(500) NOT NULL,asin varchar(10) NOT NULL CHECK(asin ~ '^B[0-9A-Z]{9}$'),
 pack_units integer NOT NULL CHECK(pack_units>0),product_type varchar(100) NOT NULL DEFAULT '',
 storage_class varchar(16) NOT NULL CHECK(storage_class IN ('FROZEN','REFRIGERATED','AMBIENT','UNKNOWN')),
 source_reference text NOT NULL CHECK(length(btrim(source_reference))>0),checked_at timestamptz NOT NULL,
 identity_verified boolean NOT NULL DEFAULT false,review_status varchar(100) NOT NULL,coverage_note text NOT NULL,
 UNIQUE(tenant_id,marketplace_connection_id,id),UNIQUE(tenant_id,marketplace_connection_id,batch_id,id),UNIQUE(tenant_id,marketplace_connection_id,batch_id,asin,pack_units),
 FOREIGN KEY(tenant_id,marketplace_connection_id,batch_id) REFERENCES sku_hunter_batches(tenant_id,marketplace_connection_id,id)
);
-- File-scoped manual listing work. Legacy brand tasks and artifacts remain untouched.
CREATE TABLE sku_hunter_template_files (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),tenant_id uuid NOT NULL,marketplace_connection_id uuid NOT NULL,batch_id uuid NOT NULL,
 category varchar(40) NOT NULL,storage_class varchar(16) NOT NULL CHECK(storage_class IN ('FROZEN','REFRIGERATED','AMBIENT','UNKNOWN','MIXED')),
 template_kind varchar(16) NOT NULL CHECK(template_kind IN ('OFFER','NEW_CATALOG','PLANNING','ASIN_REVIEW')),fulfillment varchar(8) NOT NULL CHECK(fulfillment IN ('FBM','FBA','MIXED')),
 product_type varchar(100) NOT NULL,version varchar(100) NOT NULL,
 filename varchar(240) NOT NULL,mime varchar(120) NOT NULL,sha256 varchar(64) NOT NULL CHECK(sha256 ~ '^[0-9a-f]{64}$'),
 bytes bytea NOT NULL CHECK(octet_length(bytes) BETWEEN 1 AND 10485760),
 readiness varchar(16) NOT NULL CHECK(readiness IN ('DRAFT','READY')),blocker text NOT NULL DEFAULT '',
 source_reference text NOT NULL CHECK(length(btrim(source_reference))>0),prepared_at timestamptz NOT NULL,
 review_id uuid,started_by uuid REFERENCES app_users(id),started_at timestamptz,
 UNIQUE(tenant_id,marketplace_connection_id,id),UNIQUE(tenant_id,marketplace_connection_id,batch_id,id),UNIQUE(tenant_id,marketplace_connection_id,sha256),UNIQUE(tenant_id,review_id),
 FOREIGN KEY(tenant_id,marketplace_connection_id,batch_id) REFERENCES sku_hunter_batches(tenant_id,marketplace_connection_id,id),
 FOREIGN KEY(tenant_id,review_id) REFERENCES collaboration_reviews(tenant_id,id),
 CHECK((review_id IS NULL AND started_by IS NULL AND started_at IS NULL) OR (review_id IS NOT NULL AND started_by IS NOT NULL AND started_at IS NOT NULL))
);
CREATE TABLE sku_hunter_file_rows (
 tenant_id uuid NOT NULL,marketplace_connection_id uuid NOT NULL,file_id uuid NOT NULL,batch_id uuid NOT NULL,
 row_key varchar(200) NOT NULL,role varchar(12) NOT NULL CHECK(role IN ('PARENT','CHILD','OFFER','PRODUCT','PLANNING','REVIEW')),
 candidate_id uuid,match_id uuid,seller_sku varchar(160),row_number integer NOT NULL CHECK(row_number>0),
 PRIMARY KEY(tenant_id,marketplace_connection_id,file_id,row_key),
 UNIQUE(tenant_id,marketplace_connection_id,file_id,seller_sku),
 FOREIGN KEY(tenant_id,marketplace_connection_id,batch_id,file_id) REFERENCES sku_hunter_template_files(tenant_id,marketplace_connection_id,batch_id,id),
 FOREIGN KEY(tenant_id,marketplace_connection_id,batch_id,candidate_id) REFERENCES sku_hunter_candidates(tenant_id,marketplace_connection_id,batch_id,id),
 FOREIGN KEY(tenant_id,marketplace_connection_id,batch_id,match_id) REFERENCES sku_hunter_catalog_matches(tenant_id,marketplace_connection_id,batch_id,id),
 CHECK((role='PARENT' AND candidate_id IS NULL AND match_id IS NULL) OR (role<>'PARENT' AND (candidate_id IS NOT NULL)::int+(match_id IS NOT NULL)::int=1))
);
CREATE TABLE sku_hunter_candidate_acknowledgements (
 tenant_id uuid NOT NULL,marketplace_connection_id uuid NOT NULL,match_id uuid NOT NULL,
 existing_seller_sku varchar(160) NOT NULL CHECK(length(btrim(existing_seller_sku))>0),
 acknowledged_by uuid NOT NULL REFERENCES app_users(id),acknowledged_at timestamptz NOT NULL DEFAULT now(),
 source_reference text NOT NULL CHECK(length(btrim(source_reference))>0),
 PRIMARY KEY(tenant_id,marketplace_connection_id,match_id),
 FOREIGN KEY(tenant_id,marketplace_connection_id,match_id) REFERENCES sku_hunter_catalog_matches(tenant_id,marketplace_connection_id,id)
);
CREATE TABLE sku_hunter_fba_fee_snapshots (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),tenant_id uuid NOT NULL,marketplace_connection_id uuid NOT NULL,candidate_id uuid,match_id uuid,
 asin varchar(10) NOT NULL CHECK(asin ~ '^B[0-9A-Z]{9}$'),pack_units integer NOT NULL CHECK(pack_units>0),
 marketplace_id varchar(32) NOT NULL,condition_key varchar(40) NOT NULL,currency varchar(3) NOT NULL,
 listing_price numeric(16,2) NOT NULL CHECK(listing_price>0),customer_shipping numeric(16,2) NOT NULL CHECK(customer_shipping>=0),
 fulfillment_fee numeric(16,2) NOT NULL CHECK(fulfillment_fee>=0),referral_fee numeric(16,2) NOT NULL CHECK(referral_fee>=0),
 source_reference text NOT NULL CHECK(length(btrim(source_reference))>0),checked_at timestamptz NOT NULL,
 FOREIGN KEY(tenant_id,marketplace_connection_id,candidate_id) REFERENCES sku_hunter_candidates(tenant_id,marketplace_connection_id,id),
 FOREIGN KEY(tenant_id,marketplace_connection_id,match_id) REFERENCES sku_hunter_catalog_matches(tenant_id,marketplace_connection_id,id),
 CHECK((candidate_id IS NOT NULL)::int+(match_id IS NOT NULL)::int=1)
);
CREATE INDEX sku_hunter_file_batch ON sku_hunter_template_files(tenant_id,marketplace_connection_id,batch_id);
CREATE INDEX sku_hunter_file_candidate ON sku_hunter_file_rows(tenant_id,marketplace_connection_id,candidate_id);
CREATE INDEX sku_hunter_fba_fee_candidate ON sku_hunter_fba_fee_snapshots(tenant_id,marketplace_connection_id,candidate_id,checked_at DESC);
ALTER TABLE sku_hunter_template_files ENABLE ROW LEVEL SECURITY;ALTER TABLE sku_hunter_template_files FORCE ROW LEVEL SECURITY;
ALTER TABLE sku_hunter_file_rows ENABLE ROW LEVEL SECURITY;ALTER TABLE sku_hunter_file_rows FORCE ROW LEVEL SECURITY;
ALTER TABLE sku_hunter_candidate_acknowledgements ENABLE ROW LEVEL SECURITY;ALTER TABLE sku_hunter_candidate_acknowledgements FORCE ROW LEVEL SECURITY;
ALTER TABLE sku_hunter_fba_fee_snapshots ENABLE ROW LEVEL SECURITY;ALTER TABLE sku_hunter_fba_fee_snapshots FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON sku_hunter_template_files USING(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid) WITH CHECK(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid);
CREATE POLICY tenant_isolation ON sku_hunter_file_rows USING(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid) WITH CHECK(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid);
CREATE POLICY tenant_isolation ON sku_hunter_candidate_acknowledgements USING(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid) WITH CHECK(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid);
CREATE POLICY tenant_isolation ON sku_hunter_fba_fee_snapshots USING(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid) WITH CHECK(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid);

ALTER TABLE sku_hunter_catalog_matches ENABLE ROW LEVEL SECURITY;ALTER TABLE sku_hunter_catalog_matches FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON sku_hunter_catalog_matches USING(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid) WITH CHECK(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid);
