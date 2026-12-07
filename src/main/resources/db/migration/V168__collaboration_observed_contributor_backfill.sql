-- Owner clarification: a historical timestamp alone does not prove another contributor.
-- Only pre-V167 histories are reclassified from actual message/attachment authors.
-- Their historical metadata actor remains unknown; post-V167 runtime flags are preserved.
-- All DDL and the private aggregate backfill run in one Flyway transaction.
ALTER TABLE collaboration_reviews DISABLE ROW LEVEL SECURITY;
ALTER TABLE collaboration_messages DISABLE ROW LEVEL SECURITY;
ALTER TABLE collaboration_attachments DISABLE ROW LEVEL SECURITY;
ALTER TABLE collaboration_reviews DISABLE TRIGGER collaboration_metadata_contribution_guard;

DO $$
DECLARE guard_installed_at timestamptz;
BEGIN
  -- Flyway installed_on is a timestamp without zone, written using its DB-session zone.
  -- This migration uses the same configured DB-session zone; no client/browser zone is used.
  SELECT installed_on AT TIME ZONE current_setting('TimeZone') INTO STRICT guard_installed_at
    FROM flyway_schema_history WHERE version='167' AND success;
  UPDATE collaboration_reviews r SET has_other_contributor =
    r.created_by IS NULL OR EXISTS (
      SELECT 1 FROM collaboration_messages m WHERE m.tenant_id=r.tenant_id AND m.review_id=r.id
      AND (m.sender_id IS DISTINCT FROM r.created_by OR lower(m.author_email) IS DISTINCT FROM lower(r.requested_by))
    ) OR EXISTS (
      SELECT 1 FROM collaboration_attachments a WHERE a.tenant_id=r.tenant_id AND a.review_id=r.id
      AND (a.uploaded_by IS DISTINCT FROM r.created_by OR lower(a.uploaded_by_email) IS DISTINCT FROM lower(r.requested_by))
    )
    WHERE r.updated_at < guard_installed_at;
END $$;

ALTER TABLE collaboration_reviews ENABLE TRIGGER collaboration_metadata_contribution_guard;
ALTER TABLE collaboration_attachments ENABLE ROW LEVEL SECURITY;
ALTER TABLE collaboration_attachments FORCE ROW LEVEL SECURITY;
ALTER TABLE collaboration_messages ENABLE ROW LEVEL SECURITY;
ALTER TABLE collaboration_messages FORCE ROW LEVEL SECURITY;
ALTER TABLE collaboration_reviews ENABLE ROW LEVEL SECURITY;
ALTER TABLE collaboration_reviews FORCE ROW LEVEL SECURITY;
