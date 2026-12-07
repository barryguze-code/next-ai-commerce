-- Deletion eligibility must include private contributions without revealing their content.
-- Transactional migration-owner access only; normal runtime RLS is unchanged.
ALTER TABLE collaboration_reviews ADD COLUMN has_other_contributor boolean NOT NULL DEFAULT false;
ALTER TABLE collaboration_reviews DISABLE ROW LEVEL SECURITY;
ALTER TABLE collaboration_messages DISABLE ROW LEVEL SECURITY;
ALTER TABLE collaboration_attachments DISABLE ROW LEVEL SECURITY;
UPDATE collaboration_reviews r SET has_other_contributor =
  r.created_by IS NULL OR EXISTS (
    SELECT 1 FROM collaboration_messages m WHERE m.tenant_id=r.tenant_id AND m.review_id=r.id
    AND (m.sender_id IS DISTINCT FROM r.created_by OR lower(m.author_email) IS DISTINCT FROM lower(r.requested_by))
  ) OR EXISTS (
    SELECT 1 FROM collaboration_attachments a WHERE a.tenant_id=r.tenant_id AND a.review_id=r.id
    AND (a.uploaded_by IS DISTINCT FROM r.created_by OR lower(a.uploaded_by_email) IS DISTINCT FROM lower(r.requested_by))
  ) OR r.updated_at > r.created_at;
-- Historical metadata edits have no actor history: conservatively protect them too.
ALTER TABLE collaboration_attachments ENABLE ROW LEVEL SECURITY;
ALTER TABLE collaboration_attachments FORCE ROW LEVEL SECURITY;
ALTER TABLE collaboration_messages ENABLE ROW LEVEL SECURITY;
ALTER TABLE collaboration_messages FORCE ROW LEVEL SECURITY;
ALTER TABLE collaboration_reviews ENABLE ROW LEVEL SECURITY;
ALTER TABLE collaboration_reviews FORCE ROW LEVEL SECURITY;

CREATE FUNCTION collaboration_message_contribution_guard() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE owner_id uuid; owner_email text;
BEGIN
  SELECT created_by,requested_by INTO owner_id,owner_email FROM collaboration_reviews
    WHERE tenant_id=NEW.tenant_id AND id=NEW.review_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Conversation is no longer available'; END IF;
  IF owner_id IS NULL OR NEW.sender_id IS DISTINCT FROM owner_id
     OR lower(NEW.author_email) IS DISTINCT FROM lower(owner_email) THEN
    UPDATE collaboration_reviews SET has_other_contributor=true WHERE tenant_id=NEW.tenant_id AND id=NEW.review_id;
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER collaboration_message_contribution_guard BEFORE INSERT ON collaboration_messages
  FOR EACH ROW EXECUTE FUNCTION collaboration_message_contribution_guard();

CREATE FUNCTION collaboration_metadata_contribution_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF NEW.created_by IS DISTINCT FROM OLD.created_by OR NEW.requested_by IS DISTINCT FROM OLD.requested_by THEN
    RAISE EXCEPTION 'Conversation creator is immutable';
  END IF;
  NEW.has_other_contributor := OLD.has_other_contributor OR NEW.has_other_contributor;
  IF ROW(NEW.title,NEW.status,NEW.assigned_to,NEW.due_at,NEW.due_date,NEW.due_time_zone,NEW.close_reason)
       IS DISTINCT FROM ROW(OLD.title,OLD.status,OLD.assigned_to,OLD.due_at,OLD.due_date,OLD.due_time_zone,OLD.close_reason)
     AND lower(nullif(current_setting('app.user_email',true),'')) IS DISTINCT FROM lower(OLD.requested_by) THEN
    NEW.has_other_contributor := true;
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER collaboration_metadata_contribution_guard BEFORE UPDATE ON collaboration_reviews
  FOR EACH ROW EXECUTE FUNCTION collaboration_metadata_contribution_guard();

CREATE FUNCTION collaboration_attachment_contribution_guard() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE owner_id uuid; owner_email text;
BEGIN
  SELECT created_by,requested_by INTO owner_id,owner_email FROM collaboration_reviews
    WHERE tenant_id=NEW.tenant_id AND id=NEW.review_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Conversation is no longer available'; END IF;
  IF owner_id IS NULL OR NEW.uploaded_by IS DISTINCT FROM owner_id
     OR lower(NEW.uploaded_by_email) IS DISTINCT FROM lower(owner_email) THEN
    UPDATE collaboration_reviews SET has_other_contributor=true WHERE tenant_id=NEW.tenant_id AND id=NEW.review_id;
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER collaboration_attachment_contribution_guard BEFORE INSERT ON collaboration_attachments
  FOR EACH ROW EXECUTE FUNCTION collaboration_attachment_contribution_guard();
