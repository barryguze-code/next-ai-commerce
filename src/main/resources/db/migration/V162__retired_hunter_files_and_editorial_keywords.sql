-- Additive lifecycle metadata; immutable artifacts, manifest rows and task history remain intact.
ALTER TABLE sku_hunter_template_files
 ADD COLUMN retired_at timestamptz,
 ADD COLUMN retirement_reason text,
 ADD CONSTRAINT sku_hunter_file_retirement_complete CHECK (
  (retired_at IS NULL AND retirement_reason IS NULL)
  OR (retired_at IS NOT NULL AND retirement_reason IS NOT NULL AND length(btrim(retirement_reason)) BETWEEN 1 AND 1000)
 );
-- Derived search copy is explicitly editorial, never relabelled manufacturer evidence.
ALTER TABLE catalog_product_facts DROP CONSTRAINT catalog_product_facts_source_kind_check;
ALTER TABLE catalog_product_facts ADD CONSTRAINT catalog_product_facts_source_kind_check
 CHECK(source_kind IN ('OFFICIAL_BRAND','USER_INPUT','DERIVED_EDITORIAL'));
ALTER TABLE catalog_private_product_facts DROP CONSTRAINT catalog_private_product_facts_source_kind_check;
ALTER TABLE catalog_private_product_facts ADD CONSTRAINT catalog_private_product_facts_source_kind_check
 CHECK(source_kind IN ('KEHE','OFFICIAL_BRAND','USER_INPUT','DERIVED_EDITORIAL'));
ALTER TABLE catalog_product_facts ADD CONSTRAINT catalog_product_editorial_keywords CHECK (
 (field_key='GENERIC_KEYWORDS' AND source_kind='DERIVED_EDITORIAL' AND claim_status='DRAFT'
  AND octet_length(value) BETWEEN 1 AND 249 AND length(btrim(basis))>0)
 OR (field_key<>'GENERIC_KEYWORDS' AND source_kind<>'DERIVED_EDITORIAL')
);
ALTER TABLE catalog_private_product_facts ADD CONSTRAINT catalog_private_editorial_keywords CHECK (
 (field_key='GENERIC_KEYWORDS' AND source_kind='DERIVED_EDITORIAL' AND claim_status='DRAFT'
  AND octet_length(value) BETWEEN 1 AND 249 AND length(btrim(basis))>0)
 OR (field_key<>'GENERIC_KEYWORDS' AND source_kind<>'DERIVED_EDITORIAL')
);
-- No backfill. Recovery removes no claims/artifacts: clear a specifically retired row only
-- under the store lock; revert source constraints only after proving no editorial claims exist.
