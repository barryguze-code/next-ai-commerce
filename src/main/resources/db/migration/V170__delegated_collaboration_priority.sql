-- Delegation preserves the real actor and existing owner policies/FORCE RLS.
-- UUID token is concurrency metadata only; no queue order or conversation data is backfilled.
ALTER TABLE collaboration_personal_queues ADD COLUMN revision_token uuid NOT NULL DEFAULT gen_random_uuid();
CREATE FUNCTION collaboration_priority_revision_token() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF NEW.user_id IS DISTINCT FROM OLD.user_id THEN RAISE EXCEPTION 'Queue owner is immutable'; END IF;
 IF NEW.revision IS DISTINCT FROM OLD.revision THEN NEW.revision_token:=gen_random_uuid();
 ELSE NEW.revision_token:=OLD.revision_token; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER collaboration_priority_revision_token BEFORE UPDATE ON collaboration_personal_queues
 FOR EACH ROW EXECUTE FUNCTION collaboration_priority_revision_token();

-- SECURITY INVOKER: neither FORCE RLS nor source-store access is bypassed.
CREATE FUNCTION collaboration_priority_review_scope(p_review uuid,p_owner uuid,p_write boolean)
RETURNS boolean LANGUAGE sql STABLE SECURITY INVOKER SET search_path=public,pg_temp AS $scope$
 SELECT EXISTS(
  SELECT 1 FROM collaboration_reviews review
  JOIN tenants account ON account.id=review.tenant_id AND account.status='ACTIVE'
  JOIN app_users priority_actor ON lower(priority_actor.email)=lower(nullif(current_setting('app.user_email',true),'')) AND priority_actor.status='ACTIVE'
  JOIN app_users priority_owner ON priority_owner.id=p_owner AND priority_owner.status='ACTIVE'
  WHERE review.id=p_review AND review.tenant_id=nullif(current_setting('app.tenant_id',true),'')::uuid
  AND review.status='ACTIVE'
  AND EXISTS(SELECT 1 FROM collaboration_messages team WHERE team.tenant_id=review.tenant_id AND team.review_id=review.id AND team.message_type='TEAM_CHAT')
  AND (review.assigned_to=p_owner OR EXISTS(SELECT 1 FROM collaboration_assignments assignment WHERE assignment.tenant_id=review.tenant_id AND assignment.review_id=review.id AND assignment.user_id=p_owner))
  AND (EXISTS(SELECT 1 FROM effective_account_memberships member WHERE member.tenant_id=review.tenant_id AND member.user_id=priority_actor.id) OR EXISTS(SELECT 1 FROM platform_administrators administrator WHERE administrator.user_id=priority_actor.id AND administrator.active))
  AND (EXISTS(SELECT 1 FROM effective_account_memberships member WHERE member.tenant_id=review.tenant_id AND member.user_id=priority_owner.id) OR EXISTS(SELECT 1 FROM platform_administrators administrator WHERE administrator.user_id=priority_owner.id AND administrator.active))
  AND (NOT p_write OR EXISTS(SELECT 1 FROM effective_account_memberships manager WHERE manager.tenant_id=review.tenant_id AND manager.user_id=priority_actor.id AND manager.role='ADMIN'))
  AND (
((review.marketplace_connection_id IS NULL AND review.subject_type NOT IN ('ORDER','MARKETPLACE_SKU')) OR
(coalesce(review.marketplace_connection_id,(SELECT CASE WHEN count(*)=1 THEN (array_agg(origin.store))[1] END FROM (SELECT listing.marketplace_connection_id store FROM amazon_listings listing
WHERE review.subject_type='MARKETPLACE_SKU' AND listing.tenant_id=review.tenant_id AND listing.seller_sku=review.subject_key
UNION
SELECT orders.marketplace_connection_id store FROM amazon_orders orders
WHERE review.subject_type='ORDER' AND orders.tenant_id=review.tenant_id AND orders.amazon_order_id=review.subject_key
) origin)) IS NULL AND EXISTS(SELECT 1 FROM app_users unrestricted WHERE lower(unrestricted.email)=lower(priority_actor.email) AND unrestricted.status='ACTIVE'
  AND (EXISTS(SELECT 1 FROM platform_administrators admin WHERE admin.user_id=unrestricted.id AND admin.active)
    OR EXISTS(SELECT 1 FROM effective_account_memberships member WHERE member.tenant_id=review.tenant_id AND member.user_id=unrestricted.id
      AND (member.role='OWNER' OR (member.role='ADMIN' AND NOT member.stores_restricted)))))) OR EXISTS(
  SELECT 1 FROM marketplace_connections connection WHERE connection.tenant_id=review.tenant_id
  AND connection.id=coalesce(review.marketplace_connection_id,(SELECT CASE WHEN count(*)=1 THEN (array_agg(origin.store))[1] END FROM (SELECT listing.marketplace_connection_id store FROM amazon_listings listing
WHERE review.subject_type='MARKETPLACE_SKU' AND listing.tenant_id=review.tenant_id AND listing.seller_sku=review.subject_key
UNION
SELECT orders.marketplace_connection_id store FROM amazon_orders orders
WHERE review.subject_type='ORDER' AND orders.tenant_id=review.tenant_id AND orders.amazon_order_id=review.subject_key
) origin)) AND EXISTS(
    SELECT 1 FROM app_users viewer WHERE lower(viewer.email)=lower(priority_actor.email) AND viewer.status='ACTIVE'
    AND (EXISTS(SELECT 1 FROM platform_administrators admin WHERE admin.user_id=viewer.id AND admin.active)
      OR EXISTS(SELECT 1 FROM effective_account_memberships member WHERE member.tenant_id=review.tenant_id AND member.user_id=viewer.id
        AND (member.role='OWNER' OR (member.role='ADMIN' AND NOT member.stores_restricted)
          OR EXISTS(SELECT 1 FROM membership_store_access grant_store WHERE grant_store.tenant_id=member.tenant_id
            AND grant_store.user_id=member.user_id AND grant_store.marketplace_connection_id=coalesce(review.marketplace_connection_id,(SELECT CASE WHEN count(*)=1 THEN (array_agg(origin.store))[1] END FROM (SELECT listing.marketplace_connection_id store FROM amazon_listings listing
WHERE review.subject_type='MARKETPLACE_SKU' AND listing.tenant_id=review.tenant_id AND listing.seller_sku=review.subject_key
UNION
SELECT orders.marketplace_connection_id store FROM amazon_orders orders
WHERE review.subject_type='ORDER' AND orders.tenant_id=review.tenant_id AND orders.amazon_order_id=review.subject_key
) origin)))))))))
 AND (review.subject_type<>'MARKETPLACE_SKU' OR review.subject_key NOT LIKE 'SHOPIFY:%' OR EXISTS(SELECT 1 FROM shopify_variants sv JOIN marketplace_connections sc ON sc.tenant_id=sv.tenant_id AND sc.id=sv.marketplace_connection_id AND sc.channel='SHOPIFY' AND sc.status<>'DISABLED' WHERE sv.tenant_id=review.tenant_id AND 'SHOPIFY:'||sv.id::text=review.subject_key AND EXISTS(SELECT 1 FROM app_users viewer WHERE lower(viewer.email)=lower(priority_actor.email) AND viewer.status='ACTIVE'
  AND (EXISTS(SELECT 1 FROM platform_administrators admin WHERE admin.user_id=viewer.id AND admin.active)
    OR EXISTS(SELECT 1 FROM effective_account_memberships member WHERE member.tenant_id=sv.tenant_id AND member.user_id=viewer.id
      AND (member.role='OWNER' OR (member.role='ADMIN' AND NOT member.stores_restricted)
        OR EXISTS(SELECT 1 FROM membership_store_access grant_store WHERE grant_store.tenant_id=member.tenant_id AND grant_store.user_id=member.user_id AND grant_store.marketplace_connection_id=sv.marketplace_connection_id)))))
)) AND (review.subject_type<>'ORDER' OR review.subject_key NOT LIKE 'SHOPIFY_ORDER:%' OR EXISTS(SELECT 1 FROM shopify_orders sv JOIN marketplace_connections sc ON sc.tenant_id=sv.tenant_id AND sc.id=sv.marketplace_connection_id AND sc.channel='SHOPIFY' AND sc.status<>'DISABLED' WHERE sv.tenant_id=review.tenant_id AND 'SHOPIFY_ORDER:'||sv.id::text=review.subject_key AND EXISTS(SELECT 1 FROM app_users viewer WHERE lower(viewer.email)=lower(priority_actor.email) AND viewer.status='ACTIVE'
  AND (EXISTS(SELECT 1 FROM platform_administrators admin WHERE admin.user_id=viewer.id AND admin.active)
    OR EXISTS(SELECT 1 FROM effective_account_memberships member WHERE member.tenant_id=sv.tenant_id AND member.user_id=viewer.id
      AND (member.role='OWNER' OR (member.role='ADMIN' AND NOT member.stores_restricted)
        OR EXISTS(SELECT 1 FROM membership_store_access grant_store WHERE grant_store.tenant_id=member.tenant_id AND grant_store.user_id=member.user_id AND grant_store.marketplace_connection_id=sv.marketplace_connection_id)))))
))
  ) AND (
((review.marketplace_connection_id IS NULL AND review.subject_type NOT IN ('ORDER','MARKETPLACE_SKU')) OR
(coalesce(review.marketplace_connection_id,(SELECT CASE WHEN count(*)=1 THEN (array_agg(origin.store))[1] END FROM (SELECT listing.marketplace_connection_id store FROM amazon_listings listing
WHERE review.subject_type='MARKETPLACE_SKU' AND listing.tenant_id=review.tenant_id AND listing.seller_sku=review.subject_key
UNION
SELECT orders.marketplace_connection_id store FROM amazon_orders orders
WHERE review.subject_type='ORDER' AND orders.tenant_id=review.tenant_id AND orders.amazon_order_id=review.subject_key
) origin)) IS NULL AND EXISTS(SELECT 1 FROM app_users unrestricted WHERE lower(unrestricted.email)=lower(priority_owner.email) AND unrestricted.status='ACTIVE'
  AND (EXISTS(SELECT 1 FROM platform_administrators admin WHERE admin.user_id=unrestricted.id AND admin.active)
    OR EXISTS(SELECT 1 FROM effective_account_memberships member WHERE member.tenant_id=review.tenant_id AND member.user_id=unrestricted.id
      AND (member.role='OWNER' OR (member.role='ADMIN' AND NOT member.stores_restricted)))))) OR EXISTS(
  SELECT 1 FROM marketplace_connections connection WHERE connection.tenant_id=review.tenant_id
  AND connection.id=coalesce(review.marketplace_connection_id,(SELECT CASE WHEN count(*)=1 THEN (array_agg(origin.store))[1] END FROM (SELECT listing.marketplace_connection_id store FROM amazon_listings listing
WHERE review.subject_type='MARKETPLACE_SKU' AND listing.tenant_id=review.tenant_id AND listing.seller_sku=review.subject_key
UNION
SELECT orders.marketplace_connection_id store FROM amazon_orders orders
WHERE review.subject_type='ORDER' AND orders.tenant_id=review.tenant_id AND orders.amazon_order_id=review.subject_key
) origin)) AND EXISTS(
    SELECT 1 FROM app_users viewer WHERE lower(viewer.email)=lower(priority_owner.email) AND viewer.status='ACTIVE'
    AND (EXISTS(SELECT 1 FROM platform_administrators admin WHERE admin.user_id=viewer.id AND admin.active)
      OR EXISTS(SELECT 1 FROM effective_account_memberships member WHERE member.tenant_id=review.tenant_id AND member.user_id=viewer.id
        AND (member.role='OWNER' OR (member.role='ADMIN' AND NOT member.stores_restricted)
          OR EXISTS(SELECT 1 FROM membership_store_access grant_store WHERE grant_store.tenant_id=member.tenant_id
            AND grant_store.user_id=member.user_id AND grant_store.marketplace_connection_id=coalesce(review.marketplace_connection_id,(SELECT CASE WHEN count(*)=1 THEN (array_agg(origin.store))[1] END FROM (SELECT listing.marketplace_connection_id store FROM amazon_listings listing
WHERE review.subject_type='MARKETPLACE_SKU' AND listing.tenant_id=review.tenant_id AND listing.seller_sku=review.subject_key
UNION
SELECT orders.marketplace_connection_id store FROM amazon_orders orders
WHERE review.subject_type='ORDER' AND orders.tenant_id=review.tenant_id AND orders.amazon_order_id=review.subject_key
) origin)))))))))
 AND (review.subject_type<>'MARKETPLACE_SKU' OR review.subject_key NOT LIKE 'SHOPIFY:%' OR EXISTS(SELECT 1 FROM shopify_variants sv JOIN marketplace_connections sc ON sc.tenant_id=sv.tenant_id AND sc.id=sv.marketplace_connection_id AND sc.channel='SHOPIFY' AND sc.status<>'DISABLED' WHERE sv.tenant_id=review.tenant_id AND 'SHOPIFY:'||sv.id::text=review.subject_key AND EXISTS(SELECT 1 FROM app_users viewer WHERE lower(viewer.email)=lower(priority_owner.email) AND viewer.status='ACTIVE'
  AND (EXISTS(SELECT 1 FROM platform_administrators admin WHERE admin.user_id=viewer.id AND admin.active)
    OR EXISTS(SELECT 1 FROM effective_account_memberships member WHERE member.tenant_id=sv.tenant_id AND member.user_id=viewer.id
      AND (member.role='OWNER' OR (member.role='ADMIN' AND NOT member.stores_restricted)
        OR EXISTS(SELECT 1 FROM membership_store_access grant_store WHERE grant_store.tenant_id=member.tenant_id AND grant_store.user_id=member.user_id AND grant_store.marketplace_connection_id=sv.marketplace_connection_id)))))
)) AND (review.subject_type<>'ORDER' OR review.subject_key NOT LIKE 'SHOPIFY_ORDER:%' OR EXISTS(SELECT 1 FROM shopify_orders sv JOIN marketplace_connections sc ON sc.tenant_id=sv.tenant_id AND sc.id=sv.marketplace_connection_id AND sc.channel='SHOPIFY' AND sc.status<>'DISABLED' WHERE sv.tenant_id=review.tenant_id AND 'SHOPIFY_ORDER:'||sv.id::text=review.subject_key AND EXISTS(SELECT 1 FROM app_users viewer WHERE lower(viewer.email)=lower(priority_owner.email) AND viewer.status='ACTIVE'
  AND (EXISTS(SELECT 1 FROM platform_administrators admin WHERE admin.user_id=viewer.id AND admin.active)
    OR EXISTS(SELECT 1 FROM effective_account_memberships member WHERE member.tenant_id=sv.tenant_id AND member.user_id=viewer.id
      AND (member.role='OWNER' OR (member.role='ADMIN' AND NOT member.stores_restricted)
        OR EXISTS(SELECT 1 FROM membership_store_access grant_store WHERE grant_store.tenant_id=member.tenant_id AND grant_store.user_id=member.user_id AND grant_store.marketplace_connection_id=sv.marketplace_connection_id)))))
))
  )
 )
