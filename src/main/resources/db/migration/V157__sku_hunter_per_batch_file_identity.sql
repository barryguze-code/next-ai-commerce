-- A fresh producer batch may reuse genuine unchanged file bytes with independent work progress.
-- No existing file, task, source date or byte content is updated.
DO $$
DECLARE existing_constraint text; matches integer;
BEGIN
 SELECT count(*),min(c.conname) INTO matches,existing_constraint
 FROM pg_constraint c
 WHERE c.conrelid='sku_hunter_template_files'::regclass AND c.contype='u'
 AND (SELECT array_agg(a.attname::text ORDER BY k.ordinality)
      FROM unnest(c.conkey) WITH ORDINALITY k(attnum,ordinality)
      JOIN pg_attribute a ON a.attrelid=c.conrelid AND a.attnum=k.attnum)
     =ARRAY['tenant_id','marketplace_connection_id','sha256']::text[];
 IF matches<>1 THEN RAISE EXCEPTION 'Expected exactly one store-wide file SHA constraint, found %',matches; END IF;
 EXECUTE format('ALTER TABLE sku_hunter_template_files DROP CONSTRAINT %I',existing_constraint);
END $$;
ALTER TABLE sku_hunter_template_files ADD CONSTRAINT sku_hunter_file_batch_sha_unique
 UNIQUE(tenant_id,marketplace_connection_id,batch_id,sha256);
-- Restoring store-wide uniqueness requires first proving that no cross-batch SHA duplicates exist.
-- Rollback must never delete research work to make the old constraint fit.
