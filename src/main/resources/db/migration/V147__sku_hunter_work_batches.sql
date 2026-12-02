-- Drafts are separate from Collaboration; publication occurs only on explicit start.
CREATE TABLE sku_hunter_batches (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 tenant_id uuid NOT NULL,
 marketplace_connection_id uuid NOT NULL,
 brand varchar(200) NOT NULL CHECK(length(btrim(brand))>0),
 batch_key varchar(160) NOT NULL,
 prepared_at timestamptz,
 source_reference text NOT NULL,
 artifact_version varchar(100),
 artifact_filename varchar(240),
 artifact_mime varchar(120),
 artifact_sha256 varchar(64),
 artifact_bytes bytea,
 artifact_readiness varchar(20) NOT NULL DEFAULT 'PREVIEW' CHECK(artifact_readiness IN ('PREVIEW','READY','UNAVAILABLE')),
 artifact_blocker varchar(500),
 template_marketplace_id varchar(32),
 template_product_type varchar(100),
 asin varchar(10) CHECK(asin IS NULL OR asin ~ '^B[0-9A-Z]{9}$'),
 asin_marketplace_id varchar(32),
 asin_evidence_reference text,
 asin_checked_at timestamptz,
 review_id uuid,
 started_by uuid REFERENCES app_users(id),
 started_at timestamptz,
 start_reason varchar(24) CHECK(start_reason IN ('TEMPLATE_DOWNLOAD','ASIN_ACTION')),
 created_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(tenant_id,id),
 UNIQUE(tenant_id,marketplace_connection_id,batch_key),
 UNIQUE(tenant_id,review_id),
 FOREIGN KEY(tenant_id,marketplace_connection_id) REFERENCES marketplace_connections(tenant_id,id),
 FOREIGN KEY(tenant_id,review_id) REFERENCES collaboration_reviews(tenant_id,id),
 CHECK((review_id IS NULL AND started_by IS NULL AND started_at IS NULL AND start_reason IS NULL)
    OR (review_id IS NOT NULL AND started_by IS NOT NULL AND started_at IS NOT NULL AND start_reason IS NOT NULL)),
 CHECK(artifact_bytes IS NULL OR octet_length(artifact_bytes) BETWEEN 1 AND 10485760),
 CHECK(artifact_readiness<>'READY' OR (artifact_bytes IS NOT NULL AND artifact_sha256 IS NOT NULL AND artifact_sha256 ~ '^[0-9a-f]{64}$'
   AND nullif(btrim(artifact_version),'') IS NOT NULL AND nullif(btrim(artifact_filename),'') IS NOT NULL
   AND nullif(btrim(artifact_mime),'') IS NOT NULL AND nullif(btrim(template_marketplace_id),'') IS NOT NULL
   AND nullif(btrim(template_product_type),'') IS NOT NULL)),
 CHECK(asin IS NULL OR (asin_marketplace_id IS NOT NULL AND nullif(btrim(asin_evidence_reference),'') IS NOT NULL AND asin_checked_at IS NOT NULL))
);
CREATE INDEX sku_hunter_store ON sku_hunter_batches(tenant_id,marketplace_connection_id,prepared_at DESC,id);
ALTER TABLE sku_hunter_batches ENABLE ROW LEVEL SECURITY;
ALTER TABLE sku_hunter_batches FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON sku_hunter_batches
 USING(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid)
 WITH CHECK(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid);
