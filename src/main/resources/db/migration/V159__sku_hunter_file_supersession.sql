-- Retire a file's active download action without rewriting immutable bytes or task history.
ALTER TABLE sku_hunter_template_files
 ADD COLUMN superseded_by uuid,
 ADD COLUMN superseded_at timestamptz,
 ADD COLUMN supersession_source text,
 ADD CONSTRAINT sku_hunter_file_supersession_scope
  FOREIGN KEY(tenant_id,marketplace_connection_id,batch_id,superseded_by)
  REFERENCES sku_hunter_template_files(tenant_id,marketplace_connection_id,batch_id,id),
 ADD CONSTRAINT sku_hunter_file_supersession_complete CHECK (
  (superseded_by IS NULL AND superseded_at IS NULL AND supersession_source IS NULL)
  OR (superseded_by IS NOT NULL AND superseded_by<>id AND superseded_at IS NOT NULL
      AND supersession_source IS NOT NULL AND length(btrim(supersession_source))>0)
 );
-- No backfill or history reset. Rollback requires proving there are no supersession links;
-- never delete files or tasks to remove this additive metadata.