$scope$;

-- The application narrows a request to explicit UUID lists, but these settings are
-- NOT independent authority: every candidate is rechecked above against real rows.
CREATE FUNCTION collaboration_priority_capability(p_owner uuid,p_review uuid,p_write boolean)
RETURNS boolean LANGUAGE sql STABLE SECURITY INVOKER SET search_path=public,pg_temp AS $cap$
 SELECT coalesce(
  p_owner::text=nullif(current_setting('app.priority_target_user',true),'')
  AND lower(nullif(current_setting('app.priority_actor',true),''))=lower(nullif(current_setting('app.user_email',true),''))
  AND EXISTS(SELECT 1 FROM unnest(string_to_array(nullif(current_setting(CASE WHEN p_write THEN 'app.priority_write_reviews' ELSE 'app.priority_read_reviews' END,true),''),',')::uuid[]) allowed(id)
   WHERE (p_review IS NULL OR allowed.id=p_review) AND collaboration_priority_review_scope(allowed.id,p_owner,p_write)),false)
$cap$;
CREATE POLICY priority_delegate_read ON collaboration_personal_queues FOR SELECT
 USING(collaboration_priority_capability(user_id,NULL,false));
CREATE POLICY priority_delegate_write ON collaboration_personal_queues FOR UPDATE
 USING(collaboration_priority_capability(user_id,NULL,true))
 WITH CHECK(collaboration_priority_capability(user_id,NULL,true));
