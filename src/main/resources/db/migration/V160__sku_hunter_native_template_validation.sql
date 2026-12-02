-- Account-generated native workbooks may contain private contributor/preferences metadata.
-- Keep their pristine bytes and complete column contracts inside the selected account.
CREATE TABLE sku_hunter_native_templates (
 id uuid PRIMARY KEY,tenant_id uuid NOT NULL,marketplace_connection_id uuid NOT NULL,
 marketplace_id varchar(32) NOT NULL,language_tag varchar(16) NOT NULL,product_type varchar(100) NOT NULL,
 schema_kind varchar(40) NOT NULL,template_version varchar(160) NOT NULL,
 filename varchar(240) NOT NULL,mime varchar(120) NOT NULL,
 sha256 varchar(64) NOT NULL CHECK(sha256 ~ '^[0-9a-f]{64}$'),
 bytes bytea NOT NULL CHECK(octet_length(bytes) BETWEEN 1 AND 10485760),
 column_contract jsonb NOT NULL CHECK(jsonb_typeof(column_contract)='object'),
 contract_sha256 varchar(64) NOT NULL CHECK(contract_sha256 ~ '^[0-9a-f]{64}$'),
 source_reference text NOT NULL CHECK(length(btrim(source_reference))>0),registered_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(tenant_id,marketplace_connection_id,id),
 UNIQUE(tenant_id,marketplace_connection_id,marketplace_id,language_tag,product_type,schema_kind,sha256,contract_sha256),
 FOREIGN KEY(tenant_id,marketplace_connection_id) REFERENCES marketplace_connections(tenant_id,id)
);
CREATE TABLE sku_hunter_native_validation_reports (
 tenant_id uuid NOT NULL,marketplace_connection_id uuid NOT NULL,file_id uuid NOT NULL,template_id uuid NOT NULL,
 artifact_sha256 varchar(64) NOT NULL CHECK(artifact_sha256 ~ '^[0-9a-f]{64}$'),
 input_sha256 varchar(64) NOT NULL CHECK(input_sha256 ~ '^[0-9a-f]{64}$'),
 input_snapshot jsonb NOT NULL CHECK(jsonb_typeof(input_snapshot)='array'),
 validator_version varchar(80) NOT NULL,report jsonb NOT NULL CHECK(jsonb_typeof(report)='object'),
 mapping_errors integer NOT NULL CHECK(mapping_errors>=0),missing_inputs integer NOT NULL CHECK(missing_inputs>=0),
 optional_blanks integer NOT NULL CHECK(optional_blanks>=0),checked_at timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY(tenant_id,marketplace_connection_id,file_id),
 FOREIGN KEY(tenant_id,marketplace_connection_id,file_id) REFERENCES sku_hunter_template_files(tenant_id,marketplace_connection_id,id),
 FOREIGN KEY(tenant_id,marketplace_connection_id,template_id) REFERENCES sku_hunter_native_templates(tenant_id,marketplace_connection_id,id)
);
ALTER TABLE sku_hunter_native_templates ENABLE ROW LEVEL SECURITY;
ALTER TABLE sku_hunter_native_templates FORCE ROW LEVEL SECURITY;
ALTER TABLE sku_hunter_native_validation_reports ENABLE ROW LEVEL SECURITY;
ALTER TABLE sku_hunter_native_validation_reports FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON sku_hunter_native_templates USING(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid) WITH CHECK(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid);
CREATE POLICY tenant_isolation ON sku_hunter_native_validation_reports USING(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid) WITH CHECK(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid);
-- Additive only; no file/status/history backfill. Amazon submission readiness is not asserted here.
