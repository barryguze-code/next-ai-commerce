-- Bounded manual selected-seller reads, separate from operational listing collection.
CREATE TABLE sku_hunter_coverage_snapshots (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),tenant_id uuid NOT NULL,marketplace_connection_id uuid NOT NULL,
 marketplace_id varchar(40) NOT NULL,asin varchar(10) NOT NULL CHECK(asin ~ '^B[0-9A-Z]{9}$'),
 listing_rows jsonb NOT NULL CHECK(jsonb_typeof(listing_rows)='array' AND jsonb_array_length(listing_rows)<=2000),
 checked_at timestamptz NOT NULL,query_complete boolean NOT NULL CHECK(query_complete),
 source_reference text NOT NULL CHECK(length(btrim(source_reference))>0),
 FOREIGN KEY(tenant_id,marketplace_connection_id) REFERENCES marketplace_connections(tenant_id,id)
);
CREATE INDEX sku_hunter_coverage_scope ON sku_hunter_coverage_snapshots(tenant_id,marketplace_connection_id,marketplace_id,asin,checked_at DESC,id);
ALTER TABLE sku_hunter_coverage_snapshots ENABLE ROW LEVEL SECURITY;
ALTER TABLE sku_hunter_coverage_snapshots FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON sku_hunter_coverage_snapshots
 USING(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid)
 WITH CHECK(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid);