CREATE POLICY priority_delegate_read ON collaboration_personal_queue_entries FOR SELECT
 USING(task_id IS NULL AND collaboration_priority_capability(user_id,review_id,false));
CREATE POLICY priority_delegate_write ON collaboration_personal_queue_entries FOR UPDATE
 USING(task_id IS NULL AND collaboration_priority_capability(user_id,review_id,true))
 WITH CHECK(task_id IS NULL AND collaboration_priority_capability(user_id,review_id,true));

CREATE FUNCTION collaboration_priority_preserve_identity() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM app_users owner WHERE owner.id=OLD.user_id AND owner.status='ACTIVE' AND lower(owner.email)=lower(nullif(current_setting('app.user_email',true),'')))
 AND (NEW.user_id IS DISTINCT FROM OLD.user_id OR NEW.task_id IS DISTINCT FROM OLD.task_id OR NEW.review_id IS DISTINCT FROM OLD.review_id OR NEW.observed_reopen IS DISTINCT FROM OLD.observed_reopen)
 THEN RAISE EXCEPTION 'Delegated priority may change position only'; END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER collaboration_priority_preserve_identity BEFORE UPDATE ON collaboration_personal_queue_entries
 FOR EACH ROW EXECUTE FUNCTION collaboration_priority_preserve_identity();
-- No delegated INSERT/DELETE policy, no native TASK access, no RLS disable/definer.
