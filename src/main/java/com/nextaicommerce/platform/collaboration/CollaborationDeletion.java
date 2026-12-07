package com.nextaicommerce.platform.collaboration;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creator-owned, untouched discussions only. Private activity is protected by V167's monotonic flag. */
@Service
class CollaborationDeletion {
    private final JdbcTemplate jdbc;
    private final CollaborationRepository reviews;
    CollaborationDeletion(JdbcTemplate jdbc,CollaborationRepository reviews){this.jdbc=jdbc;this.reviews=reviews;}
    private static final String ELIGIBLE="""
        r.created_by=(SELECT id FROM app_users WHERE lower(email)=lower(?) AND status='ACTIVE')
        AND NOT r.has_other_contributor
        AND NOT EXISTS(SELECT 1 FROM collaboration_tasks t WHERE t.account_id=r.tenant_id AND t.source_review_id=r.id)
        AND NOT EXISTS(SELECT 1 FROM sku_hunter_batches b WHERE b.tenant_id=r.tenant_id AND b.review_id=r.id)
        AND NOT EXISTS(SELECT 1 FROM sku_hunter_template_files w WHERE w.tenant_id=r.tenant_id AND w.review_id=r.id)
        """;
    @Transactional(readOnly=true)
    public Set<UUID> eligible(UUID account,String actor,Collection<UUID> ids){
        if(ids.isEmpty())return Set.of();context(account,actor);
        var args=new ArrayList<Object>();args.add(actor);args.add(account);args.addAll(ids);
        return new HashSet<>(jdbc.query("SELECT r.id FROM collaboration_reviews r WHERE "+ELIGIBLE+" AND r.tenant_id=? AND r.id IN ("+String.join(",",Collections.nCopies(ids.size(),"?"))+")",(rs,n)->rs.getObject(1,UUID.class),args.toArray()));
    }
    @Transactional
    public void delete(UUID account,UUID id,String actor){
        context(account,actor);
        if(reviews.review(account,id,actor)==null)throw new org.springframework.security.access.AccessDeniedException("Conversation access required.");
        var locked=jdbc.query("SELECT id FROM collaboration_reviews WHERE tenant_id=? AND id=? FOR UPDATE",(rs,n)->rs.getObject(1,UUID.class),account,id);
        if(locked.isEmpty()||!eligible(account,actor,List.of(id)).contains(id))throw new IllegalArgumentException("Only your own conversation without another person's contribution or linked work can be deleted.");
        jdbc.update("""
            INSERT INTO audit_events(tenant_id,actor_user_id,action,target_type,target_id,reason)
            SELECT ?,id,'COLLABORATION_DELETED','COLLABORATION_REVIEW',?,'Creator deleted an unshared contribution history'
            FROM app_users WHERE lower(email)=lower(?) AND status='ACTIVE'
            """,account,id.toString(),actor);
        if(jdbc.update("DELETE FROM collaboration_reviews WHERE tenant_id=? AND id=?",account,id)!=1)throw new IllegalStateException("Conversation was not deleted.");
    }
    private void context(UUID account,String actor){jdbc.queryForObject("SELECT set_config('app.tenant_id',?,true)",String.class,account.toString());jdbc.queryForObject("SELECT set_config('app.user_email',?,true)",String.class,actor);}
}
