package com.nextaicommerce.platform.collaboration;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class CollaborationRepository {
    public record Member(UUID id,String name,String email,String handle,String photoUrl) {public Member(UUID id,String name,String email,String handle){this(id,name,email,handle,null);}}
    public record Review(UUID id,String subjectType,String subjectKey,String subjectLabel,String marketplace,
            String actionKind,String title,String status,String requester,String assigneeName,String assigneeEmail,
            Instant dueAt,Instant createdAt,Instant updatedAt,Instant closedAt,int messageCount,int privateNoteCount,
            String participants,String contextSnapshot,String parentUrl,boolean mentionedMe,
            java.time.LocalDate dueDate,String dueTimeZone,UUID storeId,int unreadMessageCount,String closeReason) {
        public Review(UUID id,String subjectType,String subjectKey,String subjectLabel,String marketplace,String actionKind,String title,String status,String requester,String assigneeName,String assigneeEmail,Instant dueAt,Instant createdAt,Instant updatedAt,Instant closedAt,int messageCount,int privateNoteCount,String participants,String contextSnapshot,String parentUrl,boolean mentionedMe){
            this(id,subjectType,subjectKey,subjectLabel,marketplace,actionKind,title,status,requester,assigneeName,assigneeEmail,dueAt,createdAt,updatedAt,closedAt,messageCount,privateNoteCount,participants,contextSnapshot,parentUrl,mentionedMe,null,null,null,0,null);
        }
        public Review(UUID id,String subjectType,String subjectKey,String subjectLabel,String marketplace,String actionKind,String title,String status,String requester,String assigneeName,String assigneeEmail,Instant dueAt,Instant createdAt,Instant updatedAt,Instant closedAt,int messageCount,int privateNoteCount,String participants,String contextSnapshot,String parentUrl,boolean mentionedMe,java.time.LocalDate dueDate,String dueTimeZone,UUID storeId,int unreadMessageCount){this(id,subjectType,subjectKey,subjectLabel,marketplace,actionKind,title,status,requester,assigneeName,assigneeEmail,dueAt,createdAt,updatedAt,closedAt,messageCount,privateNoteCount,participants,contextSnapshot,parentUrl,mentionedMe,dueDate,dueTimeZone,storeId,unreadMessageCount,null);}
        public boolean overdue(){return "ACTIVE".equals(status)&&dueAt!=null&&!dueAt.isAfter(Instant.now());}
        public boolean assignedTo(String email){return assigneeEmail!=null&&java.util.Arrays.stream(assigneeEmail.split(",")).anyMatch(e->e.equalsIgnoreCase(email));}
    }
    public record Attachment(UUID id,String fileName,String contentType,long sizeBytes,Instant createdAt) {}
    public record AttachmentData(String fileName,String contentType,byte[] bytes) {}
    public record AttachmentUpload(String fileName,String contentType,byte[] bytes) {}
    public record Message(UUID id,UUID senderId,String senderName,String authorEmail,String messageType,String body,
            Instant createdAt,List<Attachment> attachments) {}
    public record SubjectSummary(UUID reviewId,int activeCount,int activeMessageCount,int totalCount,
            int closedCount,Instant latestActivityAt,int originCount,int relatedCount,int mineCount,int urgentUnreadMentionCount,int unreadMessageCount,int directMessageCount,int relatedMessageCount) {}
    public record PostedMessage(UUID reviewId,UUID messageId) {}
    public record HuddleTranscriptMessage(UUID senderId,String senderName,String senderEmail,String body,Instant createdAt) {}
    public record PendingMention(UUID id,UUID reviewId,String recipientName,String recipientEmail,String accountName,
            String subjectLabel,String authorEmail,String body,String notificationKind) {}

    private static final String VIEWER="nullif(current_setting('app.user_email',true),'')";
    private static final String UNREAD_MESSAGES="""
        (SELECT count(*) FROM collaboration_messages unread_message
         WHERE unread_message.tenant_id=review.tenant_id AND unread_message.review_id=review.id
           AND unread_message.message_type='TEAM_CHAT' AND lower(unread_message.author_email)<>lower(%s)
           AND NOT EXISTS (SELECT 1 FROM collaboration_read_receipts receipt JOIN app_users reader ON reader.id=receipt.user_id
             WHERE receipt.tenant_id=review.tenant_id AND receipt.message_id=unread_message.id AND lower(reader.email)=lower(%s)))
        """.formatted(VIEWER,VIEWER);
    private static final String SHOPIFY_STORE_ACCESS="""
        EXISTS(SELECT 1 FROM app_users viewer WHERE lower(viewer.email)=lower(%s) AND viewer.status='ACTIVE'
          AND (EXISTS(SELECT 1 FROM platform_administrators admin WHERE admin.user_id=viewer.id AND admin.active)
            OR EXISTS(SELECT 1 FROM effective_account_memberships member WHERE member.tenant_id=sv.tenant_id AND member.user_id=viewer.id
              AND (member.role='OWNER' OR (member.role='ADMIN' AND NOT member.stores_restricted)
                OR EXISTS(SELECT 1 FROM membership_store_access grant_store WHERE grant_store.tenant_id=member.tenant_id AND grant_store.user_id=member.user_id AND grant_store.marketplace_connection_id=sv.marketplace_connection_id)))))
        """.formatted(VIEWER);
    private static final String LEGACY_AMAZON_STORES="""
        SELECT listing.marketplace_connection_id store FROM amazon_listings listing
        WHERE review.subject_type='MARKETPLACE_SKU' AND listing.tenant_id=review.tenant_id AND listing.seller_sku=review.subject_key
        UNION
        SELECT orders.marketplace_connection_id store FROM amazon_orders orders
        WHERE review.subject_type='ORDER' AND orders.tenant_id=review.tenant_id AND orders.amazon_order_id=review.subject_key
        """;
    private static final String SOURCE_STORE="coalesce(review.marketplace_connection_id,(SELECT CASE WHEN count(*)=1 THEN (array_agg(origin.store))[1] END FROM ("+LEGACY_AMAZON_STORES+") origin))";
    // A source conversation never grants access to another marketplace store.
    private static final String REVIEW_STORE_ACCESS="""
        ((review.marketplace_connection_id IS NULL AND review.subject_type NOT IN ('ORDER','MARKETPLACE_SKU')) OR
        (SOURCE_STORE IS NULL AND EXISTS(SELECT 1 FROM app_users unrestricted WHERE lower(unrestricted.email)=lower(%s) AND unrestricted.status='ACTIVE'
          AND (EXISTS(SELECT 1 FROM platform_administrators admin WHERE admin.user_id=unrestricted.id AND admin.active)
            OR EXISTS(SELECT 1 FROM effective_account_memberships member WHERE member.tenant_id=review.tenant_id AND member.user_id=unrestricted.id
              AND (member.role='OWNER' OR (member.role='ADMIN' AND NOT member.stores_restricted)))))) OR EXISTS(
          SELECT 1 FROM marketplace_connections connection WHERE connection.tenant_id=review.tenant_id
          AND connection.id=SOURCE_STORE AND EXISTS(
            SELECT 1 FROM app_users viewer WHERE lower(viewer.email)=lower(%s) AND viewer.status='ACTIVE'
            AND (EXISTS(SELECT 1 FROM platform_administrators admin WHERE admin.user_id=viewer.id AND admin.active)
              OR EXISTS(SELECT 1 FROM effective_account_memberships member WHERE member.tenant_id=review.tenant_id AND member.user_id=viewer.id
                AND (member.role='OWNER' OR (member.role='ADMIN' AND NOT member.stores_restricted)
                  OR EXISTS(SELECT 1 FROM membership_store_access grant_store WHERE grant_store.tenant_id=member.tenant_id
                    AND grant_store.user_id=member.user_id AND grant_store.marketplace_connection_id=SOURCE_STORE)))))))
        """.replace("SOURCE_STORE",SOURCE_STORE).formatted(VIEWER,VIEWER);
    private static final String SHOPIFY_THREAD_ACCESS=REVIEW_STORE_ACCESS+" AND (review.subject_type<>'MARKETPLACE_SKU' OR review.subject_key NOT LIKE 'SHOPIFY:%' OR EXISTS(SELECT 1 FROM shopify_variants sv JOIN marketplace_connections sc ON sc.tenant_id=sv.tenant_id AND sc.id=sv.marketplace_connection_id AND sc.channel='SHOPIFY' AND sc.status<>'DISABLED' WHERE sv.tenant_id=review.tenant_id AND 'SHOPIFY:'||sv.id::text=review.subject_key AND "+SHOPIFY_STORE_ACCESS+")) AND (review.subject_type<>'ORDER' OR review.subject_key NOT LIKE 'SHOPIFY_ORDER:%' OR EXISTS(SELECT 1 FROM shopify_orders sv JOIN marketplace_connections sc ON sc.tenant_id=sv.tenant_id AND sc.id=sv.marketplace_connection_id AND sc.channel='SHOPIFY' AND sc.status<>'DISABLED' WHERE sv.tenant_id=review.tenant_id AND 'SHOPIFY_ORDER:'||sv.id::text=review.subject_key AND "+SHOPIFY_STORE_ACCESS+"))";
    static final String VISIBLE_THREAD="("+"""
        EXISTS (SELECT 1 FROM collaboration_messages visible_message
                WHERE visible_message.review_id=review.id AND visible_message.message_type='TEAM_CHAT')
        OR EXISTS (SELECT 1 FROM collaboration_messages private_message
                   WHERE private_message.review_id=review.id AND private_message.message_type='PRIVATE_NOTE'
                     AND lower(private_message.author_email)=lower(%s))
        """.formatted(VIEWER)+") AND "+SHOPIFY_THREAD_ACCESS;
    private static final String REVIEW_COLUMNS="""
        review.id,review.subject_type,review.subject_key,review.subject_label,review.marketplace,
        review.action_kind,review.title,review.status,review.requested_by,
        coalesce((SELECT string_agg(u.display_name,', ' ORDER BY u.display_name) FROM collaboration_assignments a JOIN app_users u ON u.id=a.user_id WHERE a.tenant_id=review.tenant_id AND a.review_id=review.id),assignee.display_name),
        coalesce((SELECT string_agg(u.email,',' ORDER BY u.email) FROM collaboration_assignments a JOIN app_users u ON u.id=a.user_id WHERE a.tenant_id=review.tenant_id AND a.review_id=review.id),assignee.email),
        review.due_at,review.created_at,review.updated_at,review.closed_at,
        (SELECT count(*) FROM collaboration_messages visible_count WHERE visible_count.review_id=review.id AND
          (visible_count.message_type='TEAM_CHAT' OR (visible_count.message_type='PRIVATE_NOTE' AND lower(visible_count.author_email)=lower(%s)))),
        (SELECT count(*) FROM collaboration_messages private_count WHERE private_count.review_id=review.id
          AND private_count.message_type='PRIVATE_NOTE' AND lower(private_count.author_email)=lower(%s)),
        coalesce((SELECT string_agg(participant.name,', ' ORDER BY participant.name) FROM (
          SELECT DISTINCT coalesce(author.display_name,message.author_email) AS name
          FROM collaboration_messages message LEFT JOIN app_users author ON author.id=message.sender_id
          WHERE message.review_id=review.id AND message.message_type='TEAM_CHAT'
          UNION
          SELECT DISTINCT mentioned.display_name AS name FROM collaboration_mentions mention
          JOIN collaboration_messages mentioned_message ON mentioned_message.id=mention.message_id AND mentioned_message.message_type='TEAM_CHAT'
          JOIN app_users mentioned ON mentioned.id=mention.mentioned_user_id WHERE mention.review_id=review.id
        ) participant),review.requested_by),
        review.context_snapshot::text,review.parent_url,
        EXISTS (SELECT 1 FROM collaboration_mentions mine JOIN app_users me ON me.id=mine.mentioned_user_id
                WHERE mine.review_id=review.id AND mine.notification_kind='MENTION' AND lower(me.email)=lower(%s)),
        review.due_date,review.due_time_zone,REVIEW_SOURCE_STORE
        """.replace("REVIEW_SOURCE_STORE",SOURCE_STORE).formatted(VIEWER,VIEWER,VIEWER)+","+UNREAD_MESSAGES+",review.close_reason";

    private final JdbcTemplate jdbc;
    private final com.nextaicommerce.platform.fba.FbaShipmentParents fbaParents;
    public CollaborationRepository(JdbcTemplate jdbc){this(jdbc,null);}
    @org.springframework.beans.factory.annotation.Autowired
    public CollaborationRepository(JdbcTemplate jdbc,com.nextaicommerce.platform.fba.FbaShipmentParents fbaParents){this.jdbc=jdbc;this.fbaParents=fbaParents;}

    /** Accepted memberships, not the account currently selected in another browser tab. */
    @Transactional(readOnly=true)
    public java.util.Set<UUID> huddleTenants(String email){
        var result=new java.util.LinkedHashSet<UUID>();
        var tenants=jdbc.query("SELECT id FROM tenants WHERE status='ACTIVE'",(rs,n)->rs.getObject(1,UUID.class));
        if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM app_users u JOIN platform_administrators p ON p.user_id=u.id AND p.active WHERE lower(u.email)=lower(?) AND u.status='ACTIVE')",Boolean.class,email)))return java.util.Set.copyOf(tenants);
        for(UUID tenant:tenants){
            setContext(tenant,email);
            if(Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM app_users u WHERE lower(u.email)=lower(?) AND u.status='ACTIVE'
                  AND (EXISTS(SELECT 1 FROM platform_administrators p WHERE p.user_id=u.id AND p.active)
                    OR EXISTS(SELECT 1 FROM effective_account_memberships m WHERE m.tenant_id=? AND m.user_id=u.id
                      AND m.role IN ('OWNER','ADMIN','OPERATOR','VIEWER'))))
                """,Boolean.class,email,tenant)))result.add(tenant);
        }
        return java.util.Set.copyOf(result);
    }

    @Transactional(readOnly=true)
    public List<Member> members(UUID tenantId){
        setContext(tenantId,null);
        var rows=jdbc.query("""
            SELECT user_account.id,user_account.display_name,user_account.email,picture.user_id FROM app_users user_account LEFT JOIN user_profile_pictures picture ON picture.user_id=user_account.id
            WHERE user_account.status='ACTIVE' AND (EXISTS(SELECT 1 FROM effective_account_memberships membership WHERE membership.tenant_id=? AND membership.user_id=user_account.id) OR EXISTS(SELECT 1 FROM platform_administrators p WHERE p.user_id=user_account.id AND p.active))
            ORDER BY lower(user_account.display_name),lower(user_account.email),user_account.id
            """,(rs,row)->new Member(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),null,rs.getObject(4)==null?null:CollaborationWatchers.photoUrl(tenantId,rs.getObject(1,UUID.class))),tenantId);
        var counts=new java.util.HashMap<String,Integer>();rows.forEach(member->counts.merge(baseHandle(member),1,Integer::sum));
        return rows.stream().map(member->{String handle=baseHandle(member);if(counts.getOrDefault(handle,0)>1)handle+="."+member.id().toString().substring(0,6);return new Member(member.id(),member.name(),member.email(),handle,member.photoUrl());}).toList();
    }

    /** Current source-store membership for an already-authorized conversation. */
    @Transactional(readOnly=true)
    public List<Member> membersForReview(UUID tenant,UUID id,String actor){
        var review=review(tenant,id,actor);if(review==null)throw new org.springframework.security.access.AccessDeniedException("Conversation access required.");
        var all=members(tenant);if(all.isEmpty())return all;setContext(tenant,actor);
        var args=new ArrayList<Object>();all.forEach(m->args.add(m.id()));args.add(tenant);args.add(id);
        var allowed=new java.util.HashSet<>(jdbc.query("SELECT person.id FROM collaboration_reviews review JOIN app_users person ON person.id IN ("+String.join(",",Collections.nCopies(all.size(),"?"))+") WHERE review.tenant_id=? AND review.id=? AND ("+sourceAccessFor("person.email")+")",(rs,n)->rs.getObject(1,UUID.class),args.toArray()));
        return all.stream().filter(m->allowed.contains(m.id())).toList();
    }
    static String sourceStoreExpression(){return SOURCE_STORE;}
    static String sourceAccessFor(String viewerExpression){return SHOPIFY_THREAD_ACCESS.replace(VIEWER,viewerExpression);}

    @Transactional(readOnly=true)
    public Member currentMember(UUID tenantId,String email){
        setContext(tenantId,email);
        var rows=jdbc.query("""
            SELECT user_account.id,user_account.display_name,user_account.email
            FROM app_users user_account
            WHERE lower(user_account.email)=lower(?) AND user_account.status='ACTIVE'
            LIMIT 1
            """,(rs,row)->new Member(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),baseHandle(
                new Member(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),null))),email);
        return rows.isEmpty()?null:rows.getFirst();
    }

    @Transactional(readOnly=true)
    public List<Review> reviews(UUID tenantId,String view,String subjectType,String subjectKey,String viewerEmail){
        setContext(tenantId,viewerEmail);
        String normalized=view==null?"ACTIVE":view.toUpperCase(Locale.ROOT);
        String condition=switch(normalized){
            case "CLOSED"->" AND review.status='CLOSED'";
            case "ASSIGNED"->" AND review.status='ACTIVE' AND (lower(assignee.email)=lower("+VIEWER+") OR EXISTS(SELECT 1 FROM collaboration_assignments a JOIN app_users u ON u.id=a.user_id WHERE a.review_id=review.id AND a.tenant_id=review.tenant_id AND lower(u.email)=lower("+VIEWER+")))";
            case "MENTIONS"->" AND review.status='ACTIVE' AND EXISTS (SELECT 1 FROM collaboration_mentions filter_mention JOIN app_users filter_user ON filter_user.id=filter_mention.mentioned_user_id WHERE filter_mention.review_id=review.id AND filter_mention.notification_kind='MENTION' AND lower(filter_user.email)=lower("+VIEWER+"))";
            case "PRIVATE"->" AND review.status='ACTIVE' AND EXISTS (SELECT 1 FROM collaboration_messages filter_private WHERE filter_private.review_id=review.id AND filter_private.message_type='PRIVATE_NOTE' AND lower(filter_private.author_email)=lower("+VIEWER+"))";
            case "ALL"->"";
            default->" AND review.status='ACTIVE'";
        };
        List<Object> values=new ArrayList<>();values.add(tenantId);
        if(subjectType!=null&&!subjectType.isBlank()){condition+=" AND review.subject_type=?";values.add(subjectType.toUpperCase(Locale.ROOT));}
        if(subjectKey!=null&&!subjectKey.isBlank()){condition+=" AND review.subject_key=?";values.add(subjectKey);}
        return jdbc.query("SELECT "+REVIEW_COLUMNS+" FROM collaboration_reviews review LEFT JOIN app_users assignee ON assignee.id=review.assigned_to WHERE review.tenant_id=? AND ("+VISIBLE_THREAD+")"+condition+" ORDER BY CASE WHEN review.status='CLOSED' THEN 1 ELSE 0 END,review.updated_at DESC LIMIT 250",
            (rs,row)->review(rs),values.toArray());
    }

    // Related records reference the same conversation, retaining its original subject and URL.
    // Every join stays tenant- and store-scoped; private-note visibility is applied by callers.
    private static String subjectMatch(String type,String key) {
        return "(review.subject_type="+type+" AND review.subject_key="+key+") OR "
            +"(review.subject_type='ORDER' AND EXISTS (SELECT 1 FROM amazon_order_items linked_item "
            +"LEFT JOIN marketplace_sku_mappings linked_map ON linked_map.tenant_id=linked_item.tenant_id "
            +"AND linked_map.marketplace_connection_id=linked_item.marketplace_connection_id "
            +"AND linked_map.marketplace_sku=linked_item.seller_sku AND linked_map.status='ACTIVE' "
            +"LEFT JOIN marketplace_sku_mapping_components linked_component ON linked_component.tenant_id=linked_map.tenant_id "
            +"AND linked_component.marketplace_sku_mapping_id=linked_map.id "
            +"WHERE linked_item.tenant_id=review.tenant_id AND linked_item.amazon_order_id=review.subject_key "
            +"AND (("+type+"='MARKETPLACE_SKU' AND linked_item.seller_sku="+key+") "
            +"OR ("+type+"='CATALOG' AND linked_component.account_catalog_item_id::text="+key+") "
            +"OR ("+type+"='INVENTORY' AND linked_component.account_catalog_item_id::text=split_part("+key+",'|',1))))) OR "
            +"("+type+"='ORDER' AND review.subject_type='MARKETPLACE_SKU' AND EXISTS ("
            +"SELECT 1 FROM amazon_order_items inherited_item WHERE inherited_item.tenant_id=review.tenant_id "
            +"AND inherited_item.amazon_order_id="+key+" AND inherited_item.seller_sku=review.subject_key "
            +"AND (review.marketplace_connection_id IS NULL OR review.marketplace_connection_id=inherited_item.marketplace_connection_id)))";
    }

    @Transactional(readOnly=true)
    public List<Review> subjectReviews(UUID tenantId,String subjectType,String subjectKey,boolean includeClosed,String viewerEmail){
        setContext(tenantId,viewerEmail);
        return jdbc.query("WITH requested AS (SELECT ?::text AS kind,?::text AS key) SELECT "+REVIEW_COLUMNS
            +" FROM collaboration_reviews review CROSS JOIN requested LEFT JOIN app_users assignee ON assignee.id=review.assigned_to"
            +" WHERE review.tenant_id=? AND ("+subjectMatch("requested.kind","requested.key")+") AND ("+VISIBLE_THREAD+") "
            +(includeClosed?"":"AND review.status='ACTIVE'")+" ORDER BY review.updated_at DESC LIMIT 50",
            (rs,row)->review(rs),subjectType.toUpperCase(Locale.ROOT),subjectKey,tenantId);
    }

    @Transactional(readOnly=true)
    public Review review(UUID tenantId,UUID reviewId,String viewerEmail){
        setContext(tenantId,viewerEmail);
        var rows=jdbc.query("SELECT "+REVIEW_COLUMNS+" FROM collaboration_reviews review LEFT JOIN app_users assignee ON assignee.id=review.assigned_to WHERE review.tenant_id=? AND review.id=? AND ("+VISIBLE_THREAD+")",
            (rs,row)->review(rs),tenantId,reviewId);
        return rows.isEmpty()?null:rows.getFirst();
    }

    /** Hydrate one authorized page in one query, preserving per-viewer visibility. */
    @Transactional(readOnly=true)
    public List<Review> reviewsByIds(UUID tenantId,List<UUID> ids,String viewerEmail){
        if(ids.isEmpty())return List.of();
        setContext(tenantId,viewerEmail);
        String marks=String.join(",",Collections.nCopies(ids.size(),"?"));
        var values=new ArrayList<Object>();values.add(tenantId);values.addAll(ids);
        return jdbc.query("SELECT "+REVIEW_COLUMNS+" FROM collaboration_reviews review LEFT JOIN app_users assignee ON assignee.id=review.assigned_to WHERE review.tenant_id=? AND review.id IN ("+marks+") AND ("+VISIBLE_THREAD+")",
            (rs,row)->review(rs),values.toArray());
    }

    public record Indicators(boolean attachment,boolean link) {}

    /** Only viewer-visible evidence; no attachment metadata, message bodies or URLs leave this projection. */
    @Transactional(readOnly=true)
    public Map<UUID,Indicators> indicatorsByReview(UUID tenantId,List<UUID> ids,String viewerEmail){
        var result=new LinkedHashMap<UUID,Indicators>();if(ids.isEmpty())return result;
        if(ids.size()>200)throw new IllegalArgumentException("Indicator batch exceeds 200 reviews.");
        setContext(tenantId,viewerEmail);
        String marks=String.join(",",Collections.nCopies(ids.size(),"?"));
        String visible="message.tenant_id=review.tenant_id AND message.review_id=review.id AND (message.message_type='TEAM_CHAT' OR (message.message_type='PRIVATE_NOTE' AND lower(message.author_email)=lower("+VIEWER+")))";
        String sql="SELECT review.id, EXISTS(SELECT 1 FROM collaboration_messages message JOIN collaboration_attachments attachment ON attachment.tenant_id=message.tenant_id AND attachment.review_id=message.review_id AND attachment.message_id=message.id WHERE "+visible+"), ARRAY(SELECT DISTINCT token[1] FROM collaboration_messages message CROSS JOIN LATERAL regexp_matches(message.body, ?, 'gi') token WHERE "+visible+") FROM collaboration_reviews review WHERE review.tenant_id=? AND review.id IN ("+marks+") AND ("+VISIBLE_THREAD+")";
        var args=new ArrayList<Object>();args.add("https?://[^\\s<>\"']+");args.add(tenantId);args.addAll(ids);
        jdbc.query(sql,rs->{while(rs.next()){
            boolean linked=false;var tokens=rs.getArray(3);
            if(tokens!=null){try{for(Object token:(Object[])tokens.getArray())if(visibleWebLink(String.valueOf(token))){linked=true;break;}}finally{tokens.free();}}
            result.put(rs.getObject(1,UUID.class),new Indicators(rs.getBoolean(2),linked));
        }return null;},args.toArray());
        return result;
    }

    static boolean visibleWebLink(String token){
        if(token==null)return false;
        String value=token.replaceAll("[.,;:!?]+$", "");
        for(String pair:List.of("()","[]","{}")){
            char open=pair.charAt(0),close=pair.charAt(1);
            while(value.endsWith(String.valueOf(close))&&value.chars().filter(c->c==close).count()>value.chars().filter(c->c==open).count())value=value.substring(0,value.length()-1);
        }
        try{var uri=java.net.URI.create(value);return ("http".equalsIgnoreCase(uri.getScheme())||"https".equalsIgnoreCase(uri.getScheme()))&&uri.getUserInfo()==null&&uri.getPort()<=65535&&!uri.toURL().getHost().isBlank();}
        catch(Exception invalid){return false;}
    }

    /** Public-thread people only; never derive participant identity from private notes. */
    @Transactional(readOnly=true)
    public Map<UUID,List<CollaborationPerson>> peopleByReview(UUID tenantId,List<UUID> ids,String viewerEmail){
        var result=new LinkedHashMap<UUID,List<CollaborationPerson>>();if(ids.isEmpty())return result;
        setContext(tenantId,viewerEmail);
        String marks=String.join(",",Collections.nCopies(ids.size(),"?"));
        var args=new ArrayList<Object>();args.add(tenantId);args.addAll(ids);
        String sql="""
            SELECT review.id,person.id,person.display_name,bool_or(audience.assigned),bool_or(audience.participant),picture.user_id
            FROM collaboration_reviews review CROSS JOIN LATERAL (
              SELECT a.user_id,true AS assigned,false AS participant FROM collaboration_assignments a
                WHERE a.tenant_id=review.tenant_id AND a.review_id=review.id
              UNION ALL SELECT review.assigned_to,true,false WHERE review.assigned_to IS NOT NULL
                AND NOT EXISTS(SELECT 1 FROM collaboration_assignments current_assignment WHERE current_assignment.tenant_id=review.tenant_id AND current_assignment.review_id=review.id)
              UNION ALL SELECT coalesce(message.sender_id,author.id),false,true
                FROM collaboration_messages message LEFT JOIN app_users author ON lower(author.email)=lower(message.author_email)
                WHERE message.tenant_id=review.tenant_id AND message.review_id=review.id AND message.message_type='TEAM_CHAT'
              UNION ALL SELECT mention.mentioned_user_id,false,true FROM collaboration_mentions mention
                JOIN collaboration_messages message ON message.id=mention.message_id AND message.message_type='TEAM_CHAT'
                WHERE mention.tenant_id=review.tenant_id AND mention.review_id=review.id AND message.tenant_id=review.tenant_id AND message.review_id=review.id
              UNION ALL SELECT requester.id,false,true FROM app_users requester
                WHERE lower(requester.email)=lower(review.requested_by)
                  AND NOT EXISTS(SELECT 1 FROM collaboration_messages public_message
                    WHERE public_message.tenant_id=review.tenant_id AND public_message.review_id=review.id AND public_message.message_type='TEAM_CHAT')
            ) audience JOIN app_users person ON person.id=audience.user_id LEFT JOIN user_profile_pictures picture ON picture.user_id=person.id
            WHERE review.tenant_id=? AND review.id IN (%s) AND (%s)
            GROUP BY review.id,person.id,person.display_name,picture.user_id ORDER BY review.id,lower(person.display_name),person.id
            """.formatted(marks,VISIBLE_THREAD);
        jdbc.query(sql,(org.springframework.jdbc.core.RowCallbackHandler)rs->result.computeIfAbsent(rs.getObject(1,UUID.class),id->new ArrayList<>())
            .add(new CollaborationPerson(rs.getObject(2,UUID.class),rs.getString(3),rs.getBoolean(4),rs.getBoolean(5),rs.getObject(6)==null?null:CollaborationWatchers.photoUrl(tenantId,rs.getObject(2,UUID.class)))),args.toArray());
        return result;
    }

    @Transactional(readOnly=true)
    public Map<String,SubjectSummary> openSubjectSummaries(UUID tenantId,String subjectType,List<String> subjectKeys,String viewerEmail){
        if(subjectKeys.isEmpty())return Map.of();
        setContext(tenantId,viewerEmail);
        List<String> unique=subjectKeys.stream().distinct().toList();
        String placeholders=String.join(",",Collections.nCopies(unique.size(),"(?)"));
        List<Object> values=new ArrayList<>();values.addAll(unique);values.add(subjectType.toUpperCase(Locale.ROOT));values.add(tenantId);
        Map<String,SubjectSummary> result=new LinkedHashMap<>();
        String sql="WITH requested(key) AS (VALUES "+placeholders+"), kind AS (SELECT ?::text AS value), visible AS ("
            +" SELECT requested.key,review.id,review.status,review.updated_at,"
            +" (review.subject_type=kind.value AND review.subject_key=requested.key) AS origin,"
            // Historical mentions and overdue dates are not proof of an unread @mention.
            +" (EXISTS(SELECT 1 FROM collaboration_assignments a JOIN app_users assigned_user ON assigned_user.id=a.user_id WHERE a.tenant_id=review.tenant_id AND a.review_id=review.id AND lower(assigned_user.email)=lower("+VIEWER+")) OR lower(assignee.email)=lower("+VIEWER+")) AS mine,"
            +" (SELECT count(DISTINCT mention.message_id) FROM collaboration_mentions mention JOIN app_users reader ON reader.id=mention.mentioned_user_id "
            +" JOIN collaboration_messages mentioned_message ON mentioned_message.id=mention.message_id AND mentioned_message.tenant_id=mention.tenant_id "
            +" WHERE mention.tenant_id=review.tenant_id AND mention.review_id=review.id AND mention.notification_kind='MENTION' "
            +" AND mentioned_message.message_type='TEAM_CHAT' AND lower(reader.email)=lower("+VIEWER+") "
            +" AND NOT EXISTS (SELECT 1 FROM collaboration_read_receipts receipt WHERE receipt.tenant_id=mention.tenant_id AND receipt.user_id=reader.id AND receipt.message_id=mention.message_id)) AS unread_mentions,"
            +UNREAD_MESSAGES+" AS unread_messages,"
            +" (SELECT count(*) FROM collaboration_messages shared_message WHERE shared_message.tenant_id=review.tenant_id AND shared_message.review_id=review.id AND shared_message.message_type='TEAM_CHAT') AS shared_messages,"
            +" (SELECT count(*) FROM collaboration_messages message WHERE message.review_id=review.id AND "
            +" (message.message_type='TEAM_CHAT' OR (message.message_type='PRIVATE_NOTE' AND lower(message.author_email)=lower("+VIEWER+")))) AS messages"
            +" FROM requested CROSS JOIN kind JOIN collaboration_reviews review ON ("+subjectMatch("kind.value","requested.key")+")"
            +" LEFT JOIN app_users assignee ON assignee.id=review.assigned_to WHERE review.tenant_id=? AND ("+VISIBLE_THREAD+"))"
            +" SELECT key,(array_agg(id ORDER BY updated_at DESC) FILTER (WHERE status='ACTIVE'))[1],"
            +" count(*) FILTER (WHERE status='ACTIVE'),coalesce(sum(messages) FILTER (WHERE status='ACTIVE'),0),"
            +" count(*),count(*) FILTER (WHERE status='CLOSED'),max(updated_at),"
            +" count(*) FILTER (WHERE status='ACTIVE' AND origin),count(*) FILTER (WHERE status='ACTIVE' AND NOT origin),"
            +" count(*) FILTER (WHERE status='ACTIVE' AND mine),coalesce(sum(unread_mentions) FILTER (WHERE status='ACTIVE'),0),coalesce(sum(unread_messages) FILTER (WHERE status='ACTIVE' AND origin),0),"
            +" coalesce(sum(shared_messages) FILTER (WHERE status='ACTIVE' AND origin),0),coalesce(sum(shared_messages) FILTER (WHERE status='ACTIVE' AND NOT origin),0) FROM visible GROUP BY key";
        jdbc.query(sql,(org.springframework.jdbc.core.ResultSetExtractor<Void>)rs->{
            while(rs.next())result.put(rs.getString(1),new SubjectSummary(rs.getObject(2,UUID.class),rs.getInt(3),rs.getInt(4),rs.getInt(5),rs.getInt(6),instant(rs,7),rs.getInt(8),rs.getInt(9),rs.getInt(10),rs.getInt(11),rs.getInt(12),rs.getInt(13),rs.getInt(14)));return null;
        },values.toArray());
        return result;
    }

    @Transactional(readOnly=true)
    public List<UUID> unreadMentionMessages(UUID tenantId,UUID reviewId,String viewerEmail){
        setContext(tenantId,viewerEmail);
        return jdbc.queryForList("""
            SELECT DISTINCT mention.message_id FROM collaboration_mentions mention
            JOIN app_users reader ON reader.id=mention.mentioned_user_id
            JOIN collaboration_messages message ON message.id=mention.message_id AND message.tenant_id=mention.tenant_id
            WHERE mention.tenant_id=? AND mention.review_id=? AND lower(reader.email)=lower(?)
              AND mention.notification_kind='MENTION' AND message.message_type='TEAM_CHAT'
              AND NOT EXISTS (SELECT 1 FROM collaboration_read_receipts receipt WHERE receipt.tenant_id=mention.tenant_id
                  AND receipt.user_id=reader.id AND receipt.message_id=mention.message_id)
            """,UUID.class,tenantId,reviewId,viewerEmail);
    }

    @Transactional
    public boolean acknowledgeMessages(UUID tenantId,UUID reviewId,String viewerEmail,List<UUID> messageIds){
        if(messageIds.size()>250)throw new IllegalArgumentException("Acknowledge up to 250 messages at a time.");
        setContext(tenantId,viewerEmail);
        if(review(tenantId,reviewId,viewerEmail)==null)return false;
        if(messageIds.isEmpty())return true;
        var ids=messageIds.stream().distinct().toList();
        jdbc.update("INSERT INTO collaboration_read_receipts(tenant_id,user_id,message_id) "
            +"SELECT message.tenant_id,reader.id,message.id FROM collaboration_messages message JOIN app_users reader ON lower(reader.email)=lower(?) "
            +"WHERE message.tenant_id=? AND message.review_id=? AND message.message_type='TEAM_CHAT' AND message.id IN ("
            +String.join(",",Collections.nCopies(ids.size(),"?"))+") ON CONFLICT DO NOTHING",
            receiptArguments(tenantId,viewerEmail,reviewId,ids));
        return true;
    }
    private Object[] receiptArguments(UUID tenantId,String viewerEmail,UUID reviewId,List<UUID> ids){
        var args=new ArrayList<Object>();args.add(viewerEmail);args.add(tenantId);args.add(reviewId);args.addAll(ids);return args.toArray();
    }

    @Transactional(readOnly=true)
    public List<Message> messages(UUID tenantId,UUID reviewId,String viewerEmail,String requestedType){
        setContext(tenantId,viewerEmail);guardShopifyReview(tenantId,reviewId);String type=normalizeMessageType(requestedType);
        String privacy="PRIVATE_NOTE".equals(type)?" AND lower(message.author_email)=lower("+VIEWER+")":"";
        var base=jdbc.query("""
            SELECT message.id,message.sender_id,coalesce(sender.display_name,message.author_email),message.author_email,
              message.message_type,message.body,message.created_at
            FROM collaboration_messages message LEFT JOIN app_users sender ON sender.id=message.sender_id
            JOIN collaboration_reviews review ON review.id=message.review_id AND review.tenant_id=message.tenant_id
            WHERE message.tenant_id=? AND message.review_id=? AND message.message_type=? %s ORDER BY message.created_at
            """.formatted(privacy),(rs,row)->new Message(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getString(3),rs.getString(4),rs.getString(5),rs.getString(6),instant(rs,7),List.of()),tenantId,reviewId,type);
        if(base.isEmpty())return base;
        String placeholders=String.join(",",Collections.nCopies(base.size(),"?"));Map<UUID,List<Attachment>> byMessage=new java.util.HashMap<>();
        jdbc.query("SELECT id,message_id,file_name,content_type,size_bytes,created_at FROM collaboration_attachments WHERE tenant_id=? AND message_id IN ("+placeholders+") ORDER BY created_at",rs->{
            while(rs.next())byMessage.computeIfAbsent(rs.getObject(2,UUID.class),ignored->new ArrayList<>()).add(new Attachment(rs.getObject(1,UUID.class),rs.getString(3),rs.getString(4),rs.getLong(5),instant(rs,6)));return null;
        },join(tenantId,base.stream().map(Message::id).toList()));
        return base.stream().map(message->new Message(message.id(),message.senderId(),message.senderName(),message.authorEmail(),message.messageType(),message.body(),message.createdAt(),byMessage.getOrDefault(message.id(),List.of()))).toList();
    }

    @Transactional
    public PostedMessage create(UUID tenantId,String subjectType,String subjectKey,String subjectLabel,String marketplace,
            String actionKind,String title,String message,String messageType,String contextSnapshot,String parentUrl,
            String authorEmail,UUID assigneeId,Instant dueAt,List<AttachmentUpload> attachments){
        setContext(tenantId,authorEmail);String type=normalizeMessageType(messageType);UUID shopifyStore=sourceSubjectStore(tenantId,subjectType,subjectKey);
        if(shopifyStore!=null&&assigneeId!=null&&!permittedSourceMember(tenantId,shopifyStore,assigneeId))throw new IllegalArgumentException("Choose a teammate with access to this store.");
        UUID reviewId=jdbc.queryForObject("""
            INSERT INTO collaboration_reviews(tenant_id,subject_type,subject_key,subject_label,marketplace,action_kind,title,
              requested_by,created_by,assigned_to,due_at,context_snapshot,parent_url,marketplace_connection_id)
            VALUES (?,?,?,?,?,?,?,?,(SELECT id FROM app_users WHERE lower(email)=lower(?) LIMIT 1),?,?,CAST(? AS jsonb),?,?) RETURNING id
            """,UUID.class,tenantId,subjectType.toUpperCase(Locale.ROOT),subjectKey,subjectLabel,marketplace,actionKind,title,
            authorEmail,authorEmail,assigneeId,dueAt==null?null:java.sql.Timestamp.from(dueAt),contextSnapshot,parentUrl,shopifyStore);
        UUID messageId=jdbc.queryForObject("""
            INSERT INTO collaboration_messages(tenant_id,review_id,author_email,sender_id,message_type,body)
            VALUES (?,?,?,(SELECT id FROM app_users WHERE lower(email)=lower(?) LIMIT 1),?,?) RETURNING id
            """,UUID.class,tenantId,reviewId,authorEmail,authorEmail,type,message.trim());
        saveAttachmentsInternal(tenantId,reviewId,messageId,authorEmail,attachments);return new PostedMessage(reviewId,messageId);
    }

    @Transactional
    public PostedMessage createGeneralTask(UUID tenantId,String title,String description,String authorEmail,Set<UUID> people,Instant dueAt){
        var posted=create(tenantId,"PLATFORM","GENERAL:"+UUID.randomUUID(),title,null,"TASK",title,description,
            "TEAM_CHAT","{}",null,authorEmail,null,dueAt,List.of());
        // Create and assign atomically: invalid/cross-account assignees must not leave an orphan task.
        assign(tenantId,posted.reviewId(),authorEmail,initialAssignees(tenantId,authorEmail,people,description),true);
        return posted;
    }

    @Transactional
    public PostedMessage createStoreTask(UUID tenantId,UUID storeId,String title,String description,String actor,Set<UUID> people,java.time.LocalDate date,String zone){
        setContext(tenantId,actor);
        people=initialAssignees(tenantId,actor,people,description);
        if(storeId!=null&&!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM marketplace_connections WHERE tenant_id=? AND id=?)",Boolean.class,tenantId,storeId)))throw new IllegalArgumentException("Choose a store from this account.");
        if(storeId!=null){
            UUID actorId=jdbc.queryForObject("SELECT id FROM app_users WHERE lower(email)=lower(?) AND status='ACTIVE'",UUID.class,actor);
            if(!permittedSourceMember(tenantId,storeId,actorId))throw new org.springframework.security.access.AccessDeniedException("Source store access required.");
            for(UUID person:people)if(!permittedSourceMember(tenantId,storeId,person))throw new IllegalArgumentException("Choose teammates with access to this store.");
        }
        var posted=createGeneralTask(tenantId,title,description.isBlank()?title:description,actor,people,deadline(date,zone));
        jdbc.update("UPDATE collaboration_reviews SET marketplace_connection_id=?,due_date=?,due_time_zone=? WHERE tenant_id=? AND id=?",storeId,date==null?null:java.sql.Date.valueOf(date),date==null?null:zone,tenantId,posted.reviewId());
        return posted;
    }

    private Set<UUID> initialAssignees(UUID tenantId,String actor,Set<UUID> explicit,String body){
        if(!explicit.isEmpty())return explicit;
        var mentioned=CollaborationMentionService.mentionedMemberIds(body,members(tenantId),actor);
        if(!mentioned.isEmpty())return mentioned;
        return Set.of(jdbc.queryForObject("SELECT id FROM app_users WHERE lower(email)=lower(?) AND status='ACTIVE'",UUID.class,actor));
    }

    @Transactional
    public PostedMessage createStoreTaskWithFiles(UUID tenantId,UUID storeId,String title,String description,String actor,Set<UUID> people,java.time.LocalDate date,String zone,List<AttachmentUpload> files){
        var posted=createStoreTask(tenantId,storeId,title,description,actor,people,date,zone);
        saveAttachmentsInternal(tenantId,posted.reviewId(),posted.messageId(),actor,files);
        return posted;
    }

    public static Instant deadline(java.time.LocalDate date,String zone){return date==null?null:date.plusDays(1).atStartOfDay(java.time.ZoneId.of(zone)).toInstant();}

    @Transactional
    public PostedMessage createDatedConversation(UUID tenantId,String subjectType,String subjectKey,String subjectLabel,String marketplace,
            String actionKind,String title,String message,String messageType,String contextSnapshot,String parentUrl,
            String actor,UUID assignee,java.time.LocalDate date,String zone,List<AttachmentUpload> attachments){
        var posted=create(tenantId,subjectType,subjectKey,subjectLabel,marketplace,actionKind,title,message,messageType,contextSnapshot,parentUrl,actor,assignee,deadline(date,zone),attachments);
        if(date!=null)setDueDate(tenantId,posted.reviewId(),actor,date,zone);
        return posted;
    }

    @Transactional
    public Review setDueDate(UUID tenantId,UUID reviewId,String actor,java.time.LocalDate date,String zone){
        setContext(tenantId,actor);
        var current=review(tenantId,reviewId,actor);
        if(current==null)throw new IllegalArgumentException("This conversation is no longer available.");
        if(!"ACTIVE".equals(current.status()))throw new IllegalArgumentException("Reopen this conversation before changing its due date.");
        Instant due=deadline(date,zone);
        jdbc.update("UPDATE collaboration_reviews SET due_at=?,due_date=?,due_time_zone=?,updated_at=now() WHERE tenant_id=? AND id=?",due==null?null:java.sql.Timestamp.from(due),date==null?null:java.sql.Date.valueOf(date),date==null?null:zone,tenantId,reviewId);
        return review(tenantId,reviewId,actor);
    }

    /** The editable discussion title never changes the identity or label of its source record. */
    @Transactional
    public Review setTitle(UUID tenantId,UUID reviewId,String actor,String title){
        if(title==null||title.isBlank()||title.strip().length()>240)throw new IllegalArgumentException("Enter a subject of up to 240 characters.");
        setContext(tenantId,actor);guardShopifyReview(tenantId,reviewId);
        var current=review(tenantId,reviewId,actor);
        if(current==null)throw new IllegalArgumentException("This conversation is no longer available.");
        if(jdbc.update("UPDATE collaboration_reviews SET title=?,updated_at=now() WHERE tenant_id=? AND id=?",title.strip(),tenantId,reviewId)!=1)
            throw new IllegalArgumentException("This conversation is no longer available.");
        return review(tenantId,reviewId,actor);
    }

    @Transactional
    public PostedMessage createInitialConversation(UUID tenantId,String subjectType,String subjectKey,String subjectLabel,String marketplace,
            String actionKind,String title,String message,String messageType,String contextSnapshot,String parentUrl,
            String actor,Set<UUID> people,java.time.LocalDate date,String zone,List<AttachmentUpload> files){
        boolean team="TEAM_CHAT".equals(normalizeMessageType(messageType));
        var posted=createDatedConversation(tenantId,subjectType,subjectKey,subjectLabel,marketplace,actionKind,title,message,messageType,
            contextSnapshot,parentUrl,actor,null,team?date:null,zone,files);
        if(team)assign(tenantId,posted.reviewId(),actor,initialAssignees(tenantId,actor,people,message),true);
        return posted;
    }

    /** A draft UUID is a retry key, never record identity or permission. The transaction lock
     * serializes simultaneous submissions across application processes without merging distinct drafts. */
    @Transactional
    public PostedMessage createInitialConversationOnce(UUID requestId,UUID tenantId,String subjectType,String subjectKey,String subjectLabel,String marketplace,
            String actionKind,String title,String message,String messageType,String contextSnapshot,String parentUrl,
            String actor,Set<UUID> people,java.time.LocalDate date,String zone,List<AttachmentUpload> files){
        setContext(tenantId,actor);
        var mapper=new tools.jackson.databind.ObjectMapper();
        var input=new java.util.ArrayList<Object>(java.util.Arrays.asList(subjectType,subjectKey,subjectLabel,marketplace,actionKind,title,message,messageType,contextSnapshot,parentUrl,
            people.stream().map(UUID::toString).sorted().toList(),date==null?null:date.toString(),zone));
        for(var file:files)input.add(java.util.Arrays.asList(file.fileName(),file.contentType(),file.bytes()));
        final String fingerprint;
        try{fingerprint=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(input)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
        String key=tenantId+"|"+actor.toLowerCase(Locale.ROOT)+"|"+requestId;
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",(org.springframework.jdbc.core.ResultSetExtractor<Void>)rs->null,key);
        var prior=jdbc.query("""
            SELECT id,context_snapshot->>'_createRequestHash',context_snapshot->>'_createMessageId' FROM collaboration_reviews
            WHERE tenant_id=? AND lower(requested_by)=lower(?) AND context_snapshot->>'_createRequestId'=?
            """,(rs,n)->new String[]{rs.getString(1),rs.getString(2),rs.getString(3)},tenantId,actor,requestId.toString());
        if(!prior.isEmpty()){
            var saved=prior.getFirst();
            if(!fingerprint.equals(saved[1]))throw new IllegalArgumentException("This draft was already saved with different content. Open the saved conversation before creating another.");
            if(review(tenantId,UUID.fromString(saved[0]),actor)==null)throw new org.springframework.security.access.AccessDeniedException("Conversation access required.");
            return new PostedMessage(UUID.fromString(saved[0]),UUID.fromString(saved[2]));
        }
        var snapshot=(tools.jackson.databind.node.ObjectNode)mapper.readTree(contextSnapshot);
        snapshot.put("_createRequestId",requestId.toString());snapshot.put("_createRequestHash",fingerprint);
        var posted=createInitialConversation(tenantId,subjectType,subjectKey,subjectLabel,marketplace,actionKind,title,message,messageType,mapper.writeValueAsString(snapshot),parentUrl,actor,people,date,zone,files);
        jdbc.update("UPDATE collaboration_reviews SET context_snapshot=context_snapshot||jsonb_build_object('_createMessageId',?::text) WHERE tenant_id=? AND id=?",posted.messageId().toString(),tenantId,posted.reviewId());
        return posted;
    }

    /** Resolve existing artwork in one query, without fetching Amazon or decoding pictures. */
    @Transactional(readOnly=true)
    public Map<UUID,String> pictures(UUID tenantId,List<Review> reviews,String actor){
        if(reviews.isEmpty())return Map.of();setContext(tenantId,actor);
        String slots=String.join(",",Collections.nCopies(reviews.size(),"?"));
        Map<UUID,String> result=new LinkedHashMap<>();
        jdbc.query("""
            SELECT r.id,coalesce(
              CASE WHEN uploaded.account_catalog_item_id IS NOT NULL THEN '/app/catalog/products/'||item.id||'/image' END,
              shopify_artwork.image_url,artwork.image_url,nullif(r.context_snapshot->>'image',''))
            FROM collaboration_reviews r
            LEFT JOIN account_catalog_items item ON item.tenant_id=r.tenant_id
              AND item.id::text=CASE WHEN r.subject_type='INVENTORY' THEN split_part(r.subject_key,'|',1) WHEN r.subject_type='CATALOG' THEN r.subject_key END
            LEFT JOIN account_catalog_product_images uploaded ON uploaded.tenant_id=item.tenant_id AND uploaded.account_catalog_item_id=item.id
            LEFT JOIN LATERAL (
              SELECT listing.image_url FROM amazon_listings listing
              WHERE listing.tenant_id=r.tenant_id AND listing.image_url IS NOT NULL
                AND (r.marketplace_connection_id IS NULL OR listing.marketplace_connection_id=r.marketplace_connection_id)
                AND ((r.subject_type='MARKETPLACE_SKU' AND listing.seller_sku=r.subject_key)
                  OR (r.subject_type='ORDER' AND EXISTS(SELECT 1 FROM amazon_order_items oi WHERE oi.tenant_id=r.tenant_id AND oi.amazon_order_id=r.subject_key AND oi.marketplace_connection_id=listing.marketplace_connection_id AND oi.seller_sku=listing.seller_sku))
                  OR (item.id IS NOT NULL AND EXISTS(SELECT 1 FROM marketplace_sku_mappings m JOIN marketplace_sku_mapping_components c ON c.tenant_id=m.tenant_id AND c.marketplace_sku_mapping_id=m.id WHERE m.tenant_id=r.tenant_id AND m.marketplace_connection_id=listing.marketplace_connection_id AND m.marketplace_sku=listing.seller_sku AND m.status='ACTIVE' AND c.account_catalog_item_id=item.id AND (SELECT count(*) FROM marketplace_sku_mapping_components all_c WHERE all_c.tenant_id=m.tenant_id AND all_c.marketplace_sku_mapping_id=m.id)=1)))
              ORDER BY listing.last_seen_at DESC LIMIT 1
            ) artwork ON true
            LEFT JOIN LATERAL(SELECT coalesce(sv.image_url,sp.image_url) image_url FROM shopify_variants sv JOIN shopify_products sp ON sp.tenant_id=sv.tenant_id AND sp.marketplace_connection_id=sv.marketplace_connection_id AND sp.id=sv.product_id
              WHERE sv.tenant_id=r.tenant_id AND r.subject_type='MARKETPLACE_SKU' AND 'SHOPIFY:'||sv.id::text=r.subject_key AND ("""+SHOPIFY_STORE_ACCESS+"""
              )
              LIMIT 1) shopify_artwork ON true
            WHERE r.tenant_id=? AND r.id IN (
            """+slots+")",rs->{while(rs.next()){String url=rs.getString(2);if(url!=null&&(url.startsWith("/app/")||url.startsWith("https://")))result.put(rs.getObject(1,UUID.class),url);}return null;},join(tenantId,reviews.stream().map(Review::id).toList()));
        return result;
    }

    @Transactional
    public PostedMessage saveHuddle(UUID tenantId,String subjectType,String subjectKey,String subjectLabel,String contextSnapshot,
            String parentUrl,Member creator,List<HuddleTranscriptMessage> transcript,boolean closeConversation){
        setContext(tenantId,creator.email());UUID shopifyStore=sourceSubjectStore(tenantId,subjectType,subjectKey);
        List<HuddleTranscriptMessage> messages=transcript==null?List.of():transcript;
        Instant createdAt=messages.isEmpty()?Instant.now():messages.getFirst().createdAt();
        Instant updatedAt=messages.isEmpty()?createdAt:messages.getLast().createdAt();
        String status=closeConversation?"CLOSED":"ACTIVE";
        UUID reviewId=jdbc.queryForObject("""
            INSERT INTO collaboration_reviews(tenant_id,subject_type,subject_key,subject_label,action_kind,title,status,
              requested_by,created_by,context_snapshot,parent_url,created_at,updated_at,closed_at,close_reason)
            VALUES (?,?,?,?,?,?,?,?,?,CAST(? AS jsonb),?,?,?,?,?) RETURNING id
            """,UUID.class,tenantId,subjectType.toUpperCase(Locale.ROOT),subjectKey,subjectLabel,"QUICK_HUDDLE",
            "Quick huddle about "+subjectLabel,status,creator.email(),creator.id(),contextSnapshot,parentUrl,
            createdAt,updatedAt,closeConversation?updatedAt:null,closeConversation?"COMPLETED":null);
        if(shopifyStore!=null)jdbc.update("UPDATE collaboration_reviews SET marketplace_connection_id=? WHERE tenant_id=? AND id=?",shopifyStore,tenantId,reviewId);
        UUID firstMessageId=null;
        if(messages.isEmpty()){
            firstMessageId=jdbc.queryForObject("""
                INSERT INTO collaboration_messages(tenant_id,review_id,author_email,sender_id,message_type,body,created_at)
                VALUES (?,?,?,?, 'TEAM_CHAT',?,?) RETURNING id
                """,UUID.class,tenantId,reviewId,creator.email(),creator.id(),
                "Quick huddle saved for follow-up before any live replies were received.",createdAt);
        }else for(HuddleTranscriptMessage message:messages){
            UUID messageId=jdbc.queryForObject("""
                INSERT INTO collaboration_messages(tenant_id,review_id,author_email,sender_id,message_type,body,created_at)
                VALUES (?,?,?,?, 'TEAM_CHAT',?,?) RETURNING id
                """,UUID.class,tenantId,reviewId,message.senderEmail(),message.senderId(),message.body(),message.createdAt());
            if(firstMessageId==null)firstMessageId=messageId;
        }
        return new PostedMessage(reviewId,firstMessageId);
    }

    @Transactional
    public PostedMessage reply(UUID tenantId,UUID reviewId,String authorEmail,String body,String messageType,String status,List<AttachmentUpload> attachments){
        return reply(tenantId,reviewId,authorEmail,body,messageType,status,attachments,null);
    }
    @Transactional
    public PostedMessage reply(UUID tenantId,UUID reviewId,String authorEmail,String body,String messageType,String status,List<AttachmentUpload> attachments,String closeReason){
        setContext(tenantId,authorEmail);guardShopifyReview(tenantId,reviewId);
        if(review(tenantId,reviewId,authorEmail)==null)throw new org.springframework.security.access.AccessDeniedException("Conversation access required.");
        String reason="CLOSED".equals(status)?CollaborationCloseReason.normalize(closeReason,CollaborationCloseReason.sku(jdbc,tenantId,reviewId)):null;
        String type=normalizeMessageType(messageType);UUID messageId=null;
        if("CLOSED".equals(status))jdbc.queryForObject("SELECT id FROM collaboration_reviews WHERE tenant_id=? AND id=? FOR UPDATE",UUID.class,tenantId,reviewId);
        if((body!=null&&!body.isBlank())||(attachments!=null&&!attachments.isEmpty())){
            String safeBody=body==null||body.isBlank()?"Shared an attachment.":body.trim();
            messageId=jdbc.query("""
                INSERT INTO collaboration_messages(tenant_id,review_id,author_email,sender_id,message_type,body)
                SELECT ?,?,?,(SELECT id FROM app_users WHERE lower(email)=lower(?) LIMIT 1),?,?
                WHERE EXISTS (SELECT 1 FROM collaboration_reviews WHERE id=? AND tenant_id=? AND status='ACTIVE') RETURNING id
                """,(org.springframework.jdbc.core.ResultSetExtractor<UUID>)rs->rs.next()?rs.getObject(1,UUID.class):null,
                tenantId,reviewId,authorEmail,authorEmail,type,safeBody,reviewId,tenantId);
            if(messageId==null)throw new IllegalArgumentException("This conversation is already completed.");
            saveAttachmentsInternal(tenantId,reviewId,messageId,authorEmail,attachments);
        }
        if("CLOSED".equals(status)){
            UUID prior=messageId;
            messageId=jdbc.query("""
                INSERT INTO collaboration_messages(tenant_id,review_id,author_email,sender_id,message_type,body)
                SELECT ?,?,?,(SELECT id FROM app_users WHERE lower(email)=lower(?) LIMIT 1),
                  CASE WHEN EXISTS (SELECT 1 FROM collaboration_messages team WHERE team.review_id=? AND team.message_type='TEAM_CHAT') THEN 'TEAM_CHAT' ELSE 'PRIVATE_NOTE' END,?
                WHERE EXISTS (SELECT 1 FROM collaboration_reviews WHERE id=? AND tenant_id=? AND status='ACTIVE') RETURNING id
                """,(org.springframework.jdbc.core.ResultSetExtractor<UUID>)rs->rs.next()?rs.getObject(1,UUID.class):prior,
                tenantId,reviewId,authorEmail,authorEmail,reviewId,"Task closed · "+CollaborationCloseReason.label(reason)+" by "+authorEmail+".",reviewId,tenantId);
            jdbc.update("UPDATE collaboration_reviews SET status='CLOSED',close_reason=?,closed_at=now(),updated_at=now() WHERE id=? AND tenant_id=? AND status='ACTIVE'",reason,reviewId,tenantId);
        }else jdbc.update("UPDATE collaboration_reviews SET updated_at=now() WHERE id=? AND tenant_id=? AND status='ACTIVE'",reviewId,tenantId);
        return new PostedMessage(reviewId,messageId);
    }

    @Transactional(readOnly=true)
    public List<String> closeReasons(UUID tenant,UUID review,String actor){setContext(tenant,actor);if(review(tenant,review,actor)==null)throw new org.springframework.security.access.AccessDeniedException("Conversation access required.");return CollaborationCloseReason.sku(jdbc,tenant,review)?CollaborationCloseReason.SKU:CollaborationCloseReason.GENERAL;}
    @Transactional
    public void reopen(UUID tenantId,UUID reviewId,String authorEmail){
        setContext(tenantId,authorEmail);guardShopifyReview(tenantId,reviewId);
        int changed=jdbc.update("UPDATE collaboration_reviews SET status='ACTIVE',close_reason=NULL,closed_at=NULL,updated_at=now() WHERE id=? AND tenant_id=? AND status='CLOSED'",reviewId,tenantId);
        if(changed==0)throw new IllegalArgumentException("This conversation is already active or no longer available.");
        jdbc.update("""
            INSERT INTO collaboration_messages(tenant_id,review_id,author_email,sender_id,message_type,body)
            SELECT ?,?,?,(SELECT id FROM app_users WHERE lower(email)=lower(?) LIMIT 1),
              CASE WHEN EXISTS (SELECT 1 FROM collaboration_messages team WHERE team.review_id=? AND team.message_type='TEAM_CHAT') THEN 'TEAM_CHAT' ELSE 'PRIVATE_NOTE' END,?
            """,tenantId,reviewId,authorEmail,authorEmail,reviewId,"Conversation reopened by "+authorEmail+".");
    }

    @Transactional(readOnly=true)
    public AttachmentData attachment(UUID tenantId,UUID attachmentId,String viewerEmail){
        return attachment(tenantId,null,attachmentId,viewerEmail);
    }

    @Transactional(readOnly=true)
    public AttachmentData attachment(UUID tenantId,UUID reviewId,UUID attachmentId,String viewerEmail){
        setContext(tenantId,viewerEmail);
        var rows=jdbc.query("""
            SELECT attachment.file_name,attachment.content_type,attachment.content
            FROM collaboration_attachments attachment
            JOIN collaboration_messages message ON message.id=attachment.message_id AND message.tenant_id=attachment.tenant_id
            JOIN collaboration_reviews review ON review.tenant_id=attachment.tenant_id AND review.id=attachment.review_id
            WHERE (%s) AND attachment.tenant_id=? AND attachment.id=? AND (?::uuid IS NULL OR attachment.review_id=?::uuid) AND
              (message.message_type='TEAM_CHAT' OR lower(message.author_email)=lower(?))
            """.formatted(SHOPIFY_THREAD_ACCESS),(rs,row)->new AttachmentData(rs.getString(1),rs.getString(2),rs.getBytes(3)),tenantId,attachmentId,reviewId,reviewId,viewerEmail);
        return rows.isEmpty()?null:rows.getFirst();
    }

    @Transactional
    public PostedMessage assign(UUID tenantId,UUID reviewId,String actor,Set<UUID> requested,boolean replace){return assign(tenantId,reviewId,actor,requested,replace,null);}
    @Transactional
    public PostedMessage assign(UUID tenantId,UUID reviewId,String actor,Set<UUID> requested,boolean replace,Instant expectedUpdatedAt){
        setContext(tenantId,actor);
        if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM app_users u WHERE lower(u.email)=lower(?) AND u.status='ACTIVE' AND (EXISTS(SELECT 1 FROM platform_administrators p WHERE p.user_id=u.id AND p.active) OR EXISTS(SELECT 1 FROM effective_account_memberships m WHERE m.user_id=u.id AND m.tenant_id=? AND m.role IN ('OWNER','ADMIN','OPERATOR'))))",Boolean.class,actor,tenantId)))throw new org.springframework.security.access.AccessDeniedException("Your role cannot assign tasks.");
        var review=review(tenantId,reviewId,actor);if(review==null||review.messageCount()==review.privateNoteCount())throw new IllegalArgumentException("Choose a team conversation.");
        jdbc.queryForObject("SELECT id FROM collaboration_reviews WHERE tenant_id=? AND id=? FOR UPDATE",UUID.class,tenantId,reviewId);
        if(expectedUpdatedAt!=null){var fresh=review(tenantId,reviewId,actor);if(fresh==null||!expectedUpdatedAt.equals(fresh.updatedAt()))throw new IllegalArgumentException("Assignment changed in another window. Reopen the chooser before saving.");}
        var team=membersForReview(tenantId,reviewId,actor);var valid=team.stream().map(Member::id).collect(java.util.stream.Collectors.toSet());
        if(!valid.containsAll(requested))throw new IllegalArgumentException("Choose active teammates from this account.");
        setContext(tenantId,actor); // Directory reads clear viewer context; metadata guards need the real actor.
        var before=new LinkedHashSet<>(jdbc.queryForList("SELECT user_id FROM collaboration_assignments WHERE tenant_id=? AND review_id=?",UUID.class,tenantId,reviewId));
        UUID legacy=jdbc.queryForObject("SELECT assigned_to FROM collaboration_reviews WHERE tenant_id=? AND id=?",UUID.class,tenantId,reviewId);if(legacy!=null)before.add(legacy);
        var after=new LinkedHashSet<>(replace?requested:before);after.addAll(requested);
        if(before.equals(after))return null;
        jdbc.update("DELETE FROM collaboration_assignments WHERE tenant_id=? AND review_id=?",tenantId,reviewId);
        for(UUID id:after)jdbc.update("INSERT INTO collaboration_assignments(tenant_id,review_id,user_id,assigned_by) VALUES (?,?,?,?)",tenantId,reviewId,id,actor);
        jdbc.update("UPDATE collaboration_reviews SET assigned_to=NULL,updated_at=now() WHERE tenant_id=? AND id=?",tenantId,reviewId);
        var actorName=currentMember(tenantId,actor).name();
        String oldNames=team.stream().filter(m->before.contains(m.id())).map(Member::name).collect(java.util.stream.Collectors.joining(", "));
        String newNames=team.stream().filter(m->after.contains(m.id())).map(Member::name).collect(java.util.stream.Collectors.joining(", "));
        UUID message=jdbc.queryForObject("INSERT INTO collaboration_messages(tenant_id,review_id,author_email,sender_id,message_type,body) VALUES (?,?,?,(SELECT id FROM app_users WHERE lower(email)=lower(?)),'TEAM_CHAT',?) RETURNING id",UUID.class,tenantId,reviewId,actor,actor,actorName+" changed assignment from "+(oldNames.isEmpty()?"unassigned":oldNames)+" to "+(newNames.isEmpty()?"unassigned":newNames)+".");
        var added=new LinkedHashSet<>(after);added.removeAll(before);added.remove(currentMember(tenantId,actor).id());queueNotifications(tenantId,reviewId,message,added,"ASSIGNED");
        return new PostedMessage(reviewId,message);
    }

    @Transactional public int queueMentions(UUID tenantId,UUID reviewId,UUID messageId,Set<UUID> memberIds){return queueNotifications(tenantId,reviewId,messageId,memberIds,"MENTION");}
    @Transactional public int queueNotifications(UUID tenantId,UUID reviewId,UUID messageId,Set<UUID> memberIds,String kind){if(messageId==null||memberIds.isEmpty())return 0;setContext(tenantId,null);int queued=0;for(UUID memberId:memberIds)queued+=jdbc.update("""
        INSERT INTO collaboration_mentions(tenant_id,review_id,message_id,mentioned_user_id,notification_kind)
        SELECT ?,?,?,member.id,? FROM app_users member
        WHERE (EXISTS(SELECT 1 FROM effective_account_memberships membership WHERE membership.tenant_id=? AND membership.user_id=member.id) OR EXISTS(SELECT 1 FROM platform_administrators p WHERE p.user_id=member.id AND p.active)) AND member.id=? AND member.status='ACTIVE'
        AND EXISTS(SELECT 1 FROM collaboration_reviews review WHERE review.tenant_id=? AND review.id=? AND (%s))
        ON CONFLICT (message_id,mentioned_user_id,notification_kind) DO NOTHING
        """.formatted(SHOPIFY_THREAD_ACCESS.replace(VIEWER,"member.email")),tenantId,reviewId,messageId,kind,tenantId,memberId,tenantId,reviewId);return queued;}

    @Transactional(readOnly=true)
    public Set<UUID> participantMemberIds(UUID tenantId,UUID reviewId,String viewerEmail){setContext(tenantId,viewerEmail);return new LinkedHashSet<>(jdbc.query("""
        SELECT DISTINCT member.id FROM app_users member
        WHERE member.status='ACTIVE' AND (EXISTS(SELECT 1 FROM effective_account_memberships membership WHERE membership.tenant_id=? AND membership.user_id=member.id) OR EXISTS(SELECT 1 FROM platform_administrators admin WHERE admin.user_id=member.id AND admin.active))
          AND EXISTS (SELECT 1 FROM collaboration_messages team WHERE team.review_id=? AND team.message_type='TEAM_CHAT') AND (
            EXISTS (SELECT 1 FROM collaboration_assignments a WHERE a.tenant_id=? AND a.review_id=? AND a.user_id=member.id) OR
            member.id=(SELECT assigned_to FROM collaboration_reviews WHERE tenant_id=? AND id=?) OR
            lower(member.email)=(SELECT lower(requested_by) FROM collaboration_reviews WHERE tenant_id=? AND id=?) OR
            EXISTS (SELECT 1 FROM collaboration_messages message WHERE message.tenant_id=? AND message.review_id=? AND message.message_type='TEAM_CHAT' AND lower(message.author_email)=lower(member.email)) OR
            EXISTS (SELECT 1 FROM collaboration_mentions mention JOIN collaboration_messages message ON message.id=mention.message_id AND message.message_type='TEAM_CHAT' WHERE mention.tenant_id=? AND mention.review_id=? AND mention.mentioned_user_id=member.id))
        """,(rs,row)->rs.getObject(1,UUID.class),tenantId,reviewId,tenantId,reviewId,tenantId,reviewId,tenantId,reviewId,tenantId,reviewId,tenantId,reviewId));}

    @Transactional
    public List<PendingMention> claimPendingMentions(UUID tenantId,int limit){setContext(tenantId,null);return jdbc.query("""
        WITH candidates AS (SELECT mention.id FROM collaboration_mentions mention WHERE mention.tenant_id=? AND mention.attempt_count<4 AND
          ((mention.status IN ('PENDING','FAILED') AND mention.next_attempt_at<=now()) OR (mention.status='SENDING' AND mention.updated_at<now()-interval '15 minutes'))
          ORDER BY mention.created_at FOR UPDATE SKIP LOCKED LIMIT ?),
        claimed AS (UPDATE collaboration_mentions mention SET status='SENDING',attempt_count=attempt_count+1,updated_at=now() FROM candidates WHERE mention.id=candidates.id RETURNING mention.*)
        SELECT claimed.id,claimed.review_id,recipient.display_name,recipient.email,tenant.display_name,review.subject_label,message.author_email,message.body,claimed.notification_kind
        FROM claimed JOIN app_users recipient ON recipient.id=claimed.mentioned_user_id JOIN tenants tenant ON tenant.id=claimed.tenant_id
        JOIN collaboration_reviews review ON review.id=claimed.review_id JOIN collaboration_messages message ON message.id=claimed.message_id
        WHERE recipient.status='ACTIVE' AND (EXISTS(SELECT 1 FROM effective_account_memberships membership WHERE membership.tenant_id=claimed.tenant_id AND membership.user_id=recipient.id)
          OR EXISTS(SELECT 1 FROM platform_administrators admin WHERE admin.user_id=recipient.id AND admin.active)) AND """+SHOPIFY_THREAD_ACCESS.replace(VIEWER,"recipient.email")+"""
        """,(rs,row)->new PendingMention(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getString(3),rs.getString(4),rs.getString(5),rs.getString(6),rs.getString(7),rs.getString(8),rs.getString(9)),tenantId,limit);}
    @Transactional public void mentionSent(UUID tenantId,UUID mentionId){setContext(tenantId,null);jdbc.update("UPDATE collaboration_mentions SET status='SENT',sent_at=now(),last_error=NULL,updated_at=now() WHERE tenant_id=? AND id=?",tenantId,mentionId);}
    @Transactional public void mentionFailed(UUID tenantId,UUID mentionId,String error,boolean retry){setContext(tenantId,null);jdbc.update("UPDATE collaboration_mentions SET status=?,last_error=?,next_attempt_at=now()+(interval '1 minute'*greatest(1,attempt_count*attempt_count)),updated_at=now() WHERE tenant_id=? AND id=?",retry?"FAILED":"SKIPPED",cleanError(error),tenantId,mentionId);}
    @Transactional(readOnly=true) public List<UUID> activeTenantIds(){return jdbc.query("SELECT id FROM tenants WHERE status='ACTIVE' ORDER BY id LIMIT 1000",(rs,row)->rs.getObject(1,UUID.class));}

    private void saveAttachmentsInternal(UUID tenantId,UUID reviewId,UUID messageId,String authorEmail,List<AttachmentUpload> uploads){if(uploads==null)return;for(var upload:uploads)jdbc.update("""
        INSERT INTO collaboration_attachments(tenant_id,review_id,message_id,uploaded_by,uploaded_by_email,file_name,content_type,size_bytes,content)
        VALUES (?,?,?,(SELECT id FROM app_users WHERE lower(email)=lower(?) LIMIT 1),?,?,?,?,?)
        """,tenantId,reviewId,messageId,authorEmail,authorEmail,upload.fileName(),upload.contentType(),upload.bytes().length,upload.bytes());}
    private static Review review(java.sql.ResultSet rs)throws java.sql.SQLException{return new Review(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),rs.getString(4),rs.getString(5),rs.getString(6),rs.getString(7),rs.getString(8),rs.getString(9),rs.getString(10),rs.getString(11),instant(rs,12),instant(rs,13),instant(rs,14),instant(rs,15),rs.getInt(16),rs.getInt(17),rs.getString(18),rs.getString(19),rs.getString(20),rs.getBoolean(21),rs.getObject(22,java.time.LocalDate.class),rs.getString(23),rs.getObject(24,UUID.class),rs.getInt(25),rs.getString(26));}
    private static String normalizeMessageType(String value){return "PRIVATE_NOTE".equalsIgnoreCase(value)?"PRIVATE_NOTE":"TEAM_CHAT";}
    private static Object[] join(Object first,List<?> rest){var values=new ArrayList<>();values.add(first);values.addAll(rest);return values.toArray();}
    private static Object[] append(List<?> values,Object last){var result=new ArrayList<Object>(values);result.add(last);return result.toArray();}
    static String baseHandle(Member member){String source=member.name()==null||member.name().isBlank()?member.email().split("@",2)[0]:member.name();String handle=source.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+",".").replaceAll("(^\\.|\\.$)","");return handle.isBlank()?"teammate":handle;}
    private static String cleanError(String value){if(value==null)return "Email delivery failed.";String clean=value.replaceAll("[\\r\\n]+"," ");return clean.substring(0,Math.min(500,clean.length()));}
    private void guardShopifyReview(UUID tenant,UUID review){
        if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM collaboration_reviews review WHERE review.tenant_id=? AND review.id=? AND ("+REVIEW_STORE_ACCESS+"))",Boolean.class,tenant,review)))throw new org.springframework.security.access.AccessDeniedException("Source store access required.");
        for(var row:jdbc.queryForList("SELECT subject_type,subject_key FROM collaboration_reviews WHERE tenant_id=? AND id=? AND ((subject_type='MARKETPLACE_SKU' AND subject_key LIKE 'SHOPIFY:%') OR (subject_type='ORDER' AND subject_key LIKE 'SHOPIFY_ORDER:%'))",tenant,review))shopifySubjectStore(tenant,row.get("subject_type").toString(),row.get("subject_key").toString());
    }
    private boolean permittedSourceMember(UUID tenant,UUID store,UUID member){
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM (SELECT tenant_id,id marketplace_connection_id FROM marketplace_connections WHERE status<>'DISABLED') sv WHERE sv.tenant_id=? AND sv.marketplace_connection_id=? AND "+SHOPIFY_STORE_ACCESS.replace(VIEWER,"(SELECT email FROM app_users WHERE id=?)")+")",Boolean.class,tenant,store,member));
    }
    private boolean permittedShopifyMember(UUID tenant,UUID store,UUID member){
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM (SELECT tenant_id,id marketplace_connection_id FROM marketplace_connections WHERE channel='SHOPIFY' AND status<>'DISABLED') sv WHERE sv.tenant_id=? AND sv.marketplace_connection_id=? AND "+SHOPIFY_STORE_ACCESS.replace(VIEWER,"(SELECT email FROM app_users WHERE id=?)")+")",Boolean.class,tenant,store,member));
    }
    private UUID sourceSubjectStore(UUID tenant,String type,String key){
        if("FBA_PLAN".equalsIgnoreCase(type)){
            String[] identity=key.split("\\|",2);if(identity.length!=2||identity[1].isBlank()||fbaParents==null)throw new IllegalArgumentException("Choose a verified shipping plan in its marketplace store.");
            UUID connection=UUID.fromString(identity[0]);
            var stores=jdbc.queryForList("SELECT sv.marketplace_connection_id FROM (SELECT tenant_id,id marketplace_connection_id FROM marketplace_connections WHERE channel='AMAZON' AND status='ACTIVE') sv WHERE sv.tenant_id=? AND sv.marketplace_connection_id=? AND "+SHOPIFY_STORE_ACCESS,UUID.class,tenant,connection);
            if(stores.size()!=1)throw new org.springframework.security.access.AccessDeniedException("Source store access required.");
            var imported=jdbc.queryForList("SELECT shipment_id FROM amazon_fba_shipments WHERE tenant_id=? AND marketplace_connection_id=?",String.class,tenant,connection);
            if(imported.size()>50000||fbaParents.read(tenant,connection,imported).links().values().stream().noneMatch(p->p.id().equals(identity[1])))throw new IllegalArgumentException("This shipping plan is unavailable in your authorized store.");
            return connection;
        }
        if("FBA_SHIPMENT".equalsIgnoreCase(type)){
            String[] identity=key.split("\\|",2);
            if(identity.length!=2||identity[1].isBlank())throw new IllegalArgumentException("Choose an FBA shipment in its marketplace store.");
            UUID connection=UUID.fromString(identity[0]);
            var stores=jdbc.queryForList("""
                SELECT sv.marketplace_connection_id FROM amazon_fba_shipments sv
                JOIN marketplace_connections sc ON sc.tenant_id=sv.tenant_id AND sc.id=sv.marketplace_connection_id
                  AND sc.channel='AMAZON' AND sc.status='ACTIVE'
                WHERE sv.tenant_id=? AND sv.marketplace_connection_id=? AND sv.shipment_id=? AND
                """+SHOPIFY_STORE_ACCESS,UUID.class,tenant,connection,identity[1]);
            if(stores.size()!=1)throw new IllegalArgumentException("This FBA shipment is unavailable in your authorized stores.");
            return stores.getFirst();
        }
        UUID shopify=shopifySubjectStore(tenant,type,key);if(shopify!=null)return shopify;
        if(!List.of("ORDER","MARKETPLACE_SKU").contains(type.toUpperCase(Locale.ROOT)))return null;
        String table="ORDER".equalsIgnoreCase(type)?"amazon_orders":"amazon_listings";
        String column="ORDER".equalsIgnoreCase(type)?"amazon_order_id":"seller_sku";
        var stores=jdbc.queryForList("SELECT DISTINCT marketplace_connection_id FROM "+table+" WHERE tenant_id=? AND "+column+"=?",UUID.class,tenant,key);
        if(stores.size()!=1)throw new IllegalArgumentException("The source store is missing or ambiguous. Open the record in its marketplace store.");
        UUID store=stores.getFirst();
        if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM (SELECT ?::uuid tenant_id,?::uuid marketplace_connection_id) sv WHERE "+SHOPIFY_STORE_ACCESS+")",Boolean.class,tenant,store)))throw new org.springframework.security.access.AccessDeniedException("Source store access required.");
        return store;
    }

    private UUID shopifySubjectStore(UUID tenant,String type,String key){
        boolean variant="MARKETPLACE_SKU".equalsIgnoreCase(type)&&key.startsWith("SHOPIFY:");
        boolean order="ORDER".equalsIgnoreCase(type)&&key.startsWith("SHOPIFY_ORDER:");
        if(!variant&&!order)return null;
        String table=variant?"shopify_variants":"shopify_orders",prefix=variant?"SHOPIFY:":"SHOPIFY_ORDER:";
        var stores=jdbc.queryForList("SELECT sv.marketplace_connection_id FROM "+table+" sv JOIN marketplace_connections sc ON sc.tenant_id=sv.tenant_id AND sc.id=sv.marketplace_connection_id AND sc.channel='SHOPIFY' AND sc.status<>'DISABLED' WHERE sv.tenant_id=? AND '"+prefix+"'||sv.id::text=? AND "+SHOPIFY_STORE_ACCESS,UUID.class,tenant,key);
        if(stores.size()!=1)throw new IllegalArgumentException("This Shopify record is unavailable in your authorized stores.");return stores.getFirst();
    }
    // Measured production plans spent 12–15s JIT-compiling these permission predicates
    // versus 9–32ms executing without JIT. Transaction-local only; no pooled-session leak.
    private void setContext(UUID tenantId,String viewerEmail){jdbc.queryForObject("SELECT set_config('jit','off',true)",String.class);jdbc.queryForObject("SELECT set_config('app.tenant_id', ?, true)",String.class,tenantId.toString());jdbc.queryForObject("SELECT set_config('app.user_email', ?, true)",String.class,viewerEmail==null?"":viewerEmail);}
    private static Instant instant(java.sql.ResultSet rs,int column)throws java.sql.SQLException{var value=rs.getTimestamp(column);return value==null?null:value.toInstant();}
}
