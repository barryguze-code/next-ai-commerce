-- Explicit in-app loop membership, separate from historical authors and email recipients.
-- A settings row distinguishes an explicitly empty set from an unedited legacy baseline.
CREATE TABLE collaboration_review_loop_settings (
 tenant_id uuid NOT NULL,review_id uuid NOT NULL,revision bigint NOT NULL CHECK(revision>0),
 updated_by uuid NOT NULL REFERENCES app_users(id),updated_at timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY(tenant_id,review_id),
 FOREIGN KEY(tenant_id,review_id) REFERENCES collaboration_reviews(tenant_id,id) ON DELETE CASCADE
);
CREATE TABLE collaboration_review_watchers (
 tenant_id uuid NOT NULL,review_id uuid NOT NULL,user_id uuid NOT NULL REFERENCES app_users(id),
 PRIMARY KEY(tenant_id,review_id,user_id),
 FOREIGN KEY(tenant_id,review_id) REFERENCES collaboration_review_loop_settings(tenant_id,review_id) ON DELETE CASCADE
);
ALTER TABLE collaboration_review_loop_settings ENABLE ROW LEVEL SECURITY;
ALTER TABLE collaboration_review_loop_settings FORCE ROW LEVEL SECURITY;
CREATE POLICY collaboration_loop_tenant ON collaboration_review_loop_settings
 USING(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid)
 WITH CHECK(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid);
ALTER TABLE collaboration_review_watchers ENABLE ROW LEVEL SECURITY;
ALTER TABLE collaboration_review_watchers FORCE ROW LEVEL SECURITY;
CREATE POLICY collaboration_watchers_tenant ON collaboration_review_watchers
 USING(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid)
 WITH CHECK(tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid);
